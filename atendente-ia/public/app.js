// =========================================================================
// SIMULADOR DE INTERFONE — ATENDENTE VIRTUAL IA (PC & CELULAR)
// Suporta Mãos-Livres (VAD + Half-Duplex), Push-to-Talk e Texto Rápido
// =========================================================================

const $ = (id) => document.getElementById(id);

let ws = null;
let ramalSelecionado = '290';
let chamadaAtiva = false;
let iaFalando = false;
let timeoutSegundos = 20;
let inicioChamadaMs = 0;
let timerInterval = null;

// Áudio / Microfone
let mediaStream = null;
let mediaRecorder = null;
let recordedChunks = [];
let audioContext = null;
let analyser = null;
let vadLoopId = null;
let falandoAgora = false;
let ultimoSomMs = 0;
let inicioFalaMs = 0;
let audioAtual = null;

const VAD_THRESHOLD = 0.025;     // Limiar de volume RMS para detectar voz
const SILENCE_END_MS = 1100;     // 1.1s de silêncio encerra a frase e envia ao STT
const MIN_SPEECH_MS = 350;       // Ignora ruídos muito curtos (< 350ms)

async function init() {
  bindEventos();
  await carregarStatus();
}

function bindEventos() {
  document.querySelectorAll('.origin-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      if (chamadaAtiva) return;
      document.querySelectorAll('.origin-btn').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      ramalSelecionado = btn.dataset.ramal;
    });
  });

  $('btnLigar').addEventListener('click', iniciarChamada);
  $('btnDesligar').addEventListener('click', () => desligarChamada(true));

  // Push-to-Talk (mouse + touch celular)
  const ptt = $('btnPtt');
  ptt.addEventListener('mousedown', iniciarGravacaoManual);
  ptt.addEventListener('mouseup', pararGravacaoManual);
  ptt.addEventListener('mouseleave', () => {
    if (!$('chkVadAuto').checked && mediaRecorder?.state === 'recording') pararGravacaoManual();
  });
  ptt.addEventListener('touchstart', (e) => { e.preventDefault(); iniciarGravacaoManual(); });
  ptt.addEventListener('touchend', (e) => { e.preventDefault(); pararGravacaoManual(); });

  $('chkVadAuto').addEventListener('change', atualizarModoPttUi);

  $('textForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const txt = $('txtMensagem').value.trim();
    if (!txt || !ws || !chamadaAtiva) return;
    $('txtMensagem').value = '';
    ws.send(JSON.stringify({ type: 'text_message', texto: txt }));
  });

  $('btnResetDemo').addEventListener('click', async () => {
    const res = await fetch('/api/demo/reset', { method: 'POST' });
    const data = await res.json();
    renderSuites(data.suites || []);
    addTechLog('DEMO', 'Suítes de demonstração restauradas para o estado inicial.', 'ok');
  });

  $('btnLimparLogs').addEventListener('click', () => { $('techLog').innerHTML = ''; });

  $('btnAbrirConfig').addEventListener('click', abrirModalConfig);
  $('btnFecharConfig').addEventListener('click', () => $('modalConfig').classList.add('hidden'));
  $('btnSalvarConfig').addEventListener('click', salvarModalConfig);
}

async function carregarStatus() {
  try {
    const res = await fetch('/api/status');
    const st = await res.json();
    $('badgeSafeMode').textContent = st.safeMode ? '🛡️ SAFE MODE (Simulação)' : '⚡ MODO REAL (MQTT)';
    $('badgeSafeMode').className = st.safeMode ? 'pill pill-info' : 'pill pill-warn';

    const okKeys = st.groqConfigured && st.geminiConfigured;
    $('badgeKeys').textContent = okKeys
      ? '✅ Groq + Gemini OK'
      : `⚠️ Falta .env (${!st.groqConfigured ? 'GROQ ' : ''}${!st.geminiConfigured ? 'GEMINI' : ''})`;
    $('badgeKeys').className = okKeys ? 'pill pill-ok' : 'pill pill-err';

    renderSuites(st.suites || []);
  } catch (err) {
    addTechLog('ERRO', 'Não foi possível carregar status do servidor: ' + err.message, 'warn');
  }
}

