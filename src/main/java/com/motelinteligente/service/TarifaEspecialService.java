package com.motelinteligente.service;

import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.fazconexao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sincroniza as Datas Especiais / Tarifas de Pico cadastradas na Vitrine
 * (`vitrine_tarifas_especiais` no banco remoto) para o banco local e cache em memória,
 * aplicando a regra diretamente sobre o valor base da suíte no ERP (sem precisar lançar
 * acréscimo/adicional separado para o cliente).
 */
public class TarifaEspecialService {

    private static final Logger logger = LoggerFactory.getLogger(TarifaEspecialService.class);
    private static final TarifaEspecialService INSTANCE = new TarifaEspecialService();
    private static final long INTERVALO_SYNC_MS = 3 * 60 * 1000L; // 3 minutos

    private volatile List<TarifaEspecial> cacheTarifas = Collections.emptyList();
    private volatile long ultimoSyncMs = 0L;
    private volatile boolean localCarregado = false;
    private final AtomicBoolean sincronizando = new AtomicBoolean(false);
    private final AtomicBoolean agendadorIniciado = new AtomicBoolean(false);

    public static class TarifaEspecial {
        public final int id;
        public final String nome;
        public final LocalDateTime inicio;
        public final LocalDateTime fim;
        public final String tipoQuarto;
        public final String periodo;
        public final String modoAjuste;
        public final float valorAjuste;

        public TarifaEspecial(int id, String nome, LocalDateTime inicio, LocalDateTime fim,
                              String tipoQuarto, String periodo, String modoAjuste, float valorAjuste) {
            this.id = id;
            this.nome = nome != null ? nome.trim() : "";
            this.inicio = inicio;
            this.fim = fim;
            this.tipoQuarto = tipoQuarto != null ? tipoQuarto.trim() : "";
            this.periodo = periodo != null ? periodo.trim() : "";
            this.modoAjuste = modoAjuste != null ? modoAjuste.trim().toLowerCase(Locale.ROOT) : "percentual";
            this.valorAjuste = valorAjuste;
        }
    }

    public static class ResultadoTarifa {
        public final float valorFinal;
        public final float valorBase;
        public final boolean aplicada;
        public final String nomeTarifa;

        public ResultadoTarifa(float valorFinal, float valorBase, boolean aplicada, String nomeTarifa) {
            this.valorFinal = valorFinal;
            this.valorBase = valorBase;
            this.aplicada = aplicada;
            this.nomeTarifa = nomeTarifa;
        }
    }

    public static TarifaEspecialService getInstance() {
        return INSTANCE;
    }

    private TarifaEspecialService() {
    }

