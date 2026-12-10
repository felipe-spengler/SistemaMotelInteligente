/**
 * Serviço de Síntese de Voz (TTS) — Português do Brasil (PT-BR).
 * Usa Microsoft Edge Neural TTS (pt-BR-FranciscaNeural) a custo R$ 0 no protótipo.
 * Retorna áudio MP3 em base64 para reprodução imediata no navegador (ou transcodificação para o ESP32).
 */

import { MsEdgeTTS, OUTPUT_FORMAT } from 'msedge-tts';

export async function sintetizarVoz(texto) {
  const inicio = Date.now();
  const limpo = limparParaFala(texto);
  if (!limpo) {
    return { audioBase64: null, mimeType: 'audio/mpeg', ms: 0, provider: 'none' };
  }

  const voice = process.env.TTS_VOICE?.trim() || 'pt-BR-FranciscaNeural';
  const rate = process.env.TTS_RATE?.trim() || '+8%';

  const tts = new MsEdgeTTS();
  try {
    await tts.setMetadata(voice, OUTPUT_FORMAT.AUDIO_24KHZ_48KBITRATE_MONO_MP3);

    const { audioStream } = tts.toStream(limpo, { rate });
    const chunks = [];

    await new Promise((resolve, reject) => {
      audioStream.on('data', (chunk) => chunks.push(Buffer.from(chunk)));
      audioStream.on('end', resolve);
      audioStream.on('error', reject);
    });

    const buffer = Buffer.concat(chunks);
    const ms = Date.now() - inicio;

    return {
      audioBase64: buffer.toString('base64'),
      mimeType: 'audio/mpeg',
      ms,
      provider: `edge-tts:${voice}`
    };
  } catch (err) {
    return {
      audioBase64: null,
      mimeType: 'audio/mpeg',
      ms: Date.now() - inicio,
      provider: 'fallback-browser',
      erro: err.message
    };
  } finally {
    try {
      tts.close();
    } catch {
      // ignora
    }
  }
}

function limparParaFala(texto) {
  return String(texto || '')
    .replace(/\*\*/g, '')
    .replace(/\*/g, '')
    .replace(/#/g, '')
    .replace(/R\$\s*(\d+),00/g, '$1 reais')
    .replace(/R\$\s*(\d+)\.00/g, '$1 reais')
    .replace(/\s+/g, ' ')
    .trim();
}