function renderSuites(suites) {
  const grid = $('suitesGrid');
  grid.innerHTML = '';
  for (const s of suites) {
    const st = String(s.status || 'livre').toLowerCase();
    let cls = 'st-livre';
    if (st.includes('pernoite')) cls = 'st-pernoite';
    else if (st.includes('ocupado')) cls = 'st-ocupado';
    else if (st === 'limpeza') cls = 'st-limpeza';
    else if (st === 'manutencao') cls = 'st-manutencao';
    else if (st === 'reservado') cls = 'st-reservado';

    const el = document.createElement('div');
    el.className = `suite-tile ${cls}`;
    el.innerHTML = `
      <span class="s-num">${s.numeroquarto}</span>
      <span class="s-cat">${s.tipoquarto}</span>
      <span class="s-price">R$ ${Number(s.valor_periodo || 0).toFixed(0)}</span>
      <span class="s-st">${st}</span>
    `;
    grid.appendChild(el);
  }
}

async function iniciarChamada() {
  $('chatLog').innerHTML = '';
  setStatusPill('Conectando...', 'pill-info');

  // Tenta liberar microfone (se negado ou HTTP sem HTTPS no celular, permite continuar via texto)
  try {
    if (navigator.mediaDevices?.getUserMedia) {
      mediaStream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true }
      });
      iniciarAnalisadorAudio(mediaStream);
    }
  } catch (err) {
    addTechLog('MIC', 'Microfone indisponível (use o campo de texto abaixo ou abra via HTTPS/localhost): ' + err.message, 'warn');
  }

  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  ws = new WebSocket(`${proto}://${location.host}/ws`);

  ws.onopen = () => {
    chamadaAtiva = true;
    $('btnLigar').classList.add('hidden');
    $('btnDesligar').classList.remove('hidden');
    $('pttContainer').classList.remove('hidden');
    $('txtMensagem').disabled = false;
    $('btnEnviarTexto').disabled = false;
    atualizarModoPttUi();
    ws.send(JSON.stringify({ type: 'start_call', ramal: ramalSelecionado }));
  };

  ws.onmessage = (ev) => tratarEventoWs(JSON.parse(ev.data));
  ws.onerror = () => addTechLog('WS', 'Erro na conexão WebSocket.', 'warn');
  ws.onclose = () => {
    if (chamadaAtiva) desligarChamada(false);
  };
}

function desligarChamada(notificarServidor = true) {
  chamadaAtiva = false;
  iaFalando = false;
  pararTimer();
  pararMicrofone();
  if (audioAtual) {
    audioAtual.pause();
    audioAtual = null;
  }
  if (notificarServidor && ws?.readyState === 1) {
    ws.send(JSON.stringify({ type: 'hangup' }));
  }
  if (ws) {
    ws.close();
    ws = null;
  }

  $('btnLigar').classList.remove('hidden');
  $('btnDesligar').classList.add('hidden');
  $('pttContainer').classList.add('hidden');
  $('callTimerBox').classList.add('hidden');
  $('txtMensagem').disabled = true;
  $('btnEnviarTexto').disabled = true;
  setStatusPill('Desconectado', 'pill-neutral');
}

