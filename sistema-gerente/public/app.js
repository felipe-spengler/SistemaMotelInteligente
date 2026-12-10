let dashboardData = null;
let abaAtiva = 'resumo'; // 'resumo' | 'config' | 'unit:<id>'
let cachePagamentos = {}; // { [id]: { carregando, lista, erro } }

const fmtBRL = (v) => (Number(v) || 0).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));

function fmtDataHora(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    if (isNaN(d.getTime())) return String(iso);
    return d.toLocaleString('pt-BR', { day: '2-digit', month: '2-digit', year: '2-digit', hour: '2-digit', minute: '2-digit' });
}

function tempoAtras(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    if (isNaN(d.getTime())) return '—';
    const min = Math.max(0, Math.floor((Date.now() - d.getTime()) / 60000));
    if (min < 1) return 'agora';
    if (min < 60) return `há ${min}m`;
    const h = Math.floor(min / 60);
    if (h < 24) return `há ${h}h ${min % 60}m`;
    return `há ${Math.floor(h / 24)}d`;
}

function toast(msg, tipo = 'ok') {
    const z = document.getElementById('toastZone');
    const el = document.createElement('div');
    el.className = `toast ${tipo}`;
    el.textContent = msg;
    z.appendChild(el);
    setTimeout(() => el.remove(), 4000);
}

function abrirModal(id) { document.getElementById(id).classList.add('open'); }
function fecharModal(id) { document.getElementById(id).classList.remove('open'); }

function dotUnidade(u) {
    if (!u.dbOnline) return '<span class="dot dot-red"></span>';
    if (u.appStatus === 'online') return '<span class="dot dot-green"></span>';
    if (u.appStatus === 'ausente') return '<span class="dot dot-amber"></span>';
    if (u.appStatus === 'offline') return '<span class="dot dot-red"></span>';
    return '<span class="dot dot-slate"></span>';
}

function badgeAppStatus(u) {
    if (!u.dbOnline) return '<span class="badge badge-red"><span class="dot dot-red"></span>DB Offline</span>';
    switch (u.appStatus) {
        case 'online': return '<span class="badge badge-green"><span class="dot dot-green"></span>Online</span>';
        case 'ausente': return '<span class="badge badge-amber"><span class="dot dot-amber"></span>Ausente</span>';
        case 'offline': return '<span class="badge badge-red"><span class="dot dot-red"></span>Offline</span>';
        default: return '<span class="badge badge-slate">DB OK (v&lt;1.1.44)</span>';
    }
}

function badgeMensalidade(m) {
    if (!m) return '<span class="badge badge-slate">—</span>';
    switch (m.status) {
        case 'ISENTA': return `<span class="badge badge-purple">${esc(m.label)}</span>`;
        case 'EM_DIA': return `<span class="badge badge-green">${esc(m.label)}</span>`;
        case 'PROXIMO': return `<span class="badge badge-blue">${esc(m.label)}</span>`;
        case 'ATRASADO': return `<span class="badge badge-amber">${esc(m.label)}</span>`;
        case 'ALERTA': return `<span class="badge badge-red">⚠ ${esc(m.label)}</span>`;
        case 'BLOQUEADO': return `<span class="badge badge-red">🔒 ${esc(m.label)}</span>`;
        default: return `<span class="badge badge-slate">${esc(m.label || 'Sem registro')}</span>`;
    }
}

function badgeVersao(u, ghVer) {
    const t = u.telemetria;
    if (!t?.versao) return '<span class="badge badge-amber">Antiga (&lt;1.1.44)</span>';
    if (u.desatualizado) return `<span class="badge badge-amber">v${esc(t.versao)} → v${esc(ghVer)}</span>`;
    return `<span class="badge badge-green">v${esc(t.versao)} ✓</span>`;
}

// ==================== ABAS ====================
function renderizarBarraAbas() {
    const bar = document.getElementById('tabsBar');
    const unidades = dashboardData?.unidades || [];

    let html = `<button class="nav-tab ${abaAtiva === 'resumo' ? 'active' : ''}" onclick="trocarAba('resumo')">📊 Resumo</button>`;
    for (const u of unidades) {
        const key = 'unit:' + u.id;
        html += `<button class="nav-tab ${abaAtiva === key ? 'active' : ''}" onclick="trocarAba('${esc(key)}')">${dotUnidade(u)} ${esc(u.nome)}</button>`;
    }
    html += `<span class="subbar-spacer"></span>`;
    html += `<button class="nav-tab ${abaAtiva === 'config' ? 'active' : ''}" onclick="trocarAba('config')">⚙ Config</button>`;
    bar.innerHTML = html;
}

