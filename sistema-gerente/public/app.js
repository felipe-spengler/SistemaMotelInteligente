let dashboardData = null;
let abaAtiva = 'resumo'; // 'resumo' | 'erros' | 'config' | 'unit:<id>'
let cachePagamentos = {}; // { [id]: { carregando, lista, erro } }
let cacheErrosUnidade = {}; // { [id]: { carregando, lista, erro, tabelaAusente } }
let cacheErrosGlobais = { carregando: false, lista: [], erro: null, falhasConexao: [] };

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
    const totalErros = Number(dashboardData?.resumo?.totalErrosAbertos) || 0;
    const pillErros = totalErros > 0 ? `<span class="tab-pill-err">${totalErros}</span>` : '';

    let html = `<button class="nav-tab ${abaAtiva === 'resumo' ? 'active' : ''}" onclick="trocarAba('resumo')">📊 Resumo</button>`;
    html += `<button class="nav-tab ${abaAtiva === 'erros' ? 'active' : ''}" onclick="trocarAba('erros')">🚨 Erros ${pillErros}</button>`;
    html += `<button class="nav-tab ${abaAtiva === 'cameras' ? 'active' : ''}" onclick="trocarAba('cameras')">🎥 Câmeras IA</button>`;
    for (const u of unidades) {
        const key = 'unit:' + u.id;
        const errU = Number(u.errosResumo?.abertos) || 0;
        const pillU = errU > 0 ? `<span class="tab-pill-err">${errU}</span>` : '';
        html += `<button class="nav-tab ${abaAtiva === key ? 'active' : ''}" onclick="trocarAba('${esc(key)}')">${dotUnidade(u)} ${esc(u.nome)} ${pillU}</button>`;
    }
    html += `<span class="subbar-spacer"></span>`;
    html += `<button class="nav-tab ${abaAtiva === 'config' ? 'active' : ''}" onclick="trocarAba('config')">⚙ Config</button>`;
    bar.innerHTML = html;
}

function trocarAba(tab) {
    abaAtiva = tab;
    renderizarBarraAbas();

    document.getElementById('pane-resumo').classList.toggle('hidden', tab !== 'resumo');
    document.getElementById('pane-erros').classList.toggle('hidden', tab !== 'erros');
    document.getElementById('pane-cameras').classList.toggle('hidden', tab !== 'cameras');
    document.getElementById('pane-config').classList.toggle('hidden', tab !== 'config');
    document.getElementById('pane-unidade').classList.toggle('hidden', !tab.startsWith('unit:'));

    if (tab === 'config') {
        carregarConfig();
    } else if (tab === 'erros') {
        popularFiltroUnidadesErro();
        carregarErrosGlobais();
    } else if (tab === 'cameras') {
        const ifr = document.getElementById('iframeCameras');
        if (ifr && !ifr.getAttribute('src')) {
            ifr.setAttribute('src', '/cameras/index.html');
        }
    } else if (tab.startsWith('unit:')) {
        const id = tab.slice(5);
        renderizarAbaUnidade(id);
        carregarPagamentosUnidade(id);
        carregarErrosUnidade(id);
    }
}

