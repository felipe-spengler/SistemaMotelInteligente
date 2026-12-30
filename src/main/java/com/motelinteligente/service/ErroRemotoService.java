package com.motelinteligente.service;

import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.configGlobal;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Envia erros críticos (logger.error e exceções não tratadas) de forma 100% assíncrona
 * para a tabela `sistema_erros` no banco remoto, alimentando a Central de Erros do Sistema Gerente.
 *
 * Proteções:
 *  - Fila limitada (nunca cresce sem limite em memória nem bloqueia a recepção);
 *  - Anti-loop (ThreadLocal bloqueia qualquer recursão de log enquanto envia);
 *  - Deduplicação por assinatura (agrupa erros repetidos somando `ocorrencias`);
 *  - Retenção automática de 30 dias.
 */
public final class ErroRemotoService {

    private static final int MAX_FILA = 80;
    private static final long JANELA_COALESCE_MS = 8_000L;

    private static final ThreadLocal<Boolean> ENVIANDO = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final BlockingQueue<ErroEvento> FILA = new LinkedBlockingQueue<>(MAX_FILA);
    private static final Map<String, Long> ULTIMO_ENVIO_HASH = new ConcurrentHashMap<>();
    private static final AtomicBoolean WORKER_INICIADO = new AtomicBoolean(false);
    private static final AtomicBoolean CAPTURA_GLOBAL_INSTALADA = new AtomicBoolean(false);
    private static volatile boolean tabelaRemotaGarantida = false;
    private static volatile boolean limpezaExecutada = false;

    private static final String SQL_CREATE_ERROS =
            "CREATE TABLE IF NOT EXISTS sistema_erros (" +
            "  id INT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
            "  assinatura_hash VARCHAR(64) NOT NULL," +
            "  nivel VARCHAR(16) NOT NULL DEFAULT 'ERROR'," +
            "  versao_app VARCHAR(40) DEFAULT NULL," +
            "  usuario VARCHAR(100) DEFAULT NULL," +
            "  maquina VARCHAR(120) DEFAULT NULL," +
            "  classe_origem VARCHAR(180) DEFAULT NULL," +
            "  mensagem VARCHAR(600) NOT NULL," +
            "  stacktrace TEXT DEFAULT NULL," +
            "  ocorrencias INT NOT NULL DEFAULT 1," +
            "  primeira_ocorrencia TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "  ultima_ocorrencia TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "  resolvido TINYINT(1) NOT NULL DEFAULT 0," +
            "  resolvido_em TIMESTAMP NULL DEFAULT NULL," +
            "  INDEX idx_erros_hash (assinatura_hash, resolvido)," +
            "  INDEX idx_erros_ultima (ultima_ocorrencia)," +
            "  INDEX idx_erros_resolvido (resolvido)" +
            ") ENGINE=InnoDB";

    private ErroRemotoService() {
    }

