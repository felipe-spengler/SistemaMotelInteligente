/**
 * Gerencia o ciclo de vida de uma chamada telefônica/simulada:
 * - Identifica origem via BINA/ramal (Portaria Entrada, Saída ou Suíte X)
 * - Gera saudação inicial instantânea (sem atraso de LLM na portaria)
 * - Controla cronômetro de transbordo automático (ex: 20s -> Flash + DTMF Ramal 21)
 * - Executa o pipeline STT -> LLM (Tools) -> TTS e envia métricas de latência ao cliente
 */

import { consultarSuitesDisponiveis, getConfig, listarSuites } from '../services/erpService.js';
import { processarTurnoLLM } from '../services/llmService.js';
import { transcreverAudio } from '../services/sttService.js';
import { sintetizarVoz } from '../services/ttsService.js';

export class CallSession {
  constructor(ws, ramalOrigem = '290') {
    this.ws = ws;
    this.ramalOrigem = String(ramalOrigem || '290');
    this.ativa = false;
    this.processando = false;
    this.alocacaoConcluida = false;
    this.transferida = false;
    this.historico = [];
    this.inicioChamada = null;
    this.timerTransbordo = null;
    this.origemInfo = this.resolverOrigem(this.ramalOrigem);
  }

  resolverOrigem(ramal) {
    const cfg = getConfig();
    const mapa = cfg.bloco1_identidade?.mapeamento_ramais || {};
    if (mapa[ramal]) {
      return { ramal, ...mapa[ramal] };
    }
    if (ramal === '291') {
      return { ramal, tipo: 'portaria_saida', descricao: 'Portaria de Saída' };
    }
    if (/^\d{2,3}$/.test(ramal) && ramal !== '290') {
      return { ramal, tipo: 'suite', numero_suite: Number(ramal), descricao: `Suíte ${ramal}` };
    }
    return { ramal, tipo: 'portaria_entrada', descricao: 'Portaria de Entrada' };
  }

  enviar(tipo, payload = {}) {
    if (this.ws.readyState === 1) {
      this.ws.send(JSON.stringify({ type: tipo, ...payload }));
    }
  }

  saudacaoPeriodoDia() {
    const hora = new Date().getHours();
    if (hora >= 5 && hora < 12) return 'Bom dia';
    if (hora >= 12 && hora < 18) return 'Boa tarde';
    return 'Boa noite';
  }

  async iniciar() {
    this.ativa = true;
    this.inicioChamada = Date.now();
    const cfg = getConfig();
    const b1 = cfg.bloco1_identidade || {};
    const timeoutSeg = Number(b1.timeout_transbordo_segundos || 20);

    this.enviar('call_started', {
      origem: this.origemInfo,
      timeoutSegundos: timeoutSeg,
      ramalTransbordo: b1.ramal_transbordo || '21',
      pulsoFlashMs: Number(b1.pulso_flash_ms || 300)
    });

    // Inicia cronômetro de transbordo automático (regra dos 20s)
    if (timeoutSeg > 0) {
      this.timerTransbordo = setTimeout(() => {
        if (this.ativa && !this.alocacaoConcluida && !this.transferida) {
          this.executarTransbordoAutomatico(`Tempo limite de ${timeoutSeg} segundos atingido sem conclusão`);
        }
      }, timeoutSeg * 1000);
    }

    // Monta saudação inicial instantânea (zero espera de LLM na abertura!)
    let saudacao = '';
    const cumprimento = this.saudacaoPeriodoDia();
    const nomeMotel = b1.nome_motel || 'Motel Inteligente';

    if (this.origemInfo.tipo === 'portaria_entrada') {
      const disp = await consultarSuitesDisponiveis();
      this.enviar('tool_event', {
        name: 'consultar_suites_disponiveis',
        args: {},
        resultado: disp
      });

      if (disp.total_livres === 0) {
        saudacao = `${cumprimento}, bem-vindo ao ${nomeMotel}. No momento estamos com todas as suítes ocupadas. Vou passar para a recepção verificar a previsão de liberação.`;
        await this.falar(saudacao, { sttMs: 0, llmMs: 0 });
        await this.executarTransferencia('Motel lotado (0 suítes livres)');
        return;
      }

      const listaFala = disp.categorias_disponiveis
        .map((c) => `${c.categoria} por ${Math.round(c.valor_periodo)} reais`)
        .join(', ');

      saudacao = `${cumprimento}, bem-vindo ao ${nomeMotel}! Temos disponível agora: ${listaFala}. Qual suíte você prefere?`;
    } else if (this.origemInfo.tipo === 'portaria_saida') {
      saudacao = `${cumprimento}! Você está na portaria de saída. Por favor, informe o número da sua suíte para eu transferir para o caixa.`;
    } else {
      saudacao = `${cumprimento}, ${this.origemInfo.descricao}! Sou a ${b1.nome_atendente || 'Clara'}, como posso ajudar?`;
    }

    this.historico.push({
      role: 'model',
      parts: [{ text: saudacao }]
    });

    await this.falar(saudacao, { sttMs: 0, llmMs: 0 });
  }

