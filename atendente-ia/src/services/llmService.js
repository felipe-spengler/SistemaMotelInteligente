/**
 * Cérebro da Atendente Virtual — Google Gemini Flash com Function Calling (Tools).
 * Monta o prompt estruturado a partir dos 4 Blocos da Spec e executa tools do ERP.
 */

import {
  alocarSuite,
  consultarSuitesDisponiveis,
  getConfig,
  registrarPedidoFechamento
} from './erpService.js';

const TOOLS_DECLARATIONS = [
  {
    name: 'consultar_suites_disponiveis',
    description:
      'Consulta em tempo real no sistema do motel quais categorias de suítes estão livres e limpas agora, com seus preços de período, pernoite, hora adicional e comodidades.',
    parameters: {
      type: 'OBJECT',
      properties: {}
    }
  },
  {
    name: 'alocar_suite',
    description:
      'Aloca uma suíte livre da categoria confirmada pelo cliente na portaria de entrada, registra a locação no sistema e aciona a abertura dos portões. Só chame após o cliente escolher e confirmar qual categoria deseja.',
    parameters: {
      type: 'OBJECT',
      properties: {
        categoria: {
          type: 'STRING',
          description: 'Nome da categoria escolhida pelo cliente, ex: Luxo, Hidro, Master.'
        },
        tipo_estadia: {
          type: 'STRING',
          description: 'Tipo da estadia: "periodo" ou "pernoite". Padrão: "periodo".'
        }
      },
      required: ['categoria']
    }
  },
  {
    name: 'registrar_pedido_fechamento',
    description:
      'Registra no caixa que um hóspede solicitou fechamento de conta ou saída e dispara o transbordo da ligação para o ramal humano do caixa.',
    parameters: {
      type: 'OBJECT',
      properties: {
        numero_suite: {
          type: 'INTEGER',
          description: 'Número da suíte do cliente, se conhecido.'
        },
        motivo: {
          type: 'STRING',
          description: 'Motivo resumido, ex: Fechamento de conta / Saída.'
        }
      },
      required: ['motivo']
    }
  },
  {
    name: 'transferir_para_humano',
    description:
      'Transfere a ligação telefônica para o funcionário humano no ramal de transbordo (Flash + DTMF). Use quando o cliente pedir para falar com um atendente, quiser fazer pedido na copa que exija humano, relatar problema técnico/emergência ou quando você não conseguir resolver.',
    parameters: {
      type: 'OBJECT',
      properties: {
        motivo: {
          type: 'STRING',
          description: 'Motivo da transferência para o atendente humano.'
        },
        numero_suite: {
          type: 'INTEGER',
          description: 'Número da suíte, se aplicável.'
        }
      },
      required: ['motivo']
    }
  }
];

export function montarSystemPrompt(origemInfo) {
  const cfg = getConfig();
  const b1 = cfg.bloco1_identidade || {};
  const b2 = cfg.bloco2_operacional || {};
  const b3 = cfg.bloco3_faq || {};

  return `Você é ${b1.nome_atendente || 'Clara'}, atendente virtual telefônica do "${b1.nome_motel || 'Motel Inteligente'}".
Você está falando POR TELEFONE/INTERFONE com um cliente em português do Brasil.

ESTILO DE VOZ E COMPORTAMENTO (CRÍTICO):
- Fale de forma simpática, discreta, natural e MUITO OBJETIVA (respostas curtas de 1 a 2 frases — idealmente menos de 25 palavras).
- NUNCA use listas com marcadores, asteriscos, emojis ou formatação visual — tudo que você escrever será falado em voz alta no interfone!
- Fale valores de forma natural (ex: "noventa reais", "cento e quarenta reais").
- Origem atual desta ligação (identificada pelo ramal/BINA): ${origemInfo.descricao} (tipo: ${origemInfo.tipo}${origemInfo.numero_suite ? `, Suíte ${origemInfo.numero_suite}` : ''}).

REGRAS DE ATENDIMENTO:
1. ENTRADA DE CLIENTES (portaria_entrada):
   - Sempre chame a ferramenta consultar_suites_disponiveis antes de informar preços ou disponibilidade.
   - Informe de forma resumida as categorias livres e preços de período (mencione pernoite se o cliente perguntar).
   - Assim que o cliente escolher a categoria (ex: "quero a hidro", "pode ser a luxo"), chame imediatamente alocar_suite(categoria).
   - Após alocar_suite retornar sucesso com numero_quarto, diga claramente o número da suíte e avise que os portões já estão abrindo, desejando boa estadia.
2. DÚVIDAS DE HÓSPEDES (suite):
   - Responda direto com base nas informações abaixo (Wi-Fi, hidro, ar, TV, copa, itens extras, regras) sem transferir para humano.
3. FECHAMENTO DE CONTA / SAÍDA (ou ligação da portaria_saida):
   - Se o cliente pedir a conta, quiser sair/encerrar ou ligar da portaria de saída: se não souber o número da suíte (pelo ramal), pergunte rapidamente o número da suíte; sabendo o número (ou se o cliente insistir), chame registrar_pedido_fechamento e avise em 1 frase que está transferindo para o caixa.
4. PEDIDO DE ATENDENTE HUMANO / FORA DO ESCOPO:
   - Chame transferir_para_humano imediatamente e diga "Só um instante, estou transferindo para a recepção."

BASE DE CONHECIMENTO DO MOTEL:
- Wi-Fi: Rede "${b2.wifi_ssid || ''}", Senha "${b2.wifi_senha || ''}".
- Formas de pagamento: ${b2.formas_pagamento || ''}. ${b2.momento_cobranca || ''}
- Regras de Pernoite: ${b2.regras_pernoite || ''}
- Políticas e restrições: ${b2.politicas || ''}
- Hidromassagem: ${b3.hidromassagem || ''}
- Ar-condicionado / TV / Som: ${b3.ar_tv_som || ''}
- Copa / Cardápio: ${b3.copa_cardapio || ''}
- Itens extras / Empréstimos: ${b3.itens_extras || ''}`;
}