function trocarAba(tab) {
    abaAtiva = tab;
    renderizarBarraAbas();

    document.getElementById('pane-resumo').classList.toggle('hidden', tab !== 'resumo');
    document.getElementById('pane-config').classList.toggle('hidden', tab !== 'config');
    document.getElementById('pane-unidade').classList.toggle('hidden', !tab.startsWith('unit:'));

    if (tab === 'config') {
        carregarConfig();
    } else if (tab.startsWith('unit:')) {
        const id = tab.slice(5);
        renderizarAbaUnidade(id);
        carregarPagamentosUnidade(id);
    }
}

// ==================== CARGA PRINCIPAL ====================
async function carregarDashboard(manual = false) {
    const btn = document.getElementById('btnRefresh');
    btn.disabled = true;
    btn.textContent = '↻ Consultando...';

    try {
        const res = await fetch('/api/dashboard');
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro desconhecido');
        dashboardData = data;
        renderizarTudo();
        if (manual) toast('Dados atualizados!');
    } catch (e) {
        toast('Erro ao carregar dados: ' + e.message, 'err');
    } finally {
        btn.disabled = false;
        btn.textContent = '↻ Atualizar';
    }
}

function renderizarTudo() {
    const d = dashboardData;
    const r = d.resumo;
    const ghVer = d.github?.versao ? `v${d.github.versao}` : '—';

    document.getElementById('lblVersaoGithub').textContent = `GitHub: ${ghVer}`;
    document.getElementById('lblSubTopo').textContent =
        `${r.totalUnidades} unidades • Atualizado às ${new Date(d.atualizadoEm).toLocaleTimeString('pt-BR')}`;

    const dbOnlineCount = d.unidades.filter(u => u.dbOnline).length;
    const atualizadasCount = d.unidades.filter(u => u.telemetria?.versao && !u.desatualizado).length;

    document.getElementById('kpiOnline').textContent = `${r.online} / ${r.totalUnidades}`;
    document.getElementById('kpiOnlineSub').textContent = `${dbOnlineCount} banco(s) acessíveis`;
    document.getElementById('kpiAtualizadas').textContent = `${atualizadasCount} / ${r.totalUnidades}`;
    document.getElementById('kpiAtualizadasSub').textContent = `Última release: ${ghVer}`;
    document.getElementById('kpiEmDia').textContent = `${r.emDia} / ${r.totalUnidades}`;
    document.getElementById('kpiAtrasosSub').textContent = `${r.atrasadas} em atraso • ${r.bloqueadas} bloqueada(s)`;
    document.getElementById('kpiMrr').textContent = fmtBRL(r.mrrEsperado);

    const btnAll = document.getElementById('btnAttTodas');
    if (r.desatualizadas > 0) {
        btnAll.style.display = 'inline-flex';
        document.getElementById('cntDesat').textContent = r.desatualizadas;
    } else {
        btnAll.style.display = 'none';
    }

    renderizarBarraAbas();
    renderizarResumo();
    renderizarTabelaConfig(d.unidades, d.propertiesCarregado, d.propertiesCaminho);

    if (abaAtiva.startsWith('unit:')) {
        renderizarAbaUnidade(abaAtiva.slice(5));
    }
}

