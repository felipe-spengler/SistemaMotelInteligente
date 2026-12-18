const express = require('express');
const fs = require('fs');
const os = require('os');
const path = require('path');
const https = require('https');
const mysql = require('mysql2/promise');
const mqtt = require('mqtt');

const app = express();
const PORT = process.env.PORT || 4040;
const HOST = '127.0.0.1';

const DATA_DIR = path.join(__dirname, 'data');
const UNIDADES_FILE = path.join(DATA_DIR, 'unidades.json');
const CONFIG_FILE = path.join(DATA_DIR, 'config.json');
const PROPS_PATHS = [
    path.join(os.homedir(), 'Documents', 'logs', 'application.properties'),
    path.join(os.homedir(), 'Documentos', 'logs', 'application.properties')
];

if (!fs.existsSync(DATA_DIR)) {
    fs.mkdirSync(DATA_DIR, { recursive: true });
}

app.use(express.json({ limit: '2mb' }));
app.use(express.static(path.join(__dirname, 'public')));

// Módulo integrado Câmeras IA (100% sob demanda — zero processo extra em segundo plano!)
try {
    const { handleCamerasRequest } = require(path.join(__dirname, '..', 'monitor-cameras', 'server.js'));
    app.use('/cameras', (req, res) => {
        if (req.originalUrl === '/cameras') {
            return res.redirect(302, '/cameras/index.html');
        }
        return handleCamerasRequest(req, res);
    });
} catch (e) {
    console.warn('Aviso: módulo monitor-cameras não carregado:', e.message);
}

// ==================== LEITURA AUTOMÁTICA DE Documents/logs/application.properties ====================
function lerApplicationProperties() {
    for (const p of PROPS_PATHS) {
        try {
            if (!fs.existsSync(p)) continue;
            const raw = fs.readFileSync(p, 'utf8');
            const map = {};
            for (const line of raw.split(/\r?\n/)) {
                const trimmed = line.trim();
                if (!trimmed || trimmed.startsWith('#') || trimmed.startsWith('!')) continue;
                const eqIdx = trimmed.indexOf('=');
                if (eqIdx <= 0) continue;
                const k = trimmed.slice(0, eqIdx).trim();
                const v = trimmed.slice(eqIdx + 1).trim();
                map[k] = v;
            }
            return { encontrado: true, caminho: p, props: map };
        } catch (e) {
            console.error('Erro ao ler application.properties:', e.message);
        }
    }
    return { encontrado: false, caminho: PROPS_PATHS[0], props: {} };
}

function extrairHostPorta(rawHost) {
    const str = String(rawHost || '').trim();
    if (!str) return { host: '', port: 3306 };
    const parts = str.split(':');
    if (parts.length === 2 && /^\d+$/.test(parts[1])) {
        return { host: parts[0], port: parseInt(parts[1], 10) };
    }
    return { host: str, port: 3306 };
}

function obterUnidadesDoProperties() {
    const { props } = lerApplicationProperties();
    const definicoes = [
        { id: 'toledo', nome: 'Motel Toledo', filial: 'toledo', prefix: 'MOTEL_DB' },
        { id: 'abelardo', nome: 'Motel Abelardo', filial: 'abelardo', prefix: 'ABELARDO_DB' },
        { id: 'xanxere', nome: 'Motel Xanxerê', filial: 'xanxere', prefix: 'XANXERE_DB' },
        { id: 'venus', nome: 'Motel Vênus', filial: 'venus', prefix: 'VENUS_DB' }
    ];

    const auto = [];
    for (const d of definicoes) {
        const hp = extrairHostPorta(props[`${d.prefix}_HOST`]);
        const database = props[`${d.prefix}_NAME`] || '';
        const user = props[`${d.prefix}_USER`] || '';
        const password = props[`${d.prefix}_PASS`] || '';
        if (hp.host && database && user) {
            auto.push({
                id: d.id,
                nome: d.nome,
                filial: d.filial,
                host: hp.host,
                port: hp.port,
                user,
                password,
                database,
                valorMensalidade: null,
                isenta: false,
                observacoes: '',
                origemProperties: true
            });
        }
    }
    return auto;
}

function obterConfigBancoComandos() {
    const { props } = lerApplicationProperties();
    const hp = extrairHostPorta(props.COMANDOS_DB_HOST);
    const database = props.COMANDOS_DB_NAME || '';
    const user = props.COMANDOS_DB_USER || '';
    const password = props.COMANDOS_DB_PASS || '';
    if (hp.host && database && user) {
        return { host: hp.host, port: hp.port, user, password, database };
    }
    return null;
}

// ==================== PERSISTÊNCIA LOCAL ====================
const DEFAULT_CONFIG = {
    mqttUrl: 'mqtt://145.223.30.211:1883',
    mqttUser: '',
    mqttPass: '',
    githubRepo: 'felipe-spengler/SistemaMotelInteligente',
    siteBaseUrl: 'http://motelinteligente.com/api/mensalidade.php'
};

