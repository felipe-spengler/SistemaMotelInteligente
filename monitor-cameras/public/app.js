let statusData = null;
let relatoriosData = [];
let periodosEncontrados = [];
let selecionados = new Set();
let canalLive = 5;
let liveTimer = null;
let abaAtiva = 'buscar';
let estavaProcessando = false;

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, m => ({ '&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;' }[m]));

function toast(msg, tipo = 'ok') {
    const z = document.getElementById('toastZone');
    const el = document.createElement('div');
    el.className = 'toast' + (tipo === 'err' ? ' err' : '');
    el.textContent = msg;
    z.appendChild(el);
    setTimeout(() => el.remove(), 4500);
}

function fmtDuracao(seg) {
    seg = Number(seg) || 0;
    if (seg < 60) return `${seg}s`;
    const m = Math.floor(seg / 60);
    const s = seg % 60;
    return s > 0 ? `${m}m ${s}s` : `${m}m`;
}

function parseTempoParaSegundos(txt) {
    const parts = String(txt || '0:00').trim().split(':').map(Number);
    if (parts.some(isNaN)) return 0;
    if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
    if (parts.length === 2) return parts[0] * 60 + parts[1];
    return parts[0] || 0;
}

function pularVideo(relId, tempoStr) {
    const v = document.getElementById('vid_' + relId);
    if (!v) return;
    v.currentTime = Math.max(0, parseTempoParaSegundos(tempoStr) - 1);
    v.play().catch(() => {});
    v.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

function fmtIsoLocal(d) {
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function atalhoDatas(diasAtras) {
    const fim = new Date();
    fim.setDate(fim.getDate() - 1); // Ontem
    const ini = new Date(fim);
    ini.setDate(ini.getDate() - (diasAtras - 1));
    document.getElementById('buscaDataIni').value = fmtIsoLocal(ini);
    document.getElementById('buscaDataFim').value = fmtIsoLocal(fim);
}

function toggleHorarioCustom() {
    const on = document.getElementById('chkTurnoCustom').checked;
    document.getElementById('wrapCustomIni').classList.toggle('hidden', !on);
    document.getElementById('wrapCustomFim').classList.toggle('hidden', !on);
}

function trocarAba(tab) {
    abaAtiva = tab;
    document.querySelectorAll('.nav-tab').forEach(b => b.classList.toggle('active', b.dataset.tab === tab));
    document.getElementById('pane-buscar').classList.toggle('hidden', tab !== 'buscar');
    document.getElementById('pane-relatorios').classList.toggle('hidden', tab !== 'relatorios');
    document.getElementById('pane-aovivo').classList.toggle('hidden', tab !== 'aovivo');
    document.getElementById('pane-acessos').classList.toggle('hidden', tab !== 'acessos');
    document.getElementById('pane-config').classList.toggle('hidden', tab !== 'config');
    if (tab === 'relatorios') carregarRelatorios();
    if (tab === 'aovivo') atualizarSnapshotLive();
    if (tab === 'acessos') carregarAcessosDvr();
    if (tab === 'config') preencherConfigForm();
}

async function carregarStatus() {
    const res = await fetch('api/status');
    const data = await res.json();
    if (!data.ok) throw new Error(data.erro || 'Erro ao carregar status');
    statusData = data;

    const cfg = data.config;
    const pillDvr = document.getElementById('pillDvr');
    pillDvr.textContent = `DVR: ${cfg.dvr.ip}`;
    pillDvr.className = 'pill ok';

    const pillIa = document.getElementById('pillIa');
    pillIa.textContent = data.temGeminiKey ? `IA: ${cfg.modeloGemini}` : 'IA: Sem chave API';
    pillIa.className = 'pill ' + (data.temGeminiKey ? 'ok' : 'err');

    document.getElementById('cntRelatorios').textContent = String(data.totalRelatorios || 0);

    // Popula seletores de canal (1..16)
    const canalPadrao = (cfg.canais && cfg.canais[0]) ? cfg.canais[0] : 5;
    for (const idSel of ['buscaCanal', 'selCanalLive']) {
        const sel = document.getElementById(idSel);
        if (sel && sel.options.length === 0) {
            for (let i = 1; i <= 16; i++) {
                const nome = cfg.nomesCanais?.[String(i)] || `Canal ${i}`;
                const opt = document.createElement('option');
                opt.value = String(i);
                opt.textContent = `Canal ${i} — ${nome}`;
                if (i === canalPadrao) opt.selected = true;
                sel.appendChild(opt);
            }
        }
    }
    canalLive = Number(document.getElementById('selCanalLive')?.value) || canalPadrao;

    // Banner de lote em andamento
    const banner = document.getElementById('bannerLote');
    const btnLote = document.getElementById('btnRodarIaLote');
    if (data.loteAtivo) {
        estavaProcessando = true;
        banner.classList.remove('hidden');
        if (btnLote) btnLote.disabled = true;
        document.getElementById('lblLoteTitulo').textContent =
            `(${data.loteAtivo.concluidos}/${data.loteAtivo.total}) ${data.loteAtivo.itemAtual}`;
        document.getElementById('lblLoteDetalhe').textContent = data.loteAtivo.fase;
    } else {
        banner.classList.add('hidden');
        if (btnLote) btnLote.disabled = false;
        if (estavaProcessando) {
            estavaProcessando = false;
            toast('Análise concluída! Veja os resultados em Relatórios & Vídeos IA.');
            carregarRelatorios();
        }
    }
}

// ==================== BUSCA DE GRAVAÇÕES NO DVR (GRÁTIS) ====================
async function buscarNoDvr() {
    const dataInicio = document.getElementById('buscaDataIni').value;
    const dataFim = document.getElementById('buscaDataFim').value;
    const canal = Number(document.getElementById('buscaCanal').value) || 5;

    const janelas = [];
    if (document.getElementById('chkTurnoManha').checked) {
        janelas.push({ nome: 'Troca Manhã', inicio: '06:00', fim: '06:30' });
    }
    if (document.getElementById('chkTurnoNoite').checked) {
        janelas.push({ nome: 'Troca Noite', inicio: '18:00', fim: '18:30' });
    }
    if (document.getElementById('chkTurnoCustom').checked) {
        const ci = document.getElementById('customIni').value;
        const cf = document.getElementById('customFim').value;
        if (ci && cf && cf > ci) {
            janelas.push({ nome: 'Período Personalizado', inicio: ci, fim: cf });
        }
    }

    if (!dataInicio || !dataFim) {
        toast('Selecione a data inicial e final.', 'err');
        return;
    }
    if (!janelas.length) {
        toast('Marque pelo menos um turno/horário.', 'err');
        return;
    }

    const btn = document.getElementById('btnBuscarDvr');
    btn.disabled = true;
    btn.textContent = '⏳ Consultando DVR...';
    document.getElementById('listaPeriodosDvr').innerHTML = '<div class="empty-mini">Buscando gravações com movimento no HD do DVR...</div>';

    try {
        const res = await fetch('api/dvr/buscar-periodos', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ dataInicio, dataFim, canal, janelas })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Falha na busca');

        periodosEncontrados = data.periodos || [];
        selecionados = new Set();
        // Pré-marca períodos que têm movimento e ainda não foram analisados
        for (const p of periodosEncontrados) {
            if (p.totalClipes > 0 && !p.jaAnalisado) {
                selecionados.add(p.chave);
            }
        }
        renderizarPeriodosDvr();
    } catch (e) {
        document.getElementById('listaPeriodosDvr').innerHTML = `<div class="empty-mini" style="color:#fca5a5;">Erro: ${esc(e.message)}</div>`;
        toast('Erro ao buscar no DVR: ' + e.message, 'err');
    } finally {
        btn.disabled = false;
        btn.textContent = '🔍 Buscar no DVR';
    }
}

function alternarPeriodo(chave, temClipes) {
    if (!temClipes) return;
    if (selecionados.has(chave)) selecionados.delete(chave);
    else selecionados.add(chave);
    renderizarPeriodosDvr();
}

function marcarTodosPeriodos(marcar) {
    selecionados.clear();
    if (marcar) {
        for (const p of periodosEncontrados) {
            if (p.totalClipes > 0) selecionados.add(p.chave);
        }
    }
    renderizarPeriodosDvr();
}

function renderizarPeriodosDvr() {
    const box = document.getElementById('listaPeriodosDvr');
    const bar = document.getElementById('barraAcaoLote');
    if (!periodosEncontrados.length) {
        bar.classList.add('hidden');
        box.innerHTML = '<div class="empty-mini">Nenhum período encontrado.</div>';
        return;
    }

    bar.classList.remove('hidden');
    let totalSel = 0, totalSeg = 0, totalCusto = 0;
    for (const p of periodosEncontrados) {
        if (selecionados.has(p.chave)) {
            totalSel++;
            totalSeg += p.duracaoMovimentoSeg || 0;
            totalCusto += p.custoEstimadoBRL || 0;
        }
    }

    document.getElementById('lblResumoSelecao').innerHTML =
        `<b>${totalSel}</b> turno(s) selecionado(s) • <b>${fmtDuracao(totalSeg)}</b> de vídeo com movimento • Custo estimado se pago: <b>~R$ ${totalCusto.toFixed(2).replace('.', ',')}</b> <span style="color:var(--muted);">(ou R$ 0,00 na cota gratuita)</span>`;

    box.innerHTML = periodosEncontrados.map(p => {
        const ativo = p.totalClipes > 0;
        const checked = selecionados.has(p.chave);
        return `<div class="periodo-item ${checked ? 'selecionado' : ''} ${!ativo ? 'vazio' : ''}" onclick="alternarPeriodo('${esc(p.chave)}', ${ativo})">
            <input type="checkbox" ${checked ? 'checked' : ''} ${!ativo ? 'disabled' : ''} onclick="event.stopPropagation(); alternarPeriodo('${esc(p.chave)}', ${ativo})" style="width:17px;height:17px;">
            <div>
                <b>${esc(p.dataBr)} (${esc(p.diaSemana)}) — ${esc(p.nome)}</b><br>
                <small style="color:var(--muted);">Horário: ${esc(p.inicio)} às ${esc(p.fim)} • Canal ${p.canal}</small>
            </div>
            <div>
                ${ativo
                    ? `<span class="badge acao-CONFERIDO">${p.totalClipes} clipe(s) com movimento</span>`
                    : `<span class="badge badge-ERRO">Sem gravação / sem movimento</span>`}
            </div>
            <div style="font-size:0.82rem;">
                ${ativo ? `<b>${fmtDuracao(p.duracaoMovimentoSeg)}</b> úteis` : '—'}
            </div>
            <div>
                ${p.jaAnalisado ? '<span class="badge badge-NORMAL">✓ Já analisado</span>' : ''}
            </div>
        </div>`;
    }).join('');
}

async function analisarSelecionadosComIa() {
    const itens = periodosEncontrados.filter(p => selecionados.has(p.chave) && p.totalClipes > 0);
    if (!itens.length) {
        toast('Marque pelo menos 1 turno com movimento.', 'err');
        return;
    }
    try {
        const res = await fetch('api/dvr/analisar-lote', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ itens })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast(data.mensagem + ' Acompanhe o progresso no topo!');
        carregarStatus();
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    }
}