// ==================== ABA 1: RESUMO SIMPLES ====================
function renderizarResumo() {
    const unidades = dashboardData?.unidades || [];
    const ghVer = dashboardData?.github?.versao;
    const tbody = document.getElementById('tbodyResumo');

    if (!unidades.length) {
        tbody.innerHTML = '<tr><td colspan="6" class="text-center" style="padding:36px;color:var(--muted);">Nenhuma unidade encontrada. Vá em <b>⚙ Config</b> para cadastrar.</td></tr>';
        return;
    }

    tbody.innerHTML = unidades.map(u => {
        const t = u.telemetria;
        const backupTxt = t?.ultimoBackup
            ? `${tempoAtras(t.ultimoBackup)}`
            : (u.ultimaMovimentacao ? `Mov. ${tempoAtras(u.ultimaMovimentacao)}` : '—');
        const backupBadge = t
            ? (t.sincroniaOk ? `<span class="badge badge-green">${backupTxt}</span>` : `<span class="badge badge-red">⚠ Erro</span>`)
            : `<span class="badge badge-slate">${backupTxt}</span>`;

        return `<tr class="row-click" onclick="trocarAba('unit:${esc(u.id)}')">
            <td>
                <b>${esc(u.nome)}</b><br>
                <small style="color:var(--muted);">${esc(u.filial)}${u.dbOnline ? ` • ${u.latenciaMs}ms` : ''}</small>
            </td>
            <td class="text-center">${badgeAppStatus(u)}</td>
            <td class="text-center">${badgeVersao(u, ghVer)}</td>
            <td class="text-center">${backupBadge}</td>
            <td class="text-center">
                ${badgeMensalidade(u.mensalidade)}<br>
                <small style="color:var(--muted);">${u.isenta ? 'Isenta' : fmtBRL(u.valorMensalidade)} • até ${esc(u.mensalidade.referenteFmt)}</small>
            </td>
            <td class="text-right" style="white-space:nowrap;" onclick="event.stopPropagation();">
                <button class="btn btn-sm ${u.desatualizado ? 'btn-warning' : 'btn-primary'}" onclick="executarAcao('${esc(u.id)}', 'atualizar_sistema', 'Forçar atualização em ${esc(u.nome)}?')">⚡ Fazer Att</button>
                <button class="btn btn-sm btn-success" onclick="setarPagoRapido('${esc(u.id)}')" title="Marcar próximo mês como pago agora">✓ Setar Pago</button>
                <button class="btn btn-sm" onclick="trocarAba('unit:${esc(u.id)}')">Abrir →</button>
            </td>
        </tr>`;
    }).join('');
}

