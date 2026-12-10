package com.motelinteligente.service;

import com.motelinteligente.dados.CarregarVariaveis;
import com.motelinteligente.dados.CheckSincronia;
import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.configGlobal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Envia telemetria leve (versão, heartbeat, último backup, fila de sincronia, máquina e status de atualização)
 * para a tabela `sistema_telemetria` no banco remoto, consumida pelo Sistema Gerente.
 */
public class TelemetriaService {

    private static final Logger logger = LoggerFactory.getLogger(TelemetriaService.class);
    private static final TelemetriaService INSTANCE = new TelemetriaService();
    private static final long INTERVALO_MINUTOS = 3;

    private final Timestamp uptimeInicio = new Timestamp(System.currentTimeMillis());
    private volatile String versaoDetectada;
    private volatile String statusAtualizacao = "OK";
    private volatile boolean tabelaRemotaGarantida = false;
    private ScheduledExecutorService scheduler;

    private static final String SQL_CREATE_TELEMETRIA =
            "CREATE TABLE IF NOT EXISTS sistema_telemetria (" +
            "  id INT NOT NULL PRIMARY KEY," +
            "  filial VARCHAR(100) NOT NULL," +
            "  versao_app VARCHAR(40) DEFAULT NULL," +
            "  ultima_atualizacao TIMESTAMP NULL DEFAULT NULL," +
            "  ultimo_heartbeat TIMESTAMP NULL DEFAULT NULL," +
            "  ultimo_backup TIMESTAMP NULL DEFAULT NULL," +
            "  sincronia_ok TINYINT(1) DEFAULT 1," +
            "  pendentes_sincronia INT DEFAULT 0," +
            "  usuario_logado VARCHAR(100) DEFAULT NULL," +
            "  maquina VARCHAR(120) DEFAULT NULL," +
            "  sistema_operacional VARCHAR(120) DEFAULT NULL," +
            "  java_versao VARCHAR(60) DEFAULT NULL," +
            "  uptime_inicio TIMESTAMP NULL DEFAULT NULL," +
            "  status_atualizacao VARCHAR(255) DEFAULT NULL" +
            ") ENGINE=InnoDB";

    private void garantirTabelaRemota(Connection conn) {
        if (tabelaRemotaGarantida) return;
        try (java.sql.Statement st = conn.createStatement()) {
            st.executeUpdate(SQL_CREATE_TELEMETRIA);
            tabelaRemotaGarantida = true;
        } catch (Exception e) {
            logger.warn("[TELEMETRIA] Erro ao garantir sistema_telemetria: {}", e.getMessage());
        }
    }

    private TelemetriaService() {
        this.versaoDetectada = detectarVersaoAtual();
    }

    public static TelemetriaService getInstance() {
        return INSTANCE;
    }