async function cancelarLote() {
    await fetch('api/lote/cancelar', { method: 'POST' });
    toast('Cancelamento solicitado (aguarde finalizar o turno atual).');
}

// ==================== RELATÓRIOS & VÍDEOS ====================
async function carregarRelatorios() {
    const res = await fetch('api/relatorios');
    const data = await res.json();
    if (!data.ok) return;
    relatoriosData = data.relatorios || [];
    document.getElementById('cntRelatorios').textContent = String(relatoriosData.length);
    renderizarRelatorios();
}

function badgeStatusHtml(status) {
    if (status === 'NORMAL') return '<span class="badge badge-NORMAL">✅ NORMAL</span>';
    if (status === 'ATENCAO') return '<span class="badge badge-ATENCAO">⚠ ATENÇÃO</span>';
    if (status === 'ALERTA') return '<span class="badge badge-ALERTA">🚨 ALERTA</span>';
    return '<span class="badge badge-ERRO">ERRO</span>';
}

function renderizarRelatorios() {
    const box = document.getElementById('listaRelatorios');
    const filtro = document.getElementById('filtroStatusRel')?.value || '';
    const lista = relatoriosData.filter(r => !filtro || (r.analise?.status || '') === filtro);

    if (!lista.length) {
        box.innerHTML = '<div class="empty-mini">Nenhum vídeo analisado ainda. Vá em <b>🔍 Selecionar Dias & Turnos</b> para puxar do DVR!</div>';
        return;
    }

    box.innerHTML = lista.map(r => {
        const a = r.analise;
        const st = a?.status || 'ERRO';
        const fb = a?.freezer_e_bebidas || null;
        const mb = r.tamanhoBytes ? (r.tamanhoBytes / 1048576).toFixed(1) + ' MB' : '';

        const itensFreezerHtml = (fb && Array.isArray(fb.itens) && fb.itens.length)
            ? `<table class="freezer-table">
                <thead><tr><th>Vídeo</th><th>Ação</th><th>Item / Bebida</th><th>Qtd. Estimada</th><th>Detalhe</th></tr></thead>
                <tbody>
                    ${fb.itens.map(it => {
                        const acao = String(it.acao || 'CONFERIDO').toUpperCase();
                        return `<tr>
                            <td>
                                <button class="ts-btn" onclick="pularVideo('${esc(r.id)}', '${esc(it.tempo)}')">▶ ${esc(it.tempo || '00:00')}</button>
                                ${it.hora_real ? `<div style="font-size:0.68rem;color:var(--muted);margin-top:2px;">Real: ${esc(it.hora_real)}</div>` : ''}
                            </td>
                            <td><span class="badge acao-${esc(acao)}">${esc(acao)}</span></td>
                            <td><b>${esc(it.item)}</b></td>
                            <td><b>${esc(it.quantidade_estimada || '—')}</b></td>
                            <td style="color:var(--muted);">${esc(it.observacao || '')}</td>
                        </tr>`;
                    }).join('')}
                </tbody>
               </table>`
            : '';

        const freezerHtml = fb ? `
            <div class="freezer-box">
                <div class="freezer-head">
                    <strong>🧊 Freezer &amp; Reposição de Bebidas</strong>
                    <span class="badge ${fb.houve_movimentacao ? 'acao-REPOSTO' : 'badge-ERRO'}">${esc(fb.total_reposto_estimado || 'Sem movimentação')}</span>
                </div>
                <div style="font-size:0.82rem;color:#e2e8f0;">${esc(fb.resumo_freezer)}</div>
                ${itensFreezerHtml}
            </div>` : '';

        const pontosHtml = (a?.pontos_atencao && a.pontos_atencao.length)
            ? `<ul class="pontos-list">${a.pontos_atencao.map(p => `<li>${esc(p)}</li>`).join('')}</ul>`
            : '';

        const tlHtml = (a?.timeline && a.timeline.length)
            ? `<div class="timeline-list">${a.timeline.map(t => `
                <div class="timeline-row">
                    ${r.videoRelativo
                        ? `<button class="ts-btn" onclick="pularVideo('${esc(r.id)}', '${esc(t.tempo || t.hora)}')">▶ ${esc(t.tempo || t.hora)}</button>`
                        : `<b>${esc(t.tempo || t.hora)}</b>`}
                    ${t.hora_real ? `<small style="color:var(--muted);white-space:nowrap;">(${esc(t.hora_real)})</small>` : ''}
                    <span>${esc(t.descricao)}</span>
                </div>`).join('')}</div>`
            : '';

        const playerHtml = r.videoRelativo
            ? `<video id="vid_${esc(r.id)}" class="video-player" controls preload="metadata" src="videos/${encodeURI(r.videoRelativo)}"></video>`
            : '<div class="empty-mini">Sem arquivo de vídeo</div>';

        return `<div class="rel-card st-${esc(st)}">
            <div class="rel-head">
                <div>
                    <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">
                        <b style="font-size:0.98rem;">${esc(r.dataBr)}${r.diaSemana ? ' (' + esc(r.diaSemana) + ')' : ''} • ${esc(r.titulo)}</b>
                        ${badgeStatusHtml(st)}
                        ${r.duracaoSeg ? `<span class="pill">⏱ ${fmtDuracao(r.duracaoSeg)} mov.</span>` : ''}
                        ${mb ? `<span class="pill">${esc(mb)}</span>` : ''}
                        ${a?.tokensUsados ? `<span class="pill">${Math.round(a.tokensUsados / 1000)}k tokens</span>` : ''}
                    </div>
                    <small style="color:var(--muted);">Canal ${r.canal || 5}${r.totalClipesMovimento ? ` • ${r.totalClipesMovimento} clipes com movimento juntados` : ''}</small>
                </div>
                <div style="display:flex;gap:6px;flex-wrap:wrap;">
                    ${r.videoRelativo ? `<button class="btn btn-sm btn-primary" onclick="reanalisarRelatorio('${esc(r.id)}')">🔄 Reanalisar IA</button>` : ''}
                    <button class="btn btn-sm btn-danger" onclick="excluirRelatorio('${esc(r.id)}')">🗑 Excluir</button>
                </div>
            </div>

            <div class="video-layout">
                <div>${playerHtml}</div>
                <div>
                    ${a ? `
                        <div class="rel-resumo">${esc(a.resumo)}</div>
                        ${freezerHtml}
                        <div class="rel-grid">
                            <div class="rel-box"><strong>👥 Pessoas / Turno</strong>${esc(a.pessoas_e_turno || '—')}</div>
                            <div class="rel-box"><strong>💵 Caixa &amp; Balcão</strong>${esc(a.caixa_e_dinheiro || '—')}</div>
                        </div>
                        ${pontosHtml}
                        ${tlHtml}
                    ` : `<div style="color:#fca5a5;font-size:0.86rem;">Erro na análise: ${esc(r.erroAnalise || 'Desconhecido')}</div>`}
                </div>
            </div>
        </div>`;
    }).join('');
}