// ==================== ABA DEDICADA DO MOTEL ====================
function renderizarAbaUnidade(id) {
    const pane = document.getElementById('pane-unidade');
    const u = (dashboardData?.unidades || []).find(x => x.id === id);
    if (!u) {
        pane.innerHTML = '<div class="empty-state">Unidade não encontrada.</div>';
        return;
    }

    const t = u.telemetria;
    const ghVer = dashboardData?.github?.versao;
    const linkPix = `${dashboardData.config.siteBaseUrl}?sistema=${encodeURIComponent(u.filial)}`;
    const occPct = u.quartos.total > 0 ? Math.round((u.quartos.ocupados / u.quartos.total) * 100) : 0;
    const hoje = new Date();
    const mesPadrao = `${hoje.getFullYear()}-${String(hoje.getMonth() + 1).padStart(2, '0')}`;

    const pagCache = cachePagamentos[id] || { carregando: true, lista: [] };

    pane.innerHTML = `
        <!-- Banner da Unidade -->
        <div class="unit-banner">
            <div>
                <div style="display:flex;align-items:center;gap:10px;flex-wrap:wrap;">
                    <h2>${esc(u.nome)}</h2>
                    ${badgeAppStatus(u)}
                    ${badgeVersao(u, ghVer)}
                </div>
                <small>
                    Filial: <b>${esc(u.filial)}</b> • Banco: <b>${esc(u.database)}</b> (${esc(u.host)})
                    ${u.dbOnline ? ` • Latência: ${u.latenciaMs}ms` : ''}
                    ${t?.maquina ? ` • PC: ${esc(t.maquina)}` : ''}
                </small>
            </div>
            <div style="display:flex;flex-wrap:wrap;gap:8px;">
                <button class="btn ${u.desatualizado ? 'btn-warning' : 'btn-primary'}" onclick="executarAcao('${esc(u.id)}', 'atualizar_sistema', 'Forçar atualização em ${esc(u.nome)}?')">⚡ Fazer Att</button>
                <button class="btn" onclick="executarAcao('${esc(u.id)}', 'sincronizar_backup')">☁ Backup</button>
                <button class="btn" onclick="executarAcao('${esc(u.id)}', 'revalidar_licenca')">🔓 Revalidar Licença</button>
                <button class="btn" onclick="copiarLink('${esc(linkPix)}')">📋 Link PIX</button>
                <button class="btn" onclick="abrirModalUnidade('${esc(u.id)}')">⚙ Editar</button>
            </div>
        </div>

        ${u.erro ? `<div class="att-status-bar" style="margin-bottom:16px;background:rgba(239,68,68,0.14);border-color:rgba(239,68,68,0.35);color:#fca5a5;">Erro de conexão: ${esc(u.erro)}</div>` : ''}
        ${t?.statusAtualizacao && t.statusAtualizacao !== 'OK' ? `<div class="att-status-bar" style="margin-bottom:16px;">⚡ Último status da atualização remota: <b>${esc(t.statusAtualizacao)}</b></div>` : ''}

        <!-- 2 Blocos: Sistema/Backup + Operação Ao Vivo -->
        <div class="two-col">
            <div class="panel" style="margin-bottom:0;">
                <div class="panel-head"><h3>Sistema, Versão &amp; Backup</h3></div>
                <div style="padding:14px 16px;">
                    <div class="info-grid">
                        <div class="info-box">
                            <div class="lbl">Versão Instalada</div>
                            <div class="val">${t?.versao ? 'v' + esc(t.versao) : 'Legada (<1.1.44)'}</div>
                            <div class="sub">Última att: ${fmtDataHora(t?.ultimaAtualizacao)}</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Último Heartbeat</div>
                            <div class="val">${t?.ultimoHeartbeat ? tempoAtras(t.ultimoHeartbeat) : '—'}</div>
                            <div class="sub">${fmtDataHora(t?.ultimoHeartbeat)}</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Último Backup / Sync</div>
                            <div class="val">${t?.ultimoBackup ? tempoAtras(t.ultimoBackup) : (u.ultimaMovimentacao ? tempoAtras(u.ultimaMovimentacao) : '—')}</div>
                            <div class="sub">${t ? (t.sincroniaOk ? `${t.pendentesSincronia} pendente(s)` : '⚠ Erro na sincronia') : `Mov: ${fmtDataHora(u.ultimaMovimentacao)}`}</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Máquina / Operador</div>
                            <div class="val">${esc(t?.usuarioLogado || '—')}</div>
                            <div class="sub">${esc(t?.maquina || '—')} ${t?.javaVersao ? `• Java ${esc(t.javaVersao)}` : ''}</div>
                        </div>
                    </div>
                </div>
            </div>

            <div class="panel" style="margin-bottom:0;">
                <div class="panel-head"><h3>Operação Ao Vivo</h3></div>
                <div style="padding:14px 16px;">
                    <div class="info-grid">
                        <div class="info-box">
                            <div class="lbl">Ocupação Atual</div>
                            <div class="val">${u.quartos.ocupados} / ${u.quartos.total} suítes (${occPct}%)</div>
                            <div class="sub">${u.quartos.livres} livres • ${u.quartos.limpeza} limpeza • ${u.quartos.manutencao} manut.</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Caixa Atual</div>
                            <div class="val">${u.caixa.aberto ? `Aberto #${u.caixa.id}` : 'Fechado'}</div>
                            <div class="sub">${u.caixa.aberto ? `${fmtBRL(u.caixa.entradas)} • ${u.caixa.locacoes} locações` : 'Sem turno ativo'}</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Faturamento do Mês</div>
                            <div class="val" style="color:#34d399;">${fmtBRL(u.faturamentoMes)}</div>
                            <div class="sub">Acumulado do mês atual</div>
                        </div>
                        <div class="info-box">
                            <div class="lbl">Licença / Mensalidade</div>
                            <div class="val" style="margin-top:4px;">${badgeMensalidade(u.mensalidade)}</div>
                            <div class="sub">Quitado até: <b>${esc(u.mensalidade.referenteFmt)}</b> • ${u.isenta ? 'Isenta' : fmtBRL(u.valorMensalidade)}</div>
                        </div>
                    </div>
                </div>
            </div>
        </div>

        <!-- Bloco 3: Pagamentos & Histórico da Unidade -->
        <div class="panel">
            <div class="panel-head">
                <h3>Mensalidades &amp; Pagamentos • ${esc(u.nome)}</h3>
                <div style="display:flex;gap:8px;flex-wrap:wrap;">
                    <button class="btn btn-sm btn-success" onclick="setarPagoRapido('${esc(u.id)}')" title="Aprova o próximo mês devido com o valor normal">✓ Setar Pago (1 clique)</button>
                    <button class="btn btn-sm btn-warning" onclick="isentarMesSelecionado('${esc(u.id)}')" title="Isenta o mês selecionado abaixo com R$ 0,00">🎁 Isentar Mês (R$ 0)</button>
                    <button class="btn btn-sm badge-purple" onclick="isentarDefinitivo('${esc(u.id)}')" title="Libera unidade permanentemente até 12/2099">★ Isentar 2099</button>
                </div>
            </div>
            <div class="form-grid" style="border-bottom:1px solid var(--border);">
                <div class="field">
                    <label>Mês de Referência</label>
                    <input type="month" id="uPagMes" value="${mesPadrao}">
                </div>
                <div class="field">
                    <label>Valor (R$)</label>
                    <input type="number" step="0.01" id="uPagValor" value="${u.valorMensalidade || 0}">
                </div>
                <div class="field">
                    <label>Método</label>
                    <select id="uPagMetodo">
                        <option value="pix_manual" ${!u.isenta ? 'selected' : ''}>PIX Direto</option>
                        <option value="dinheiro">Dinheiro</option>
                        <option value="transferencia">Transferência</option>
                        <option value="cortesia" ${u.isenta ? 'selected' : ''}>Isenção / Cortesia</option>
                    </select>
                </div>
                <div class="field" style="display:flex;align-items:flex-end;">
                    <button class="btn btn-success" style="width:100%;justify-content:center;" id="btnSalvarPagUni" onclick="registrarPagamentoUnidade('${esc(u.id)}')">✓ Setar Pago (Personalizado)</button>
                </div>
            </div>

            <div class="table-wrap">
                <table>
                    <thead>
                        <tr>
                            <th>ID</th>
                            <th>Referente</th>
                            <th class="text-right">Valor</th>
                            <th>Método</th>
                            <th>Status</th>
                            <th class="text-right">Ação</th>
                        </tr>
                    </thead>
                    <tbody id="tbodyPagUnidade">
                        ${renderLinhasPagamentos(u.id, pagCache)}
                    </tbody>
                </table>
            </div>
        </div>
    `;
}

function renderLinhasPagamentos(idUni, cache) {
    if (cache.carregando) {
        return '<tr><td colspan="6" class="text-center" style="padding:24px;color:var(--muted);">Carregando histórico de mensalidades...</td></tr>';
    }
    if (cache.erro) {
        return `<tr><td colspan="6" class="text-center" style="padding:20px;color:#f87171;">Erro: ${esc(cache.erro)}</td></tr>`;
    }
    if (!cache.lista || !cache.lista.length) {
        return '<tr><td colspan="6" class="text-center" style="padding:24px;color:var(--muted);">Nenhum pagamento registrado.</td></tr>';
    }
    return cache.lista.map(p => {
        const d = p.referente ? new Date(p.referente) : null;
        const refFmt = d && !isNaN(d.getTime()) ? `${String(d.getMonth() + 1).padStart(2, '0')}/${d.getFullYear()}` : (p.referente || '—');
        const st = p.status === 'approved'
            ? '<span class="badge badge-green">Aprovado</span>'
            : `<span class="badge badge-amber">${esc(p.status)}</span>`;
        const ext = String(p.external_reference || '');
        let metodoExib = p.metodo || '—';
        if (ext.includes('GERENTE-CORTESIA')) metodoExib = 'Isenção / Cortesia';
        else if (ext.includes('GERENTE-DINHEIRO')) metodoExib = 'Dinheiro (Manual)';
        else if (ext.includes('GERENTE-PIX_MANUAL')) metodoExib = 'PIX Direto (Manual)';
        else if (ext.includes('GERENTE-TRANSFERENCIA')) metodoExib = 'Transferência';

        return `<tr>
            <td>#${p.id}</td>
            <td><b>${refFmt}</b></td>
            <td class="text-right">${fmtBRL(p.valor)}</td>
            <td>${esc(metodoExib)}</td>
            <td>${st}</td>
            <td class="text-right">
                <button class="btn btn-sm btn-danger" onclick="excluirPagamento('${esc(idUni)}', ${p.id})">Excluir</button>
            </td>
        </tr>`;
    }).join('');
}

async function carregarPagamentosUnidade(id) {
    cachePagamentos[id] = { carregando: true, lista: [], erro: null };
    const tb = document.getElementById('tbodyPagUnidade');
    if (tb && abaAtiva === 'unit:' + id) tb.innerHTML = renderLinhasPagamentos(id, cachePagamentos[id]);

    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(id)}/pagamentos`);
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        cachePagamentos[id] = { carregando: false, lista: data.pagamentos || [], erro: null };
    } catch (e) {
        cachePagamentos[id] = { carregando: false, lista: [], erro: e.message };
    }

    const tb2 = document.getElementById('tbodyPagUnidade');
    if (tb2 && abaAtiva === 'unit:' + id) tb2.innerHTML = renderLinhasPagamentos(id, cachePagamentos[id]);
}

