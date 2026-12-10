package com.motelinteligente.service;

import com.motelinteligente.dados.CarregarVariaveis;
import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.fazconexao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.*;

/**
 * Serviço de validação de licença online/offline respaldado na tabela `licenca_local` do MySQL local
 * com assinatura HMAC-SHA256 e proteção anti-adulteração de relógio baseada no histórico de locações.
 *
 * Regras:
 *  - Fonte oficial: tabela `mensalidade` no banco remoto (status = 'approved', maior `referente`).
 *  - Sempre que online, sincroniza e assina o espelho em `licenca_local` no MySQL local.
 *  - Offline: valida a assinatura HMAC-SHA256 em `licenca_local` e compara o relógio do PC com
 *    `maior_data_vista` e `MAX(horainicio)` de `registralocado`.
 *  - Vencimento: dia 10 do mês seguinte à última `referente` paga.
 *  - 75 a 89 dias de atraso (últimos 15 dias): AVISO_CRITICO (alerta vermelho com contagem regressiva).
 *  - >= 90 dias de atraso (ou assinatura adulterada / relógio retrocedido / sem licença local): BLOQUEADO.
 */
public class LicencaService {

    private static final Logger logger = LoggerFactory.getLogger(LicencaService.class);
    private static final LicencaService INSTANCE = new LicencaService();

    public static final int DIA_VENCIMENTO = 10;
    public static final int DIAS_LIMITE_BLOQUEIO = 60;
    public static final int DIAS_INICIO_AVISO_CRITICO = 45; // últimos 15 dias
    private static final int TOLERANCIA_RELOGIO_DIAS = 3;
    private static final int TIMEOUT_REMOTO_SEGUNDOS = 5;

    public enum Estado {
        EM_DIA,
        PROXIMO_VENCIMENTO,
        ATRASO_LEVE,
        AVISO_CRITICO,
        BLOQUEADO_ATRASO,
        BLOQUEADO_ADULTERADA,
        BLOQUEADO_RELOGIO,
        BLOQUEADO_SEM_VALIDACAO
    }

    public static class StatusLicenca {
        private final Estado estado;
        private final LocalDate referentePago;
        private final LocalDate dataVencimento;
        private final long diasAtraso;
        private final long diasRestantesParaBloqueio;
        private final boolean validadoOnlineAgora;
        private final String mensagemDetalhada;

        public StatusLicenca(Estado estado, LocalDate referentePago, LocalDate dataVencimento,
                             long diasAtraso, long diasRestantesParaBloqueio,
                             boolean validadoOnlineAgora, String mensagemDetalhada) {
            this.estado = estado;
            this.referentePago = referentePago;
            this.dataVencimento = dataVencimento;
            this.diasAtraso = diasAtraso;
            this.diasRestantesParaBloqueio = diasRestantesParaBloqueio;
            this.validadoOnlineAgora = validadoOnlineAgora;
            this.mensagemDetalhada = mensagemDetalhada;
        }

        public Estado getEstado() { return estado; }
        public LocalDate getReferentePago() { return referentePago; }
        public LocalDate getDataVencimento() { return dataVencimento; }
        public long getDiasAtraso() { return diasAtraso; }
        public long getDiasRestantesParaBloqueio() { return diasRestantesParaBloqueio; }
        public boolean isValidadoOnlineAgora() { return validadoOnlineAgora; }
        public String getMensagemDetalhada() { return mensagemDetalhada; }

        public boolean isBloqueado() {
            return estado == Estado.BLOQUEADO_ATRASO
                    || estado == Estado.BLOQUEADO_ADULTERADA
                    || estado == Estado.BLOQUEADO_RELOGIO
                    || estado == Estado.BLOQUEADO_SEM_VALIDACAO;
        }

        public boolean isAvisoCritico() {
            return estado == Estado.AVISO_CRITICO;
        }
    }

    private volatile StatusLicenca ultimoStatus;
    private volatile long ultimoPopupBloqueioMs = 0L;
    private volatile boolean tabelaLocalGarantida = false;

    private static final String SQL_CREATE_LICENCA_LOCAL =
            "CREATE TABLE IF NOT EXISTS licenca_local (" +
            "  id INT NOT NULL PRIMARY KEY," +
            "  filial VARCHAR(100) NOT NULL," +
            "  referente_pago DATE DEFAULT NULL," +
            "  ultimo_check_online TIMESTAMP NULL DEFAULT NULL," +
            "  maior_data_vista DATE NOT NULL," +
            "  assinatura VARCHAR(128) NOT NULL" +
            ") ENGINE=InnoDB";