async function reanalisarRelatorio(id) {
    try {
        const res = await fetch('api/relatorios/' + encodeURIComponent(id) + '/reanalisar', { method: 'POST' });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast(data.mensagem);
        carregarStatus();
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    }
}

async function excluirRelatorio(id) {
    if (!confirm('Apagar este relatório e o MP4 salvo?')) return;
    const res = await fetch('api/relatorios/' + encodeURIComponent(id), { method: 'DELETE' });
    const data = await res.json();
    if (data.ok) {
        toast('Relatório removido.');
        carregarRelatorios();
    }
}

// ==================== AO VIVO ====================
function trocarCanalLive() {
    canalLive = Number(document.getElementById('selCanalLive').value) || 5;
    const nome = statusData?.config?.nomesCanais?.[String(canalLive)] || `Canal ${canalLive}`;
    document.getElementById('lblCamTitulo').textContent = `Canal ${canalLive} • ${nome}`;
    atualizarSnapshotLive();
}

function atualizarSnapshotLive() {
    if (abaAtiva !== 'aovivo') return;
    const img = document.getElementById('imgLive');
    const err = document.getElementById('liveErro');
    const url = `api/snapshot?canal=${canalLive}&t=${Date.now()}`;
    const loader = new Image();
    loader.onload = () => {
        img.src = url;
        err.classList.add('hidden');
        document.getElementById('lblCamHora').textContent = `Ao vivo • ${new Date().toLocaleTimeString('pt-BR')}`;
    };
    loader.onerror = () => {
        err.textContent = `Não foi possível capturar preview do Canal ${canalLive}.`;
        err.classList.remove('hidden');
    };
    loader.src = url;
}

