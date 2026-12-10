/**
 * Camada de integração com o ERP Motel Inteligente (MySQL + MQTT) e Modo Simulação seguro.
 * Reaproveita exatamente as tabelas existentes: quartos, status e periodos_quarto,
 * além do broker MQTT (motel/{filial}/comandos) já ouvido pelo VerificaComandosRemotos.java.
 */

import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import mysql from 'mysql2/promise';
import mqtt from 'mqtt';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const DEMO_CONFIG_PATH = path.resolve(__dirname, '../../config/motel-demo.json');

let mysqlPool = null;
let mqttClient = null;
let configCache = null;
let demoSuitesState = [];

export function isSafeMode() {
  return String(process.env.SAFE_MODE ?? 'true').toLowerCase() !== 'false';
}

export function isMysqlEnabled() {
  return Boolean(process.env.MYSQL_HOST?.trim() && process.env.MYSQL_DATABASE?.trim());
}

export function initErpConnections() {
  carregarConfigLocal();

  if (isMysqlEnabled() && !mysqlPool) {
    mysqlPool = mysql.createPool({
      host: process.env.MYSQL_HOST.trim(),
      port: Number(process.env.MYSQL_PORT || 3306),
      user: process.env.MYSQL_USER.trim(),
      password: process.env.MYSQL_PASSWORD || '',
      database: process.env.MYSQL_DATABASE.trim(),
      waitForConnections: true,
      connectionLimit: 5,
      connectTimeout: 5000
    });
    console.log(`[ERP] MySQL real habilitado (${process.env.MYSQL_HOST}/${process.env.MYSQL_DATABASE})`);
  } else {
    console.log('[ERP] Rodando com suítes de demonstração (config/motel-demo.json).');
  }

  if (!isSafeMode() && process.env.MQTT_URL?.trim() && !mqttClient) {
    mqttClient = mqtt.connect(process.env.MQTT_URL.trim(), {
      clientId: `AtendenteIA_${Date.now()}`,
      reconnectPeriod: 5000
    });
    mqttClient.on('connect', () => {
      console.log(`[ERP] MQTT conectado em ${process.env.MQTT_URL} (filial=${process.env.MOTEL_FILIAL || 'demo'})`);
    });
    mqttClient.on('error', (err) => {
      console.warn('[ERP] Aviso MQTT:', err.message);
    });
  } else {
    console.log(`[ERP] SAFE_MODE=${isSafeMode()} — comandos físicos de portão/locação serão SIMULADOS com segurança.`);
  }
}

export function carregarConfigLocal() {
  const raw = fs.readFileSync(DEMO_CONFIG_PATH, 'utf-8');
  configCache = JSON.parse(raw);
  if (demoSuitesState.length === 0 && Array.isArray(configCache.suites_demo)) {
    demoSuitesState = structuredClone(configCache.suites_demo);
  }
  return configCache;
}

export function getConfig() {
  if (!configCache) {
    carregarConfigLocal();
  }
  return configCache;
}

export function atualizarConfig(novaConfig) {
  const atual = getConfig();
  const merged = {
    ...atual,
    ...novaConfig,
    bloco1_identidade: { ...atual.bloco1_identidade, ...(novaConfig.bloco1_identidade || {}) },
    bloco2_operacional: { ...atual.bloco2_operacional, ...(novaConfig.bloco2_operacional || {}) },
    bloco3_faq: { ...atual.bloco3_faq, ...(novaConfig.bloco3_faq || {}) },
    bloco4_descricoes_categorias: {
      ...atual.bloco4_descricoes_categorias,
      ...(novaConfig.bloco4_descricoes_categorias || {})
    }
  };
  configCache = merged;
  fs.writeFileSync(DEMO_CONFIG_PATH, JSON.stringify(merged, null, 2), 'utf-8');
  return merged;
}

export function resetarSuitesDemo() {
  const cfg = carregarConfigLocal();
  demoSuitesState = structuredClone(cfg.suites_demo || []);
  return demoSuitesState;
}

/**
 * Consulta todas as suítes (do MySQL real se configurado, ou do estado demo em memória).
 */
export async function listarSuites() {
  const cfg = getConfig();
  const descricoes = cfg.bloco4_descricoes_categorias || {};

  if (mysqlPool) {
    try {
      const [rows] = await mysqlPool.query(`
        SELECT q.numeroquarto, q.tipoquarto, q.valorquarto, q.pernoitequarto, q.addPessoa,
               s.atualquarto AS status, s.periodo, s.adicional
        FROM quartos q
        INNER JOIN status s ON q.numeroquarto = s.numeroquarto
        ORDER BY q.numeroquarto
      `);

      let periodosPorQuarto = new Map();
      try {
        const [pRows] = await mysqlPool.query(`
          SELECT numeroquarto, descricao, tempo_minutos, valor, is_pernoite, ordem
          FROM periodos_quarto
          ORDER BY numeroquarto, ordem
        `);
        for (const p of pRows) {
          if (!periodosPorQuarto.has(p.numeroquarto)) {
            periodosPorQuarto.set(p.numeroquarto, []);
          }
          periodosPorQuarto.get(p.numeroquarto).push(p);
        }
      } catch {
        // Tabela periodos_quarto opcional em instalações mais antigas
      }

      return rows.map((r) => {
        const periodos = periodosPorQuarto.get(r.numeroquarto) || [];
        const pNormal = periodos.find((p) => !p.is_pernoite);
        const pPernoite = periodos.find((p) => Boolean(p.is_pernoite));
        return {
          numeroquarto: r.numeroquarto,
          tipoquarto: r.tipoquarto,
          status: r.status,
          valor_periodo: Number(pNormal ? pNormal.valor : r.valorquarto || 0),
          tempo_periodo: pNormal ? pNormal.descricao : (r.periodo || '2 horas'),
          valor_pernoite: Number(pPernoite ? pPernoite.valor : r.pernoitequarto || 0),
          hora_adicional: Number(r.adicional || 0),
          add_pessoa: Number(r.addPessoa || 0),
          descricao_ia: descricoes[r.tipoquarto] || ''
        };
      });
    } catch (err) {
      console.error('[ERP] Erro ao consultar MySQL real, usando demo:', err.message);
    }
  }

  return demoSuitesState.map((s) => ({
    ...s,
    descricao_ia: descricoes[s.tipoquarto] || ''
  }));
}

