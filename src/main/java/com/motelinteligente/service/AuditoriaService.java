package com.motelinteligente.service;

import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fazconexao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Registra eventos críticos de operação/antifraude na tabela `auditoria_eventos`
 * de forma assíncrona (não bloqueia a recepção e replica automaticamente para o banco remoto).
 */
public class AuditoriaService {

    private static final Logger logger = LoggerFactory.getLogger(AuditoriaService.class);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "AuditoriaEventosWorker");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean tabelaGarantida = false;
    private static volatile boolean tabelaRemotaGarantida = false;

    private static final String SQL_CREATE_TABLE =
            "CREATE TABLE IF NOT EXISTS auditoria_eventos (" +
            "  id INT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
            "  data_hora TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
            "  usuario VARCHAR(100) NOT NULL," +
            "  id_caixa INT DEFAULT 0," +
            "  tipo VARCHAR(60) NOT NULL," +
            "  severidade VARCHAR(20) NOT NULL DEFAULT 'INFO'," +
            "  numero_quarto INT DEFAULT NULL," +
            "  id_locacao INT DEFAULT NULL," +
            "  valor DECIMAL(10,2) DEFAULT 0.00," +
            "  detalhes VARCHAR(400) DEFAULT NULL," +
            "  INDEX idx_aud_data (data_hora)," +
            "  INDEX idx_aud_tipo (tipo)," +
            "  INDEX idx_aud_usuario (usuario)" +
            ") ENGINE=InnoDB";

    public static void garantirTabelaNaConexao(Connection conn) throws java.sql.SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate(SQL_CREATE_TABLE);
        }
    }

    private static void garantirTabelaRemota() {
        if (tabelaRemotaGarantida) return;
        try (Connection rem = com.motelinteligente.dados.ConexaoRemota.getConnection()) {
            garantirTabelaNaConexao(rem);
            tabelaRemotaGarantida = true;
        } catch (Exception e) {
            logger.debug("[AUDITORIA] Remoto indisponível ao garantir tabela (tentará depois): {}", e.getMessage());
        }
    }

    public static void registrar(String tipo, String severidade, Integer numeroQuarto, Integer idLocacao, double valor, String detalhes) {
        final String usuario;
        final int idCaixa;
        try {
            configGlobal cfg = configGlobal.getInstance();
            String u = cfg.getUsuario();
            usuario = (u != null && !u.trim().isEmpty()) ? u.trim() : "sistema";
            idCaixa = cfg.getCaixa();
        } catch (Exception e) {
            logger.debug("[AUDITORIA] Falha ao obter contexto do usuário: {}", e.getMessage());
            return;
        }

        final String tipoLimpo = truncar(tipo != null ? tipo : "EVENTO", 60);
        final String sevLimpa = truncar(severidade != null ? severidade : "INFO", 20);
        final String detLimpo = truncar(detalhes, 390);

        EXECUTOR.submit(() -> {
            garantirTabelaRemota();
            try (Connection conn = new fazconexao().conectar()) {
                if (conn == null) return;
                if (!tabelaGarantida) {
                    try (Statement st = conn.createStatement()) {
                        st.executeUpdate(SQL_CREATE_TABLE);
                        tabelaGarantida = true;
                    } catch (Exception ex) {
                        logger.warn("[AUDITORIA] Não foi possível garantir tabela auditoria_eventos: {}", ex.getMessage());
                    }
                }

                String sql = "INSERT INTO auditoria_eventos (usuario, id_caixa, tipo, severidade, numero_quarto, id_locacao, valor, detalhes) " +
                             "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, usuario);
                    ps.setInt(2, idCaixa);
                    ps.setString(3, tipoLimpo);
                    ps.setString(4, sevLimpa);
                    if (numeroQuarto != null && numeroQuarto > 0) ps.setInt(5, numeroQuarto);
                    else ps.setNull(5, java.sql.Types.INTEGER);
                    if (idLocacao != null && idLocacao > 0) ps.setInt(6, idLocacao);
                    else ps.setNull(6, java.sql.Types.INTEGER);
                    ps.setDouble(7, valor);
                    ps.setString(8, detLimpo);
                    ps.executeUpdate();
                }
            } catch (Exception e) {
                logger.warn("[AUDITORIA] Falha ao gravar evento {}: {}", tipoLimpo, e.getMessage());
            }
        });
    }

    private static String truncar(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