function alternarAutoLive() {
    if (liveTimer) { clearInterval(liveTimer); liveTimer = null; }
    if (document.getElementById('chkAutoLive').checked) {
        liveTimer = setInterval(() => {
            if (!document.hidden && abaAtiva === 'aovivo') atualizarSnapshotLive();
        }, 3500);
    }
}

// ==================== CONFIG ====================
function preencherConfigForm() {
    const cfg = statusData?.config;
    if (!cfg) return;
    document.getElementById('cfgIp').value = cfg.dvr.ip || '';
    document.getElementById('cfgPortaHttp').value = cfg.dvr.portaHttp || 80;
    document.getElementById('cfgPortaTcp').value = cfg.dvr.portaTcp || 37777;
    document.getElementById('cfgUsuario').value = cfg.dvr.usuario || 'admin';
    document.getElementById('cfgSenha').value = cfg.dvr.senha || '';
    document.getElementById('cfgCanal').value = (cfg.canais && cfg.canais[0]) ? cfg.canais[0] : 5;
    document.getElementById('cfgFps').value = cfg.video?.fps || 3;
    document.getElementById('cfgRetencao').value = cfg.retencaoDias || 10;
    document.getElementById('cfgModelo').value = cfg.modeloGemini || 'gemini-2.5-flash';
    document.getElementById('cfgGeminiKey').value = cfg.geminiApiKeyCustom || '';
    document.getElementById('cfgSoMov').checked = cfg.video?.somenteMovimento !== false;
    document.getElementById('cfgAudio').checked = Boolean(cfg.video?.gravarAudio);
    document.getElementById('cfgAutoIp').checked = Boolean(cfg.dvr.autoDescobrirIp);
}

