package com.motelinteligente.dados;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BackupExecutor {

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
    private static final Logger logger = LoggerFactory.getLogger(BackupExecutor.class);

    public void start() {
        // O scheduler é iniciado, mas as variáveis já foram carregadas no construtor
        scheduler.scheduleAtFixedRate(this::processQueue, 0, 2, TimeUnit.SECONDS);
    }

    private void processQueue() {
        if (BackupQueueManager.getInstance().isEmpty()) {
            return;
        }

        try (Connection linkOnline = ConexaoRemota.getConnection(); Statement stmt = linkOnline.createStatement()) {

            BackupTask task;

            // O loop processa todas as tarefas da fila usando a mesma conexão e statement
            while ((task = BackupQueueManager.getInstance().peekTask()) != null) {
                try {
                    task = BackupQueueManager.getInstance().takeTask(); // Remove antes de executar
                    stmt.execute(task.getSqlCommand());
                    logger.info("Backup executado para o comando SQL: " + task.getSqlCommand());
                } catch (SQLException e) {
                    if (tentarAutocorrigirSchemaEReexecutar(linkOnline, stmt, task, e)) {
                        continue;
                    }

                    logger.error("Ocorreu um erro ao executar a tarefa: " + e.getMessage(), e);

                    // Tabelas auxiliares de auditoria/estoque não devem travar a recepção com popup modal
                    String sqlLower = task != null && task.getSqlCommand() != null
                            ? task.getSqlCommand().toLowerCase() : "";
                    if (!sqlLower.contains("auditoria_eventos") && !sqlLower.contains("estoque_movimentacoes")) {
                        String mensagem = "Ocorreu um erro ao executar a tarefa:\n\n"
                                + e.getMessage()
                                + "\n\nAvise o suporte sobre este erro.";

                        SwingUtilities.invokeLater(() -> {
                            JOptionPane.showMessageDialog(null, mensagem, "Erro de SQL", JOptionPane.ERROR_MESSAGE);
                        });
                    }
                    logger.warn("Tarefa removida da fila devido a erro: " + task.getSqlCommand());
                    break;
                }
            }

        } catch (SQLException e) {
            // Este bloco trata erros na criação da conexão ou do statement
            logger.error("Falha ao obter conexão ou criar statement: " + e.getMessage(), e);
            SwingUtilities.invokeLater(() -> {
                JOptionPane.showMessageDialog(null,
                        "Erro na conexão ao banco de dados.",
                        "Erro de Conexão",
                        JOptionPane.ERROR_MESSAGE);
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // Restaura o status de interrupção
            logger.error("Thread do executor de backup foi interrompida: " + e.getMessage());
        }

    }

    /**
     * Se o erro no banco remoto for tabela/coluna nova ainda não criada (auditoria_eventos,
     * estoque_movimentacoes ou novas colunas de produtos), cria a estrutura na hora e reexecuta
     * o comando sem incomodar a recepção nem perder o dado.
     */
    private boolean tentarAutocorrigirSchemaEReexecutar(Connection linkOnline, Statement stmt, BackupTask task, SQLException erro) {
        if (task == null || task.getSqlCommand() == null || erro == null) {
            return false;
        }
        String msg = erro.getMessage() != null ? erro.getMessage().toLowerCase() : "";
        String sql = task.getSqlCommand();
        String sqlLower = sql.toLowerCase();

        boolean corrigido = false;
        try {
            if (msg.contains("doesn't exist") && (msg.contains("auditoria_eventos") || sqlLower.contains("auditoria_eventos"))) {
                logger.warn("[BACKUP] Tabela remota auditoria_eventos ausente; criando automaticamente e reexecutando...");
                com.motelinteligente.service.AuditoriaService.garantirTabelaNaConexao(linkOnline);
                corrigido = true;
            } else if ((msg.contains("doesn't exist") && (msg.contains("estoque_movimentacoes") || sqlLower.contains("estoque_movimentacoes")))
                    || (msg.contains("unknown column") && (msg.contains("codigo_barras") || msg.contains("preco_custo") || msg.contains("estoque_minimo")))) {
                logger.warn("[BACKUP] Estrutura remota de estoque/produtos ausente; atualizando schema automaticamente e reexecutando...");
                fprodutos.garantirEstruturaEstoqueNaConexao(linkOnline);
                corrigido = true;
            }

            if (corrigido) {
                stmt.execute(sql);
                logger.info("[BACKUP] Schema remoto corrigido e comando reexecutado com sucesso: {}", sql);
                return true;
            }
        } catch (Exception ex) {
            logger.error("[BACKUP] Falha na autocorreção de schema remoto: {}", ex.getMessage(), ex);
        }
        return false;
    }
}
