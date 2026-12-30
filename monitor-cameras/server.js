const http = require('http');
const net = require('net');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { execSync, spawn } = require('child_process');

const HOST = '127.0.0.1';
const PORT = Number(process.env.PORT) || 4050;

const BASE_DIR = __dirname;
const PUBLIC_DIR = path.join(BASE_DIR, 'public');
const DATA_DIR = path.join(BASE_DIR, 'data');
const VIDEOS_DIR = path.join(DATA_DIR, 'videos');
const TMP_DIR = path.join(DATA_DIR, 'tmp');
const CONFIG_FILE = path.join(DATA_DIR, 'config.json');
const RELATORIOS_FILE = path.join(DATA_DIR, 'relatorios.json');

const PROPS_PATHS = [
    path.join(os.homedir(), 'Documents', 'logs', 'application.properties'),
    path.join(os.homedir(), 'Documentos', 'logs', 'application.properties')
];

for (const dir of [DATA_DIR, VIDEOS_DIR, TMP_DIR]) {
    if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
}

// ==================== DETECÇÃO AUTOMÁTICA DO FFMPEG ====================
function encontrarFfmpeg() {
    try {
        const out = execSync('where ffmpeg', { encoding: 'utf8', timeout: 3000 }).trim().split(/\r?\n/)[0];
        if (out && fs.existsSync(out.trim())) return out.trim();
    } catch (_) {}
    const candidatos = [
        path.join(BASE_DIR, 'bin', 'ffmpeg.exe'),
        'C:\\ffmpeg\\bin\\ffmpeg.exe',
        'C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe'
    ];
    for (const c of candidatos) {
        if (fs.existsSync(c)) return c;
    }
    try {
        const wingetDir = path.join(os.homedir(), 'AppData', 'Local', 'Microsoft', 'WinGet', 'Packages');
        if (fs.existsSync(wingetDir)) {
            for (const entry of fs.readdirSync(wingetDir)) {
                if (!/ffmpeg/i.test(entry)) continue;
                const pkgPath = path.join(wingetDir, entry);
                for (const sub of fs.readdirSync(pkgPath)) {
                    const candidate = path.join(pkgPath, sub, 'bin', 'ffmpeg.exe');
                    if (fs.existsSync(candidate)) return candidate;
                }
            }
        }
    } catch (_) {}
    return 'ffmpeg';
}

const FFMPEG_BIN = encontrarFfmpeg();

function lerGeminiKeyProperties() {
    for (const p of PROPS_PATHS) {
        try {
            if (!fs.existsSync(p)) continue;
            const raw = fs.readFileSync(p, 'utf8');
            for (const line of raw.split(/\r?\n/)) {
                const t = line.trim();
                if (!t || t.startsWith('#') || t.startsWith('!')) continue;
                const eq = t.indexOf('=');
                if (eq > 0 && t.slice(0, eq).trim() === 'GEMINI_API_KEY') {
                    const val = t.slice(eq + 1).trim();
                    if (val) return val;
                }
            }
        } catch (_) {}
    }
    return process.env.GEMINI_API_KEY || '';
}

// ==================== CONFIGURAÇÃO LOCAL ====================
const DEFAULT_CONFIG = {
    dvr: {
        ip: '192.168.0.110',
        portaHttp: 80,
        portaTcp: 37777,
        portaRtsp: 554,
        usuario: 'admin',
        senha: '',
        serial: 'djw0000423026',
        autoDescobrirIp: true
    },
    canais: [5],
    nomesCanais: { '5': 'Recepção / Caixa / Freezer' },
    janelasTurno: [
        { id: 'manha', nome: 'Troca Manhã', inicio: '06:00', fim: '06:30', ativo: true },
        { id: 'noite', nome: 'Troca Noite', inicio: '18:00', fim: '18:30', ativo: true }
    ],
    video: {
        subtype: 0,
        fps: 2,               // 2 FPS: excelente nitidez p/ contar bebidas no freezer com arquivo ~8x menor
        largura: 960,
        altura: 540,
        gravarAudio: false,
        somenteMovimento: true
    },
    retencaoDias: 10,
    modeloGemini: 'gemini-2.5-flash',
    geminiApiKeyCustom: ''
};

function lerConfig() {
    try {
        if (fs.existsSync(CONFIG_FILE)) {
            const saved = JSON.parse(fs.readFileSync(CONFIG_FILE, 'utf8'));
            return {
                ...DEFAULT_CONFIG,
                ...saved,
                dvr: { ...DEFAULT_CONFIG.dvr, ...(saved.dvr || {}) },
                video: { ...DEFAULT_CONFIG.video, ...(saved.video || {}) },
                nomesCanais: { ...DEFAULT_CONFIG.nomesCanais, ...(saved.nomesCanais || {}) },
                janelasTurno: Array.isArray(saved.janelasTurno) && saved.janelasTurno.length
                    ? saved.janelasTurno
                    : DEFAULT_CONFIG.janelasTurno,
                canais: Array.isArray(saved.canais) && saved.canais.length
                    ? saved.canais.map(Number).filter(n => n >= 1 && n <= 32)
                    : [5]
            };
        }
    } catch (e) {
        console.error('[CONFIG] Erro ao ler config.json:', e.message);
    }
    return JSON.parse(JSON.stringify(DEFAULT_CONFIG));
}

function salvarConfig(cfg) {
    fs.writeFileSync(CONFIG_FILE, JSON.stringify(cfg, null, 2), 'utf8');
    return cfg;
}

function obterGeminiKey(cfg) {
    return (cfg.geminiApiKeyCustom && cfg.geminiApiKeyCustom.trim())
        ? cfg.geminiApiKeyCustom.trim()
        : lerGeminiKeyProperties();
}

function lerRelatorios() {
    try {
        if (fs.existsSync(RELATORIOS_FILE)) {
            const arr = JSON.parse(fs.readFileSync(RELATORIOS_FILE, 'utf8'));
            return Array.isArray(arr) ? arr : [];
        }
    } catch (_) {}
    return [];
}

function salvarRelatorios(lista) {
    fs.writeFileSync(RELATORIOS_FILE, JSON.stringify(lista.slice(0, 150), null, 2), 'utf8');
}

// ==================== CLIENTE HTTP DIGEST NATIVO INTELBRAS ====================
function md5(str) { return crypto.createHash('md5').update(str).digest('hex'); }

function parseDigestHeader(header) {
    const out = {};
    const regex = /([a-zA-Z0-9_]+)=(?:"([^"]+)"|([^,\s]+))/g;
    let m;
    while ((m = regex.exec(header)) !== null) {
        out[m[1]] = m[2] !== undefined ? m[2] : m[3];
    }
    return out;
}

function httpGetBuffer(host, port, reqPath, headers = {}, timeoutMs = 15000) {
    return new Promise((resolve, reject) => {
        const req = http.request({ host, port: Number(port) || 80, path: reqPath, method: 'GET', headers, timeout: timeoutMs }, (res) => {
            const chunks = [];
            res.on('data', c => chunks.push(c));
            res.on('end', () => resolve({ statusCode: res.statusCode, headers: res.headers, body: Buffer.concat(chunks) }));
        });
        req.on('error', reject);
        req.on('timeout', () => req.destroy(new Error('Timeout conectando ao DVR (' + host + ':' + port + ')')));
        req.end();
    });
}

function httpDownloadToFile(host, port, reqPath, destAbs, headers = {}, timeoutMs = 60000) {
    return new Promise((resolve, reject) => {
        const req = http.request({ host, port: Number(port) || 80, path: reqPath, method: 'GET', headers, timeout: timeoutMs }, (res) => {
            if (res.statusCode !== 200) {
                const chunks = [];
                res.on('data', c => chunks.push(c));
                res.on('end', () => resolve({ statusCode: res.statusCode, headers: res.headers, bytes: 0 }));
                return;
            }
            const ws = fs.createWriteStream(destAbs);
            let bytes = 0;
            res.on('data', c => { bytes += c.length; });
            res.pipe(ws);
            ws.on('finish', () => resolve({ statusCode: 200, headers: res.headers, bytes }));
            ws.on('error', reject);
        });
        req.on('error', reject);
        req.on('timeout', () => req.destroy(new Error('Timeout baixando arquivo do DVR')));
        req.end();
    });
}

function montarAuthHeader(wwwAuth, dvr, reqPath) {
    if (/^Digest\s+/i.test(wwwAuth)) {
        const params = parseDigestHeader(wwwAuth);
        const realm = params.realm || '';
        const nonce = params.nonce || '';
        const qop = params.qop ? params.qop.split(',')[0].trim() : '';
        const opaque = params.opaque || '';
        const nc = '00000001';
        const cnonce = crypto.randomBytes(8).toString('hex');
        const ha1 = md5(`${dvr.usuario}:${realm}:${dvr.senha}`);
        const ha2 = md5(`GET:${reqPath}`);
        const response = qop ? md5(`${ha1}:${nonce}:${nc}:${cnonce}:${qop}:${ha2}`) : md5(`${ha1}:${nonce}:${ha2}`);
        let h = `Digest username="${dvr.usuario}", realm="${realm}", nonce="${nonce}", uri="${reqPath}", response="${response}"`;
        if (qop) h += `, qop=${qop}, nc=${nc}, cnonce="${cnonce}"`;
        if (opaque) h += `, opaque="${opaque}"`;
        return h;
    }
    return `Basic ${Buffer.from(`${dvr.usuario}:${dvr.senha}`).toString('base64')}`;
}