async function salvarConfig() {
    const payload = {
        dvr: {
            ip: document.getElementById('cfgIp').value.trim(),
            portaHttp: Number(document.getElementById('cfgPortaHttp').value) || 80,
            portaTcp: Number(document.getElementById('cfgPortaTcp').value) || 37777,
            usuario: document.getElementById('cfgUsuario').value.trim(),
            senha: document.getElementById('cfgSenha').value,
            autoDescobrirIp: document.getElementById('cfgAutoIp').checked
        },
        canais: [Number(document.getElementById('cfgCanal').value) || 5],
        video: {
            fps: Number(document.getElementById('cfgFps').value) || 3,
            somenteMovimento: document.getElementById('cfgSoMov').checked,
            gravarAudio: document.getElementById('cfgAudio').checked
        },
        retencaoDias: Number(document.getElementById('cfgRetencao').value) || 10,
        modeloGemini: document.getElementById('cfgModelo').value,
        geminiApiKeyCustom: document.getElementById('cfgGeminiKey').value
    };
    try {
        const res = await fetch('api/config', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro);
        toast('Configurações salvas!');
        carregarTudo();
    } catch (e) {
        toast('Erro ao salvar: ' + e.message, 'err');
    }
}

// ==================== ACESSOS, SESSÕES ATIVAS & USUÁRIOS DO DVR ====================
let acessosData = null;
let usuarioEditando = null;

function inicializarGridCanaisUsr() {
    const grid = document.getElementById('gridCanaisUsr');
    if (!grid || grid.childElementCount > 0) return;
    let html = '';
    for (let i = 1; i <= 16; i++) {
        html += `<label class="canal-chip"><input type="checkbox" class="chk-canal-usr" value="${i}" checked> Cam ${String(i).padStart(2, '0')}</label>`;
    }
    grid.innerHTML = html;
}

function marcarCanaisUsr(modo) {
    document.querySelectorAll('.chk-canal-usr').forEach(cb => {
        const n = Number(cb.value);
        if (modo === 'todas') cb.checked = true;
        else if (modo === 'nenhuma') cb.checked = false;
        else if (modo === 'recepcao') cb.checked = (n === 5);
    });
}

function alternarPermissoesFormUsr() {
    const ehAdmin = document.getElementById('usrGrupo').value === 'admin';
    document.getElementById('wrapUsrCanais').classList.toggle('hidden', ehAdmin);
    document.getElementById('wrapUsrReplay').classList.toggle('hidden', ehAdmin);
}

function copiarSerialDvr() {
    const serial = acessosData?.dvr?.serial || statusData?.config?.dvr?.serial || '';
    if (!serial) return toast('Serial não configurado.', 'err');
    navigator.clipboard.writeText(serial)
        .then(() => toast(`Serial ${serial} copiado!`))
        .catch(() => prompt('Copie o serial:', serial));
}

