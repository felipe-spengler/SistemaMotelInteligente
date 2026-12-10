/**
 * Serviço de Transcrição de Voz (STT) — Groq Whisper-large-v3-turbo (~200ms).
 * Estruturado atrás de uma interface única para facilitar fallback futuro (ex: whisper.cpp).
 */

const GROQ_STT_URL = 'https://api.groq.com/openai/v1/audio/transcriptions';

export async function transcreverAudio(audioBuffer, mimeType = 'audio/webm') {
  const inicio = Date.now();
  const apiKey = process.env.GROQ_API_KEY?.trim();

  if (!apiKey) {
    throw new Error('GROQ_API_KEY não configurada no arquivo .env (necessária para transcrição por voz).');
  }

  const ext = mimeType.includes('wav')
    ? 'wav'
    : mimeType.includes('ogg')
      ? 'ogg'
      : mimeType.includes('mp4')
        ? 'mp4'
        : 'webm';

  const form = new FormData();
  const blob = new Blob([audioBuffer], { type: mimeType });
  form.append('file', blob, `audio.${ext}`);
  form.append('model', 'whisper-large-v3-turbo');
  form.append('language', 'pt');
  form.append('temperature', '0');
  form.append('response_format', 'json');
  form.append(
    'prompt',
    'Atendimento telefônico de motel em português do Brasil. Palavras comuns: suíte, luxo, hidro, hidromassagem, master, período, pernoite, valor, preço, conta, sair, encerrar, wi-fi, senha, portaria, garagem.'
  );

  const resp = await fetch(GROQ_STT_URL, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${apiKey}`
    },
    body: form
  });

  if (!resp.ok) {
    const body = await resp.text().catch(() => '');
    const err = new Error(`Groq STT falhou (HTTP ${resp.status}): ${body.slice(0, 200)}`);
    err.status = resp.status;
    throw err;
  }

  const data = await resp.json();
  const texto = (data.text || '').trim();
  const ms = Date.now() - inicio;

  return {
    texto,
    ms,
    provider: 'groq-whisper-v3-turbo'
  };
}
