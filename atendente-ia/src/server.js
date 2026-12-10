import 'dotenv/config';
import http from 'http';
import path from 'path';
import { fileURLToPath } from 'url';
import express from 'express';
import { WebSocketServer } from 'ws';
import {
  atualizarConfig,
  getConfig,
  initErpConnections,
  isMysqlEnabled,
  isSafeMode,
  listarSuites,
  resetarSuitesDemo
} from './services/erpService.js';
import { CallSession } from './core/callSession.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PORT = Number(process.env.PORT || 3080);

initErpConnections();

const app = express();
app.use(express.json({ limit: '2mb' }));
app.use(express.static(path.resolve(__dirname, '../public')));

// Status do serviço (chaves configuradas, modo seguro, banco)
app.get('/api/status', async (_req, res) => {
  res.json({
    ok: true,
    safeMode: isSafeMode(),
    mysqlEnabled: isMysqlEnabled(),
    groqConfigured: Boolean(process.env.GROQ_API_KEY?.trim()),
    geminiConfigured: Boolean(process.env.GEMINI_API_KEY?.trim()),
    geminiModel: process.env.GEMINI_MODEL || 'gemini-2.5-flash',
    ttsVoice: process.env.TTS_VOICE || 'pt-BR-FranciscaNeural',
    suites: await listarSuites()
  });
});

// Leitura e edição dos 4 Blocos de Configuração da IA
app.get('/api/config', (_req, res) => {
  res.json(getConfig());
});

app.put('/api/config', (req, res) => {
  try {
    const atualizada = atualizarConfig(req.body || {});
    res.json({ ok: true, config: atualizada });
  } catch (err) {
    res.status(400).json({ ok: false, error: err.message });
  }
});

// Reset rápido das suítes de demonstração durante testes
app.post('/api/demo/reset', async (_req, res) => {
  resetarSuitesDemo();
  res.json({ ok: true, suites: await listarSuites() });
});

const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: '/ws' });

wss.on('connection', (ws) => {
  let session = null;

  ws.on('message', async (raw) => {
    try {
      const msg = JSON.parse(raw.toString());

      if (msg.type === 'start_call') {
        if (session) session.encerrar(false);
        session = new CallSession(ws, msg.ramal || '290');
        await session.iniciar();
      } else if (msg.type === 'audio_utterance' && session) {
        await session.processarAudioBase64(msg.audioBase64, msg.mimeType || 'audio/webm');
      } else if (msg.type === 'text_message' && session) {
        await session.processarTexto(msg.texto);
      } else if (msg.type === 'hangup' && session) {
        session.encerrar(true);
        session = null;
      }
    } catch (err) {
      if (ws.readyState === 1) {
        ws.send(JSON.stringify({ type: 'error_event', message: err.message }));
      }
    }
  });

  ws.on('close', () => {
    if (session) {
      session.encerrar(false);
      session = null;
    }
  });
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`\n=============================================================`);
  console.log(`  ATENDENTE VIRTUAL IA - MOTEL INTELIGENTE (MVP FASE 1B)`);
  console.log(`  Simulador Web (PC):      http://localhost:${PORT}`);
  console.log(`  Modo Seguro (SAFE_MODE): ${isSafeMode() ? 'ATIVADO (simulação)' : 'DESATIVADO (produção MQTT)'}`);
  console.log(`  Groq STT:                ${process.env.GROQ_API_KEY ? 'Configurado' : 'PENDENTE (.env)'}`);
  console.log(`  Gemini LLM:              ${process.env.GEMINI_API_KEY ? 'Configurado' : 'PENDENTE (.env)'}`);
  console.log(`=============================================================\n`);
});