async function carregarAcessosDvr() {
    inicializarGridCanaisUsr();
    const dias = Number(document.getElementById('selDiasLogs')?.value) || 15;
    const sessWrap = document.getElementById('listaSessoesAtivas');
    if (sessWrap) sessWrap.innerHTML = '<div class="empty-mini">Consultando DVR...</div>';

    try {
        const res = await fetch(`api/dvr/acessos?dias=${dias}`);
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro ao consultar DVR');
        acessosData = data;

        const pillSer = document.getElementById('pillSerialDvr');
        if (pillSer) {
            pillSer.textContent = `Serial: ${data.dvr.serial || '—'} • IP: ${data.dvr.ip} • TCP: ${data.dvr.portaTcp}`;
            pillSer.className = 'pill ok';
        }

        // Sessões ativas (exclui nossa própria consulta CGI só para contagem clara, mas exibe todas)
        const sessoes = data.sessoesAtivas || [];
        const appsOnline = sessoes.filter(s => s.tipoCliente !== 'CGI' && s.ip !== 'Local');
        const cntEl = document.getElementById('cntOnlineDvr');
        if (cntEl) cntEl.textContent = String(appsOnline.length);

        if (!sessoes.length) {
            sessWrap.innerHTML = '<div class="empty-mini">Nenhuma sessão ativa no DVR agora.</div>';
        } else {
            sessWrap.innerHTML = `
                <div style="overflow-x:auto;">
                    <table class="dvr-table">
                        <thead>
                            <tr><th>Usuário</th><th>Origem / Dispositivo</th><th>Tipo</th><th>Conectado desde</th></tr>
                        </thead>
                        <tbody>
                            ${sessoes.map(s => {
                                const badgeTipo = s.tipoCliente === 'GUI'
                                    ? '<span class="badge badge-ERRO">Monitor Local</span>'
                                    : (s.tipoCliente === 'CGI'
                                        ? '<span class="badge badge-NORMAL">Monitor IA (este PC)</span>'
                                        : '<span class="badge badge-ATENCAO">App / Rede (' + esc(s.tipoCliente || 'TCP') + ')</span>');
                                return `<tr>
                                    <td><strong>${esc(s.nome)}</strong> <span style="color:var(--muted);font-size:0.74rem;">(${esc(s.grupo)})</span></td>
                                    <td>${esc(s.origem)}</td>
                                    <td>${badgeTipo}</td>
                                    <td style="font-family:monospace;font-size:0.8rem;">${esc(s.loginEm)}</td>
                                </tr>`;
                            }).join('')}
                        </tbody>
                    </table>
                </div>`;
        }

        // Tabela de Usuários do DVR
        const usrWrap = document.getElementById('listaUsuariosDvr');
        const usuarios = data.usuarios || [];
        if (!usuarios.length) {
            usrWrap.innerHTML = '<div class="empty-mini">Nenhum usuário retornado pelo DVR.</div>';
        } else {
            usrWrap.innerHTML = `
                <div style="overflow-x:auto;">
                    <table class="dvr-table">
                        <thead>
                            <tr>
                                <th>Usuário</th>
                                <th>Perfil</th>
                                <th>Permissões</th>
                                <th>Simultâneo</th>
                                <th>Última Troca Senha</th>
                                <th style="text-align:right;">Ações</th>
                            </tr>
                        </thead>
                        <tbody>
                            ${usuarios.map(u => {
                                const ehAdmin = u.grupo === 'admin';
                                const protegido = u.reserved || u.nome.toLowerCase() === 'admin' || u.nome.toLowerCase() === (data.dvr.usuarioAtual || '').toLowerCase();
                                const permTxt = ehAdmin
                                    ? 'Acesso Total (Admin)'
                                    : `${u.canaisMonitor.length} câmera(s) • Gravações: ${u.podeReplay ? 'Sim' : 'Não'}`;
                                return `<tr>
                                    <td>
                                        <strong>${esc(u.nome)}</strong>
                                        ${u.memo ? `<div style="font-size:0.74rem;color:var(--muted);">${esc(u.memo)}</div>` : ''}
                                    </td>
                                    <td><span class="badge ${ehAdmin ? 'badge-ALERTA' : 'badge-NORMAL'}">${ehAdmin ? 'Admin' : 'Visualizador'}</span></td>
                                    <td style="font-size:0.79rem;color:#cbd5e1;">${esc(permTxt)}</td>
                                    <td><span class="badge ${u.sharable ? 'badge-ATENCAO' : 'badge-NORMAL'}">${u.sharable ? 'Vários aparelhos' : '1 aparelho'}</span></td>
                                    <td style="font-family:monospace;font-size:0.77rem;color:var(--muted);">${esc(u.senhaAlteradaEm || '—')}</td>
                                    <td style="text-align:right;white-space:nowrap;">
                                        <button class="btn btn-sm" onclick="abrirModalSenhaDvr('${esc(u.nome)}')" title="Trocar senha">🔑 Senha</button>
                                        <button class="btn btn-sm" onclick="editarUsuarioDvr('${esc(u.nome)}')" title="Editar permissões">✏ Editar</button>
                                        ${protegido ? '' : `<button class="btn btn-danger btn-sm" onclick="excluirUsuarioDvr('${esc(u.nome)}')" title="Excluir usuário">🗑</button>`}
                                    </td>
                                </tr>`;
                            }).join('')}
                        </tbody>
                    </table>
                </div>`;
        }

        // Resumo dos Logs de Acesso
        const resumo = data.logs?.resumo || [];
        const resWrap = document.getElementById('resumoLogsDvr');
        if (!resumo.length) {
            resWrap.innerHTML = `<div class="empty-mini">Nenhum login registrado nos últimos ${dias} dias.</div>`;
        } else {
            resWrap.innerHTML = `
                <div style="overflow-x:auto;">
                    <table class="dvr-table">
                        <thead>
                            <tr><th>Origem / IP</th><th>Usuário</th><th>Qtd. Logins</th><th>Primeiro Acesso</th><th>Último Acesso</th></tr>
                        </thead>
                        <tbody>
                            ${resumo.map(r => `<tr>
                                <td><strong>${esc(r.origem)}</strong></td>
                                <td><span class="badge badge-NORMAL">${esc(r.usuario)}</span></td>
                                <td><strong>${r.qtdLogins}x</strong></td>
                                <td style="font-family:monospace;font-size:0.78rem;color:var(--muted);">${esc(r.primeiro)}</td>
                                <td style="font-family:monospace;font-size:0.78rem;">${esc(r.ultimo)}</td>
                            </tr>`).join('')}
                        </tbody>
                    </table>
                </div>`;
        }

        // Timeline detalhada
        const eventos = data.logs?.eventos || [];
        const tlWrap = document.getElementById('timelineLogsDvr');
        tlWrap.innerHTML = eventos.length
            ? eventos.map(ev => `
                <div class="timeline-row">
                    <span style="font-family:monospace;color:#93c5fd;min-width:142px;">${esc(ev.tempo)}</span>
                    <span class="badge ${/Logado|Login/i.test(ev.tipo) ? 'badge-NORMAL' : 'badge-ERRO'}">${esc(ev.tipo)}</span>
                    <strong>${esc(ev.usuario)}</strong>
                    <span style="color:var(--muted);">• ${esc(ev.origem)}</span>
                </div>`).join('')
            : '<div class="empty-mini">Sem eventos no período.</div>';
    } catch (e) {
        toast('Erro ao consultar DVR: ' + e.message, 'err');
        if (sessWrap) sessWrap.innerHTML = `<div class="empty-mini" style="color:#fca5a5;">${esc(e.message)}</div>`;
    }
}