// ==================== CARGA PRINCIPAL ====================
async function carregarDashboard(manual = false) {
    const btn = document.getElementById('btnRefresh');
    btn.disabled = true;
    btn.textContent = '↻ Consultando...';

    try {
        const res = await fetch(manual ? '/api/dashboard?force=1' : '/api/dashboard');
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

    const totalErros = Number(r.totalErrosAbertos) || 0;
    const uniComErros = Number(r.unidadesComErros) || 0;
    const kpiErrosEl = document.getElementById('kpiErros');
    const kpiErrosCard = document.getElementById('kpiErrosCard');
    if (kpiErrosEl) {
        kpiErrosEl.textContent = String(totalErros);
        kpiErrosEl.style.color = totalErros > 0 ? '#f87171' : '#34d399';
    }
    if (kpiErrosCard) {
        kpiErrosCard.style.borderLeftColor = totalErros > 0 ? 'var(--red)' : 'var(--green)';
    }
    const kpiErrosSub = document.getElementById('kpiErrosSub');
    if (kpiErrosSub) {
        kpiErrosSub.textContent = totalErros > 0
            ? `${uniComErros} unidade(s) com alerta • clique para ver`
            : 'Nenhum erro pendente';
    }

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
        tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:36px;color:var(--muted);">Nenhuma unidade encontrada. Vá em <b>⚙ Config</b> para cadastrar.</td></tr>';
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

        const errAb = Number(u.errosResumo?.abertos) || 0;
        const errBadge = errAb > 0
            ? `<span class="badge badge-red" title="${esc(u.errosResumo?.ultimoErroMsg || '')}" onclick="event.stopPropagation(); abrirErrosDaUnidade('${esc(u.id)}')" style="cursor:pointer;">🚨 ${errAb} erro${errAb > 1 ? 's' : ''}</span>`
            : `<span class="badge badge-green">✓ 0</span>`;

        return `<tr class="row-click" onclick="trocarAba('unit:${esc(u.id)}')">
            <td>
                <b>${esc(u.nome)}</b><br>
                <small style="color:var(--muted);">${esc(u.filial)}${u.dbOnline ? ` • ${u.latenciaMs}ms` : ''}</small>
            </td>
            <td class="text-center">${badgeAppStatus(u)}</td>
            <td class="text-center">${badgeVersao(u, ghVer)}</td>
            <td class="text-center">${backupBadge}</td>
            <td class="text-center">${errBadge}</td>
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
    const errCache = cacheErrosUnidade[id] || { carregando: true, lista: [] };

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

        <!-- Bloco 2.5: Erros Recentes da Unidade -->
        <div class="panel">
            <div class="panel-head" style="flex-wrap:wrap;gap:8px;">
                <div>
                    <h3>🚨 Erros do Sistema • ${esc(u.nome)}</h3>
                    <small style="color:var(--muted);">Capturados automaticamente em tempo real (v1.1.48+)</small>
                </div>
                <div style="display:flex;gap:8px;flex-wrap:wrap;">
                    <button class="btn btn-sm" onclick="carregarErrosUnidade('${esc(u.id)}')">↻ Atualizar</button>
                    <button class="btn btn-sm btn-success" onclick="resolverTodosErrosUnidade('${esc(u.id)}')">✓ Resolver Todos</button>
                    <button class="btn btn-sm" onclick="limparResolvidosUnidade('${esc(u.id)}')">🗑 Limpar Resolvidos</button>
                </div>
            </div>
            <div id="boxErrosUnidade" style="padding:14px 16px;">
                ${renderListaErrosHtml(errCache, true)}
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

// ==================== CENTRAL DE ERROS ====================
const mapaStacks = {}; // { [key]: textoCompleto }

function popularFiltroUnidadesErro() {
    const sel = document.getElementById('filtroErroUnidade');
    if (!sel) return;
    const atual = sel.value;
    const unidades = dashboardData?.unidades || [];
    sel.innerHTML = '<option value="">Todas as unidades</option>' +
        unidades.map(u => `<option value="${esc(u.id)}">${esc(u.nome)}</option>`).join('');
    if (atual && unidades.some(u => u.id === atual)) {
        sel.value = atual;
    }
}

function abrirErrosDaUnidade(id) {
    popularFiltroUnidadesErro();
    const sel = document.getElementById('filtroErroUnidade');
    if (sel) sel.value = id;
    trocarAba('erros');
}

async function carregarErrosGlobais() {
    const uni = document.getElementById('filtroErroUnidade')?.value || '';
    const inc = document.getElementById('chkMostrarResolvidos')?.checked ? '1' : '0';
    cacheErrosGlobais = { carregando: true, lista: [], erro: null, falhasConexao: [] };
    renderizarListaErrosGlobais();

    try {
        const qs = new URLSearchParams({ incluirResolvidos: inc });
        if (uni) qs.set('unidade', uni);
        const res = await fetch('/api/erros?' + qs.toString());
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro ao buscar logs');
        cacheErrosGlobais = {
            carregando: false,
            lista: data.erros || [],
            erro: null,
            falhasConexao: data.falhasConexao || []
        };
    } catch (e) {
        cacheErrosGlobais = { carregando: false, lista: [], erro: e.message, falhasConexao: [] };
    }
    renderizarListaErrosGlobais();
}

function renderizarListaErrosGlobais() {
    const box = document.getElementById('listaErrosGlobais');
    const lbl = document.getElementById('lblErrosResumo');
    if (!box) return;

    const busca = (document.getElementById('filtroErroBusca')?.value || '').trim().toLowerCase();
    const filtrados = (cacheErrosGlobais.lista || []).filter(e => {
        if (!busca) return true;
        const txt = `${e.unidadeNome} ${e.classe_origem} ${e.mensagem} ${e.usuario} ${e.versao_app} ${e.stacktrace || ''}`.toLowerCase();
        return txt.includes(busca);
    });

    const abertos = filtrados.filter(e => !e.resolvido).length;
    if (lbl) {
        lbl.textContent = cacheErrosGlobais.carregando
            ? 'Consultando erros nos bancos remotos...'
            : `${abertos} erro(s) em aberto • ${filtrados.length} exibido(s)`;
    }

    const avisoFalhas = (cacheErrosGlobais.falhasConexao || []).length > 0
        ? `<div class="att-status-bar" style="margin-bottom:12px;background:rgba(245,158,11,0.14);border-color:rgba(245,158,11,0.35);color:#fcd34d;">
             Não foi possível consultar: ${cacheErrosGlobais.falhasConexao.map(f => esc(f.unidade)).join(', ')}
           </div>`
        : '';

    box.innerHTML = avisoFalhas + renderListaErrosHtml({
        ...cacheErrosGlobais,
        lista: filtrados
    }, false);
}

async function carregarErrosUnidade(id) {
    cacheErrosUnidade[id] = { carregando: true, lista: [], erro: null, tabelaAusente: false };
    const box = document.getElementById('boxErrosUnidade');
    if (box && abaAtiva === 'unit:' + id) {
        box.innerHTML = renderListaErrosHtml(cacheErrosUnidade[id], true);
    }

    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(id)}/erros?incluirResolvidos=0`);
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        cacheErrosUnidade[id] = {
            carregando: false,
            lista: data.erros || [],
            erro: null,
            tabelaAusente: Boolean(data.tabelaAusente)
        };
    } catch (e) {
        cacheErrosUnidade[id] = { carregando: false, lista: [], erro: e.message, tabelaAusente: false };
    }

    const box2 = document.getElementById('boxErrosUnidade');
    if (box2 && abaAtiva === 'unit:' + id) {
        box2.innerHTML = renderListaErrosHtml(cacheErrosUnidade[id], true);
    }
}