function tratarEventoWs(msg) {
  if (msg.type === 'call_started') {
    timeoutSegundos = msg.timeoutSegundos || 20;
    iniciarTimer(timeoutSegundos);
    addTechLog('RING', `Ligação atendida — Origem: ${msg.origem.descricao} (Ramal ${msg.origem.ramal})`, 'ok');
    setStatusPill('Em chamada', 'pill-ok');
  } else if (msg.type === 'state') {
    const map = {
      listening: ['🎙️ Ouvindo cliente...', 'pill-ok'],
      transcribing: ['📝 Transcrevendo (Groq)...', 'pill-info'],
      thinking: ['🧠 Pensando (Gemini)...', 'pill-info'],
      speaking: ['🔊 IA falando...', 'pill-warn']
    };
    const [txt, cls] = map[msg.state] || [msg.state, 'pill-neutral'];
    setStatusPill(txt, cls);
  } else if (msg.type === 'transcript_user') {
    addBubble('user', msg.texto, msg.sttMs ? `STT ${msg.sttMs}ms (${msg.provider})` : 'Texto direto');
  } else if (msg.type === 'assistant_reply') {
    const m = msg.metrics || {};
    $('mStt').textContent = m.sttMs ? `${m.sttMs} ms` : '—';
    $('mLlm').textContent = m.llmMs ? `${m.llmMs} ms` : '—';
    $('mTts').textContent = m.ttsMs ? `${m.ttsMs} ms` : '—';
    $('mTotal').textContent = m.totalMs ? `${(m.totalMs / 1000).toFixed(2)} s` : '—';

    addBubble('ai', msg.texto, `Total ${(m.totalMs / 1000).toFixed(2)}s • ${m.ttsProvider || 'voz'}`);
    reproduzirAudioIA(msg.audioBase64, msg.mimeType, msg.texto);
  } else if (msg.type === 'tool_event') {
    addTechLog(`TOOL:${msg.name}`, `${JSON.stringify(msg.args)} → ${JSON.stringify(msg.resultado).slice(0, 180)}`, 'ok');
  } else if (msg.type === 'suite_allocated') {
    if (msg.suites) renderSuites(msg.suites);
    const a = msg.alocacao;
    addBubble('ok', `✅ SUÍTE ${a.numero_quarto} (${a.categoria}) ALOCADA! ${a.modo_seguro ? '[MODO SIMULAÇÃO]' : '[PORTÕES ACIONADOS VIA MQTT]'}`);
    addTechLog('ARDUINO/MQTT', a.mensagem, 'ok');
  } else if (msg.type === 'transfer_call') {
    addBubble('sys', `⚡ TRANSFERÊNCIA FÍSICA: Pulso Flash (${msg.pulsoFlashMs}ms) + DTMF Ramal ${msg.ramalDestino} — Motivo: ${msg.motivo}`);
    addTechLog('ESP32 FLASH+DTMF', `Flash ${msg.pulsoFlashMs}ms -> Discar ${msg.ramalDestino} (${msg.motivo})`, 'warn');
    setTimeout(() => desligarChamada(false), 3500);
  } else if (msg.type === 'call_completed') {
    addTechLog('FIM', msg.motivo, 'ok');
    setTimeout(() => desligarChamada(false), 4500);
  } else if (msg.type === 'error_event') {
    addBubble('sys', `⚠️ ${msg.message}`);
    addTechLog('ERRO', msg.message, 'warn');
  }
}

function reproduzirAudioIA(audioBase64, mimeType, textoFallback) {
  iaFalando = true; // Half-duplex: pausa VAD enquanto IA fala

  const aoTerminar = () => {
    setTimeout(() => {
      iaFalando = false;
      if (chamadaAtiva) setStatusPill('🎙️ Ouvindo cliente...', 'pill-ok');
    }, 220); // 220ms de guarda contra eco
  };

  if (audioBase64) {
    const audio = new Audio(`data:${mimeType || 'audio/mpeg'};base64,${audioBase64}`);
    audioAtual = audio;
    audio.onended = aoTerminar;
    audio.onerror = aoTerminar;
    audio.play().catch(() => {
      falarFallbackBrowser(textoFallback, aoTerminar);
    });
  } else {
    falarFallbackBrowser(textoFallback, aoTerminar);
  }
}

function falarFallbackBrowser(texto, cb) {
  if ('speechSynthesis' in window && texto) {
    const ut = new SpeechSynthesisUtterance(texto);
    ut.lang = 'pt-BR';
    ut.onend = cb;
    ut.onerror = cb;
    window.speechSynthesis.speak(ut);
  } else {
    cb();
  }
}

function atualizarModoPttUi() {
  const auto = $('chkVadAuto').checked;
  const ptt = $('btnPtt');
  if (auto) {
    ptt.textContent = '🎙️ Mãos-Livres Ativo (fale normalmente — pausa 1.1s envia)';
    ptt.disabled = true;
  } else {
    ptt.textContent = '🎙️ Segure para Falar';
    ptt.disabled = false;
  }
}