export async function processarTurnoLLM({ historico, textoCliente, origemInfo, onToolEvent }) {
  const inicio = Date.now();
  const apiKey = process.env.GEMINI_API_KEY?.trim();
  const model = process.env.GEMINI_MODEL?.trim() || 'gemini-2.5-flash';

  if (!apiKey) {
    throw new Error('GEMINI_API_KEY não configurada no arquivo .env.');
  }

  historico.push({
    role: 'user',
    parts: [{ text: textoCliente }]
  });

  const systemInstruction = {
    parts: [{ text: montarSystemPrompt(origemInfo) }]
  };

  let acaoTransferencia = null;
  let acaoAlocacao = null;
  const toolsExecutadas = [];

  // Loop de até 3 rodadas de Function Calling
  for (let passo = 0; passo < 3; passo++) {
    const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(apiKey)}`;

    const body = {
      systemInstruction,
      contents: historico,
      tools: [{ functionDeclarations: TOOLS_DECLARATIONS }],
      generationConfig: {
        temperature: 0.3,
        maxOutputTokens: 220
      }
    };

    const resp = await fetch(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body)
    });

    if (!resp.ok) {
      const errTxt = await resp.text().catch(() => '');
      throw new Error(`Gemini API erro HTTP ${resp.status}: ${errTxt.slice(0, 260)}`);
    }

    const data = await resp.json();
    const candidate = data.candidates?.[0];
    const parts = candidate?.content?.parts || [];

    const functionCalls = parts.filter((p) => p.functionCall);

    if (functionCalls.length > 0) {
      // Adiciona a resposta do modelo contendo functionCall ao histórico
      historico.push({
        role: 'model',
        parts
      });

      const functionResponseParts = [];

      for (const part of functionCalls) {
        const { name, args = {} } = part.functionCall;
        let resultado = {};

        if (name === 'consultar_suites_disponiveis') {
          resultado = await consultarSuitesDisponiveis();
        } else if (name === 'alocar_suite') {
          resultado = await alocarSuite({
            categoria: args.categoria,
            tipo_estadia: args.tipo_estadia || 'periodo'
          });
          if (resultado.sucesso) {
            acaoAlocacao = resultado;
          }
        } else if (name === 'registrar_pedido_fechamento') {
          const suiteNum = args.numero_suite || origemInfo.numero_suite || null;
          resultado = await registrarPedidoFechamento({
            numero_suite: suiteNum,
            motivo: args.motivo || 'Fechamento de conta'
          });
          acaoTransferencia = {
            motivo: args.motivo || 'Fechamento de conta',
            numero_suite: suiteNum
          };
        } else if (name === 'transferir_para_humano') {
          const suiteNum = args.numero_suite || origemInfo.numero_suite || null;
          resultado = {
            sucesso: true,
            ramal_destino: getConfig().bloco1_identidade?.ramal_transbordo || '21',
            mensagem: 'Transferência para recepção humana agendada.'
          };
          acaoTransferencia = {
            motivo: args.motivo || 'Solicitação de atendimento humano',
            numero_suite: suiteNum
          };
        } else {
          resultado = { erro: `Ferramenta desconhecida: ${name}` };
        }

        const eventoTool = { name, args, resultado };
        toolsExecutadas.push(eventoTool);
        if (onToolEvent) {
          onToolEvent(eventoTool);
        }

        functionResponseParts.push({
          functionResponse: {
            name,
            response: { result: resultado }
          }
        });
      }

      historico.push({
        role: 'user',
        parts: functionResponseParts
      });
      continue;
    }

    const textoResposta = parts
      .map((p) => p.text || '')
      .join(' ')
      .trim();

    historico.push({
      role: 'model',
      parts: [{ text: textoResposta }]
    });

    return {
      texto: textoResposta || 'Só um instante, vou transferir para a recepção.',
      ms: Date.now() - inicio,
      toolsExecutadas,
      acaoAlocacao,
      acaoTransferencia
    };
  }

  return {
    texto: 'Só um instante, vou transferir você para nossa recepção.',
    ms: Date.now() - inicio,
    toolsExecutadas,
    acaoAlocacao,
    acaoTransferencia: acaoTransferencia || { motivo: 'Limite de etapas excedido' }
  };
}