    private void garantirTabelaLocal(Connection conn) {
        if (tabelaLocalGarantida) return;
        try (java.sql.Statement st = conn.createStatement()) {
            st.executeUpdate(SQL_CREATE_LICENCA_LOCAL);
            tabelaLocalGarantida = true;
        } catch (Exception e) {
            logger.error("[LICENCA] Erro ao garantir criação da tabela licenca_local: {}", e.getMessage());
        }
    }

    private LicencaService() {
    }

    public static LicencaService getInstance() {
        return INSTANCE;
    }

    /**
     * Retorna se o sistema está atualmente bloqueado para iniciar novas locações.
     */
    public boolean isBloqueadoParaNovasLocacoes() {
        StatusLicenca st = ultimoStatus;
        return st != null && st.isBloqueado();
    }

    public StatusLicenca getUltimoStatus() {
        return ultimoStatus;
    }

    public boolean podeExibirPopupBloqueioAgora() {
        long agora = System.currentTimeMillis();
        if (agora - ultimoPopupBloqueioMs > 4000L) {
            ultimoPopupBloqueioMs = agora;
            return true;
        }
        return false;
    }

    /**
     * Executa a verificação completa de licença:
     * 1) Se tentarRemoto=true, tenta consultar o banco remoto com timeout curto e atualizar `licenca_local`.
     * 2) Se offline ou erro remoto, valida `licenca_local` via HMAC-SHA256 e proteção de relógio.
     */
    public StatusLicenca verificarLicenca(boolean tentarRemoto) {
        String filial = obterFilialNormalizada();
        LocalDate hojeSistema = LocalDate.now();
        LocalDate maiorDataLocacao = obterMaiorDataLocacaoLocal();

        // 1. Tenta validação online primeiro (rápida, com timeout)
        if (tentarRemoto) {
            ResultadoRemoto rem = consultarRemotoComTimeout();
            if (rem.conectado) {
                LocalDate maiorDataVista = maxDate(hojeSistema, maiorDataLocacao);
                LocalDate refParaAvaliar = rem.referentePago;
                if (refParaAvaliar == null) {
                    // Nunca teve pagamento aprovado ainda: usa referência da primeira locação para contar carência
                    LocalDate primeiraLoc = obterPrimeiraDataLocacaoLocal();
                    refParaAvaliar = (primeiraLoc != null)
                            ? primeiraLoc.withDayOfMonth(1).minusMonths(1)
                            : hojeSistema.withDayOfMonth(1);
                }
                salvarLicencaLocal(filial, refParaAvaliar, maiorDataVista);
                StatusLicenca st = avaliarAtraso(refParaAvaliar, maiorDataVista, true);
                this.ultimoStatus = st;
                logger.info("[LICENCA] Validado ONLINE (filial={}, quitadoAte={}, estado={}, diasAtraso={})",
                        filial, refParaAvaliar, st.getEstado(), st.getDiasAtraso());
                return st;
            }
        }

        // 2. Fallback OFFLINE via tabela `licenca_local`
        RegistroLocal reg = lerLicencaLocal();
        if (reg == null) {
            StatusLicenca st = new StatusLicenca(
                    Estado.BLOQUEADO_SEM_VALIDACAO,
                    null,
                    null,
                    0,
                    0,
                    false,
                    "Não foi possível conectar ao servidor e ainda não há licença validada neste computador.\n"
                            + "Conecte-se à internet e clique em \"Revalidar Agora\" para liberar o acesso."
            );
            this.ultimoStatus = st;
            logger.warn("[LICENCA] Bloqueado OFFLINE: sem registro em licenca_local.");
            return st;
        }

        // Verifica integridade (filial + assinatura HMAC-SHA256)
        String assinaturaEsperada = gerarAssinatura(reg.filial, reg.referentePago, reg.ultimoCheckEpochSec, reg.maiorDataVista);
        if (!reg.filial.equalsIgnoreCase(filial) || !assinaturaConstanteIgual(assinaturaEsperada, reg.assinatura)) {
            StatusLicenca st = new StatusLicenca(
                    Estado.BLOQUEADO_ADULTERADA,
                    reg.referentePago,
                    null,
                    0,
                    0,
                    false,
                    "Os dados locais de licença foram modificados ou pertencem a outra unidade.\n"
                            + "Conecte-se à internet e clique em \"Revalidar Agora\" para restaurar a licença."
            );
            this.ultimoStatus = st;
            logger.error("[LICENCA] BLOQUEADO: assinatura HMAC inválida na tabela licenca_local!");
            return st;
        }

        // Proteção anti-fraude de relógio do Windows
        LocalDate maiorReferenciaTemporal = maxDate(reg.maiorDataVista, maiorDataLocacao);
        if (maiorReferenciaTemporal != null && hojeSistema.isBefore(maiorReferenciaTemporal.minusDays(TOLERANCIA_RELOGIO_DIAS))) {
            StatusLicenca st = new StatusLicenca(
                    Estado.BLOQUEADO_RELOGIO,
                    reg.referentePago,
                    null,
                    0,
                    0,
                    false,
                    "A data do relógio deste computador (" + formatarData(hojeSistema) + ") está atrasada em relação ao último registro do sistema ("
                            + formatarData(maiorReferenciaTemporal) + ").\nCorrija a data/hora do Windows ou conecte-se à internet para revalidar."
            );
            this.ultimoStatus = st;
            logger.error("[LICENCA] BLOQUEADO: relógio do Windows retrocedido (hoje={}, referencia={})",
                    hojeSistema, maiorReferenciaTemporal);
            return st;
        }

        // Data efetiva nunca volta no tempo
        LocalDate dataEfetiva = maxDate(hojeSistema, maiorReferenciaTemporal);

        // Atualiza marca d'água `maior_data_vista` se avançou (mantendo referente_pago e ultimo_check originais)
        if (reg.maiorDataVista == null || dataEfetiva.isAfter(reg.maiorDataVista)) {
            atualizarMaiorDataVistaLocal(reg, dataEfetiva);
        }

        StatusLicenca st = avaliarAtraso(reg.referentePago, dataEfetiva, false);
        this.ultimoStatus = st;
        logger.info("[LICENCA] Validado OFFLINE (filial={}, quitadoAte={}, estado={}, diasAtraso={})",
                filial, reg.referentePago, st.getEstado(), st.getDiasAtraso());
        return st;
    }