function calcularProximoMesParaPagar(u) {
    const hoje = new Date();
    const mesAtual = `${hoje.getFullYear()}-${String(hoje.getMonth() + 1).padStart(2, '0')}`;
    const refFmt = u?.mensalidade?.referenteFmt || '';
    const m = refFmt.match(/^(\d{2})\/(\d{4})$/);
    if (!m) return mesAtual;
    const mesPago = parseInt(m[1], 10);
    const anoPago = parseInt(m[2], 10);
    if (anoPago >= 2090) return mesAtual;
    const prox = new Date(anoPago, mesPago, 1); // mês seguinte ao último pago
    const proxStr = `${prox.getFullYear()}-${String(prox.getMonth() + 1).padStart(2, '0')}`;
    return proxStr;
}

async function enviarBaixaPagamento(id, mesYYYYMM, valor, metodo) {
    const res = await fetch(`/api/unidades/${encodeURIComponent(id)}/pagamentos`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ referente: `${mesYYYYMM}-01`, valor: Number(valor) || 0, metodo })
    });
    const data = await res.json();
    if (!data.ok) throw new Error(data.erro);
    toast(data.mensagem + (data.mqttRevalidado ? ' (Licença revalidada!)' : ''), 'ok');
    if (abaAtiva === 'unit:' + id) await carregarPagamentosUnidade(id);
    carregarDashboard(false);
}