function lerConfig() {
    const { props } = lerApplicationProperties();
    const cfgBase = { ...DEFAULT_CONFIG };
    if (props.MQTT_HOST) {
        const h = props.MQTT_HOST.trim();
        cfgBase.mqttUrl = h.startsWith('mqtt://') || h.startsWith('mqtts://')
            ? h
            : (h.includes(':') ? `mqtt://${h}` : `mqtt://${h}:1883`);
    }
    try {
        if (fs.existsSync(CONFIG_FILE)) {
            return { ...cfgBase, ...JSON.parse(fs.readFileSync(CONFIG_FILE, 'utf8')) };
        }
    } catch (e) {
        console.error('Erro ao ler config.json:', e.message);
    }
    return cfgBase;
}

function salvarConfig(cfg) {
    const merged = { ...lerConfig(), ...cfg };
    fs.writeFileSync(CONFIG_FILE, JSON.stringify(merged, null, 2), 'utf8');
    return merged;
}

function lerUnidadesSalvas() {
    try {
        if (fs.existsSync(UNIDADES_FILE)) {
            const arr = JSON.parse(fs.readFileSync(UNIDADES_FILE, 'utf8'));
            return Array.isArray(arr) ? arr : [];
        }
    } catch (e) {
        console.error('Erro ao ler unidades.json:', e.message);
    }
    return [];
}

/**
 * Mescla automaticamente as unidades de `Documents/logs/application.properties`
 * com personalizações / unidades extras salvas em `data/unidades.json`.
 */
function lerUnidades() {
    const doProps = obterUnidadesDoProperties();
    const salvas = lerUnidadesSalvas();
    const mapa = new Map();

    for (const u of doProps) {
        mapa.set(u.id, { ...u });
    }
    for (const s of salvas) {
        if (s.ocultar) {
            mapa.delete(s.id);
            continue;
        }
        const existente = mapa.get(s.id);
        if (existente) {
            mapa.set(s.id, {
                ...existente,
                nome: s.nome || existente.nome,
                filial: s.filial || existente.filial,
                host: s.host || existente.host,
                port: s.port || existente.port,
                user: s.user || existente.user,
                password: (s.password && s.password.length > 0) ? s.password : existente.password,
                database: s.database || existente.database,
                valorMensalidade: (s.valorMensalidade !== undefined && s.valorMensalidade !== null) ? Number(s.valorMensalidade) : existente.valorMensalidade,
                isenta: Boolean(s.isenta),
                observacoes: s.observacoes ?? existente.observacoes
            });
        } else {
            mapa.set(s.id, { ...s, origemProperties: false });
        }
    }
    return Array.from(mapa.values());
}

function salvarUnidadesSalvas(lista) {
    fs.writeFileSync(UNIDADES_FILE, JSON.stringify(lista, null, 2), 'utf8');
}

function sanitizarUnidadePublica(u) {
    return {
        id: u.id,
        nome: u.nome,
        filial: u.filial,
        host: u.host,
        port: Number(u.port) || 3306,
        user: u.user,
        database: u.database,
        temSenha: Boolean(u.password && u.password.length > 0),
        valorMensalidade: Number(u.valorMensalidade) || 0,
        isenta: Boolean(u.isenta),
        observacoes: u.observacoes || '',
        origemProperties: Boolean(u.origemProperties)
    };
}

// ==================== GITHUB LATEST RELEASE (SEM RATE LIMIT 403) ====================
let cacheGithub = { versao: null, tag: null, checkedAt: 0, url: null };