function renderListaErrosHtml(cache, compactoUnidade) {
    if (cache.carregando) {
        return '<div class="empty-state" style="padding:26px;">Consultando erros nos bancos remotos...</div>';
    }
    if (cache.erro) {
        return `<div class="empty-state" style="padding:24px;color:#f87171;">Erro ao carregar: ${esc(cache.erro)}</div>`;
    }
    if (!cache.lista || !cache.lista.length) {
        const extra = cache.tabelaAusente
            ? '<br><small>Esta unidade ainda não recebeu a v1.1.48+ ou nunca registrou erros.</small>'
            : '';
        return `<div class="empty-state" style="padding:26px;color:#34d399;">✅ Nenhum erro pendente encontrado.${extra}</div>`;
    }

    return cache.lista.map(e => {
        const stackKey = `${e.unidadeId}_${e.id}`;
        const resumoCopia = `[${e.unidadeNome} | v${e.versao_app || '?'} | ${e.usuario || '?'} | ${fmtDataHora(e.ultima_ocorrencia)} | ${e.ocorrencias}x]\nClasse: ${e.classe_origem || '-'}\nMensagem: ${e.mensagem || '-'}\n${e.stacktrace ? '\nStacktrace:\n' + e.stacktrace : ''}`;
        mapaStacks[stackKey] = resumoCopia;

        const classeCurta = String(e.classe_origem || 'Desconhecida').replace(/^com\.motelinteligente\./, '');
        const nivelBadge = e.nivel === 'FATAL'
            ? '<span class="badge badge-red">FATAL</span>'
            : '<span class="badge badge-amber">ERROR</span>';
        const qtdBadge = Number(e.ocorrencias) > 1
            ? `<span class="badge badge-purple">${e.ocorrencias}x</span>`
            : '';
        const uniBadge = !compactoUnidade
            ? `<span class="badge badge-blue">${esc(e.unidadeNome)}</span>`
            : '';

        return `<div class="err-card ${e.resolvido ? 'resolvido' : ''}">
            <div class="err-card-head">
                <div class="err-meta">
                    ${uniBadge}
                    ${nivelBadge}
                    ${qtdBadge}
                    ${e.versao_app ? `<span class="badge badge-slate">v${esc(e.versao_app)}</span>` : ''}
                    <span>👤 ${esc(e.usuario || '—')}</span>
                    <span>•</span>
                    <span title="Primeira: ${esc(fmtDataHora(e.primeira_ocorrencia))}">🕒 ${tempoAtras(e.ultima_ocorrencia)} (${fmtDataHora(e.ultima_ocorrencia)})</span>
                </div>
                <div style="display:flex;gap:6px;flex-wrap:wrap;">
                    ${e.stacktrace ? `<button class="btn btn-sm" onclick="toggleStackErro('${esc(stackKey)}')">📄 Stacktrace</button>` : ''}
                    <button class="btn btn-sm" onclick="copiarStackErro('${esc(stackKey)}')" title="Copiar detalhes para enviar/analisar">📋 Copiar</button>
                    ${e.resolvido
                        ? `<button class="btn btn-sm" onclick="alternarResolvidoErro('${esc(e.unidadeId)}', ${e.id}, false)">↺ Reabrir</button>`
                        : `<button class="btn btn-sm btn-success" onclick="alternarResolvidoErro('${esc(e.unidadeId)}', ${e.id}, true)">✓ Resolver</button>`}
                </div>
            </div>
            <div class="err-msg">${esc(e.mensagem)}</div>
            <div class="err-classe" title="${esc(e.classe_origem || '')}">${esc(classeCurta)}${e.maquina ? ` • PC: ${esc(e.maquina)}` : ''}</div>
            ${e.stacktrace ? `<pre class="err-stack" id="stack_${esc(stackKey)}">${esc(e.stacktrace)}</pre>` : ''}
        </div>`;
    }).join('');
}