async function setarPagoRapido(id) {
    const u = (dashboardData?.unidades || []).find(x => x.id === id);
    if (!u) return;
    const mesAlvo = calcularProximoMesParaPagar(u);
    const [ano, mes] = mesAlvo.split('-');
    const valor = u.isenta ? 0 : (u.valorMensalidade || 0);
    if (!confirm(`Confirmar SETAR PAGO para ${u.nome}?\n\n• Referente: ${mes}/${ano}\n• Valor: ${fmtBRL(valor)}`)) return;
    try {
        await enviarBaixaPagamento(id, mesAlvo, valor, u.isenta ? 'cortesia' : 'pix_manual');
    } catch (e) {
        toast('Erro ao setar pago: ' + e.message, 'err');
    }
}

async function isentarMesSelecionado(id) {
    const u = (dashboardData?.unidades || []).find(x => x.id === id);
    if (!u) return;
    const mesAlvo = document.getElementById('uPagMes')?.value || calcularProximoMesParaPagar(u);
    const [ano, mes] = mesAlvo.split('-');
    if (!confirm(`Isentar ${u.nome} da mensalidade de ${mes}/${ano} (R$ 0,00 - Cortesia)?`)) return;
    try {
        await enviarBaixaPagamento(id, mesAlvo, 0, 'cortesia');
    } catch (e) {
        toast('Erro ao isentar mês: ' + e.message, 'err');
    }
}

async function isentarDefinitivo(id) {
    const u = (dashboardData?.unidades || []).find(x => x.id === id);
    if (!u) return;
    if (!confirm(`Liberar ${u.nome} permanentemente (Referência 12/2099 - R$ 0,00)?`)) return;
    try {
        await enviarBaixaPagamento(id, '2099-12', 0, 'cortesia');
    } catch (e) {
        toast('Erro ao isentar: ' + e.message, 'err');
    }
}

async function registrarPagamentoUnidade(id) {
    const mes = document.getElementById('uPagMes').value;
    const valor = document.getElementById('uPagValor').value;
    const metodo = document.getElementById('uPagMetodo').value;
    if (!mes) return toast('Selecione o mês de referência.', 'warn');

    const btn = document.getElementById('btnSalvarPagUni');
    btn.disabled = true;
    try {
        await enviarBaixaPagamento(id, mes, valor, metodo);
    } catch (e) {
        toast('Erro ao registrar pagamento: ' + e.message, 'err');
    } finally {
        btn.disabled = false;
    }
}