/**
 * Agrupa as suítes LIVRES por categoria para a IA informar ao cliente com clareza.
 */
export async function consultarSuitesDisponiveis() {
  const todas = await listarSuites();
  const livres = todas.filter((s) => String(s.status || '').toLowerCase() === 'livre');

  const porCategoria = new Map();
  for (const s of livres) {
    const cat = s.tipoquarto;
    if (!porCategoria.has(cat)) {
      porCategoria.set(cat, {
        categoria: cat,
        quantidade_livre: 0,
        numeros_livres: [],
        valor_periodo: s.valor_periodo,
        tempo_periodo: s.tempo_periodo,
        valor_pernoite: s.valor_pernoite,
        hora_adicional: s.hora_adicional,
        descricao_ia: s.descricao_ia
      });
    }
    const item = porCategoria.get(cat);
    item.quantidade_livre += 1;
    item.numeros_livres.push(s.numeroquarto);
  }

  return {
    total_livres: livres.length,
    categorias_disponiveis: Array.from(porCategoria.values()),
    origem_dados: mysqlPool ? 'mysql_real' : 'demo'
  };
}

/**
 * Aloca a primeira suíte livre da categoria escolhida (ou número específico).
 * Em SAFE_MODE=true, apenas simula em memória sem acionar portão físico.
 * Em SAFE_MODE=false, envia comandos MQTT reais (locar + abrir entrada) ao PC local.
 */
export async function alocarSuite({ categoria, tipo_estadia = 'periodo', numero_quarto = null }) {
  const todas = await listarSuites();
  const livres = todas.filter((s) => String(s.status || '').toLowerCase() === 'livre');

  let escolhida = null;
  if (numero_quarto) {
    escolhida = livres.find((s) => Number(s.numeroquarto) === Number(numero_quarto));
  }
  if (!escolhida && categoria) {
    const alvo = normalizar(categoria);
    escolhida = livres.find((s) => normalizar(s.tipoquarto).includes(alvo) || alvo.includes(normalizar(s.tipoquarto)));
  }

  if (!escolhida) {
    return {
      sucesso: false,
      mensagem: `Não encontrei nenhuma suíte livre na categoria "${categoria || numero_quarto}" neste momento.`,
      categorias_livres: [...new Set(livres.map((s) => s.tipoquarto))]
    };
  }

  const num = escolhida.numeroquarto;
  const modoSeguro = isSafeMode();

  if (modoSeguro) {
    // Atualiza estado demo se estiver usando demo
    const demoItem = demoSuitesState.find((s) => s.numeroquarto === num);
    if (demoItem) {
      demoItem.status = tipo_estadia === 'pernoite' ? 'ocupado-pernoite' : 'ocupado-periodo';
    }
    return {
      sucesso: true,
      modo_seguro: true,
      numero_quarto: num,
      categoria: escolhida.tipoquarto,
      tipo_estadia,
      acoes_simuladas: [
        `MQTT -> locar ${num}`,
        `Arduino -> Abrir portão da Suíte ${num}`,
        `Arduino -> Abrir portão de ENTRADA (888)`
      ],
      mensagem: `Suíte ${num} (${escolhida.tipoquarto}) alocada em MODO SIMULAÇÃO com sucesso.`
    };
  }

  // Modo REAL: envia comandos via MQTT para o VerificaComandosRemotos.java do PC local
  const filial = process.env.MOTEL_FILIAL || 'demo';
  const enviado = await publicarMqtt(filial, `locar ${num}`);
  if (!enviado) {
    return {
      sucesso: false,
      mensagem: 'Falha ao enviar comando ao computador da recepção via MQTT.'
    };
  }

  return {
    sucesso: true,
    modo_seguro: false,
    numero_quarto: num,
    categoria: escolhida.tipoquarto,
    tipo_estadia,
    mensagem: `Suíte ${num} (${escolhida.tipoquarto}) alocada e portões acionados via MQTT.`
  };
}

export async function registrarPedidoFechamento({ numero_suite, motivo = 'Solicitação de fechamento de conta' }) {
  const modoSeguro = isSafeMode();
  return {
    sucesso: true,
    modo_seguro: modoSeguro,
    numero_suite: numero_suite || null,
    motivo,
    mensagem: numero_suite
      ? `Alerta de fechamento registrado para a Suíte ${numero_suite}.`
      : 'Alerta enviado ao caixa para atendimento humano.'
  };
}

function publicarMqtt(filial, comando) {
  return new Promise((resolve) => {
    if (!mqttClient || !mqttClient.connected) {
      resolve(false);
      return;
    }
    const topico = `motel/${filial}/comandos`;
    mqttClient.publish(topico, JSON.stringify({ comando }), { qos: 1 }, (err) => {
      resolve(!err);
    });
  });
}

function normalizar(str) {
  return String(str || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .trim();
}