  async processarAudioBase64(audioBase64, mimeType = 'audio/webm') {
    if (!this.ativa || this.transferida) return;
    if (this.processando) {
      this.enviar('info', { message: 'Aguarde a resposta atual terminar...' });
      return;
    }

    this.processando = true;
    this.enviar('state', { state: 'transcribing' });

    try {
      const buffer = Buffer.from(audioBase64, 'base64');
      const stt = await transcreverAudio(buffer, mimeType);

      if (!stt.texto || stt.texto.length < 2) {
        this.enviar('state', { state: 'listening' });
        return;
      }

      this.enviar('transcript_user', {
        texto: stt.texto,
        sttMs: stt.ms,
        provider: stt.provider
      });

      await this.processarTextoInterno(stt.texto, stt.ms);
    } catch (err) {
      this.enviar('error_event', { message: err.message });
      if (err.status === 429 || err.message.includes('GROQ_API_KEY')) {
        await this.executarTransbordoAutomatico(`Falha STT: ${err.message}`);
      } else {
        this.enviar('state', { state: 'listening' });
      }
    } finally {
      this.processando = false;
    }
  }

  async processarTexto(texto) {
    if (!this.ativa || this.transferida || !texto?.trim()) return;
    if (this.processando) return;

    this.processando = true;
    try {
      this.enviar('transcript_user', { texto: texto.trim(), sttMs: 0, provider: 'texto-direto' });
      await this.processarTextoInterno(texto.trim(), 0);
    } catch (err) {
      this.enviar('error_event', { message: err.message });
      this.enviar('state', { state: 'listening' });
    } finally {
      this.processando = false;
    }
  }

  async processarTextoInterno(textoCliente, sttMs) {
    this.enviar('state', { state: 'thinking' });

    const llm = await processarTurnoLLM({
      historico: this.historico,
      textoCliente,
      origemInfo: this.origemInfo,
      onToolEvent: (ev) => this.enviar('tool_event', ev)
    });

    if (llm.acaoAlocacao) {
      this.alocacaoConcluida = true;
      this.cancelarTimerTransbordo();
      this.enviar('suite_allocated', {
        alocacao: llm.acaoAlocacao,
        suites: await listarSuites()
      });
    }

    await this.falar(llm.texto, { sttMs, llmMs: llm.ms });

    if (llm.acaoTransferencia) {
      await this.executarTransferencia(llm.acaoTransferencia.motivo, llm.acaoTransferencia.numero_suite);
    } else if (this.alocacaoConcluida) {
      this.enviar('call_completed', {
        motivo: `Suíte ${llm.acaoAlocacao.numero_quarto} alocada com sucesso!`
      });
      this.encerrar(false);
    } else {
      this.enviar('state', { state: 'listening' });
    }
  }

  async falar(texto, { sttMs = 0, llmMs = 0 } = {}) {
    this.enviar('state', { state: 'speaking' });
    const tts = await sintetizarVoz(texto);
    const totalMs = sttMs + llmMs + tts.ms;

    this.enviar('assistant_reply', {
      texto,
      audioBase64: tts.audioBase64,
      mimeType: tts.mimeType,
      metrics: {
        sttMs,
        llmMs,
        ttsMs: tts.ms,
        totalMs,
        ttsProvider: tts.provider
      }
    });
  }

  async executarTransbordoAutomatico(motivo) {
    if (!this.ativa || this.transferida) return;
    this.transferida = true;
    this.cancelarTimerTransbordo();
    const aviso = 'Só um instante, vou transferir você para a nossa recepção.';
    await this.falar(aviso, { sttMs: 0, llmMs: 0 });
    await this.executarTransferencia(motivo, this.origemInfo.numero_suite || null);
  }

  async executarTransferencia(motivo, numeroSuite = null) {
    this.transferida = true;
    this.cancelarTimerTransbordo();
    const cfg = getConfig();
    const b1 = cfg.bloco1_identidade || {};

    this.enviar('transfer_call', {
      ramalDestino: b1.ramal_transbordo || '21',
      pulsoFlashMs: Number(b1.pulso_flash_ms || 300),
      motivo,
      numeroSuite
    });

    this.encerrar(false);
  }

  cancelarTimerTransbordo() {
    if (this.timerTransbordo) {
      clearTimeout(this.timerTransbordo);
      this.timerTransbordo = null;
    }
  }

  encerrar(notificar = true) {
    this.ativa = false;
    this.cancelarTimerTransbordo();
    if (notificar) {
      this.enviar('call_ended', { duracaoMs: this.inicioChamada ? Date.now() - this.inicioChamada : 0 });
    }
  }
}