    public synchronized void iniciar() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "TelemetriaRemota");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::enviarHeartbeatSeguro, 5, INTERVALO_MINUTOS * 60, TimeUnit.SECONDS);
        logger.info("[TELEMETRIA] Serviço iniciado (versão={}, intervalo={} min).", versaoDetectada, INTERVALO_MINUTOS);
    }

    public String getVersaoAtual() {
        return versaoDetectada;
    }

    public void registrarStatusAtualizacao(String mensagem) {
        this.statusAtualizacao = mensagem != null ? truncar(mensagem, 240) : "OK";
        new Thread(this::enviarHeartbeatSeguro, "TelemetriaStatusUpdate").start();
    }

    public void enviarHeartbeatAgora() {
        new Thread(this::enviarHeartbeatSeguro, "TelemetriaHeartbeatNow").start();
    }

    private void enviarHeartbeatSeguro() {
        try (Connection conn = ConexaoRemota.getConnection()) {
            garantirTabelaRemota(conn);
            String filial = CarregarVariaveis.getFilial();
            if (filial == null || filial.trim().isEmpty()) filial = "desconhecida";
            filial = filial.trim().toLowerCase();

            // Detecta se houve mudança de versão em relação à última registrada no remoto
            String versaoAnterior = null;
            Timestamp ultimaAtualizacaoAnterior = null;
            try (PreparedStatement psRead = conn.prepareStatement(
                    "SELECT versao_app, ultima_atualizacao FROM sistema_telemetria WHERE id = 1 LIMIT 1");
                 ResultSet rs = psRead.executeQuery()) {
                if (rs.next()) {
                    versaoAnterior = rs.getString("versao_app");
                    ultimaAtualizacaoAnterior = rs.getTimestamp("ultima_atualizacao");
                }
            } catch (Exception ignored) {
            }

            Timestamp agora = new Timestamp(System.currentTimeMillis());
            Timestamp ultimaAtualizacao = ultimaAtualizacaoAnterior;
            if (ultimaAtualizacao == null || (versaoAnterior != null && !versaoAnterior.equals(versaoDetectada))) {
                ultimaAtualizacao = agora;
            }

            long tsSync = CheckSincronia.getUltimaSincroniaTimestamp();
            Timestamp ultimoBackup = tsSync > 0 ? new Timestamp(tsSync) : null;
            boolean syncOk = CheckSincronia.isUltimaSincroniaOk();
            int pendentes = CheckSincronia.getPendentesSincronia();

            String usuario = null;
            try {
                usuario = configGlobal.getInstance().getUsuario();
            } catch (Exception ignored) {
            }

            String maquina = "Desconhecido";
            try {
                maquina = InetAddress.getLocalHost().getHostName();
            } catch (Exception ignored) {
            }

            String os = truncar(System.getProperty("os.name", "") + " " + System.getProperty("os.version", ""), 115);
            String javaVer = truncar(System.getProperty("java.version", ""), 55);

            String sql = "INSERT INTO sistema_telemetria "
                    + "(id, filial, versao_app, ultima_atualizacao, ultimo_heartbeat, ultimo_backup, "
                    + " sincronia_ok, pendentes_sincronia, usuario_logado, maquina, sistema_operacional, "
                    + " java_versao, uptime_inicio, status_atualizacao) "
                    + "VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE "
                    + "filial = VALUES(filial), "
                    + "versao_app = VALUES(versao_app), "
                    + "ultima_atualizacao = VALUES(ultima_atualizacao), "
                    + "ultimo_heartbeat = VALUES(ultimo_heartbeat), "
                    + "ultimo_backup = COALESCE(VALUES(ultimo_backup), ultimo_backup), "
                    + "sincronia_ok = VALUES(sincronia_ok), "
                    + "pendentes_sincronia = VALUES(pendentes_sincronia), "
                    + "usuario_logado = VALUES(usuario_logado), "
                    + "maquina = VALUES(maquina), "
                    + "sistema_operacional = VALUES(sistema_operacional), "
                    + "java_versao = VALUES(java_versao), "
                    + "uptime_inicio = VALUES(uptime_inicio), "
                    + "status_atualizacao = VALUES(status_atualizacao)";

            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, filial);
                ps.setString(2, versaoDetectada);
                ps.setTimestamp(3, ultimaAtualizacao);
                ps.setTimestamp(4, agora);
                if (ultimoBackup != null) {
                    ps.setTimestamp(5, ultimoBackup);
                } else {
                    ps.setNull(5, java.sql.Types.TIMESTAMP);
                }
                ps.setInt(6, syncOk ? 1 : 0);
                ps.setInt(7, pendentes);
                ps.setString(8, truncar(usuario, 95));
                ps.setString(9, truncar(maquina, 115));
                ps.setString(10, os);
                ps.setString(11, javaVer);
                ps.setTimestamp(12, uptimeInicio);
                ps.setString(13, truncar(statusAtualizacao, 240));
                ps.executeUpdate();
            }
        } catch (Exception e) {
            logger.debug("[TELEMETRIA] Falha ao enviar heartbeat (provavelmente offline): {}", e.getMessage());
        }
    }

    private static String detectarVersaoAtual() {
        // 1. Tenta ler pom.properties embutido no JAR/EXE pelo Maven
        try (InputStream is = TelemetriaService.class.getResourceAsStream(
                "/META-INF/maven/com.motelinteligente/MotelInteligente/pom.properties")) {
            if (is != null) {
                Properties p = new Properties();
                p.load(is);
                String v = p.getProperty("version");
                if (v != null && !v.trim().isEmpty()) {
                    return v.trim();
                }
            }
        } catch (Exception ignored) {
        }

        // 2. Tenta ler Implementation-Version do manifest
        try {
            Package pkg = TelemetriaService.class.getPackage();
            if (pkg != null && pkg.getImplementationVersion() != null && !pkg.getImplementationVersion().isEmpty()) {
                return pkg.getImplementationVersion().trim();
            }
        } catch (Exception ignored) {
        }

        // 3. Procura arquivo MotelInteligente-X.Y.Z.exe ou .jar na pasta atual
        try (Stream<Path> walk = Files.list(Paths.get("").toAbsolutePath())) {
            Pattern pat = Pattern.compile("MotelInteligente-([0-9]+\\.[0-9]+\\.[0-9]+).*\\.(exe|jar)", Pattern.CASE_INSENSITIVE);
            String encontrada = walk
                    .map(p -> p.getFileName().toString())
                    .map(name -> {
                        Matcher m = pat.matcher(name);
                        return m.matches() ? m.group(1) : null;
                    })
                    .filter(v -> v != null)
                    .findFirst()
                    .orElse(null);
            if (encontrada != null) {
                return encontrada;
            }
        } catch (Exception ignored) {
        }

        return "1.1.44";
    }

    private static String truncar(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