    /**
     * Instala captura global para exceções não tratadas em qualquer thread (inclusive EDT).
     */
    public static void instalarCapturaGlobal() {
        if (!CAPTURA_GLOBAL_INSTALADA.compareAndSet(false, true)) {
            return;
        }
        final Thread.UncaughtExceptionHandler anterior = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                String msg = "Exceção não tratada na thread [" + thread.getName() + "]: "
                        + (throwable.getMessage() != null ? throwable.getMessage() : throwable.getClass().getSimpleName());
                registrar("FATAL", thread.getName(), msg, formatarThrowable(throwable));
            } catch (Throwable ignored) {
            }
            if (anterior != null) {
                anterior.uncaughtException(thread, throwable);
            }
        });
    }

    /**
     * Enfileira um erro para envio assíncrono ao banco remoto. Nunca bloqueia quem chamou.
     */
    public static void registrar(String nivel, String classeOrigem, String mensagem, String stacktrace) {
        if (Boolean.TRUE.equals(ENVIANDO.get())) {
            return; // Proteção anti-recursão
        }
        if (deveIgnorar(classeOrigem, mensagem)) {
            return;
        }

        String classeLimpa = truncar(classeOrigem != null ? classeOrigem.trim() : "Desconhecida", 175);
        String msgBase = (mensagem != null && !mensagem.trim().isEmpty()) ? mensagem.trim() : null;
        if (msgBase == null && stacktrace != null && !stacktrace.trim().isEmpty()) {
            String primeiraLinha = stacktrace.trim().split("\\r?\\n")[0].trim();
            if (!primeiraLinha.isEmpty()) {
                msgBase = primeiraLinha;
            }
        }
        String msgLimpa = truncar(msgBase != null ? msgBase : "(sem mensagem)", 590);
        String stackLimpa = truncar(stacktrace, 2800);
        String nivelLimpo = truncar(nivel != null ? nivel.trim().toUpperCase() : "ERROR", 15);
        String hash = calcularAssinatura(classeLimpa, msgLimpa);

        // Coalesce rápido para evitar tempestade em loop apertado
        long agora = System.currentTimeMillis();
        Long ultimo = ULTIMO_ENVIO_HASH.get(hash);
        if (ultimo != null && (agora - ultimo) < JANELA_COALESCE_MS) {
            return;
        }
        ULTIMO_ENVIO_HASH.put(hash, agora);
        if (ULTIMO_ENVIO_HASH.size() > 250) {
            ULTIMO_ENVIO_HASH.clear();
        }

        String usuario = obterUsuarioSeguro();
        String versao = obterVersaoSegura();
        String maquina = obterMaquinaSegura();

        garantirWorkerIniciado();
        FILA.offer(new ErroEvento(hash, nivelLimpo, versao, usuario, maquina, classeLimpa, msgLimpa, stackLimpa));
    }

    private static boolean deveIgnorar(String classeOrigem, String mensagem) {
        String c = classeOrigem != null ? classeOrigem.toLowerCase() : "";
        String m = mensagem != null ? mensagem.toLowerCase() : "";

        // Nunca captura erros gerados pelo próprio serviço de envio ou appender
        if (c.contains("erroremotoservice") || c.contains("remotoerrorappender")) {
            return true;
        }
        // Ignora scanners HTTP externos inválidos na porta local do Spring Boot
        if (c.contains("http11processor") && m.contains("invalid character found in method name")) {
            return true;
        }
        // Ignora falhas de conexão transitórias da própria telemetria/conexão remota (oscilação de internet)
        if ((c.contains("telemetriaservice") || c.contains("conexaoremota") || m.contains("falha ao inicializar conexão remota"))
                && (m.contains("communications link failure") || m.contains("connect timed out") || m.contains("connection timed out"))) {
            return true;
        }
        return false;
    }

    private static void garantirWorkerIniciado() {
        if (!WORKER_INICIADO.compareAndSet(false, true)) {
            return;
        }
        Thread worker = new Thread(() -> {
            while (true) {
                try {
                    ErroEvento ev = FILA.take();
                    enviarParaRemoto(ev);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Throwable ignored) {
                }
            }
        }, "ErroRemotoWorker");
        worker.setDaemon(true);
        worker.start();
    }

    private static void enviarParaRemoto(ErroEvento ev) {
        ENVIANDO.set(Boolean.TRUE);
        try (Connection conn = ConexaoRemota.getConnection()) {
            if (conn == null) {
                return;
            }
            if (!tabelaRemotaGarantida) {
                try (Statement st = conn.createStatement()) {
                    st.executeUpdate(SQL_CREATE_ERROS);
                    tabelaRemotaGarantida = true;
                }
            }
            if (!limpezaExecutada) {
                limpezaExecutada = true;
                try (Statement st = conn.createStatement()) {
                    st.executeUpdate("DELETE FROM sistema_erros WHERE ultima_ocorrencia < DATE_SUB(NOW(), INTERVAL 30 DAY)");
                } catch (Exception ignored) {
                }
            }

            // Tenta agrupar em um erro ainda não resolvido com a mesma assinatura
            String sqlUpd = "UPDATE sistema_erros " +
                    "SET ocorrencias = ocorrencias + 1, " +
                    "    ultima_ocorrencia = CURRENT_TIMESTAMP, " +
                    "    versao_app = ?, " +
                    "    usuario = ?, " +
                    "    maquina = ?, " +
                    "    mensagem = ?, " +
                    "    stacktrace = COALESCE(?, stacktrace) " +
                    "WHERE assinatura_hash = ? AND resolvido = 0 " +
                    "ORDER BY id DESC LIMIT 1";

            int atualizados;
            try (PreparedStatement ps = conn.prepareStatement(sqlUpd)) {
                ps.setString(1, ev.versaoApp);
                ps.setString(2, ev.usuario);
                ps.setString(3, ev.maquina);
                ps.setString(4, ev.mensagem);
                ps.setString(5, ev.stacktrace);
                ps.setString(6, ev.assinaturaHash);
                atualizados = ps.executeUpdate();
            }

            if (atualizados == 0) {
                String sqlIns = "INSERT INTO sistema_erros " +
                        "(assinatura_hash, nivel, versao_app, usuario, maquina, classe_origem, mensagem, stacktrace, ocorrencias) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)";
                try (PreparedStatement ps = conn.prepareStatement(sqlIns)) {
                    ps.setString(1, ev.assinaturaHash);
                    ps.setString(2, ev.nivel);
                    ps.setString(3, ev.versaoApp);
                    ps.setString(4, ev.usuario);
                    ps.setString(5, ev.maquina);
                    ps.setString(6, ev.classeOrigem);
                    ps.setString(7, ev.mensagem);
                    ps.setString(8, ev.stacktrace);
                    ps.executeUpdate();
                }
            }
        } catch (Throwable ignored) {
            // Silencioso de propósito: falha ao reportar erro nunca pode derrubar ou travar o sistema
        } finally {
            ENVIANDO.set(Boolean.FALSE);
        }
    }

    private static String calcularAssinatura(String classe, String mensagem) {
        // Normaliza números soltos (IDs, timestamps, portas) para agrupar ocorrências do mesmo bug
        String normalizada = mensagem.replaceAll("\\b\\d{2,}\\b", "#");
        String base = classe + "|" + (normalizada.length() > 160 ? normalizada.substring(0, 160) : normalizada);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", dig[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(base.hashCode());
        }
    }

    private static String obterUsuarioSeguro() {
        try {
            String u = configGlobal.getInstance().getUsuario();
            return (u != null && !u.trim().isEmpty()) ? truncar(u.trim(), 95) : "nao_logado";
        } catch (Throwable e) {
            return "nao_logado";
        }
    }

    private static String obterVersaoSegura() {
        try {
            return truncar(TelemetriaService.getInstance().getVersaoAtual(), 38);
        } catch (Throwable e) {
            return null;
        }
    }

    private static String obterMaquinaSegura() {
        try {
            return truncar(InetAddress.getLocalHost().getHostName(), 115);
        } catch (Throwable e) {
            return "Desconhecido";
        }
    }

    private static String formatarThrowable(Throwable t) {
        if (t == null) return null;
        StringBuilder sb = new StringBuilder();
        Throwable atual = t;
        int depth = 0;
        while (atual != null && depth < 3) {
            if (depth > 0) sb.append("\nCaused by: ");
            sb.append(atual.getClass().getName());
            if (atual.getMessage() != null) {
                sb.append(": ").append(atual.getMessage());
            }
            StackTraceElement[] frames = atual.getStackTrace();
            int limite = Math.min(frames.length, 15);
            for (int i = 0; i < limite; i++) {
                sb.append("\n  at ").append(frames[i]);
            }
            if (frames.length > limite) {
                sb.append("\n  ... +").append(frames.length - limite).append(" linhas");
            }
            atual = atual.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static String truncar(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static final class ErroEvento {
        final String assinaturaHash;
        final String nivel;
        final String versaoApp;
        final String usuario;
        final String maquina;
        final String classeOrigem;
        final String mensagem;
        final String stacktrace;

        ErroEvento(String assinaturaHash, String nivel, String versaoApp, String usuario,
                   String maquina, String classeOrigem, String mensagem, String stacktrace) {
            this.assinaturaHash = assinaturaHash;
            this.nivel = nivel;
            this.versaoApp = versaoApp;
            this.usuario = usuario;
            this.maquina = maquina;
            this.classeOrigem = classeOrigem;
            this.mensagem = mensagem;
            this.stacktrace = stacktrace;
        }
    }
}
