package com.motelinteligente.dados;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.Connection;
import java.sql.SQLException;

public class ConexaoRemota {

    private static final Logger log = LogManager.getLogger(ConexaoRemota.class);

    private static volatile HikariDataSource remoteDataSource;
    private static volatile boolean tabelasRemotasInicializadas = false;

    static {
        inicializarDataSource();
    }

    private static synchronized void inicializarDataSource() {
        if (remoteDataSource != null && !remoteDataSource.isClosed()) {
            return;
        }
        try {
            HikariConfig remoteConfig = new HikariConfig();
            remoteConfig.setJdbcUrl(CarregarVariaveis.getRemoteDbUrl());
            remoteConfig.setUsername(CarregarVariaveis.getUser());
            remoteConfig.setPassword(CarregarVariaveis.getPassword());
            remoteConfig.setMaximumPoolSize(5); // menos conexões para remoto
            remoteConfig.setMinimumIdle(0);
            remoteConfig.setIdleTimeout(300_000); // 5 minutos
            remoteConfig.setMaxLifetime(600_000); // 10 minutos
            remoteConfig.setKeepaliveTime(60_000); // ping a cada 1 min
            remoteConfig.setConnectionTimeout(15_000); // 15s
            remoteConfig.setInitializationFailTimeout(-1); // Não quebra na inicialização se a internet oscilar
            remoteConfig.setConnectionTestQuery("SELECT 1");

            remoteDataSource = new HikariDataSource(remoteConfig);
            inicializarBancoDeDadosRemoto();

        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            if (ehErroTransitorioRede(msg)) {
                log.warn("Conexão remota temporariamente indisponível na inicialização: {}", msg);
            } else {
                log.error("Falha ao inicializar conexão remota: " + msg, e);
            }
            remoteDataSource = null;
        }
    }

    private static boolean ehErroTransitorioRede(String msg) {
        if (msg == null) return false;
        String lower = msg.toLowerCase();
        return lower.contains("communications link failure")
                || lower.contains("connection timed out")
                || lower.contains("connect timed out")
                || lower.contains("unknownhostexception")
                || lower.contains("connection refused");
    }

    private static void inicializarBancoDeDadosRemoto() {
        String sqlVendasAvulsas = "CREATE TABLE IF NOT EXISTS vendas_avulsas (" +
                "  id INT NOT NULL AUTO_INCREMENT," +
                "  idcaixa INT NOT NULL," +
                "  idproduto INT NOT NULL," +
                "  descricao VARCHAR(255) NOT NULL," +
                "  quantidade INT NOT NULL," +
                "  valorunidade FLOAT NOT NULL," +
                "  valortotal FLOAT NOT NULL," +
                "  tipo VARCHAR(50) NOT NULL," +
                "  formapagamento VARCHAR(50) NOT NULL," +
                "  usuario VARCHAR(100) NOT NULL," +
                "  horario TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "  PRIMARY KEY (id)," +
                "  KEY idx_vendas_avulsas_idcaixa (idcaixa)," +
                "  KEY idx_vendas_avulsas_idproduto (idproduto)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;";

        String sqlDespesas = "CREATE TABLE IF NOT EXISTS despesas (" +
                "  id INT NOT NULL AUTO_INCREMENT," +
                "  idcaixa INT DEFAULT NULL," +
                "  descricao VARCHAR(255) NOT NULL," +
                "  categoria VARCHAR(100) NOT NULL," +
                "  valor FLOAT NOT NULL," +
                "  formapagamento VARCHAR(50) NOT NULL," +
                "  status VARCHAR(20) NOT NULL DEFAULT 'pago'," +
                "  usuario VARCHAR(100) NOT NULL," +
                "  horario TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "  PRIMARY KEY (id)," +
                "  KEY idx_despesas_idcaixa (idcaixa)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;";

        String sqlRetiradas = "CREATE TABLE IF NOT EXISTS retiradas_caixa (" +
                "  id INT NOT NULL AUTO_INCREMENT," +
                "  idcaixa INT NOT NULL," +
                "  valor FLOAT NOT NULL," +
                "  quem VARCHAR(100) NOT NULL," +
                "  justificativa VARCHAR(255) NOT NULL," +
                "  usuario VARCHAR(100) NOT NULL," +
                "  horario TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "  PRIMARY KEY (id)," +
                "  KEY idx_retiradas_caixa_idcaixa (idcaixa)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;";

        String sqlAuditoria = "CREATE TABLE IF NOT EXISTS auditoria_locacoes (" +
                "  id INT NOT NULL AUTO_INCREMENT," +
                "  idlocacao INT NOT NULL," +
                "  usuario VARCHAR(100) NOT NULL," +
                "  horario TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                "  campo_alterado VARCHAR(100) NOT NULL," +
                "  valor_antigo VARCHAR(255) DEFAULT NULL," +
                "  valor_novo VARCHAR(255) DEFAULT NULL," +
                "  PRIMARY KEY (id)," +
                "  KEY idx_auditoria_locacoes_idlocacao (idlocacao)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb3;";

        String sqlTelemetria = "CREATE TABLE IF NOT EXISTS sistema_telemetria (" +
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
                ") ENGINE=InnoDB;";

        try (Connection link = remoteDataSource.getConnection();
             java.sql.Statement stmt = link.createStatement()) {
            try { stmt.executeUpdate(sqlTelemetria); } catch (Exception exTel) {
                log.warn("Erro ao criar sistema_telemetria: " + exTel.getMessage());
            }
            stmt.executeUpdate(sqlVendasAvulsas);
            stmt.executeUpdate(sqlDespesas);
            stmt.executeUpdate(sqlRetiradas);
            stmt.executeUpdate(sqlAuditoria);
            tabelasRemotasInicializadas = true;
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            if (ehErroTransitorioRede(msg)) {
                log.warn("Sem internet no momento para verificar tabelas remotas (tentará novamente depois): {}", msg);
            } else {
                log.error("Erro ao inicializar tabelas no banco de dados remoto: " + msg, e);
            }
        }
    }

    public static Connection getConnection() throws SQLException {
        if (remoteDataSource == null || remoteDataSource.isClosed()) {
            inicializarDataSource();
            if (remoteDataSource == null) {
                throw new SQLException("Não foi possível inicializar remoteDataSource.");
            }
        }
        Connection conn = remoteDataSource.getConnection();
        if (!tabelasRemotasInicializadas) {
            new Thread(ConexaoRemota::inicializarBancoDeDadosRemoto, "InitTabelasRemotas").start();
        }
        return conn;
    }

    public static void fecharPool() {
        if (remoteDataSource != null) {
            //log.info("Fechando pool de conexões remotas...");
            remoteDataSource.close();
            remoteDataSource = null;
        }
    }
}