function editarUsuarioDvr(nome) {
    const u = (acessosData?.usuarios || []).find(x => x.nome === nome);
    if (!u) return;
    inicializarGridCanaisUsr();
    usuarioEditando = u.nome;

    document.getElementById('lblTituloFormUsr').textContent = `✏ Editando Permissões de "${u.nome}"`;
    document.getElementById('btnCancelarEditUsr').classList.remove('hidden');
    document.getElementById('btnSalvarUsrDvr').textContent = '✓ Salvar Alterações';

    const inpNome = document.getElementById('usrNome');
    inpNome.value = u.nome;
    inpNome.disabled = true;

    document.getElementById('wrapUsrSenha').classList.add('hidden');
    const selGrp = document.getElementById('usrGrupo');
    selGrp.value = u.grupo === 'admin' ? 'admin' : 'user';
    selGrp.disabled = (u.nome.toLowerCase() === 'admin');

    document.getElementById('usrMemo').value = u.memo || '';
    document.getElementById('usrReplay').checked = Boolean(u.podeReplay);
    document.getElementById('usrSharable').checked = Boolean(u.sharable);

    const setCanais = new Set(u.canaisMonitor || []);
    document.querySelectorAll('.chk-canal-usr').forEach(cb => {
        cb.checked = setCanais.size === 0 ? true : setCanais.has(Number(cb.value));
    });
    alternarPermissoesFormUsr();
    document.getElementById('lblTituloFormUsr').scrollIntoView({ behavior: 'smooth', block: 'center' });
}

function limparFormUsuarioDvr() {
    inicializarGridCanaisUsr();
    usuarioEditando = null;
    document.getElementById('lblTituloFormUsr').textContent = '➕ Criar Novo Usuário no DVR';
    document.getElementById('btnCancelarEditUsr').classList.add('hidden');
    document.getElementById('btnSalvarUsrDvr').textContent = '✓ Criar Usuário no DVR';

    const inpNome = document.getElementById('usrNome');
    inpNome.value = '';
    inpNome.disabled = false;

    document.getElementById('wrapUsrSenha').classList.remove('hidden');
    document.getElementById('usrSenha').value = '';

    const selGrp = document.getElementById('usrGrupo');
    selGrp.value = 'user';
    selGrp.disabled = false;

    document.getElementById('usrMemo').value = '';
    document.getElementById('usrReplay').checked = true;
    document.getElementById('usrSharable').checked = false;
    marcarCanaisUsr('todas');
    alternarPermissoesFormUsr();
}