async function excluirPagamento(idUni, pid) {
    if (!confirm(`Excluir o lançamento #${pid}?`)) return;
    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(idUni)}/pagamentos/${pid}`, { method: 'DELETE' });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast('Lançamento excluído!', 'ok');
        await carregarPagamentosUnidade(idUni);
        carregarDashboard(false);
    } catch (e) {
        toast('Erro ao excluir: ' + e.message, 'err');
    }
}

// ==================== AÇÕES REMOTAS ====================
async function executarAcao(id, acao, confirmMsg = null) {
    if (confirmMsg && !confirm(confirmMsg)) return;
    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(id)}/acao`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ acao })
        });
        const json = await res.json();
        if (!json.ok) throw new Error(json.erro);
        toast(json.mensagem, 'ok');
        setTimeout(() => carregarDashboard(false), 4000);
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    }
}

async function fazerAttTodasDesatualizadas() {
    if (!dashboardData) return;
    const desat = dashboardData.unidades.filter(u => u.desatualizado);
    if (!desat.length) return toast('Nenhuma unidade desatualizada!', 'warn');
    if (!confirm(`Forçar atualização em ${desat.length} unidade(s)?\n\n${desat.map(u => '• ' + u.nome).join('\n')}`)) return;
    try {
        const res = await fetch('/api/unidades/atualizar-todas', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ ids: desat.map(u => u.id) })
        });
        const json = await res.json();
        const okCount = (json.resultados || []).filter(r => r.ok).length;
        toast(`Comando enviado para ${okCount}/${desat.length} unidade(s)!`, 'ok');
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    }
}

function copiarLink(url) {
    navigator.clipboard.writeText(url).then(() => toast('Link PIX copiado para a área de transferência!', 'ok'));
}

// ==================== CONFIGURAÇÕES & CRUD UNIDADES ====================
function renderizarTabelaConfig(unidades, propsOk, propsPath) {
    document.getElementById('lblOrigemProps').textContent = propsOk
        ? `✓ Lido automaticamente de: ${propsPath}`
        : `Arquivo ${propsPath} não encontrado.`;

    const tbody = document.getElementById('tbodyUnidadesConfig');
    if (!unidades.length) {
        tbody.innerHTML = '<tr><td colspan="6" class="text-center" style="padding:24px;color:var(--muted);">Nenhuma unidade.</td></tr>';
        return;
    }
    tbody.innerHTML = unidades.map(u => `<tr>
        <td><b>${esc(u.nome)}</b> ${u.isenta ? '<span class="badge badge-purple">Isenta</span>' : ''}</td>
        <td><code>${esc(u.filial)}</code></td>
        <td>${esc(u.host)}:${u.port} / <b>${esc(u.database)}</b></td>
        <td class="text-right">${u.isenta ? 'Isenta' : fmtBRL(u.valorMensalidade)}</td>
        <td class="text-center">${u.origemProperties ? '<span class="badge badge-blue">application.properties</span>' : '<span class="badge badge-slate">Manual</span>'}</td>
        <td class="text-right" style="white-space:nowrap;">
            <button class="btn btn-sm" onclick="abrirModalUnidade('${esc(u.id)}')">Editar</button>
            <button class="btn btn-sm btn-danger" onclick="removerUnidade('${esc(u.id)}', '${esc(u.nome)}')">Excluir</button>
        </td>
    </tr>`).join('');
}

function abrirModalUnidade(id = null) {
    document.getElementById('uniTesteMsg').textContent = '';
    if (id) {
        const u = (dashboardData?.unidades || []).find(x => x.id === id);
        if (!u) return;
        document.getElementById('modUniTitulo').textContent = `Editar • ${u.nome}`;
        document.getElementById('uniId').value = u.id;
        document.getElementById('uniNome').value = u.nome;
        document.getElementById('uniFilial').value = u.filial;
        document.getElementById('uniHost').value = u.host;
        document.getElementById('uniPort').value = u.port || 3306;
        document.getElementById('uniDatabase').value = u.database;
        document.getElementById('uniUser').value = u.user;
        document.getElementById('uniPass').value = u.temSenha ? '********' : '';
        document.getElementById('uniValor').value = u.valorMensalidade || '';
        document.getElementById('uniIsenta').checked = Boolean(u.isenta);
        document.getElementById('uniObs').value = u.observacoes || '';
    } else {
        document.getElementById('modUniTitulo').textContent = 'Nova Unidade';
        document.getElementById('uniId').value = '';
        ['uniNome', 'uniFilial', 'uniHost', 'uniDatabase', 'uniUser', 'uniPass', 'uniValor', 'uniObs'].forEach(f => document.getElementById(f).value = '');
        document.getElementById('uniPort').value = 3306;
        document.getElementById('uniIsenta').checked = false;
    }
    abrirModal('modalUnidade');
}