async function dvrRequestDigest(dvr, reqPath, timeoutMs = 15000) {
    const first = await httpGetBuffer(dvr.ip, dvr.portaHttp, reqPath, {}, timeoutMs);
    if (first.statusCode === 200) return first;
    if (first.statusCode !== 401 || !first.headers['www-authenticate']) {
        throw new Error(`DVR retornou HTTP ${first.statusCode}`);
    }
    const authHeader = montarAuthHeader(String(first.headers['www-authenticate']), dvr, reqPath);
    const second = await httpGetBuffer(dvr.ip, dvr.portaHttp, reqPath, { Authorization: authHeader }, timeoutMs);
    if (second.statusCode !== 200) throw new Error(`Autenticação DVR falhou (HTTP ${second.statusCode})`);
    return second;
}

async function dvrRequestDigestRaw(dvr, reqPath, timeoutMs = 15000) {
    const first = await httpGetBuffer(dvr.ip, dvr.portaHttp, reqPath, {}, timeoutMs);
    if (first.statusCode !== 401 || !first.headers['www-authenticate']) {
        return first;
    }
    const authHeader = montarAuthHeader(String(first.headers['www-authenticate']), dvr, reqPath);
    return httpGetBuffer(dvr.ip, dvr.portaHttp, reqPath, { Authorization: authHeader }, timeoutMs);
}

async function dvrDownloadDigest(dvr, reqPath, destAbs, timeoutMs = 90000) {
    const first = await httpGetBuffer(dvr.ip, dvr.portaHttp, reqPath, {}, 8000);
    if (first.statusCode === 200) {
        fs.writeFileSync(destAbs, first.body);
        return first.body.length;
    }
    if (first.statusCode !== 401 || !first.headers['www-authenticate']) {
        throw new Error(`DVR retornou HTTP ${first.statusCode} ao baixar clipe`);
    }
    const authHeader = montarAuthHeader(String(first.headers['www-authenticate']), dvr, reqPath);
    const dl = await httpDownloadToFile(dvr.ip, dvr.portaHttp, reqPath, destAbs, { Authorization: authHeader }, timeoutMs);
    if (dl.statusCode !== 200 || dl.bytes < 1000) {
        throw new Error(`Falha ao baixar arquivo do DVR (HTTP ${dl.statusCode}, ${dl.bytes} bytes)`);
    }
    return dl.bytes;
}

function testarPortaTcp(ip, porta, timeoutMs = 400) {
    return new Promise((resolve) => {
        const sock = new net.Socket();
        let done = false;
        const finish = (ok) => { if (!done) { done = true; try { sock.destroy(); } catch (_) {} resolve(ok); } };
        sock.setTimeout(timeoutMs);
        sock.once('connect', () => finish(true));
        sock.once('timeout', () => finish(false));
        sock.once('error', () => finish(false));
        sock.connect(porta, ip);
    });
}

async function redescobrirIpDvr(cfg) {
    if (!cfg.dvr.autoDescobrirIp) return null;
    try {
        const out = execSync('arp -a', { encoding: 'utf8', timeout: 4000 });
        const matches = [...out.matchAll(/\b(192\.168\.\d+\.\d+|10\.\d+\.\d+\.\d+)\b/g)].map(m => m[1]);
        const unicos = [...new Set(matches)].filter(ip => !ip.endsWith('.255') && !ip.endsWith('.1') && ip !== cfg.dvr.ip);
        for (const ip of unicos) {
            if (!(await testarPortaTcp(ip, cfg.dvr.portaTcp || 37777, 350))) continue;
            if (await testarPortaTcp(ip, cfg.dvr.portaHttp || 80, 350)) {
                console.log(`[DVR] Novo IP descoberto automaticamente: ${ip}`);
                cfg.dvr.ip = ip;
                salvarConfig(cfg);
                return ip;
            }
        }
    } catch (_) {}
    return null;
}

async function garantirDvrOnline() {
    let cfg = lerConfig();
    const ok = await testarPortaTcp(cfg.dvr.ip, cfg.dvr.portaHttp || 80, 1200);
    if (!ok) {
        await redescobrirIpDvr(cfg);
        cfg = lerConfig();
    }
    return cfg;
}

async function capturarSnapshotCanal(canal) {
    const cfg = await garantirDvrOnline();
    const reqPath = `/cgi-bin/snapshot.cgi?channel=${Number(canal) || 5}`;
    return (await dvrRequestDigest(cfg.dvr, reqPath, 5000)).body;
}

// ==================== ACESSOS, SESSÕES ATIVAS & USUÁRIOS DO DVR ====================
function classificarOrigemIp(ipAddr) {
    const ip = String(ipAddr || '').trim();
    if (!ip) return 'Desconhecido';
    if (ip === 'Local') return 'Monitor Local do DVR';
    if (ip === '127.0.0.1') return 'ISIC Lite / Intelbras Cloud (4G/Externo)';
    if (ip.startsWith('192.168.') || ip.startsWith('10.') || ip.startsWith('172.')) {
        return `Rede Local / Wi-Fi (${ip})`;
    }
    return `Acesso Externo (${ip})`;
}

async function dvrListarSessoesAtivas(cfg) {
    const res = await dvrRequestDigest(cfg.dvr, '/cgi-bin/userManager.cgi?action=getActiveUserInfoAll', 8000);
    const mapa = {};
    for (const line of res.body.toString('utf8').split(/\r?\n/)) {
        const m = line.match(/^users\[(\d+)\]\.([^=]+)=(.*)$/);
        if (m) {
            mapa[m[1]] = mapa[m[1]] || {};
            mapa[m[1]][m[2].trim()] = m[3].trim();
        }
    }
    return Object.values(mapa).map(u => ({
        id: u.Id || '',
        nome: u.Name || '',
        grupo: u.Group || '',
        tipoCliente: u.ClientType || '',
        ip: u.ClientAddress || '',
        origem: classificarOrigemIp(u.ClientAddress),
        loginEm: u.LoginTime || '',
        sessoes: Number(u.SessionNum) || 1
    }));
}

async function dvrListarGrupos(cfg) {
    const res = await dvrRequestDigest(cfg.dvr, '/cgi-bin/userManager.cgi?action=getGroupInfoAll', 8000);
    const grupos = {};
    for (const line of res.body.toString('utf8').split(/\r?\n/)) {
        const mAuth = line.match(/^group\[(\d+)\]\.AuthorityList\[\d+\]=(.*)$/);
        if (mAuth) {
            grupos[mAuth[1]] = grupos[mAuth[1]] || { authorities: [] };
            grupos[mAuth[1]].authorities.push(mAuth[2].trim());
            continue;
        }
        const m = line.match(/^group\[(\d+)\]\.(Name|Memo|Id)=(.*)$/);
        if (m) {
            grupos[m[1]] = grupos[m[1]] || { authorities: [] };
            grupos[m[1]][m[2]] = m[3].trim();
        }
    }
    return Object.values(grupos);
}

async function dvrListarUsuarios(cfg) {
    const res = await dvrRequestDigest(cfg.dvr, '/cgi-bin/userManager.cgi?action=getUserInfoAll', 8000);
    const mapa = {};
    for (const line of res.body.toString('utf8').split(/\r?\n/)) {
        const mAuth = line.match(/^users\[(\d+)\]\.AuthorityList\[\d+\]=(.*)$/);
        if (mAuth) {
            mapa[mAuth[1]] = mapa[mAuth[1]] || { authorities: [] };
            mapa[mAuth[1]].authorities.push(mAuth[2].trim());
            continue;
        }
        const m = line.match(/^users\[(\d+)\]\.(Name|Group|Sharable|Memo|Reserved|PasswordModifiedTime|Id|Type)=(.*)$/);
        if (m) {
            mapa[m[1]] = mapa[m[1]] || { authorities: [] };
            mapa[m[1]][m[2]] = m[3].trim();
        }
    }
    return Object.values(mapa).map(u => {
        const auths = u.authorities || [];
        const canaisMonitor = auths
            .map(a => { const mm = a.match(/^Monitor_(\d+)$/); return mm ? Number(mm[1]) : null; })
            .filter(Boolean)
            .sort((a, b) => a - b);
        const podeReplay = auths.some(a => /^Replay_\d+$/.test(a));
        return {
            id: u.Id || '',
            nome: u.Name || '',
            grupo: u.Group || 'user',
            sharable: String(u.Sharable).toLowerCase() === 'true',
            memo: u.Memo || '',
            reserved: String(u.Reserved).toLowerCase() === 'true',
            senhaAlteradaEm: u.PasswordModifiedTime || '',
            canaisMonitor,
            podeReplay,
            authorities: auths
        };
    });
}