async function salvarUsuarioDvr() {
    const nome = document.getElementById('usrNome').value.trim();
    const senha = document.getElementById('usrSenha').value;
    const grupo = document.getElementById('usrGrupo').value;
    const memo = document.getElementById('usrMemo').value.trim();
    const podeReplay = document.getElementById('usrReplay').checked;
    const sharable = document.getElementById('usrSharable').checked;
    const canais = [...document.querySelectorAll('.chk-canal-usr:checked')].map(cb => Number(cb.value));

    if (!nome) return toast('Informe o nome do usuário.', 'err');
    if (!usuarioEditando && senha.length < 6) return toast('Informe uma senha com pelo menos 6 caracteres (recomendado 8+ letras e números).', 'err');
    if (grupo !== 'admin' && !canais.length) return toast('Selecione pelo menos 1 câmera para este usuário.', 'err');

    const btn = document.getElementById('btnSalvarUsrDvr');
    btn.disabled = true;
    try {
        const res = await fetch('api/dvr/usuarios', {
            method: usuarioEditando ? 'PUT' : 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ nome, senha, grupo, memo, podeReplay, sharable, canais })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro ao salvar usuário');
        toast(data.mensagem || 'Usuário salvo no DVR!');
        limparFormUsuarioDvr();
        await carregarAcessosDvr();
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    } finally {
        btn.disabled = false;
    }
}

function abrirModalSenhaDvr(nome) {
    document.getElementById('senhaUsrAlvo').value = nome;
    document.getElementById('lblModalSenhaTit').textContent = `🔑 Alterar Senha de "${nome}"`;
    document.getElementById('novaSenhaDvr').value = '';
    document.getElementById('confirmarSenhaDvr').value = '';
    const ehAtivo = nome.toLowerCase() === (acessosData?.dvr?.usuarioAtual || 'admin').toLowerCase();
    document.getElementById('avisoSenhaAdmin').classList.toggle('hidden', !ehAtivo);
    document.getElementById('modalSenhaDvr').classList.add('open');
}

function fecharModalSenhaDvr() {
    document.getElementById('modalSenhaDvr').classList.remove('open');
}

async function confirmarTrocaSenhaDvr() {
    const nome = document.getElementById('senhaUsrAlvo').value;
    const novaSenha = document.getElementById('novaSenhaDvr').value;
    const conf = document.getElementById('confirmarSenhaDvr').value;
    if (novaSenha.length < 6) return toast('A senha precisa ter pelo menos 6 caracteres (recomendado 8+ com letras e números).', 'err');
    if (novaSenha !== conf) return toast('As senhas digitadas não coincidem.', 'err');

    const btn = document.getElementById('btnConfirmarSenhaDvr');
    btn.disabled = true;
    try {
        const res = await fetch('api/dvr/usuarios/senha', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ nome, novaSenha })
        });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro ao trocar senha');
        toast(data.mensagem || 'Senha alterada com sucesso!');
        fecharModalSenhaDvr();
        await carregarAcessosDvr();
    } catch (e) {
        toast('Erro: ' + e.message, 'err');
    } finally {
        btn.disabled = false;
    }
}

async function excluirUsuarioDvr(nome) {
    if (!confirm(`Deseja realmente excluir o usuário "${nome}" do DVR? Qualquer celular usando esse login perderá o acesso imediatamente.`)) return;
    try {
        const res = await fetch(`api/dvr/usuarios?name=${encodeURIComponent(nome)}`, { method: 'DELETE' });
        const data = await res.json();
        if (!data.ok) throw new Error(data.erro || 'Erro ao excluir');
        toast(data.mensagem || 'Usuário excluído!');
        if (usuarioEditando === nome) limparFormUsuarioDvr();
        await carregarAcessosDvr();
    } catch (e) {
        toast('Erro ao excluir: ' + e.message, 'err');
    }
}

async function carregarTudo() {
    try {
        await carregarStatus();
        await carregarRelatorios();
    } catch (e) {
        toast('Erro ao conectar no servidor local: ' + e.message, 'err');
    }
}

// Padrão inicial: últimos 3 dias (ex: 11 a 13 ou 12 a 14)
if (window.self !== window.top) {
    document.body.classList.add('embedded');
}
atalhoDatas(3);
carregarTudo();
setInterval(() => {
    // Só consulta status enquanto houver lote rodando (zero polling ocioso!)
    if (!document.hidden && (estavaProcessando || statusData?.loteAtivo)) {
        carregarStatus().catch(() => {});
    }
}, 3000);