    /**
     * Inicia a carga local imediata e sincronização periódica em segundo plano com o banco remoto.
     */
    public void iniciarSincronizacaoPeriodica() {
        if (!agendadorIniciado.compareAndSet(false, true)) {
            return;
        }
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "TarifaEspecialSync");
            t.setDaemon(true);
            return t;
        });
        scheduler.submit(() -> {
            carregarDoBancoLocal();
            sincronizarDoRemoto();
        });
        scheduler.scheduleWithFixedDelay(this::sincronizarDoRemoto, 5, 5, TimeUnit.MINUTES);
    }

    private void garantirTabelaLocal(Connection conn) {
        String ddl = "CREATE TABLE IF NOT EXISTS vitrine_tarifas_especiais (" +
                "id INT NOT NULL PRIMARY KEY, " +
                "nome VARCHAR(120) NOT NULL, " +
                "data_hora_inicio DATETIME NOT NULL, " +
                "data_hora_fim DATETIME NOT NULL, " +
                "tipoquarto VARCHAR(80) DEFAULT '', " +
                "periodo VARCHAR(80) DEFAULT '', " +
                "modo_ajuste VARCHAR(20) NOT NULL DEFAULT 'percentual', " +
                "valor_ajuste DECIMAL(10,2) NOT NULL DEFAULT 0.00, " +
                "ativo TINYINT(1) DEFAULT 1" +
                ") ENGINE=InnoDB";
        try (Statement st = conn.createStatement()) {
            st.execute(ddl);
        } catch (Exception e) {
            logger.debug("[TARIFA-ESPECIAL] Falha ao garantir tabela local: {}", e.getMessage());
        }
    }

    private synchronized void carregarDoBancoLocal() {
        if (localCarregado) {
            return;
        }
        try (Connection conn = new fazconexao().conectar()) {
            if (conn == null) {
                return;
            }
            garantirTabelaLocal(conn);
            List<TarifaEspecial> lista = lerTarifas(conn);
            cacheTarifas = Collections.unmodifiableList(lista);
            localCarregado = true;
            logger.info("[TARIFA-ESPECIAL] Carregadas {} tarifa(s) especial(is) do cache local.", lista.size());
        } catch (Exception e) {
            logger.debug("[TARIFA-ESPECIAL] Não foi possível carregar tarifas do banco local: {}", e.getMessage());
        }
    }

    public void sincronizarDoRemotoAsync() {
        long agora = System.currentTimeMillis();
        if (agora - ultimoSyncMs < INTERVALO_SYNC_MS) {
            return;
        }
        if (!sincronizando.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                sincronizarDoRemotoInterno();
            } finally {
                sincronizando.set(false);
            }
        }, "TarifaEspecialSyncAsync");
        t.setDaemon(true);
        t.start();
    }

    public void sincronizarDoRemoto() {
        if (!sincronizando.compareAndSet(false, true)) {
            return;
        }
        try {
            sincronizarDoRemotoInterno();
        } finally {
            sincronizando.set(false);
        }
    }

    private void sincronizarDoRemotoInterno() {
        try (Connection rem = ConexaoRemota.getConnection()) {
            if (rem == null) {
                return;
            }
            List<TarifaEspecial> remotas = lerTarifas(rem);
            ultimoSyncMs = System.currentTimeMillis();
            cacheTarifas = Collections.unmodifiableList(remotas);
            localCarregado = true;
            salvarNoBancoLocal(remotas);
            logger.debug("[TARIFA-ESPECIAL] Sincronizadas {} tarifa(s) ativa(s) do banco remoto.", remotas.size());
        } catch (Exception e) {
            // Se a tabela ainda não foi criada no remoto (motel nunca abriu a vitrine) ou sem internet, ignora silenciosamente
            ultimoSyncMs = System.currentTimeMillis();
            logger.debug("[TARIFA-ESPECIAL] Sync remoto ignorado: {}", e.getMessage());
        }
    }

    private List<TarifaEspecial> lerTarifas(Connection conn) throws Exception {
        List<TarifaEspecial> lista = new ArrayList<>();
        String sql = "SELECT id, nome, data_hora_inicio, data_hora_fim, tipoquarto, periodo, modo_ajuste, valor_ajuste " +
                "FROM vitrine_tarifas_especiais WHERE ativo = 1 ORDER BY data_hora_inicio ASC, id ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Timestamp tsIni = rs.getTimestamp("data_hora_inicio");
                Timestamp tsFim = rs.getTimestamp("data_hora_fim");
                if (tsIni == null || tsFim == null) {
                    continue;
                }
                lista.add(new TarifaEspecial(
                        rs.getInt("id"),
                        rs.getString("nome"),
                        tsIni.toLocalDateTime(),
                        tsFim.toLocalDateTime(),
                        rs.getString("tipoquarto"),
                        rs.getString("periodo"),
                        rs.getString("modo_ajuste"),
                        rs.getFloat("valor_ajuste")
                ));
            }
        }
        return lista;
    }

    private void salvarNoBancoLocal(List<TarifaEspecial> lista) {
        try (Connection local = new fazconexao().conectar()) {
            if (local == null) {
                return;
            }
            garantirTabelaLocal(local);
            boolean autoAnt = local.getAutoCommit();
            local.setAutoCommit(false);
            try (Statement del = local.createStatement()) {
                del.executeUpdate("DELETE FROM vitrine_tarifas_especiais");
                if (!lista.isEmpty()) {
                    String ins = "INSERT INTO vitrine_tarifas_especiais " +
                            "(id, nome, data_hora_inicio, data_hora_fim, tipoquarto, periodo, modo_ajuste, valor_ajuste, ativo) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)";
                    try (PreparedStatement ps = local.prepareStatement(ins)) {
                        for (TarifaEspecial t : lista) {
                            ps.setInt(1, t.id);
                            ps.setString(2, t.nome);
                            ps.setTimestamp(3, Timestamp.valueOf(t.inicio));
                            ps.setTimestamp(4, Timestamp.valueOf(t.fim));
                            ps.setString(5, t.tipoQuarto);
                            ps.setString(6, t.periodo);
                            ps.setString(7, t.modoAjuste);
                            ps.setFloat(8, t.valorAjuste);
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
                local.commit();
            } catch (Exception ex) {
                local.rollback();
                logger.debug("[TARIFA-ESPECIAL] Erro ao gravar cache local: {}", ex.getMessage());
            } finally {
                local.setAutoCommit(autoAnt);
            }
        } catch (Exception e) {
            logger.debug("[TARIFA-ESPECIAL] Falha ao abrir conexão local para cache: {}", e.getMessage());
        }
    }

    /**
     * Aplica a tarifa especial mais específica para a data/hora de entrada, categoria da suíte e período.
     * Prioridade idêntica à Vitrine: (categoria + período) > (categoria) > (período) > (geral).
     */
    public ResultadoTarifa aplicarTarifa(String dataHoraEntradaStr, String tipoQuarto, String periodoDesc, float valorBase) {
        return aplicarTarifa(parseDataHora(dataHoraEntradaStr), tipoQuarto, periodoDesc, valorBase);
    }

    public ResultadoTarifa aplicarTarifa(LocalDateTime entrada, String tipoQuarto, String periodoDesc, float valorBase) {
        if (!localCarregado) {
            carregarDoBancoLocal();
        }
        sincronizarDoRemotoAsync();

        List<TarifaEspecial> lista = cacheTarifas;
        if (lista == null || lista.isEmpty() || valorBase <= 0f) {
            return new ResultadoTarifa(valorBase, valorBase, false, null);
        }

        LocalDateTime ref = entrada != null ? entrada : LocalDateTime.now();
        String tipoNorm = tipoQuarto != null ? tipoQuarto.trim().toLowerCase(Locale.ROOT) : "";
        String perNorm = periodoDesc != null ? periodoDesc.trim().toLowerCase(Locale.ROOT) : "";

        TarifaEspecial melhor = null;
        int melhorScore = -1;
        int melhorId = -1;

        for (TarifaEspecial t : lista) {
            if (ref.isBefore(t.inicio) || ref.isAfter(t.fim)) {
                continue;
            }
            String tTipo = t.tipoQuarto.toLowerCase(Locale.ROOT);
            String tPer = t.periodo.toLowerCase(Locale.ROOT);

            if (!tTipo.isEmpty() && !tTipo.equals(tipoNorm)) {
                continue;
            }
            if (!tPer.isEmpty() && !tPer.equals(perNorm)) {
                continue;
            }

            int score = (!tTipo.isEmpty() ? 2 : 0) + (!tPer.isEmpty() ? 1 : 0);
            if (score > melhorScore || (score == melhorScore && t.id > melhorId)) {
                melhor = t;
                melhorScore = score;
                melhorId = t.id;
            }
        }

        if (melhor == null) {
            return new ResultadoTarifa(valorBase, valorBase, false, null);
        }

        float valorFinal;
        if ("fixo".equals(melhor.modoAjuste)) {
            valorFinal = Math.max(0f, melhor.valorAjuste);
        } else if ("acrescimo".equals(melhor.modoAjuste)) {
            valorFinal = Math.max(0f, valorBase + melhor.valorAjuste);
        } else {
            valorFinal = Math.max(0f, valorBase * (1f + (melhor.valorAjuste / 100f)));
        }
        valorFinal = Math.round(valorFinal * 100.0f) / 100.0f;

        return new ResultadoTarifa(valorFinal, valorBase, true, melhor.nome);
    }

    public static LocalDateTime parseDataHora(String raw) {
        if (raw == null || raw.trim().isEmpty() || "N/A".equalsIgnoreCase(raw.trim())) {
            return LocalDateTime.now();
        }
        try {
            String s = raw.trim().replace("T", " ");
            if (s.length() == 16) {
                s = s + ":00";
            }
            return Timestamp.valueOf(s).toLocalDateTime();
        } catch (Exception e) {
            return LocalDateTime.now();
        }
    }
}