    /**
     * Calcula o estado da licença com base na última referência paga e na data efetiva atual.
     * Ex.: referentePago = 2026-08-01 -> próximo vencimento = 2026-09-10 -> bloqueio em 90 dias (2026-12-09).
     */
    public static StatusLicenca avaliarAtraso(LocalDate referentePago, LocalDate dataAtualEfetiva, boolean onlineAgora) {
        if (referentePago == null) {
            return new StatusLicenca(
                    Estado.BLOQUEADO_ATRASO,
                    null,
                    null,
                    DIAS_LIMITE_BLOQUEIO,
                    0,
                    onlineAgora,
                    "Nenhum pagamento de mensalidade encontrado.\nRegularize o pagamento para liberar o sistema."
            );
        }

        LocalDate inicioMesAtual = dataAtualEfetiva.withDayOfMonth(1);
        LocalDate proximoVencimento = referentePago.withDayOfMonth(1).plusMonths(1).withDayOfMonth(DIA_VENCIMENTO);

        // Se já quitou o mês atual ou adiantou meses futuros
        if (!referentePago.withDayOfMonth(1).isBefore(inicioMesAtual)) {
            return new StatusLicenca(
                    Estado.EM_DIA,
                    referentePago,
                    proximoVencimento,
                    0,
                    DIAS_LIMITE_BLOQUEIO,
                    onlineAgora,
                    "Mensalidade em dia."
            );
        }

        // Ainda antes ou no dia do vencimento (dia 10)
        if (!dataAtualEfetiva.isAfter(proximoVencimento)) {
            if (dataAtualEfetiva.getDayOfMonth() > 7) {
                return new StatusLicenca(
                        Estado.PROXIMO_VENCIMENTO,
                        referentePago,
                        proximoVencimento,
                        0,
                        DIAS_LIMITE_BLOQUEIO,
                        onlineAgora,
                        "O vencimento da mensalidade está próximo (dia 10)."
                );
            }
            return new StatusLicenca(
                    Estado.EM_DIA,
                    referentePago,
                    proximoVencimento,
                    0,
                    DIAS_LIMITE_BLOQUEIO,
                    onlineAgora,
                    "Mensalidade em dia."
            );
        }

        long diasAtraso = ChronoUnit.DAYS.between(proximoVencimento, dataAtualEfetiva);
        long diasRestantes = Math.max(0, DIAS_LIMITE_BLOQUEIO - diasAtraso);

        if (diasAtraso >= DIAS_LIMITE_BLOQUEIO) {
            String msg = String.format(
                    "O acesso ao sistema foi suspenso automaticamente por falta de regularização.\n"
                            + "Última mensalidade quitada: %02d/%d  •  Em atraso há %d dias (limite: %d dias).",
                    referentePago.getMonthValue(), referentePago.getYear(), diasAtraso, DIAS_LIMITE_BLOQUEIO
            );
            return new StatusLicenca(
                    Estado.BLOQUEADO_ATRASO,
                    referentePago,
                    proximoVencimento,
                    diasAtraso,
                    0,
                    onlineAgora,
                    msg
            );
        }

        if (diasAtraso >= DIAS_INICIO_AVISO_CRITICO) {
            String msg = String.format(
                    "ATENÇÃO: O acesso ao sistema será suspenso em %d %s por falta de regularização!\n"
                            + "Última mensalidade quitada: %02d/%d (em atraso há %d dias).",
                    diasRestantes, (diasRestantes == 1 ? "dia" : "dias"),
                    referentePago.getMonthValue(), referentePago.getYear(), diasAtraso
            );
            return new StatusLicenca(
                    Estado.AVISO_CRITICO,
                    referentePago,
                    proximoVencimento,
                    diasAtraso,
                    diasRestantes,
                    onlineAgora,
                    msg
            );
        }

        return new StatusLicenca(
                Estado.ATRASO_LEVE,
                referentePago,
                proximoVencimento,
                diasAtraso,
                diasRestantes,
                onlineAgora,
                "Sua mensalidade está em atraso há " + diasAtraso + " dias. Por favor, regularize o pagamento."
        );
    }