function iniciarAnalisadorAudio(stream) {
  audioContext = new (window.AudioContext || window.webkitAudioContext)();
  const source = audioContext.createMediaStreamSource(stream);
  analyser = audioContext.createAnalyser();
  analyser.fftSize = 1024;
  source.connect(analyser);

  const data = new Uint8Array(analyser.fftSize);
  const loop = () => {
    if (!analyser) return;
    analyser.getByteTimeDomainData(data);

    let sum = 0;
    for (let i = 0; i < data.length; i++) {
      const v = (data[i] - 128) / 128;
      sum += v * v;
    }
    const rms = Math.sqrt(sum / data.length);
    const pct = Math.min(100, Math.round(rms * 500));
    $('vuFill').style.width = `${pct}%`;

    // VAD automático (Half-Duplex: só escuta quando a IA NÃO está falando)
    if (chamadaAtiva && $('chkVadAuto').checked && !iaFalando) {
      const agora = Date.now();
      if (rms > VAD_THRESHOLD) {
        ultimoSomMs = agora;
        if (!falandoAgora) {
          falandoAgora = true;
          inicioFalaMs = agora;
          iniciarGravacao();
          $('btnPtt').classList.add('recording');
        }
      } else if (falandoAgora && agora - ultimoSomMs > SILENCE_END_MS) {
        const duracao = agora - inicioFalaMs;
        falandoAgora = false;
        $('btnPtt').classList.remove('recording');
        pararGravacao(duracao >= MIN_SPEECH_MS);
      }
    }

    vadLoopId = requestAnimationFrame(loop);
  };
  vadLoopId = requestAnimationFrame(loop);
}

function iniciarGravacaoManual() {
  if (!chamadaAtiva || $('chkVadAuto').checked || !mediaStream || iaFalando) return;
  $('btnPtt').classList.add('recording');
  iniciarGravacao();
}

function pararGravacaoManual() {
  if ($('chkVadAuto').checked) return;
  $('btnPtt').classList.remove('recording');
  pararGravacao(true);
}

function iniciarGravacao() {
  if (!mediaStream || mediaRecorder?.state === 'recording') return;
  recordedChunks = [];
  const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus')
    ? 'audio/webm;codecs=opus'
    : 'audio/webm';
  mediaRecorder = new MediaRecorder(mediaStream, { mimeType: mime });
  mediaRecorder.ondataavailable = (e) => {
    if (e.data && e.data.size > 0) recordedChunks.push(e.data);
  };
  mediaRecorder.start();
}

function pararGravacao(enviar = true) {
  if (!mediaRecorder || mediaRecorder.state !== 'recording') return;
  const rec = mediaRecorder;
  rec.onstop = async () => {
    if (!enviar || recordedChunks.length === 0 || !ws || ws.readyState !== 1) return;
    const blob = new Blob(recordedChunks, { type: rec.mimeType || 'audio/webm' });
    const base64 = await blobToBase64(blob);
    ws.send(JSON.stringify({
      type: 'audio_utterance',
      audioBase64: base64,
      mimeType: blob.type || 'audio/webm'
    }));
  };
  rec.stop();
}

function pararMicrofone() {
  falandoAgora = false;
  if (vadLoopId) cancelAnimationFrame(vadLoopId);
  vadLoopId = null;
  if (mediaRecorder?.state === 'recording') {
    try { mediaRecorder.stop(); } catch {}
  }
  mediaRecorder = null;
  if (mediaStream) {
    mediaStream.getTracks().forEach((t) => t.stop());
    mediaStream = null;
  }
  if (audioContext) {
    audioContext.close().catch(() => {});
    audioContext = null;
    analyser = null;
  }
  $('vuFill').style.width = '0%';
}

function iniciarTimer(segundosMax) {
  inicioChamadaMs = Date.now();
  $('callTimerBox').classList.remove('hidden');
  pararTimer();
  timerInterval = setInterval(() => {
    const decorrido = Math.min(segundosMax, Math.floor((Date.now() - inicioChamadaMs) / 1000));
    $('callTimerText').textContent = `${String(decorrido).padStart(2, '0')}s / ${segundosMax}s`;
    const pct = Math.min(100, (decorrido / segundosMax) * 100);
    const fill = $('callTimerFill');
    fill.style.width = `${pct}%`;
    fill.style.background = pct > 75 ? '#ef4444' : pct > 50 ? '#f59e0b' : '#22c55e';
  }, 250);
}