async function dvrListarLogsAcesso(cfg, dias = 15) {
    const dMax = Math.min(Math.max(Number(dias) || 15, 1), 60);
    const agora = new Date();
    const inicio = new Date(Date.now() - dMax * 86400000);
    const fmt = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}%20${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}:${String(d.getSeconds()).padStart(2, '0')}`;

    const sf = await dvrRequestDigest(cfg.dvr, `/cgi-bin/log.cgi?action=startFind&condition.StartTime=${fmt(inicio)}&condition.EndTime=${fmt(agora)}&condition.Type=Account`, 10000);
    const tok = (sf.body.toString('utf8').match(/token=(\d+)/) || [])[1];
    const todos = [];

    if (tok) {
        try {
            for (let p = 0; p < 8; p++) {
                const df = await dvrRequestDigest(cfg.dvr, `/cgi-bin/log.cgi?action=doFind&token=${tok}&count=100`, 10000);
                const txt = df.body.toString('utf8');
                const found = Number((txt.match(/found=(\d+)/) || [])[1] || 0);
                if (!found) break;
                const entries = {};
                let curIdx = null;
                let curKey = null;
                for (const l of txt.split(/\r?\n/)) {
                    const m = l.match(/^items\[(\d+)\]\.(\w+)=(.*)$/);
                    if (m) {
                        curIdx = m[1];
                        curKey = m[2];
                        entries[curIdx] = entries[curIdx] || {};
                        entries[curIdx][curKey] = m[3];
                    } else if (curIdx && curKey === 'Detail') {
                        entries[curIdx].Detail += '\n' + l;
                    }
                }
                for (const e of Object.values(entries)) todos.push(e);
                if (found < 100) break;
            }
        } finally {
            await dvrRequestDigest(cfg.dvr, `/cgi-bin/log.cgi?action=stopFind&token=${tok}`, 5000).catch(() => {});
        }
    }

    const porChave = {};
    const eventos = [];
    for (const it of todos) {
        const ipM = String(it.Detail || '').match(/IP:\s*([^\s\r\n]+)/i);
        const ip = ipM ? ipM[1].trim() : 'Local';
        const usr = String(it.User || '?').trim();
        const tipo = String(it.Type || '').trim();
        const tempo = String(it.Time || '').trim();

        eventos.push({ tempo, tipo, usuario: usr, ip, origem: classificarOrigemIp(ip) });

        if (/Logado|Login/i.test(tipo)) {
            const k = `${ip}|${usr}`;
            if (!porChave[k]) {
                porChave[k] = { ip, origem: classificarOrigemIp(ip), usuario: usr, qtdLogins: 0, primeiro: tempo, ultimo: tempo };
            }
            porChave[k].qtdLogins++;
            porChave[k].ultimo = tempo;
        }
    }

    const resumo = Object.values(porChave).sort((a, b) => b.qtdLogins - a.qtdLogins);
    return {
        dias: dMax,
        totalEventos: todos.length,
        resumo,
        eventos: eventos.reverse().slice(0, 50)
    };
}

async function montarListaAutoridades(cfg, grupo, canais, podeReplay) {
    if (grupo === 'admin') {
        try {
            const grupos = await dvrListarGrupos(cfg);
            const gAdm = grupos.find(g => String(g.Name).toLowerCase() === 'admin');
            if (gAdm && gAdm.authorities.length) return gAdm.authorities;
        } catch (_) {}
        const fallback = [
            'AuthUserMag', 'AuthSysCfg', 'AuthSysInfo', 'AuthManuCtr', 'AuthBackup',
            'AuthStoreCfg', 'AuthEventCfg', 'AuthNetCfg', 'AuthRmtDevice', 'AuthSecurity', 'AuthMaintence'
        ];
        for (let i = 1; i <= 16; i++) fallback.push(`Monitor_${String(i).padStart(2, '0')}`);
        for (let i = 1; i <= 16; i++) fallback.push(`Replay_${String(i).padStart(2, '0')}`);
        return fallback;
    }

    const listaCanais = Array.isArray(canais) && canais.length
        ? [...new Set(canais.map(Number).filter(n => n >= 1 && n <= 16))].sort((a, b) => a - b)
        : [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16];
    const auths = [];
    for (const c of listaCanais) auths.push(`Monitor_${String(c).padStart(2, '0')}`);
    if (podeReplay) {
        for (const c of listaCanais) auths.push(`Replay_${String(c).padStart(2, '0')}`);
    }
    return auths;
}

function verificarRespostaDvrOk(res, acaoLabel) {
    const bodyTxt = res.body.toString('utf8').trim();
    if (res.statusCode === 200 && /^OK\b/i.test(bodyTxt)) return true;
    throw new Error(`${acaoLabel} recusado pelo DVR (HTTP ${res.statusCode}${bodyTxt ? ': ' + bodyTxt : ''})`);
}

async function dvrCriarUsuario(cfg, dados) {
    const name = String(dados.nome || '').trim();
    const password = String(dados.senha || '');
    const group = dados.grupo === 'admin' ? 'admin' : 'user';
    const sharable = Boolean(dados.sharable);
    const memo = String(dados.memo || '').trim().slice(0, 60);

    if (!/^[a-zA-Z0-9._-]{2,31}$/.test(name)) {
        throw new Error('Nome de usuário inválido (use 2 a 31 letras/números, sem espaços).');
    }
    if (password.length < 6 || password.length > 32) {
        throw new Error('A senha deve ter entre 6 e 32 caracteres (recomendado 8+ com letras e números).');
    }

    const auths = await montarListaAutoridades(cfg, group, dados.canais, Boolean(dados.podeReplay));
    const params = [
        `action=addUser`,
        `user.Name=${encodeURIComponent(name)}`,
        `user.Password=${encodeURIComponent(password)}`,
        `user.Group=${encodeURIComponent(group)}`,
        `user.Sharable=${sharable ? 'true' : 'false'}`,
        `user.Memo=${encodeURIComponent(memo)}`,
        ...auths.map((a, idx) => `user.AuthorityList[${idx}]=${encodeURIComponent(a)}`)
    ];
    const res = await dvrRequestDigestRaw(cfg.dvr, `/cgi-bin/userManager.cgi?${params.join('&')}`, 10000);
    verificarRespostaDvrOk(res, 'Criar usuário');
    return true;
}

async function dvrModificarUsuario(cfg, dados) {
    const name = String(dados.nome || '').trim();
    if (!name) throw new Error('Informe o usuário a editar.');
    const ehAdminPrincipal = name.toLowerCase() === 'admin';
    const group = ehAdminPrincipal ? 'admin' : (dados.grupo === 'admin' ? 'admin' : 'user');
    const sharable = Boolean(dados.sharable);
    const memo = String(dados.memo || '').trim().slice(0, 60);

    const auths = await montarListaAutoridades(cfg, group, dados.canais, Boolean(dados.podeReplay));
    const params = [
        `action=modifyUser`,
        `name=${encodeURIComponent(name)}`,
        `user.Name=${encodeURIComponent(name)}`,
        `user.Group=${encodeURIComponent(group)}`,
        `user.Sharable=${sharable ? 'true' : 'false'}`,
        `user.Memo=${encodeURIComponent(memo)}`,
        ...auths.map((a, idx) => `user.AuthorityList[${idx}]=${encodeURIComponent(a)}`)
    ];
    const res = await dvrRequestDigestRaw(cfg.dvr, `/cgi-bin/userManager.cgi?${params.join('&')}`, 10000);
    verificarRespostaDvrOk(res, 'Atualizar usuário');
    return true;
}

async function dvrTrocarSenha(cfg, { nome, novaSenha, senhaAtual }) {
    const name = String(nome || '').trim();
    const pwd = String(novaSenha || '');
    const pwdOld = String(senhaAtual || cfg.dvr.senha || '');
    if (!name) throw new Error('Informe o nome do usuário.');
    if (pwd.length < 6 || pwd.length > 32) {
        throw new Error('A nova senha deve ter entre 6 e 32 caracteres (recomendado 8+ com letras e números).');
    }

    const reqPath = `/cgi-bin/userManager.cgi?action=modifyPassword&name=${encodeURIComponent(name)}&pwd=${encodeURIComponent(pwd)}&pwdOld=${encodeURIComponent(pwdOld)}`;
    const res = await dvrRequestDigestRaw(cfg.dvr, reqPath, 10000);
    verificarRespostaDvrOk(res, 'Alterar senha');

    // Se alterou a senha da conta usada por este monitor, atualiza config.json automaticamente!
    if (name.toLowerCase() === String(cfg.dvr.usuario || '').toLowerCase()) {
        const atual = lerConfig();
        atual.dvr.senha = pwd;
        salvarConfig(atual);
        return { configAtualizado: true };
    }
    return { configAtualizado: false };
}

async function dvrExcluirUsuario(cfg, nome) {
    const name = String(nome || '').trim();
    if (!name) throw new Error('Informe o usuário para excluir.');
    if (name.toLowerCase() === 'admin' || name.toLowerCase() === String(cfg.dvr.usuario || '').toLowerCase()) {
        throw new Error('Por segurança, não é permitido excluir a conta administradora ativa.');
    }
    const res = await dvrRequestDigestRaw(cfg.dvr, `/cgi-bin/userManager.cgi?action=deleteUser&name=${encodeURIComponent(name)}`, 10000);
    verificarRespostaDvrOk(res, 'Excluir usuário');
    return true;
}

// ==================== BUSCA DE GRAVAÇÕES COM MOVIMENTO NO HD DO DVR ====================
function parseDvrDateTime(str) {
    const m = String(str || '').match(/(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})/);
    if (!m) return null;
    return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]));
}

function parseMediaFileItems(txt) {
    const map = new Map();
    for (const line of String(txt || '').split(/\r?\n/)) {
        const m = line.match(/^items\[(\d+)\]\.([^=]+)=(.*)$/);
        if (!m) continue;
        const idx = Number(m[1]);
        const key = m[2].trim();
        const val = m[3].trim();
        if (!map.has(idx)) map.set(idx, { events: [], flags: [] });
        const obj = map.get(idx);
        if (key === 'StartTime') obj.startTime = val;
        else if (key === 'EndTime') obj.endTime = val;
        else if (key === 'FilePath') obj.filePath = val;
        else if (key === 'Length') obj.length = Number(val) || 0;
        else if (key === 'Type') obj.type = val;
        else if (key === 'VideoStream') obj.videoStream = val;
        else if (key.startsWith('Events[')) obj.events.push(val);
        else if (key.startsWith('Flags[')) obj.flags.push(val);
    }
    return [...map.entries()].sort((a, b) => a[0] - b[0]).map(([, v]) => {
        const dIni = parseDvrDateTime(v.startTime);
        const dFim = parseDvrDateTime(v.endTime);
        const durSeg = (dIni && dFim) ? Math.max(1, Math.round((dFim - dIni) / 1000)) : 0;
        const temMovimento = v.events.some(e => /motion/i.test(e)) || /\[M\]/.test(v.filePath || '');
        return { ...v, durSeg, temMovimento };
    });
}

async function buscarClipesDvr(cfg, canal, startStr, endStr, somenteMovimento = true) {
    const createRes = await dvrRequestDigest(cfg.dvr, '/cgi-bin/mediaFileFind.cgi?action=factory.create', 8000);
    const mId = createRes.body.toString('utf8').match(/result=(\d+)/);
    if (!mId) throw new Error('DVR não retornou ID de busca (mediaFileFind).');
    const oid = mId[1];

    try {
        const encIni = encodeURIComponent(startStr);
        const encFim = encodeURIComponent(endStr);
        // Intelbras mediaFileFind aceita condition.Channel (1-based)
        const findPath = `/cgi-bin/mediaFileFind.cgi?action=findFile&object=${oid}&condition.Channel=${Number(canal)}&condition.StartTime=${encIni}&condition.EndTime=${encFim}`;
        await dvrRequestDigest(cfg.dvr, findPath, 10000);

        const todos = [];
        for (let page = 0; page < 10; page++) {
            const nextRes = await dvrRequestDigest(
                cfg.dvr,
                `/cgi-bin/mediaFileFind.cgi?action=findNextFile&object=${oid}&count=64`,
                10000
            );
            const txt = nextRes.body.toString('utf8');
            const foundMatch = txt.match(/found=(\d+)/);
            const found = foundMatch ? Number(foundMatch[1]) : 0;
            if (found <= 0) break;
            const itens = parseMediaFileItems(txt);
            todos.push(...itens);
            if (found < 64) break;
        }

        // Filtra apenas clipes de vídeo (.dav) e opcionalmente somente os com detecção de movimento
        const soVideo = todos.filter(it => it.filePath && it.type === 'dav');
        const filtrados = somenteMovimento
            ? (soVideo.some(c => c.temMovimento) ? soVideo.filter(c => c.temMovimento) : soVideo)
            : soVideo;

        // Ordena cronologicamente
        filtrados.sort((a, b) => String(a.startTime).localeCompare(String(b.startTime)));
        return filtrados;
    } finally {
        try {
            await dvrRequestDigest(cfg.dvr, `/cgi-bin/mediaFileFind.cgi?action=destroy&object=${oid}`, 4000);
        } catch (_) {}
    }
}

function listarDatasNoIntervalo(dataIniIso, dataFimIso) {
    const out = [];
    const [y1, m1, d1] = dataIniIso.split('-').map(Number);
    const [y2, m2, d2] = dataFimIso.split('-').map(Number);
    const cur = new Date(y1, m1 - 1, d1);
    const end = new Date(y2, m2 - 1, d2);
    let guard = 0;
    while (cur <= end && guard < 31) {
        out.push(`${cur.getFullYear()}-${String(cur.getMonth() + 1).padStart(2, '0')}-${String(cur.getDate()).padStart(2, '0')}`);
        cur.setDate(cur.getDate() + 1);
        guard++;
    }
    return out;
}

function diaSemanaPt(dataIso) {
    const [y, m, d] = dataIso.split('-').map(Number);
    const nomes = ['Dom', 'Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb'];
    return nomes[new Date(y, m - 1, d).getDay()] || '';
}

function fmtDataBrIso(dataIso) {
    const [y, m, d] = dataIso.split('-');
    return `${d}/${m}/${y}`;
}

function calcularDuracaoDentroJanela(clipes, janelaIniStr, janelaFimStr) {
    const jIni = parseDvrDateTime(janelaIniStr);
    const jFim = parseDvrDateTime(janelaFimStr);
    let totalSeg = 0;
    for (const c of clipes) {
        const cIni = parseDvrDateTime(c.startTime);
        const cFim = parseDvrDateTime(c.endTime);
        if (!cIni || !cFim || !jIni || !jFim) {
            totalSeg += c.durSeg || 0;
            continue;
        }
        const a = Math.max(cIni.getTime(), jIni.getTime());
        const b = Math.min(cFim.getTime(), jFim.getTime());
        if (b > a) totalSeg += Math.round((b - a) / 1000);
    }
    return totalSeg;
}

// ==================== CONVERSÃO E CONCATENAÇÃO DE CLIPES .DAV -> 1 MP4 ENXUTO ====================
function rodarFfmpeg(args) {
    return new Promise((resolve, reject) => {
        const proc = spawn(FFMPEG_BIN, args, { windowsHide: true });
        let stderr = '';
        proc.stderr.on('data', d => { stderr = (stderr + d.toString('utf8')).slice(-2000); });
        proc.on('error', err => reject(new Error('Erro ao executar FFmpeg: ' + err.message)));
        proc.on('close', code => {
            if (code === 0) resolve();
            else reject(new Error(`FFmpeg falhou (exit=${code}): ${stderr.slice(-300)}`));
        });
    });
}

async function baixarEConverterClipesTurno(cfg, clipes, janelaIniStr, janelaFimStr, destinoMp4Abs, onProgresso) {
    const workId = `job_${Date.now()}_${Math.floor(Math.random() * 10000)}`;
    const workDir = path.join(TMP_DIR, workId);
    fs.mkdirSync(workDir, { recursive: true });

    const fps = Math.min(Math.max(Number(cfg.video?.fps) || 2, 1), 10);
    const larg = Number(cfg.video?.largura) || 960;
    const alt = Number(cfg.video?.altura) || 540;
    const comAudio = Boolean(cfg.video?.gravarAudio);
    const jIniMs = parseDvrDateTime(janelaIniStr)?.getTime() || 0;
    const jFimMs = parseDvrDateTime(janelaFimStr)?.getTime() || 0;

    const segmentosMp4 = [];
    const mapaClipes = []; // Para informar à IA o horário real de cada clipe concatenado!
    let tempoAcumuladoSeg = 0;

    try {
        for (let i = 0; i < clipes.length; i++) {
            const c = clipes[i];
            if (onProgresso) onProgresso(`Baixando clipe ${i + 1}/${clipes.length} do DVR (${c.startTime.slice(11)}–${c.endTime.slice(11)})...`);

            // URL-encode colchetes e espaços mantendo barras do caminho /mnt/dvr/...
            const encodedPath = c.filePath.split('/').map(seg => encodeURIComponent(seg)).join('/');
            const rpcPath = `/cgi-bin/RPC_Loadfile${encodedPath}`;
            const davAbs = path.join(workDir, `clip_${String(i).padStart(3, '0')}.dav`);
            const segAbs = path.join(workDir, `seg_${String(i).padStart(3, '0')}.mp4`);

            try {
                await dvrDownloadDigest(cfg.dvr, rpcPath, davAbs, 90000);
            } catch (e) {
                console.warn(`[DVR-DL] Falha no clipe ${c.filePath}: ${e.message}`);
                continue;
            }

            // Recorta exatamente o trecho que cai dentro da janela selecionada (ex: se o clipe começou 06:28 e foi até 06:35, corta em 06:30!)
            const cIniMs = parseDvrDateTime(c.startTime)?.getTime() || jIniMs;
            const cFimMs = parseDvrDateTime(c.endTime)?.getTime() || jFimMs;
            const trimInicioSeg = Math.max(0, Math.floor((jIniMs - cIniMs) / 1000));
            const fimEfetivoMs = Math.min(cFimMs, jFimMs);
            const iniEfetivoMs = Math.max(cIniMs, jIniMs);
            const durEfetivaSeg = Math.max(2, Math.round((fimEfetivoMs - iniEfetivoMs) / 1000));

            if (onProgresso) onProgresso(`Convertendo clipe ${i + 1}/${clipes.length} (${durEfetivaSeg}s)...`);

            const args = ['-y'];
            if (trimInicioSeg > 1) args.push('-ss', String(trimInicioSeg));
            args.push(
                '-i', davAbs,
                '-t', String(durEfetivaSeg),
                '-vf', `scale=${larg}:${alt},setsar=1`,
                '-r', String(fps),
                '-c:v', 'libx264',
                '-preset', 'veryfast',
                '-crf', '30',
                '-pix_fmt', 'yuv420p'
            );
            if (comAudio) {
                args.push('-c:a', 'aac', '-b:a', '24k', '-ac', '1');
            } else {
                args.push('-an');
            }
            args.push(segAbs);

            try {
                await rodarFfmpeg(args);
                if (fs.existsSync(segAbs) && fs.statSync(segAbs).size > 5000) {
                    segmentosMp4.push(segAbs);
                    const mm = String(Math.floor(tempoAcumuladoSeg / 60)).padStart(2, '0');
                    const ss = String(tempoAcumuladoSeg % 60).padStart(2, '0');
                    const horaRealIni = new Date(iniEfetivoMs).toTimeString().slice(0, 8);
                    const horaRealFim = new Date(fimEfetivoMs).toTimeString().slice(0, 8);
                    mapaClipes.push({
                        tempoVideo: `${mm}:${ss}`,
                        horaReal: `${horaRealIni}–${horaRealFim}`,
                        durSeg: durEfetivaSeg
                    });
                    tempoAcumuladoSeg += durEfetivaSeg;
                }
            } catch (e) {
                console.warn(`[FFMPEG] Falha convertendo clipe ${i}: ${e.message}`);
            } finally {
                try { fs.unlinkSync(davAbs); } catch (_) {}
            }
        }

        if (segmentosMp4.length === 0) {
            throw new Error('Nenhum clipe pôde ser baixado/convertido do DVR para este período.');
        }

        if (onProgresso) onProgresso(`Montando vídeo final com ${segmentosMp4.length} trecho(s) de movimento...`);

        if (segmentosMp4.length === 1) {
            await rodarFfmpeg(['-y', '-i', segmentosMp4[0], '-c', 'copy', '-movflags', '+faststart', destinoMp4Abs]);
        } else {
            const listTxt = path.join(workDir, 'concat.txt');
            const linhas = segmentosMp4.map(p => `file '${p.replace(/\\/g, '/').replace(/'/g, "'\\''")}'`).join('\n');
            fs.writeFileSync(listTxt, linhas, 'utf8');
            await rodarFfmpeg([
                '-y', '-f', 'concat', '-safe', '0', '-i', listTxt,
                '-c', 'copy', '-movflags', '+faststart', destinoMp4Abs
            ]);
        }

        return {
            tamanhoBytes: fs.statSync(destinoMp4Abs).size,
            duracaoTotalSeg: tempoAcumuladoSeg,
            totalClipes: segmentosMp4.length,
            mapaClipes
        };
    } finally {
        try { fs.rmSync(workDir, { recursive: true, force: true }); } catch (_) {}
    }
}