function obterUltimaVersaoGithub(repo, force = false) {
    const agora = Date.now();
    if (!force && cacheGithub.versao && (agora - cacheGithub.checkedAt) < 60 * 1000) {
        return Promise.resolve(cacheGithub);
    }
    return new Promise((resolve) => {
        const req = https.request({
            hostname: 'github.com',
            path: `/${repo}/releases/latest`,
            method: 'HEAD',
            headers: { 'User-Agent': 'SistemaGerente-MotelInteligente' },
            timeout: 5000
        }, (res) => {
            const loc = res.headers.location || '';
            const m = loc.match(/\/releases\/tag\/([^/?#]+)/);
            if (m && m[1]) {
                const tag = decodeURIComponent(m[1]);
                const clean = tag.replace(/^v/i, '');
                cacheGithub = { versao: clean, tag, url: loc, checkedAt: Date.now() };
            }
            resolve(cacheGithub);
        });
        req.on('error', () => resolve(cacheGithub));
        req.on('timeout', () => { req.destroy(); resolve(cacheGithub); });
        req.end();
    });
}

function compararVersoes(atual, maisRecente) {
    if (!atual || !maisRecente) return null;
    const pa = String(atual).replace(/^v/i, '').split('.').map(n => parseInt(n, 10) || 0);
    const pb = String(maisRecente).replace(/^v/i, '').split('.').map(n => parseInt(n, 10) || 0);
    const len = Math.max(pa.length, pb.length);
    for (let i = 0; i < len; i++) {
        const a = pa[i] || 0;
        const b = pb[i] || 0;
        if (a < b) return -1;
        if (a > b) return 1;
    }
    return 0;
}

// ==================== CONEXÃO MYSQL REMOTA POR UNIDADE ====================
async function abrirConexaoUnidade(u) {
    return mysql.createConnection({
        host: u.host,
        port: Number(u.port) || 3306,
        user: u.user,
        password: u.password,
        database: u.database,
        connectTimeout: 5000,
        timezone: '-03:00'
    });
}

function calcularStatusMensalidade(referenteStr, isenta) {
    if (isenta) {
        return { status: 'ISENTA', label: 'Isenta / Própria', diasAtraso: 0, diasParaBloqueio: null, referenteFmt: 'Isenta' };
    }
    if (!referenteStr) {
        return { status: 'SEM_REGISTRO', label: 'Sem pagamentos', diasAtraso: 0, diasParaBloqueio: null, referenteFmt: 'Nenhum' };
    }

    const dRef = new Date(referenteStr);
    if (isNaN(dRef.getTime())) {
        return { status: 'SEM_REGISTRO', label: 'Data inválida', diasAtraso: 0, diasParaBloqueio: null, referenteFmt: String(referenteStr) };
    }

    const refAno = dRef.getFullYear();
    const refMes = dRef.getMonth();
    const referenteFmt = `${String(refMes + 1).padStart(2, '0')}/${refAno}`;

    const hoje = new Date();
    hoje.setHours(0, 0, 0, 0);
    const inicioMesAtual = new Date(hoje.getFullYear(), hoje.getMonth(), 1);
    const inicioRef = new Date(refAno, refMes, 1);

    if (refAno >= 2090) {
        return { status: 'ISENTA', label: 'Liberada (Isenta)', diasAtraso: 0, diasParaBloqueio: null, referenteFmt };
    }

    if (inicioRef >= inicioMesAtual) {
        return { status: 'EM_DIA', label: 'Em dia', diasAtraso: 0, diasParaBloqueio: 60, referenteFmt };
    }

    const vencimento = new Date(refAno, refMes + 1, 10);
    vencimento.setHours(0, 0, 0, 0);

    if (hoje <= vencimento) {
        return { status: 'PROXIMO', label: 'Vence dia 10', diasAtraso: 0, diasParaBloqueio: 60, referenteFmt };
    }

    const diasAtraso = Math.floor((hoje - vencimento) / 86400000);
    const diasParaBloqueio = Math.max(0, 60 - diasAtraso);

    if (diasAtraso >= 60) {
        return { status: 'BLOQUEADO', label: `Bloqueado (${diasAtraso}d)`, diasAtraso, diasParaBloqueio: 0, referenteFmt };
    }
    if (diasAtraso >= 45) {
        return { status: 'ALERTA', label: `Bloqueia em ${diasParaBloqueio}d`, diasAtraso, diasParaBloqueio, referenteFmt };
    }
    return { status: 'ATRASADO', label: `Atrasado (${diasAtraso}d)`, diasAtraso, diasParaBloqueio, referenteFmt };
}

async function consultarUnidadeCompleta(u, versaoGithub) {
    const t0 = Date.now();
    const base = {
        ...sanitizarUnidadePublica(u),
        dbOnline: false,
        latenciaMs: null,
        erro: null,
        appStatus: 'desconhecido',
        telemetria: null,
        desatualizado: false,
        mensalidade: calcularStatusMensalidade(null, u.isenta),
        ultimaMovimentacao: null,
        caixa: { aberto: false, id: null, abertura: null, entradas: 0, locacoes: 0 },
        quartos: { total: 0, ocupados: 0, livres: 0, limpeza: 0, manutencao: 0, reservados: 0 },
        faturamentoMes: 0,
        errosResumo: { abertos: 0, ultimas24h: 0, ultimoErroEm: null, ultimoErroMsg: null }
    };

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(u);
        base.dbOnline = true;
        base.latenciaMs = Date.now() - t0;

        // 1. Telemetria (v1.1.44+)
        try {
            const [telRows] = await conn.query('SELECT * FROM sistema_telemetria WHERE id = 1 LIMIT 1');
            if (telRows.length > 0) {
                const t = telRows[0];
                const hbTs = t.ultimo_heartbeat ? new Date(t.ultimo_heartbeat).getTime() : 0;
                const diffMin = hbTs ? Math.floor((Date.now() - hbTs) / 60000) : 99999;

                if (diffMin <= 8) base.appStatus = 'online';
                else if (diffMin <= 60) base.appStatus = 'ausente';
                else base.appStatus = 'offline';

                const cmp = compararVersoes(t.versao_app, versaoGithub);
                base.desatualizado = (cmp === -1);

                base.telemetria = {
                    versao: t.versao_app,
                    ultimaAtualizacao: t.ultima_atualizacao,
                    ultimoHeartbeat: t.ultimo_heartbeat,
                    minutosDesdeHeartbeat: hbTs ? diffMin : null,
                    ultimoBackup: t.ultimo_backup,
                    sincroniaOk: Boolean(t.sincronia_ok),
                    pendentesSincronia: Number(t.pendentes_sincronia) || 0,
                    usuarioLogado: t.usuario_logado,
                    maquina: t.maquina,
                    os: t.sistema_operacional,
                    javaVersao: t.java_versao,
                    uptimeInicio: t.uptime_inicio,
                    statusAtualizacao: t.status_atualizacao
                };
            } else {
                base.appStatus = 'sem_telemetria';
            }
        } catch (_) {
            base.appStatus = 'sem_telemetria';
        }

        // 2. Mensalidade (puxa valor real do banco seguindo a mesma regra do mensalidade.php)
        try {
            const [mFirst] = await conn.query(
                "SELECT valor FROM mensalidade WHERE status = 'approved' ORDER BY referente ASC LIMIT 1"
            );
            const [mRows] = await conn.query(
                "SELECT * FROM mensalidade WHERE status = 'approved' ORDER BY referente DESC LIMIT 1"
            );
            const [mCount] = await conn.query(
                "SELECT COUNT(*) AS total_pagas, COALESCE(SUM(valor), 0) AS soma_ano FROM mensalidade WHERE status = 'approved' AND YEAR(referente) = YEAR(CURDATE())"
            );

            let hasFiscal = false;
            try {
                const [fRows] = await conn.query("SELECT status_modulo_fiscal FROM configuracoes LIMIT 1");
                if (fRows.length > 0) {
                    const fVal = fRows[0].status_modulo_fiscal;
                    hasFiscal = (fVal == 1 || fVal === true || String(fVal).toLowerCase() === 'true');
                }
            } catch (_) {}

            const primeiro = mFirst[0] || null;
            const ultimo = mRows[0] || null;

            // Valor real contratado no banco = 1o pagamento aprovado + R$ 100 se módulo fiscal ativo
            let valorRealBanco = primeiro ? Number(primeiro.valor) : (ultimo ? Number(ultimo.valor) : 0);
            if (valorRealBanco > 0 && hasFiscal) {
                valorRealBanco += 100;
            }
            if (!u.valorMensalidade && valorRealBanco > 0) {
                base.valorMensalidade = valorRealBanco;
            }

            const calc = calcularStatusMensalidade(ultimo ? ultimo.referente : null, u.isenta);
            base.mensalidade = {
                ...calc,
                hasFiscal,
                valorRealBanco,
                ultimoValor: ultimo ? Number(ultimo.valor) : (base.valorMensalidade || 0),
                ultimoMetodo: ultimo ? ultimo.metodo : null,
                ultimaDataPagamento: ultimo ? (ultimo.data_pagamento || ultimo.created_at || null) : null,
                pagasNoAno: mCount[0] ? Number(mCount[0].total_pagas) : 0,
                somaAno: mCount[0] ? Number(mCount[0].soma_ano) : 0
            };
        } catch (_) {
            base.mensalidade = { ...calcularStatusMensalidade(null, u.isenta), erroTabela: true };
        }

        // 3. Última movimentação sincronizada
        try {
            const [actLoc] = await conn.query('SELECT MAX(horainicio) AS ult_loc FROM registralocado');
            const [actSt] = await conn.query('SELECT MAX(horastatus) AS ult_st FROM status');
            const d1 = actLoc[0]?.ult_loc ? new Date(actLoc[0].ult_loc) : null;
            const d2 = actSt[0]?.ult_st ? new Date(actSt[0].ult_st) : null;
            const maior = (d1 && d2) ? (d1 > d2 ? d1 : d2) : (d1 || d2);
            base.ultimaMovimentacao = maior ? maior.toISOString() : null;
        } catch (_) {}

        // 4. Quartos ao vivo
        try {
            const [stRows] = await conn.query('SELECT atualquarto, COUNT(*) AS qtd FROM status GROUP BY atualquarto');
            for (const r of stRows) {
                const qtd = Number(r.qtd) || 0;
                base.quartos.total += qtd;
                const s = String(r.atualquarto || '');
                if (s === 'livre') base.quartos.livres += qtd;
                else if (s === 'limpeza') base.quartos.limpeza += qtd;
                else if (s === 'manutencao') base.quartos.manutencao += qtd;
                else if (s === 'reservado') base.quartos.reservados += qtd;
                else if (s.startsWith('ocupado')) base.quartos.ocupados += qtd;
            }
        } catch (_) {}

        // 5. Caixa atual
        try {
            const [cxRows] = await conn.query('SELECT id, horaabre FROM caixa WHERE horafecha IS NULL ORDER BY id DESC LIMIT 1');
            if (cxRows.length > 0) {
                const cx = cxRows[0];
                const [locCx] = await conn.query(
                    'SELECT COUNT(*) AS qtd, COALESCE(SUM(pagodinheiro + pagopix + pagocartao), 0) AS soma FROM registralocado WHERE idcaixaatual = ?',
                    [cx.id]
                );
                let somaAv = 0;
                try {
                    const [avCx] = await conn.query(
                        "SELECT COALESCE(SUM(valortotal), 0) AS soma FROM vendas_avulsas WHERE idcaixa = ? AND COALESCE(tipo,'') != 'adiantamento'",
                        [cx.id]
                    );
                    somaAv = Number(avCx[0]?.soma) || 0;
                } catch (_) {}
                base.caixa = {
                    aberto: true,
                    id: cx.id,
                    abertura: cx.horaabre,
                    locacoes: Number(locCx[0]?.qtd) || 0,
                    entradas: (Number(locCx[0]?.soma) || 0) + somaAv
                };
            }
        } catch (_) {}

        // 6. Faturamento acumulado do mês atual
        try {
            const [mesRows] = await conn.query(`
                SELECT COALESCE(SUM(r.pagodinheiro + r.pagopix + r.pagocartao), 0) AS total
                FROM registralocado r
                INNER JOIN caixa c ON r.idcaixaatual = c.id
                WHERE YEAR(c.horaabre) = YEAR(CURDATE()) AND MONTH(c.horaabre) = MONTH(CURDATE())
            `);
            let avMes = 0;
            try {
                const [avRows] = await conn.query(`
                    SELECT COALESCE(SUM(va.valortotal), 0) AS total
                    FROM vendas_avulsas va
                    INNER JOIN caixa c ON va.idcaixa = c.id
                    WHERE YEAR(c.horaabre) = YEAR(CURDATE()) AND MONTH(c.horaabre) = MONTH(CURDATE())
                      AND COALESCE(va.tipo,'') != 'adiantamento'
                `);
                avMes = Number(avRows[0]?.total) || 0;
            } catch (_) {}
            base.faturamentoMes = (Number(mesRows[0]?.total) || 0) + avMes;
        } catch (_) {}

        // 7. Central de Erros (tabela sistema_erros criada pela v1.1.48+)
        try {
            const [errStats] = await conn.query(`
                SELECT
                    COALESCE(SUM(CASE WHEN resolvido = 0 THEN 1 ELSE 0 END), 0) AS abertos,
                    COALESCE(SUM(CASE WHEN resolvido = 0 AND ultima_ocorrencia >= DATE_SUB(NOW(), INTERVAL 24 HOUR) THEN 1 ELSE 0 END), 0) AS ultimas24h,
                    MAX(CASE WHEN resolvido = 0 THEN ultima_ocorrencia ELSE NULL END) AS ultimo_em
                FROM sistema_erros
            `);
            const abertos = Number(errStats[0]?.abertos) || 0;
            let ultimoMsg = null;
            if (abertos > 0) {
                const [ult] = await conn.query(
                    'SELECT mensagem FROM sistema_erros WHERE resolvido = 0 ORDER BY ultima_ocorrencia DESC LIMIT 1'
                );
                ultimoMsg = ult[0]?.mensagem || null;
            }
            base.errosResumo = {
                abertos,
                ultimas24h: Number(errStats[0]?.ultimas24h) || 0,
                ultimoErroEm: errStats[0]?.ultimo_em || null,
                ultimoErroMsg: ultimoMsg
            };
        } catch (_) {}

    } catch (err) {
        base.erro = err.message || 'Falha ao conectar no banco remoto';
        base.appStatus = 'offline';
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }

    return base;
}

// ==================== ENVIO DE COMANDO REMOTO (BANCO DE COMANDOS + MQTT) ====================
async function registrarNoBancoComandos(filial, comando) {
    const cmdCfg = obterConfigBancoComandos();
    if (!cmdCfg) return null;
    const slug = String(filial || '').trim().toLowerCase().replace(/[^a-z0-9_]/g, '');
    if (!slug) return null;
    const tabela = `comandos_${slug}`;
    let conn = null;
    try {
        conn = await mysql.createConnection({ ...cmdCfg, connectTimeout: 4000 });
        const [res] = await conn.query(
            `INSERT INTO ${tabela} (id_unidade, comando, executado, criado_em) VALUES (0, ?, 0, NOW())`,
            [comando]
        );
        return res.insertId || null;
    } catch (e) {
        console.warn(`Aviso: não foi possível gravar em ${tabela}:`, e.message);
        return null;
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
}

function publicarMqtt(filial, comando, idComando = null) {
    const cfg = lerConfig();
    return new Promise((resolve, reject) => {
        const opts = {
            clientId: 'SistemaGerente_' + Date.now(),
            connectTimeout: 5000,
            clean: true
        };
        if (cfg.mqttUser) {
            opts.username = cfg.mqttUser;
            opts.password = cfg.mqttPass || '';
        }

        const client = mqtt.connect(cfg.mqttUrl, opts);
        let finalizado = false;
        const timer = setTimeout(() => {
            if (!finalizado) {
                finalizado = true;
                try { client.end(true); } catch (_) {}
                reject(new Error('Timeout ao conectar no broker MQTT (' + cfg.mqttUrl + ')'));
            }
        }, 6000);

        client.on('connect', () => {
            const topico = `motel/${String(filial).trim().toLowerCase()}/comandos`;
            const payloadObj = idComando ? { id: idComando, comando } : { comando };
            client.publish(topico, JSON.stringify(payloadObj), { qos: 1 }, (err) => {
                clearTimeout(timer);
                finalizado = true;
                client.end();
                if (err) reject(err);
                else resolve({ topico, comando, idComando });
            });
        });

        client.on('error', (err) => {
            if (!finalizado) {
                clearTimeout(timer);
                finalizado = true;
                try { client.end(true); } catch (_) {}
                reject(err);
            }
        });
    });
}

async function despacharComandoRemoto(filial, comando) {
    const idCmd = await registrarNoBancoComandos(filial, comando);
    return publicarMqtt(filial, comando, idCmd);
}

// ==================== ROTAS API ====================

app.get('/api/dashboard', async (req, res) => {
    try {
        const cfg = lerConfig();
        const propsInfo = lerApplicationProperties();
        const unidades = lerUnidades();
        const force = req.query.force === '1' || req.query.force === 'true';
        const github = await obterUltimaVersaoGithub(cfg.githubRepo, force);

        const resultados = await Promise.all(
            unidades.map(u => consultarUnidadeCompleta(u, github.versao))
        );

        let mrrEsperado = 0;
        let emDiaCount = 0;
        let atrasadasCount = 0;
        let bloqueadasCount = 0;
        let onlineCount = 0;
        let desatualizadasCount = 0;
        let totalErrosAbertos = 0;
        let unidadesComErros = 0;

        for (const r of resultados) {
            if (!r.isenta && r.mensalidade?.status !== 'ISENTA') mrrEsperado += Number(r.valorMensalidade) || 0;
            if (r.appStatus === 'online') onlineCount++;
            if (r.desatualizado) desatualizadasCount++;
            const errAb = Number(r.errosResumo?.abertos) || 0;
            totalErrosAbertos += errAb;
            if (errAb > 0) unidadesComErros++;
            const st = r.mensalidade?.status;
            if (st === 'EM_DIA' || st === 'ISENTA' || st === 'PROXIMO') emDiaCount++;
            else if (st === 'BLOQUEADO') { bloqueadasCount++; atrasadasCount++; }
            else if (st === 'ATRASADO' || st === 'ALERTA') atrasadasCount++;
        }

        res.json({
            ok: true,
            atualizadoEm: new Date().toISOString(),
            github,
            propertiesCarregado: propsInfo.encontrado,
            propertiesCaminho: propsInfo.caminho,
            config: {
                mqttUrl: cfg.mqttUrl,
                githubRepo: cfg.githubRepo,
                siteBaseUrl: cfg.siteBaseUrl
            },
            resumo: {
                totalUnidades: resultados.length,
                online: onlineCount,
                desatualizadas: desatualizadasCount,
                mrrEsperado,
                emDia: emDiaCount,
                atrasadas: atrasadasCount,
                bloqueadas: bloqueadasCount,
                totalErrosAbertos,
                unidadesComErros
            },
            unidades: resultados
        });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    }
});

app.get('/api/config', (req, res) => {
    const cfg = lerConfig();
    const propsInfo = lerApplicationProperties();
    res.json({
        ok: true,
        propertiesCarregado: propsInfo.encontrado,
        propertiesCaminho: propsInfo.caminho,
        config: { ...cfg, mqttPass: cfg.mqttPass ? '********' : '' }
    });
});

app.post('/api/config', (req, res) => {
    const atual = lerConfig();
    const novo = {
        mqttUrl: (req.body.mqttUrl || atual.mqttUrl).trim(),
        mqttUser: (req.body.mqttUser ?? atual.mqttUser).trim(),
        mqttPass: (req.body.mqttPass && req.body.mqttPass !== '********') ? req.body.mqttPass : atual.mqttPass,
        githubRepo: (req.body.githubRepo || atual.githubRepo).trim(),
        siteBaseUrl: (req.body.siteBaseUrl || atual.siteBaseUrl).trim()
    };
    cacheGithub.checkedAt = 0;
    salvarConfig(novo);
    res.json({ ok: true });
});

app.get('/api/unidades', (req, res) => {
    res.json({ ok: true, unidades: lerUnidades().map(sanitizarUnidadePublica) });
});

app.post('/api/unidades/testar', async (req, res) => {
    const body = req.body || {};
    let password = body.password;
    if ((!password || password === '********') && body.id) {
        const existente = lerUnidades().find(u => u.id === body.id);
        if (existente) password = existente.password;
    }
    let conn = null;
    const t0 = Date.now();
    try {
        conn = await abrirConexaoUnidade({
            host: body.host,
            port: Number(body.port) || 3306,
            user: body.user,
            password,
            database: body.database
        });
        await conn.query('SELECT 1');
        res.json({ ok: true, latenciaMs: Date.now() - t0, mensagem: 'Conexão MySQL estabelecida com sucesso!' });
    } catch (e) {
        res.status(400).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

app.post('/api/unidades', (req, res) => {
    const b = req.body || {};
    if (!b.nome || !b.filial || !b.host || !b.user || !b.database) {
        return res.status(400).json({ ok: false, erro: 'Preencha nome, filial, host, usuário e banco.' });
    }
    const listaSalva = lerUnidadesSalvas();
    const id = String(b.id || b.filial).trim().toLowerCase().replace(/[^a-z0-9_-]/g, '');
    const idx = listaSalva.findIndex(u => u.id === id);
    const atualUnificada = lerUnidades().find(u => u.id === id);

    const registro = {
        id,
        nome: String(b.nome).trim(),
        filial: String(b.filial).trim().toLowerCase(),
        host: String(b.host).trim(),
        port: Number(b.port) || 3306,
        user: String(b.user).trim(),
        password: (b.password && b.password !== '********')
            ? b.password
            : (idx >= 0 ? (listaSalva[idx].password || '') : (atualUnificada?.origemProperties ? '' : '')),
        database: String(b.database).trim(),
        valorMensalidade: Number(b.valorMensalidade) || 0,
        isenta: Boolean(b.isenta),
        observacoes: String(b.observacoes || '').trim()
    };

    if (idx >= 0) listaSalva[idx] = registro;
    else listaSalva.push(registro);

    salvarUnidadesSalvas(listaSalva);
    res.json({ ok: true, unidade: sanitizarUnidadePublica(lerUnidades().find(u => u.id === id) || registro) });
});

app.delete('/api/unidades/:id', (req, res) => {
    const id = req.params.id;
    const doProps = obterUnidadesDoProperties().some(u => u.id === id);
    const listaSalva = lerUnidadesSalvas().filter(u => u.id !== id);
    if (doProps) {
        listaSalva.push({ id, ocultar: true });
    }
    salvarUnidadesSalvas(listaSalva);
    res.json({ ok: true });
});

// Ações Remotas (Fazer Att, Sincronizar Backup, Revalidar Licença)
app.post('/api/unidades/:id/acao', async (req, res) => {
    const acao = String(req.body?.acao || '').trim();
    const permitidas = ['atualizar_sistema', 'sincronizar_backup', 'revalidar_licenca'];
    if (!permitidas.includes(acao)) {
        return res.status(400).json({ ok: false, erro: 'Ação inválida.' });
    }
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    try {
        const info = await despacharComandoRemoto(unidade.filial, acao);
        res.json({ ok: true, mensagem: `Comando "${acao}" enviado para ${unidade.nome} (${info.topico}).` });
    } catch (e) {
        res.status(500).json({ ok: false, erro: 'Falha ao enviar via MQTT: ' + e.message });
    }
});

app.post('/api/unidades/atualizar-todas', async (req, res) => {
    const ids = Array.isArray(req.body?.ids) ? req.body.ids : [];
    const lista = lerUnidades().filter(u => ids.length === 0 || ids.includes(u.id));
    const resultados = [];
    for (const u of lista) {
        try {
            await despacharComandoRemoto(u.filial, 'atualizar_sistema');
            resultados.push({ id: u.id, nome: u.nome, ok: true });
        } catch (e) {
            resultados.push({ id: u.id, nome: u.nome, ok: false, erro: e.message });
        }
    }
    res.json({ ok: true, resultados });
});

// ==================== CONTROLE DE PAGAMENTOS ====================
app.get('/api/unidades/:id/pagamentos', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        const [rows] = await conn.query('SELECT * FROM mensalidade ORDER BY referente DESC, id DESC LIMIT 48');
        res.json({ ok: true, unidade: sanitizarUnidadePublica(unidade), pagamentos: rows });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

app.post('/api/unidades/:id/pagamentos', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    const { referente, valor, metodo } = req.body || {};
    if (!referente || !/^\d{4}-\d{2}-01$/.test(referente)) {
        return res.status(400).json({ ok: false, erro: 'Referência inválida (use YYYY-MM-01).' });
    }
    const valorNum = Number(valor) || 0;
    const metodoStr = String(metodo || 'manual').trim().slice(0, 40);
    const extRef = `GERENTE-${unidade.filial}-${Date.now()}`;

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        const [cols] = await conn.query('SHOW COLUMNS FROM mensalidade');
        const colMap = new Map(cols.map(c => [c.Field, c]));

        // Respeita ENUM da coluna `metodo` (ex: enum('pix','cartao'))
        let metodoFinal = metodoStr;
        const metodoCol = colMap.get('metodo');
        if (metodoCol && /^enum\(/i.test(metodoCol.Type)) {
            const permitidos = [...metodoCol.Type.matchAll(/'([^']*)'/g)].map(m => m[1]);
            if (!permitidos.includes(metodoFinal)) {
                const lower = metodoFinal.toLowerCase();
                if (lower.includes('cart') && permitidos.includes('cartao')) {
                    metodoFinal = 'cartao';
                } else if (permitidos.includes('pix')) {
                    metodoFinal = 'pix';
                } else {
                    metodoFinal = permitidos[0] || 'pix';
                }
            }
        }

        const tagMetodo = metodoStr.toUpperCase().replace(/[^A-Z0-9_]/g, '').slice(0, 20) || 'MANUAL';
        const extRefDetalhado = `GERENTE-${tagMetodo}-${unidade.filial}-${Date.now()}`.slice(0, 98);

        const fields = ['referente', 'valor', 'metodo', 'status'];
        const values = [referente, valorNum, metodoFinal, 'approved'];

        if (colMap.has('external_reference')) {
            fields.push('external_reference');
            values.push(extRefDetalhado);
        }
        if (colMap.has('transaction_id')) {
            fields.push('transaction_id');
            values.push('0');
        }
        if (colMap.has('data_pagamento')) {
            fields.push('data_pagamento');
            values.push(new Date());
        }

        const placeholders = fields.map(() => '?').join(', ');
        await conn.query(`INSERT INTO mensalidade (${fields.join(', ')}) VALUES (${placeholders})`, values);

        let mqttOk = false;
        try {
            await despacharComandoRemoto(unidade.filial, 'revalidar_licenca');
            mqttOk = true;
        } catch (_) {}

        res.json({
            ok: true,
            mqttRevalidado: mqttOk,
            mensagem: `Pagamento ref. ${referente.slice(5, 7)}/${referente.slice(0, 4)} aprovado com sucesso!`
        });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

app.delete('/api/unidades/:id/pagamentos/:pid', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        await conn.query('DELETE FROM mensalidade WHERE id = ?', [Number(req.params.pid)]);
        try { await despacharComandoRemoto(unidade.filial, 'revalidar_licenca'); } catch (_) {}
        res.json({ ok: true });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

// ==================== CENTRAL DE ERROS (sistema_erros) ====================
async function buscarErrosDaUnidade(unidade, incluirResolvidos = false, limit = 80) {
    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        const where = incluirResolvidos ? '' : 'WHERE resolvido = 0';
        const lim = Math.min(Math.max(Number(limit) || 80, 1), 200);
        const [rows] = await conn.query(
            `SELECT id, nivel, versao_app, usuario, maquina, classe_origem, mensagem, stacktrace,
                    ocorrencias, primeira_ocorrencia, ultima_ocorrencia, resolvido, resolvido_em
             FROM sistema_erros
             ${where}
             ORDER BY resolvido ASC, ultima_ocorrencia DESC
             LIMIT ?`,
            [lim]
        );
        return {
            ok: true,
            erros: rows.map(r => ({
                ...r,
                resolvido: Boolean(r.resolvido),
                unidadeId: unidade.id,
                unidadeNome: unidade.nome,
                filial: unidade.filial
            }))
        };
    } catch (e) {
        // Tabela ainda não existe na unidade (versão < 1.1.48 ou nenhum erro registrado)
        if (String(e.message || '').includes("doesn't exist") || e.errno === 1146) {
            return { ok: true, erros: [], tabelaAusente: true };
        }
        return { ok: false, erros: [], erro: e.message };
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
}

app.get('/api/erros', async (req, res) => {
    try {
        const incluirResolvidos = req.query.incluirResolvidos === '1' || req.query.incluirResolvidos === 'true';
        const filtroUnidade = String(req.query.unidade || '').trim();
        const unidades = lerUnidades().filter(u => !filtroUnidade || u.id === filtroUnidade);

        const resultados = await Promise.all(
            unidades.map(u => buscarErrosDaUnidade(u, incluirResolvidos, 100))
        );

        const todos = [];
        const falhasConexao = [];
        for (let i = 0; i < resultados.length; i++) {
            const r = resultados[i];
            if (r.ok) {
                todos.push(...r.erros);
            } else {
                falhasConexao.push({ unidade: unidades[i].nome, erro: r.erro });
            }
        }

        todos.sort((a, b) => {
            if (a.resolvido !== b.resolvido) return a.resolvido ? 1 : -1;
            return new Date(b.ultima_ocorrencia).getTime() - new Date(a.ultima_ocorrencia).getTime();
        });

        const totalAbertos = todos.filter(e => !e.resolvido).length;
        res.json({ ok: true, totalAbertos, erros: todos.slice(0, 200), falhasConexao });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    }
});

app.get('/api/unidades/:id/erros', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });
    const incluirResolvidos = req.query.incluirResolvidos === '1' || req.query.incluirResolvidos === 'true';
    const r = await buscarErrosDaUnidade(unidade, incluirResolvidos, 80);
    if (!r.ok) return res.status(500).json({ ok: false, erro: r.erro });
    res.json({ ok: true, erros: r.erros, tabelaAusente: Boolean(r.tabelaAusente) });
});

app.post('/api/unidades/:id/erros/:eid/resolver', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });
    const resolvido = req.body?.resolvido === false ? 0 : 1;

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        await conn.query(
            `UPDATE sistema_erros
             SET resolvido = ?, resolvido_em = ${resolvido ? 'NOW()' : 'NULL'}
             WHERE id = ?`,
            [resolvido, Number(req.params.eid)]
        );
        res.json({ ok: true, resolvido: Boolean(resolvido) });
    } catch (e) {
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

app.post('/api/unidades/:id/erros/resolver-todos', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        const [r] = await conn.query('UPDATE sistema_erros SET resolvido = 1, resolvido_em = NOW() WHERE resolvido = 0');
        res.json({ ok: true, afetados: r.affectedRows || 0 });
    } catch (e) {
        if (e.errno === 1146) return res.json({ ok: true, afetados: 0 });
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

app.delete('/api/unidades/:id/erros/limpar-resolvidos', async (req, res) => {
    const unidade = lerUnidades().find(u => u.id === req.params.id);
    if (!unidade) return res.status(404).json({ ok: false, erro: 'Unidade não encontrada.' });

    let conn = null;
    try {
        conn = await abrirConexaoUnidade(unidade);
        const [r] = await conn.query('DELETE FROM sistema_erros WHERE resolvido = 1');
        res.json({ ok: true, removidos: r.affectedRows || 0 });
    } catch (e) {
        if (e.errno === 1146) return res.json({ ok: true, removidos: 0 });
        res.status(500).json({ ok: false, erro: e.message });
    } finally {
        if (conn) try { await conn.end(); } catch (_) {}
    }
});

function startServer(port = PORT) {
    return new Promise((resolve, reject) => {
        const server = app.listen(port, HOST, () => {
            const addr = server.address();
            const p = lerApplicationProperties();
            console.log(`==================================================`);
            console.log(`  Sistema Gerente - Motel Inteligente (NOC)`);
            console.log(`  Rodando em: http://${HOST}:${addr.port}`);
            console.log(`  Properties: ${p.encontrado ? p.caminho : 'não encontrado'}`);
            console.log(`  Unidades detectadas: ${lerUnidades().map(u => u.nome).join(', ') || 'nenhuma'}`);
            console.log(`==================================================`);
            resolve({ server, port: addr.port, url: `http://${HOST}:${addr.port}` });
        });
        server.on('error', reject);
    });
}

if (require.main === module) {
    startServer(PORT).catch((err) => {
        console.error('Erro ao iniciar servidor:', err);
        process.exit(1);
    });
}

module.exports = { app, startServer };