function pararTimer() {
  if (timerInterval) clearInterval(timerInterval);
  timerInterval = null;
}

function setStatusPill(texto, cls) {
  const el = $('callStatusPill');
  el.textContent = texto;
  el.className = `pill ${cls}`;
}

function addBubble(tipo, texto, meta = '') {
  const log = $('chatLog');
  const empty = log.querySelector('.chat-empty');
  if (empty) empty.remove();

  const div = document.createElement('div');
  const clsMap = { user: 'bubble-user', ai: 'bubble-ai', sys: 'bubble-sys', ok: 'bubble-ok' };
  div.className = `bubble ${clsMap[tipo] || 'bubble-ai'}`;
  div.textContent = texto;
  if (meta) {
    const m = document.createElement('span');
    m.className = 'bubble-meta';
    m.textContent = meta;
    div.appendChild(m);
  }
  log.appendChild(div);
  log.scrollTop = log.scrollHeight;
}

function addTechLog(tag, msg, level = '') {
  const log = $('techLog');
  const div = document.createElement('div');
  div.className = `tech-entry ${level}`;
  const hora = new Date().toLocaleTimeString('pt-BR');
  div.innerHTML = `<span class="t-tag">[${hora} • ${tag}]</span> ${escapeHtml(msg)}`;
  log.prepend(div);
}

async function abrirModalConfig() {
  const res = await fetch('/api/config');
  const cfg = await res.json();
  const b1 = cfg.bloco1_identidade || {};
  const b2 = cfg.bloco2_operacional || {};
  const b3 = cfg.bloco3_faq || {};

  $('cfgNomeMotel').value = b1.nome_motel || '';
  $('cfgNomeAtendente').value = b1.nome_atendente || '';
  $('cfgTimeout').value = b1.timeout_transbordo_segundos || 20;
  $('cfgRamal').value = b1.ramal_transbordo || '21';
  $('cfgFlash').value = b1.pulso_flash_ms || 300;

  $('cfgWifiSsid').value = b2.wifi_ssid || '';
  $('cfgWifiSenha').value = b2.wifi_senha || '';
  $('cfgPagamentos').value = b2.formas_pagamento || '';
  $('cfgPernoite').value = b2.regras_pernoite || '';
  $('cfgPoliticas').value = b2.politicas || '';

  $('cfgHidro').value = b3.hidromassagem || '';
  $('cfgArTv').value = b3.ar_tv_som || '';
  $('cfgCopa').value = b3.copa_cardapio || '';
  $('cfgExtras').value = b3.itens_extras || '';

  $('modalConfig').classList.remove('hidden');
}

async function salvarModalConfig() {
  const payload = {
    bloco1_identidade: {
      nome_motel: $('cfgNomeMotel').value.trim(),
      nome_atendente: $('cfgNomeAtendente').value.trim(),
      timeout_transbordo_segundos: Number($('cfgTimeout').value || 20),
      ramal_transbordo: $('cfgRamal').value.trim() || '21',
      pulso_flash_ms: Number($('cfgFlash').value || 300)
    },
    bloco2_operacional: {
      wifi_ssid: $('cfgWifiSsid').value.trim(),
      wifi_senha: $('cfgWifiSenha').value.trim(),
      formas_pagamento: $('cfgPagamentos').value.trim(),
      regras_pernoite: $('cfgPernoite').value.trim(),
      politicas: $('cfgPoliticas').value.trim()
    },
    bloco3_faq: {
      hidromassagem: $('cfgHidro').value.trim(),
      ar_tv_som: $('cfgArTv').value.trim(),
      copa_cardapio: $('cfgCopa').value.trim(),
      itens_extras: $('cfgExtras').value.trim()
    }
  };

  await fetch('/api/config', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  });

  $('modalConfig').classList.add('hidden');
  addTechLog('CONFIG', 'Base de conhecimento da IA (4 Blocos) atualizada.', 'ok');
}

function blobToBase64(blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const str = String(reader.result || '');
      resolve(str.includes(',') ? str.split(',')[1] : str);
    };
    reader.onerror = reject;
    reader.readAsDataURL(blob);
  });
}

function escapeHtml(s) {
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

init();