function coletarFormUnidade() {
    const valRaw = document.getElementById('uniValor').value;
    return {
        id: document.getElementById('uniId').value || undefined,
        nome: document.getElementById('uniNome').value,
        filial: document.getElementById('uniFilial').value,
        host: document.getElementById('uniHost').value,
        port: Number(document.getElementById('uniPort').value) || 3306,
        database: document.getElementById('uniDatabase').value,
        user: document.getElementById('uniUser').value,
        password: document.getElementById('uniPass').value,
        valorMensalidade: valRaw !== '' ? Number(valRaw) : null,
        isenta: document.getElementById('uniIsenta').checked,
        observacoes: document.getElementById('uniObs').value
    };
}

async function testarConexaoUnidade() {
    const msg = document.getElementById('uniTesteMsg');
    msg.style.color = '#93c5fd';
    msg.textContent = 'Testando conexão MySQL...';
    try {
        const res = await fetch('/api/unidades/testar', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(coletarFormUnidade())
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        msg.style.color = '#34d399';
        msg.textContent = `✓ ${data.mensagem} (${data.latenciaMs} ms)`;
    } catch (e) {
        msg.style.color = '#f87171';
        msg.textContent = '✕ Falha: ' + e.message;
    }
}

async function salvarUnidade() {
    try {
        const res = await fetch('/api/unidades', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(coletarFormUnidade())
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        fecharModal('modalUnidade');
        toast('Unidade salva!', 'ok');
        carregarDashboard(false);
    } catch (e) {
        toast('Erro ao salvar: ' + e.message, 'err');
    }
}

async function removerUnidade(id, nome) {
    if (!confirm(`Remover "${nome}" do Sistema Gerente?`)) return;
    await fetch(`/api/unidades/${encodeURIComponent(id)}`, { method: 'DELETE' });
    if (abaAtiva === 'unit:' + id) trocarAba('resumo');
    toast(`Unidade "${nome}" removida.`, 'ok');
    carregarDashboard(false);
}

async function carregarConfig() {
    try {
        const data = await fetch('/api/config').then(r => r.json());
        if (!data.ok) return;
        document.getElementById('cfgMqttUrl').value = data.config.mqttUrl || '';
        document.getElementById('cfgMqttUser').value = data.config.mqttUser || '';
        document.getElementById('cfgMqttPass').value = data.config.mqttPass || '';
        document.getElementById('cfgGithubRepo').value = data.config.githubRepo || '';
        document.getElementById('cfgSiteBaseUrl').value = data.config.siteBaseUrl || '';
    } catch (_) {}
}

async function salvarConfigGlobal() {
    try {
        const res = await fetch('/api/config', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                mqttUrl: document.getElementById('cfgMqttUrl').value,
                mqttUser: document.getElementById('cfgMqttUser').value,
                mqttPass: document.getElementById('cfgMqttPass').value,
                githubRepo: document.getElementById('cfgGithubRepo').value,
                siteBaseUrl: document.getElementById('cfgSiteBaseUrl').value
            })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast('Configurações salvas!', 'ok');
        carregarDashboard(false);
    } catch (e) {
        toast('Erro ao salvar: ' + e.message, 'err');
    }
}

async function alternarAutoStart(habilitar) {
    if (!window.gerenteApp) return;
    try {
        const res = await window.gerenteApp.setAutoStart(Boolean(habilitar));
        toast(res.enabled ? 'Inicialização com o Windows ativada!' : 'Inicialização com o Windows desativada.', 'ok');
    } catch (e) {
        toast('Erro ao alterar inicialização: ' + e.message, 'err');
    }
}

async function sincronizarUiDesktop() {
    if (!window.gerenteApp) return;
    const panel = document.getElementById('panelStartupDesktop');
    if (panel) panel.style.display = 'block';
    try {
        const status = await window.gerenteApp.getAutoStart();
        const chk = document.getElementById('chkAutoStart');
        if (chk) chk.checked = Boolean(status.enabled);
    } catch (_) {}
}

// Atualiza SOMENTE quando o usuário abre a janela (zero polling em segundo plano!)
if (window.gerenteApp && typeof window.gerenteApp.onWindowShown === 'function') {
    sincronizarUiDesktop();
    window.gerenteApp.onWindowShown(() => {
        carregarDashboard(false);
    });
} else {
    // Fallback se aberto manualmente no navegador
    carregarDashboard(false);
}