function toggleStackErro(key) {
    const el = document.getElementById('stack_' + key);
    if (el) el.classList.toggle('open');
}

async function copiarStackErro(key) {
    const txt = mapaStacks[key] || '';
    if (!txt) return;
    try {
        await navigator.clipboard.writeText(txt);
        toast('Detalhes do erro copiados!', 'ok');
    } catch (_) {
        toast('Não foi possível copiar automaticamente.', 'warn');
    }
}

async function alternarResolvidoErro(unidadeId, erroId, resolvido) {
    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(unidadeId)}/erros/${erroId}/resolver`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ resolvido })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast(resolvido ? 'Erro marcado como resolvido!' : 'Erro reaberto.', 'ok');
        if (abaAtiva === 'erros') await carregarErrosGlobais();
        if (abaAtiva === 'unit:' + unidadeId) await carregarErrosUnidade(unidadeId);
        carregarDashboard(false);
    } catch (e) {
        toast('Erro ao atualizar: ' + e.message, 'err');
    }
}

async function resolverTodosErrosUnidade(unidadeId) {
    if (!confirm('Marcar TODOS os erros em aberto desta unidade como resolvidos?')) return;
    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(unidadeId)}/erros/resolver-todos`, { method: 'POST' });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast(`${data.afetados || 0} erro(s) marcado(s) como resolvido(s)!`, 'ok');
        await carregarErrosUnidade(unidadeId);
        carregarDashboard(false);
    } catch (e) {
        toast('Falha ao resolver: ' + e.message, 'err');
    }
}

async function limparResolvidosUnidade(unidadeId) {
    if (!confirm('Apagar definitivamente do banco os erros já resolvidos desta unidade?')) return;
    try {
        const res = await fetch(`/api/unidades/${encodeURIComponent(unidadeId)}/erros/limpar-resolvidos`, { method: 'DELETE' });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast(`${data.removidos || 0} erro(s) resolvido(s) removido(s).`, 'ok');
        await carregarErrosUnidade(unidadeId);
    } catch (e) {
        toast('Falha ao limpar: ' + e.message, 'err');
    }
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