    // ==================== PERSISTÊNCIA E ASSINATURA ====================

    private static class ResultadoRemoto {
        final boolean conectado;
        final LocalDate referentePago;

        ResultadoRemoto(boolean conectado, LocalDate referentePago) {
            this.conectado = conectado;
            this.referentePago = referentePago;
        }
    }

    private ResultadoRemoto consultarRemotoComTimeout() {
        ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "LicencaRemotaCheck");
            t.setDaemon(true);
            return t;
        });
        Future<ResultadoRemoto> future = exec.submit(() -> {
            try (Connection conn = ConexaoRemota.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "SELECT referente FROM mensalidade WHERE status = 'approved' ORDER BY referente DESC LIMIT 1");
                 ResultSet rs = ps.executeQuery()) {
                LocalDate ultimo = null;
                if (rs.next()) {
                    Date d = rs.getDate("referente");
                    if (d != null) ultimo = d.toLocalDate();
                }
                return new ResultadoRemoto(true, ultimo);
            } catch (Exception e) {
                logger.warn("[LICENCA] Servidor remoto indisponível para check online: {}", e.getMessage());
                return new ResultadoRemoto(false, null);
            }
        });
        try {
            return future.get(TIMEOUT_REMOTO_SEGUNDOS, TimeUnit.SECONDS);
        } catch (Exception e) {
            future.cancel(true);
            logger.warn("[LICENCA] Timeout ({}s) ao consultar licença remota.", TIMEOUT_REMOTO_SEGUNDOS);
            return new ResultadoRemoto(false, null);
        } finally {
            exec.shutdownNow();
        }
    }

    private static class RegistroLocal {
        final String filial;
        final LocalDate referentePago;
        final long ultimoCheckEpochSec;
        final LocalDate maiorDataVista;
        final String assinatura;

        RegistroLocal(String filial, LocalDate referentePago, long ultimoCheckEpochSec,
                      LocalDate maiorDataVista, String assinatura) {
            this.filial = filial;
            this.referentePago = referentePago;
            this.ultimoCheckEpochSec = ultimoCheckEpochSec;
            this.maiorDataVista = maiorDataVista;
            this.assinatura = assinatura;
        }
    }

    private void salvarLicencaLocal(String filial, LocalDate referentePago, LocalDate maiorDataVista) {
        long agoraSec = System.currentTimeMillis() / 1000L;
        Timestamp tsAgora = new Timestamp(agoraSec * 1000L);
        String assinatura = gerarAssinatura(filial, referentePago, agoraSec, maiorDataVista);

        String sql = "INSERT INTO licenca_local (id, filial, referente_pago, ultimo_check_online, maior_data_vista, assinatura) "
                + "VALUES (1, ?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE "
                + "filial = VALUES(filial), "
                + "referente_pago = VALUES(referente_pago), "
                + "ultimo_check_online = VALUES(ultimo_check_online), "
                + "maior_data_vista = VALUES(maior_data_vista), "
                + "assinatura = VALUES(assinatura)";

        try (Connection conn = fazconexao.conectarDireto()) {
            garantirTabelaLocal(conn);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, filial);
                if (referentePago != null) {
                    ps.setDate(2, Date.valueOf(referentePago));
                } else {
                    ps.setNull(2, java.sql.Types.DATE);
                }
                ps.setTimestamp(3, tsAgora);
                ps.setDate(4, Date.valueOf(maiorDataVista));
                ps.setString(5, assinatura);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            tabelaLocalGarantida = false;
            logger.error("[LICENCA] Erro ao salvar licenca_local no MySQL: {}", e.getMessage());
        }
    }

    private void atualizarMaiorDataVistaLocal(RegistroLocal reg, LocalDate novaMaiorData) {
        String novaAssinatura = gerarAssinatura(reg.filial, reg.referentePago, reg.ultimoCheckEpochSec, novaMaiorData);
        String sql = "UPDATE licenca_local SET maior_data_vista = ?, assinatura = ? WHERE id = 1";
        try (Connection conn = fazconexao.conectarDireto()) {
            garantirTabelaLocal(conn);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setDate(1, Date.valueOf(novaMaiorData));
                ps.setString(2, novaAssinatura);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            tabelaLocalGarantida = false;
            logger.warn("[LICENCA] Não foi possível atualizar maior_data_vista: {}", e.getMessage());
        }
    }

    private RegistroLocal lerLicencaLocal() {
        String sql = "SELECT filial, referente_pago, ultimo_check_online, maior_data_vista, assinatura "
                + "FROM licenca_local WHERE id = 1 LIMIT 1";
        try (Connection conn = fazconexao.conectarDireto()) {
            garantirTabelaLocal(conn);
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String fil = rs.getString("filial");
                    Date dRef = rs.getDate("referente_pago");
                    Timestamp tsCheck = rs.getTimestamp("ultimo_check_online");
                    Date dMaior = rs.getDate("maior_data_vista");
                    String ass = rs.getString("assinatura");
                    if (fil == null || dMaior == null || ass == null) return null;
                    long epochSec = tsCheck != null ? (tsCheck.getTime() / 1000L) : 0L;
                    return new RegistroLocal(fil, dRef != null ? dRef.toLocalDate() : null, epochSec, dMaior.toLocalDate(), ass);
                }
            }
        } catch (Exception e) {
            tabelaLocalGarantida = false;
            logger.error("[LICENCA] Erro ao ler licenca_local: {}", e.getMessage());
        }
        return null;
    }

    private LocalDate obterMaiorDataLocacaoLocal() {
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT DATE(MAX(horainicio)) AS d FROM registralocado");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                Date d = rs.getDate("d");
                if (d != null) return d.toLocalDate();
            }
        } catch (Exception e) {
            logger.warn("[LICENCA] Não foi possível ler maior data de registralocado: {}", e.getMessage());
        }
        return null;
    }

    private LocalDate obterPrimeiraDataLocacaoLocal() {
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement ps = conn.prepareStatement("SELECT DATE(MIN(horainicio)) AS d FROM registralocado");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                Date d = rs.getDate("d");
                if (d != null) return d.toLocalDate();
            }
        } catch (Exception e) {
            logger.warn("[LICENCA] Não foi possível ler primeira data de registralocado: {}", e.getMessage());
        }
        return null;
    }

    // Chave HMAC composta em runtime (ofuscada pelo ProGuard no executável final)
    private static byte[] derivarChaveHmac() {
        String p1 = "MI#Lic";
        String p2 = "90d@Sp3ngl3r";
        String p3 = "2026!HmacKey";
        String p4 = "_v1.44$Auth";
        return (p1 + p2 + p3 + p4).getBytes(StandardCharsets.UTF_8);
    }

    public static String gerarAssinatura(String filial, LocalDate referentePago, long ultimoCheckEpochSec, LocalDate maiorDataVista) {
        try {
            String payload = (filial == null ? "" : filial.trim().toLowerCase(Locale.ROOT))
                    + "|" + (referentePago != null ? referentePago.toString() : "NULL")
                    + "|" + ultimoCheckEpochSec
                    + "|" + (maiorDataVista != null ? maiorDataVista.toString() : "NULL");

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(derivarChaveHmac(), "HmacSHA256"));
            byte[] raw = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao assinar licença", e);
        }
    }

    private static boolean assinaturaConstanteIgual(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }

    private static LocalDate maxDate(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static String formatarData(LocalDate d) {
        return String.format("%02d/%02d/%04d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }

    private String obterFilialNormalizada() {
        String f = CarregarVariaveis.getFilial();
        return (f == null || f.trim().isEmpty()) ? "desconhecida" : f.trim().toLowerCase(Locale.ROOT);
    }

    public String getUrlPagamento() {
        return "http://motelinteligente.com/api/mensalidade.php?sistema=" + MensalidadeService.getInstance().getSistemaProperty();
    }
}