// ==================== GEMINI FILE API + ANÁLISE DE VÍDEO ====================
async function uploadVideoParaGemini(apiKey, caminhoMp4, displayName) {
    const totalBytes = fs.statSync(caminhoMp4).size;
    const startResp = await fetch(
        `https://generativelanguage.googleapis.com/upload/v1beta/files?key=${encodeURIComponent(apiKey)}`,
        {
            method: 'POST',
            headers: {
                'X-Goog-Upload-Protocol': 'resumable',
                'X-Goog-Upload-Command': 'start',
                'X-Goog-Upload-Header-Content-Length': String(totalBytes),
                'X-Goog-Upload-Header-Content-Type': 'video/mp4',
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({ file: { display_name: displayName } })
        }
    );
    if (!startResp.ok) throw new Error(`Gemini File API start falhou (${startResp.status})`);
    const uploadUrl = startResp.headers.get('x-goog-upload-url');
    if (!uploadUrl) throw new Error('Gemini não retornou x-goog-upload-url');

    const buf = fs.readFileSync(caminhoMp4);
    const upResp = await fetch(uploadUrl, {
        method: 'POST',
        headers: {
            'Content-Length': String(totalBytes),
            'X-Goog-Upload-Offset': '0',
            'X-Goog-Upload-Command': 'upload, finalize'
        },
        body: buf
    });
    const upData = await upResp.json();
    if (!upResp.ok || !upData?.file?.name) {
        throw new Error(`Upload Gemini falhou (${upResp.status}): ${JSON.stringify(upData).slice(0, 220)}`);
    }

    const fileName = upData.file.name;
    let fileUri = upData.file.uri;
    let state = upData.file.state;

    const t0 = Date.now();
    while (state !== 'ACTIVE') {
        if (state === 'FAILED') throw new Error('Google Gemini falhou ao processar o vídeo MP4.');
        if (Date.now() - t0 > 150_000) throw new Error('Timeout aguardando Gemini processar o vídeo.');
        await new Promise(r => setTimeout(r, 2500));
        const stResp = await fetch(`https://generativelanguage.googleapis.com/v1beta/${fileName}?key=${encodeURIComponent(apiKey)}`);
        const stData = await stResp.json();
        state = stData.state || stData?.file?.state;
        fileUri = stData.uri || stData?.file?.uri || fileUri;
    }

    return { fileName, fileUri };
}

async function deletarArquivoGemini(apiKey, fileName) {
    try {
        await fetch(`https://generativelanguage.googleapis.com/v1beta/${fileName}?key=${encodeURIComponent(apiKey)}`, { method: 'DELETE' });
    } catch (_) {}
}

async function compactarSeMuitoGrande(caminhoMp4) {
    const bytes = fs.statSync(caminhoMp4).size;
    // Se > 25 MB (ex: vídeo antigo gravado com preset ultrafast), cria versão enxuta (~8x menor) para upload rápido
    if (bytes <= 25 * 1024 * 1024) {
        return { caminhoUpload: caminhoMp4, temporario: false };
    }
    const tmpOut = path.join(TMP_DIR, `compact_${Date.now()}.mp4`);
    await rodarFfmpeg([
        '-y', '-i', caminhoMp4,
        '-vf', 'scale=960:540,setsar=1',
        '-r', '2',
        '-c:v', 'libx264',
        '-preset', 'veryfast',
        '-crf', '31',
        '-pix_fmt', 'yuv420p',
        '-an',
        '-movflags', '+faststart',
        tmpOut
    ]);
    return { caminhoUpload: tmpOut, temporario: true };
}

async function analisarVideoComGemini(meta, caminhoMp4) {
    const cfg = lerConfig();
    const apiKey = obterGeminiKey(cfg);
    if (!apiKey) throw new Error('GEMINI_API_KEY não configurada.');

    const prep = await compactarSeMuitoGrande(caminhoMp4);
    let uploaded = null;
    try {
        uploaded = await uploadVideoParaGemini(apiKey, prep.caminhoUpload, path.basename(caminhoMp4));
    } finally {
        if (prep.temporario) {
            try { fs.unlinkSync(prep.caminhoUpload); } catch (_) {}
        }
    }

    const mapaTxt = (meta.mapaClipes || []).length
        ? '\nEste vídeo reúne SOMENTE os trechos com movimento captados pelo DVR nesse período (o relógio real também aparece gravado no canto da imagem):\n' +
          meta.mapaClipes.map(m => `- ${m.tempoVideo} no vídeo = horário real ${m.horaReal} (${m.durSeg}s)`).join('\n')
        : '';

    const prompt = `Você é um auditor de segurança e controle de estoque de um motel analisando um VÍDEO REAL da câmera da recepção/balcão/freezer (Canal ${meta.canal} - ${meta.nomeCanal}).
Período analisado: ${meta.titulo} em ${meta.dataBr} (${meta.horaInicio} até ${meta.horaFim}).${mapaTxt}

ATENÇÃO MÁXIMA AOS SEGUINTES PONTOS:
1. FREEZER / GELADEIRA / REPOSIÇÃO DE BEBIDAS:
   - Observe toda vez que alguém abrir o freezer/geladeira, trazer caixas, fardos, sacolas, garrafas ou latas.
   - Conte com o máximo de precisão possível QUANTAS unidades/latas/garrafas/fardos foram COLOCADAS no freezer (REPOSTO) ou RETIRADAS do freezer (RETIRADO).
   - Descreva o tipo/cor/embalagem visível (ex: lata vermelha/refrigerante, long neck, cerveja, água, energético, etc.). Se não der para ler o rótulo, diga honestamente ("ex: ~6 latas, rótulo não legível") — NUNCA invente marca ou número que não viu!
   - Anote o timestamp EXATO DO VÍDEO (formato MM:SS, relativo ao player do vídeo) e, se visível no canto da imagem, o horário real da câmera.
2. TROCA DE TURNO E PESSOAS:
   - Quem esteve na recepção, entrada/saída de funcionários, se houve conferência entre turnos.
3. CAIXA, GAVETA E BALCÃO:
   - Abertura de gaveta, contagem/passagem de dinheiro, envelopes, conferência no PC ou qualquer comportamento atípico.

Responda EXCLUSIVAMENTE em JSON válido (sem markdown), neste formato:
{
  "status": "NORMAL" | "ATENCAO" | "ALERTA",
  "resumo": "Resumo claro e objetivo em português de tudo que aconteceu no período (3 a 5 frases).",
  "freezer_e_bebidas": {
    "houve_movimentacao": true,
    "resumo_freezer": "Resumo direto do que foi reposto ou retirado do freezer (ou 'Nenhuma movimentação no freezer').",
    "total_reposto_estimado": "Ex: ~12 latas e 4 garrafas (ou 'Nenhum item reposto')",
    "itens": [
      {
        "tempo": "01:25",
        "hora_real": "06:15",
        "acao": "REPOSTO",
        "item": "Descrição visual do produto",
        "quantidade_estimada": "Ex: 6 unidades",
        "observacao": "O que a pessoa fez com esse item"
      }
    ]
  },
  "pessoas_e_turno": "Quem apareceu, troca de turno, conferência.",
  "caixa_e_dinheiro": "Movimentação no caixa/gaveta/dinheiro/balcão.",
  "pontos_atencao": ["Lista curta de pontos para o dono conferir, ou [] se tudo normal."],
  "timeline": [
    { "tempo": "00:18", "hora_real": "06:02", "descricao": "Evento relevante neste momento do vídeo" }
  ]
}
Use "acao" apenas como "REPOSTO", "RETIRADO" ou "CONFERIDO". Seja 100% factual.`;

    // Para vídeos > 5 min usa fps 0.5 na leitura da IA (metade dos tokens, cabe tranquilamente na cota gratuita!)
    const durSeg = Number(meta.duracaoSeg) || 0;
    const videoFpsIa = durSeg > 900 ? 0.35 : (durSeg > 300 ? 0.5 : 1);

    const primario = (cfg.modeloGemini && cfg.modeloGemini !== 'gemini-2.0-flash') ? cfg.modeloGemini : 'gemini-2.5-flash';
    const modelos = [...new Set([primario, 'gemini-2.5-flash', 'gemini-3.8-flash', 'gemini-2.5-flash-lite'])];
    const errosPorModelo = [];

    try {
        for (const modelo of modelos) {
            for (let tent = 1; tent <= 2; tent++) {
                try {
                    const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(modelo)}:generateContent?key=${encodeURIComponent(apiKey)}`;
                    const resp = await fetch(url, {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        body: JSON.stringify({
                            contents: [{
                                parts: [
                                    {
                                        file_data: { mime_type: 'video/mp4', file_uri: uploaded.fileUri },
                                        video_metadata: { fps: videoFpsIa }
                                    },
                                    { text: prompt }
                                ]
                            }],
                            generationConfig: { temperature: 0.15, responseMimeType: 'application/json' }
                        })
                    });
                    const data = await resp.json();
                    if (!resp.ok) {
                        const msgErr = data?.error?.message || `HTTP ${resp.status}`;
                        if (resp.status === 429 && tent === 1) {
                            console.warn(`[GEMINI] Rate limit (429) em ${modelo}; aguardando 25s para tentar novamente...`);
                            await new Promise(r => setTimeout(r, 25_000));
                            continue;
                        }
                        throw new Error(msgErr);
                    }
                    const texto = data?.candidates?.[0]?.content?.parts?.[0]?.text || '';
                    if (!texto) throw new Error('Resposta vazia do Gemini');
                    const limpo = texto.replace(/^```json\s*/i, '').replace(/```\s*$/i, '').trim();
                    const parsed = JSON.parse(limpo);
                    const fb = parsed.freezer_e_bebidas || {};
                    const tokensUsados = data?.usageMetadata?.totalTokenCount || null;
                    return {
                        modeloUsado: modelo,
                        tokensUsados,
                        status: ['NORMAL', 'ATENCAO', 'ALERTA'].includes(parsed.status) ? parsed.status : 'ATENCAO',
                        resumo: parsed.resumo || 'Análise concluída.',
                        freezer_e_bebidas: {
                            houve_movimentacao: Boolean(fb.houve_movimentacao),
                            resumo_freezer: fb.resumo_freezer || 'Nenhuma movimentação no freezer identificada.',
                            total_reposto_estimado: fb.total_reposto_estimado || 'Nenhum item reposto',
                            itens: Array.isArray(fb.itens) ? fb.itens : []
                        },
                        pessoas_e_turno: parsed.pessoas_e_turno || 'Não informado.',
                        caixa_e_dinheiro: parsed.caixa_e_dinheiro || 'Não informado.',
                        pontos_atencao: Array.isArray(parsed.pontos_atencao) ? parsed.pontos_atencao : [],
                        timeline: Array.isArray(parsed.timeline) ? parsed.timeline : []
                    };
                } catch (e) {
                    errosPorModelo.push(`${modelo}: ${e.message}`);
                    console.warn(`[GEMINI] Falha modelo ${modelo}: ${e.message}`);
                    break;
                }
            }
        }
        throw new Error(errosPorModelo.join(' | ') || 'Falha ao analisar vídeo no Gemini');
    } finally {
        await deletarArquivoGemini(apiKey, uploaded.fileName);
    }
}

// ==================== FILA SOB DEMANDA DE ANÁLISE DE TURNOS PASSADOS ====================
let loteAtivo = null; // { total, concluidos, itemAtual, fase, cancelar, erros: [] }

async function processarLoteTurnosDvr(itens) {
    loteAtivo = {
        total: itens.length,
        concluidos: 0,
        itemAtual: '',
        fase: 'Preparando...',
        cancelar: false,
        erros: []
    };

    try {
        const cfg = await garantirDvrOnline();
        for (let idx = 0; idx < itens.length; idx++) {
            if (!loteAtivo || loteAtivo.cancelar) break;
            const it = itens[idx];
            const canal = Number(it.canal) || (cfg.canais[0] || 5);
            const nomeCanal = cfg.nomesCanais[String(canal)] || `Canal ${canal}`;
            const startStr = `${it.dataIso} ${it.inicio}:00`;
            const endStr = `${it.dataIso} ${it.fim}:00`;
            const titulo = `${it.nome || 'Período'} (${it.inicio}–${it.fim})`;

            loteAtivo.itemAtual = `${fmtDataBrIso(it.dataIso)} • ${titulo}`;
            loteAtivo.fase = 'Consultando clipes de movimento no DVR...';

            try {
                const clipes = await buscarClipesDvr(cfg, canal, startStr, endStr, cfg.video?.somenteMovimento !== false);
                if (!clipes.length) {
                    loteAtivo.erros.push(`${loteAtivo.itemAtual}: nenhum clipe encontrado no DVR.`);
                    loteAtivo.concluidos++;
                    continue;
                }

                const pastaAbs = path.join(VIDEOS_DIR, it.dataIso);
                if (!fs.existsSync(pastaAbs)) fs.mkdirSync(pastaAbs, { recursive: true });
                const safeIni = it.inicio.replace(':', '');
                const safeFim = it.fim.replace(':', '');
                const nomeArq = `ch${canal}_${safeIni}-${safeFim}_${Date.now()}.mp4`;
                const absArq = path.join(pastaAbs, nomeArq);
                const relArq = `${it.dataIso}/${nomeArq}`;

                const conv = await baixarEConverterClipesTurno(cfg, clipes, startStr, endStr, absArq, (msg) => {
                    if (loteAtivo) loteAtivo.fase = msg;
                });

                const relatorio = {
                    id: `${it.dataIso}_${safeIni}-${safeFim}_${Date.now()}`,
                    tipo: 'video_dvr',
                    titulo,
                    canal,
                    nomeCanal,
                    dataIso: it.dataIso,
                    dataBr: fmtDataBrIso(it.dataIso),
                    diaSemana: diaSemanaPt(it.dataIso),
                    horaInicio: it.inicio,
                    horaFim: it.fim,
                    duracaoSeg: conv.duracaoTotalSeg,
                    totalClipesMovimento: conv.totalClipes,
                    mapaClipes: conv.mapaClipes,
                    videoRelativo: relArq,
                    tamanhoBytes: conv.tamanhoBytes,
                    criadoEm: new Date().toISOString(),
                    analise: null,
                    erroAnalise: null
                };

                loteAtivo.fase = `Enviando vídeo (${(conv.tamanhoBytes / 1048576).toFixed(1)} MB) para análise do Gemini...`;
                try {
                    relatorio.analise = await analisarVideoComGemini(relatorio, absArq);
                } catch (e) {
                    relatorio.erroAnalise = e.message;
                    loteAtivo.erros.push(`${loteAtivo.itemAtual}: ${e.message}`);
                }

                const lista = lerRelatorios();
                lista.unshift(relatorio);
                salvarRelatorios(lista);
                loteAtivo.concluidos++;

                // Pausa de 8s entre turnos para respeitar rate-limit da cota gratuita do Gemini
                if (idx < itens.length - 1 && loteAtivo && !loteAtivo.cancelar) {
                    loteAtivo.fase = 'Aguardando 8s antes do próximo turno (proteção de cota IA)...';
                    await new Promise(r => setTimeout(r, 8000));
                }
            } catch (e) {
                loteAtivo.erros.push(`${loteAtivo.itemAtual}: ${e.message}`);
                loteAtivo.concluidos++;
            }
        }
        limparVideosAntigos();
    } finally {
        loteAtivo = null;
    }
}

function limparVideosAntigos() {
    try {
        const cfg = lerConfig();
        const limiteMs = Date.now() - (Math.max(1, Number(cfg.retencaoDias) || 10) * 86400 * 1000);
        for (const item of fs.readdirSync(VIDEOS_DIR)) {
            const p = path.join(VIDEOS_DIR, item);
            if (fs.statSync(p).isDirectory() && fs.statSync(p).mtimeMs < limiteMs) {
                fs.rmSync(p, { recursive: true, force: true });
            }
        }
    } catch (_) {}
}

// ==================== SERVIDOR / MIDDLEWARE MONTÁVEL NO SISTEMA GERENTE ====================
function lerBodyJson(req) {
    if (req.body && typeof req.body === 'object' && Object.keys(req.body).length > 0) {
        return Promise.resolve(req.body);
    }
    return new Promise((resolve) => {
        let raw = '';
        req.on('data', c => { raw += c; if (raw.length > 2_000_000) req.destroy(); });
        req.on('end', () => { try { resolve(raw ? JSON.parse(raw) : {}); } catch (_) { resolve({}); } });
    });
}

function enviarJson(res, status, obj) {
    res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(JSON.stringify(obj));
}

const MIME_MAP = {
    '.html': 'text/html; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.js': 'application/javascript; charset=utf-8',
    '.mp4': 'video/mp4',
    '.jpg': 'image/jpeg',
    '.png': 'image/png',
    '.ico': 'image/x-icon'
};

function servirVideoComRange(req, res, absPath) {
    if (!fs.existsSync(absPath) || !fs.statSync(absPath).isFile()) {
        res.writeHead(404); res.end('Video not found'); return;
    }
    const stat = fs.statSync(absPath);
    const total = stat.size;
    const range = req.headers.range;

    if (range) {
        const parts = range.replace(/bytes=/, '').split('-');
        const start = parseInt(parts[0], 10);
        const end = parts[1] ? parseInt(parts[1], 10) : total - 1;
        if (isNaN(start) || start >= total || end >= total) {
            res.writeHead(416, { 'Content-Range': `bytes */${total}` }); res.end(); return;
        }
        res.writeHead(206, {
            'Content-Range': `bytes ${start}-${end}/${total}`,
            'Accept-Ranges': 'bytes',
            'Content-Length': (end - start) + 1,
            'Content-Type': 'video/mp4'
        });
        fs.createReadStream(absPath, { start, end }).pipe(res);
    } else {
        res.writeHead(200, { 'Content-Length': total, 'Accept-Ranges': 'bytes', 'Content-Type': 'video/mp4' });
        fs.createReadStream(absPath).pipe(res);
    }
}

function servirArquivo(res, absPath) {
    if (!fs.existsSync(absPath) || !fs.statSync(absPath).isFile()) {
        res.writeHead(404); res.end('Not found'); return;
    }
    const ext = path.extname(absPath).toLowerCase();
    res.writeHead(200, { 'Content-Type': MIME_MAP[ext] || 'application/octet-stream', 'Cache-Control': 'no-cache' });
    fs.createReadStream(absPath).pipe(res);
}

async function handleCamerasRequest(req, res) {
    try {
        const urlObj = new URL(req.url, `http://${HOST}:${PORT}`);
        const pathname = urlObj.pathname;

        if (req.method === 'GET' && pathname === '/api/status') {
            const cfg = lerConfig();
            const rels = lerRelatorios();
            return enviarJson(res, 200, {
                ok: true,
                agora: new Date().toISOString(),
                ffmpegDisponivel: Boolean(FFMPEG_BIN),
                temGeminiKey: Boolean(obterGeminiKey(cfg)),
                config: {
                    ...cfg,
                    dvr: { ...cfg.dvr, senha: cfg.dvr.senha ? '********' : '' },
                    geminiApiKeyCustom: cfg.geminiApiKeyCustom ? '********' : ''
                },
                loteAtivo,
                totalRelatorios: rels.length
            });
        }

        if (req.method === 'GET' && pathname === '/api/snapshot') {
            const canal = Number(urlObj.searchParams.get('canal')) || (lerConfig().canais[0] || 5);
            try {
                const buf = await capturarSnapshotCanal(canal);
                res.writeHead(200, { 'Content-Type': 'image/jpeg', 'Cache-Control': 'no-store' });
                res.end(buf);
            } catch (e) {
                enviarJson(res, 502, { ok: false, erro: e.message });
            }
            return;
        }

        // ==================== API: ACESSOS, SESSÕES ATIVAS & USUÁRIOS DO DVR ====================
        if (req.method === 'GET' && pathname === '/api/dvr/acessos') {
            const dias = Number(urlObj.searchParams.get('dias')) || 15;
            const cfg = await garantirDvrOnline();
            const [sessoesAtivas, usuarios, logs] = await Promise.all([
                dvrListarSessoesAtivas(cfg).catch(() => []),
                dvrListarUsuarios(cfg),
                dvrListarLogsAcesso(cfg, dias).catch(() => ({ dias, totalEventos: 0, resumo: [], eventos: [] }))
            ]);
            return enviarJson(res, 200, {
                ok: true,
                dvr: {
                    ip: cfg.dvr.ip,
                    portaTcp: cfg.dvr.portaTcp || 37777,
                    portaHttp: cfg.dvr.portaHttp || 80,
                    serial: cfg.dvr.serial || '',
                    usuarioAtual: cfg.dvr.usuario || 'admin'
                },
                sessoesAtivas,
                usuarios,
                logs
            });
        }

        if (req.method === 'POST' && pathname === '/api/dvr/usuarios') {
            const body = await lerBodyJson(req);
            const cfg = await garantirDvrOnline();
            await dvrCriarUsuario(cfg, body);
            return enviarJson(res, 200, { ok: true, mensagem: `Usuário "${body.nome}" criado no DVR com sucesso!` });
        }

        if (req.method === 'PUT' && pathname === '/api/dvr/usuarios') {
            const body = await lerBodyJson(req);
            const cfg = await garantirDvrOnline();
            await dvrModificarUsuario(cfg, body);
            return enviarJson(res, 200, { ok: true, mensagem: `Permissões de "${body.nome}" atualizadas no DVR!` });
        }

        if (req.method === 'POST' && pathname === '/api/dvr/usuarios/senha') {
            const body = await lerBodyJson(req);
            const cfg = await garantirDvrOnline();
            const r = await dvrTrocarSenha(cfg, body);
            return enviarJson(res, 200, {
                ok: true,
                configAtualizado: r.configAtualizado,
                mensagem: r.configAtualizado
                    ? `Senha de "${body.nome}" alterada no DVR e salva automaticamente neste monitor!`
                    : `Senha de "${body.nome}" alterada no DVR com sucesso!`
            });
        }

        if (req.method === 'DELETE' && pathname === '/api/dvr/usuarios') {
            const nome = urlObj.searchParams.get('name') || '';
            const cfg = await garantirDvrOnline();
            await dvrExcluirUsuario(cfg, nome);
            return enviarJson(res, 200, { ok: true, mensagem: `Usuário "${nome}" removido do DVR!` });
        }

        // Busca gravações com movimento no HD do DVR para intervalo de datas + janelas escolhidas (SEM gastar IA!)
        if (req.method === 'POST' && pathname === '/api/dvr/buscar-periodos') {
            const body = await lerBodyJson(req);
            const cfg = await garantirDvrOnline();
            const canal = Number(body.canal) || (cfg.canais[0] || 5);
            const dataIni = String(body.dataInicio || '').trim();
            const dataFim = String(body.dataFim || dataIni).trim();
            const janelas = Array.isArray(body.janelas) && body.janelas.length ? body.janelas : cfg.janelasTurno;

            if (!/^\d{4}-\d{2}-\d{2}$/.test(dataIni) || !/^\d{4}-\d{2}-\d{2}$/.test(dataFim)) {
                return enviarJson(res, 400, { ok: false, erro: 'Informe datas válidas (YYYY-MM-DD).' });
            }

            const datas = listarDatasNoIntervalo(dataIni, dataFim);
            const resultados = [];
            const relsExistentes = lerRelatorios();

            for (const dataIso of datas) {
                for (const j of janelas) {
                    if (!j.inicio || !j.fim) continue;
                    const startStr = `${dataIso} ${j.inicio}:00`;
                    const endStr = `${dataIso} ${j.fim}:00`;
                    try {
                        const clipes = await buscarClipesDvr(cfg, canal, startStr, endStr, cfg.video?.somenteMovimento !== false);
                        const durSeg = calcularDuracaoDentroJanela(clipes, startStr, endStr);
                        const jaAnalisado = relsExistentes.some(r =>
                            r.dataIso === dataIso && r.horaInicio === j.inicio && r.horaFim === j.fim && Number(r.canal) === canal
                        );
                        resultados.push({
                            chave: `${dataIso}|${j.inicio}|${j.fim}|${canal}`,
                            dataIso,
                            dataBr: fmtDataBrIso(dataIso),
                            diaSemana: diaSemanaPt(dataIso),
                            nome: j.nome || 'Período',
                            inicio: j.inicio,
                            fim: j.fim,
                            canal,
                            totalClipes: clipes.length,
                            duracaoMovimentoSeg: durSeg,
                            jaAnalisado,
                            // Estimativa realista de custo na API paga do Gemini 2.5 Flash (~260 tok/s * $0.30/1M * R$5.80)
                            custoEstimadoBRL: Number(((durSeg * 260 / 1_000_000) * 0.30 * 5.80).toFixed(2))
                        });
                    } catch (e) {
                        resultados.push({
                            chave: `${dataIso}|${j.inicio}|${j.fim}|${canal}`,
                            dataIso,
                            dataBr: fmtDataBrIso(dataIso),
                            diaSemana: diaSemanaPt(dataIso),
                            nome: j.nome || 'Período',
                            inicio: j.inicio,
                            fim: j.fim,
                            canal,
                            totalClipes: 0,
                            duracaoMovimentoSeg: 0,
                            erro: e.message
                        });
                    }
                }
            }

            return enviarJson(res, 200, { ok: true, dvrIp: cfg.dvr.ip, periodos: resultados });
        }

        // Dispara análise IA SOMENTE nos turnos marcados pelo usuário
        if (req.method === 'POST' && pathname === '/api/dvr/analisar-lote') {
            const body = await lerBodyJson(req);
            if (loteAtivo) {
                return enviarJson(res, 409, { ok: false, erro: 'Já existe uma análise em andamento. Aguarde concluir ou cancele.' });
            }
            const itens = Array.isArray(body.itens) ? body.itens : [];
            if (!itens.length) {
                return enviarJson(res, 400, { ok: false, erro: 'Selecione pelo menos 1 período para analisar.' });
            }
            processarLoteTurnosDvr(itens).catch(err => console.error('[LOTE] Erro:', err.message));
            return enviarJson(res, 200, { ok: true, mensagem: `Análise iniciada para ${itens.length} período(s)!` });
        }

        if (req.method === 'POST' && pathname === '/api/lote/cancelar') {
            if (loteAtivo) loteAtivo.cancelar = true;
            return enviarJson(res, 200, { ok: true });
        }

        if (req.method === 'GET' && pathname === '/api/relatorios') {
            return enviarJson(res, 200, { ok: true, relatorios: lerRelatorios() });
        }

        // Reanalisa um vídeo já baixado no disco (sem precisar baixar do DVR novamente!)
        if (req.method === 'POST' && pathname.startsWith('/api/relatorios/') && pathname.endsWith('/reanalisar')) {
            if (loteAtivo) {
                return enviarJson(res, 409, { ok: false, erro: 'Aguarde a análise em andamento finalizar.' });
            }
            const id = decodeURIComponent(pathname.slice('/api/relatorios/'.length, -'/reanalisar'.length));
            const lista = lerRelatorios();
            const alvo = lista.find(r => r.id === id);
            if (!alvo || !alvo.videoRelativo) {
                return enviarJson(res, 404, { ok: false, erro: 'Vídeo não encontrado para reanalisar.' });
            }
            const absV = path.resolve(VIDEOS_DIR, alvo.videoRelativo);
            if (!fs.existsSync(absV)) {
                return enviarJson(res, 404, { ok: false, erro: 'Arquivo MP4 não existe mais no disco.' });
            }

            loteAtivo = {
                total: 1,
                concluidos: 0,
                itemAtual: `${alvo.dataBr} • ${alvo.titulo}`,
                fase: 'Compactando vídeo e enviando para o Gemini...',
                cancelar: false,
                erros: []
            };
            (async () => {
                try {
                    const analise = await analisarVideoComGemini(alvo, absV);
                    const atualizada = lerRelatorios().map(r => r.id === id ? { ...r, analise, erroAnalise: null } : r);
                    salvarRelatorios(atualizada);
                } catch (e) {
                    const atualizada = lerRelatorios().map(r => r.id === id ? { ...r, erroAnalise: e.message } : r);
                    salvarRelatorios(atualizada);
                } finally {
                    loteAtivo = null;
                }
            })();

            return enviarJson(res, 200, { ok: true, mensagem: 'Reanálise iniciada usando o vídeo já salvo!' });
        }

        if (req.method === 'DELETE' && pathname.startsWith('/api/relatorios/')) {
            const id = decodeURIComponent(pathname.slice('/api/relatorios/'.length));
            const lista = lerRelatorios();
            const alvo = lista.find(r => r.id === id);
            salvarRelatorios(lista.filter(r => r.id !== id));
            if (alvo?.videoRelativo) {
                const absV = path.resolve(VIDEOS_DIR, alvo.videoRelativo);
                if (absV.startsWith(path.resolve(VIDEOS_DIR)) && fs.existsSync(absV)) {
                    try { fs.unlinkSync(absV); } catch (_) {}
                }
            }
            return enviarJson(res, 200, { ok: true });
        }

        if (req.method === 'POST' && pathname === '/api/config') {
            const body = await lerBodyJson(req);
            const atual = lerConfig();
            const dvrIn = body.dvr || {};
            const vidIn = body.video || {};
            const novoCfg = {
                ...atual,
                dvr: {
                    ...atual.dvr,
                    ip: String(dvrIn.ip || atual.dvr.ip).trim(),
                    portaHttp: Number(dvrIn.portaHttp) || atual.dvr.portaHttp || 80,
                    portaTcp: Number(dvrIn.portaTcp) || atual.dvr.portaTcp || 37777,
                    portaRtsp: Number(dvrIn.portaRtsp) || atual.dvr.portaRtsp || 554,
                    usuario: String(dvrIn.usuario || atual.dvr.usuario).trim(),
                    senha: (dvrIn.senha && dvrIn.senha !== '********') ? String(dvrIn.senha) : atual.dvr.senha,
                    autoDescobrirIp: dvrIn.autoDescobrirIp !== undefined ? Boolean(dvrIn.autoDescobrirIp) : atual.dvr.autoDescobrirIp
                },
                video: {
                    ...atual.video,
                    fps: Math.min(Math.max(Number(vidIn.fps) || atual.video.fps || 3, 1), 10),
                    gravarAudio: vidIn.gravarAudio !== undefined ? Boolean(vidIn.gravarAudio) : atual.video.gravarAudio,
                    somenteMovimento: vidIn.somenteMovimento !== undefined ? Boolean(vidIn.somenteMovimento) : atual.video.somenteMovimento
                },
                canais: Array.isArray(body.canais) && body.canais.length
                    ? body.canais.map(Number).filter(n => n >= 1 && n <= 32)
                    : atual.canais,
                janelasTurno: Array.isArray(body.janelasTurno) && body.janelasTurno.length
                    ? body.janelasTurno
                    : atual.janelasTurno,
                retencaoDias: Math.min(Math.max(Number(body.retencaoDias) || atual.retencaoDias, 2), 60),
                modeloGemini: String(body.modeloGemini || atual.modeloGemini).trim(),
                geminiApiKeyCustom: (body.geminiApiKeyCustom && body.geminiApiKeyCustom !== '********')
                    ? String(body.geminiApiKeyCustom).trim()
                    : atual.geminiApiKeyCustom
            };
            salvarConfig(novoCfg);
            return enviarJson(res, 200, { ok: true });
        }

        if (req.method === 'GET' && pathname.startsWith('/videos/')) {
            const rel = decodeURIComponent(pathname.slice('/videos/'.length));
            const abs = path.resolve(VIDEOS_DIR, rel);
            if (!abs.startsWith(path.resolve(VIDEOS_DIR))) { res.writeHead(403); res.end('Forbidden'); return; }
            return servirVideoComRange(req, res, abs);
        }

        const safeRel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
        const absStatic = path.resolve(PUBLIC_DIR, safeRel);
        if (!absStatic.startsWith(path.resolve(PUBLIC_DIR))) { res.writeHead(403); res.end('Forbidden'); return; }
        return servirArquivo(res, absStatic);
    } catch (err) {
        console.error('[CAMERAS] Erro:', err);
        enviarJson(res, 500, { ok: false, erro: err.message });
    }
}

if (require.main === module) {
    setTimeout(limparVideosAntigos, 10_000);
    const server = http.createServer(handleCamerasRequest);
    server.listen(PORT, HOST, () => {
        const cfg = lerConfig();
        console.log('======================================================');
        console.log('  Monitor de Câmeras IA (SOB DEMANDA • HD DO DVR)');
        console.log(`  URL local: http://${HOST}:${PORT}`);
        console.log(`  DVR Intelbras: ${cfg.dvr.ip}:${cfg.dvr.portaHttp} (Canal ${cfg.canais.join(', ')})`);
        console.log(`  FFmpeg: ${FFMPEG_BIN}`);
        console.log('  Modo: 100% sob demanda (somente clipes com movimento)');
        console.log('======================================================');
    });
}

module.exports = { handleCamerasRequest, limparVideosAntigos };
