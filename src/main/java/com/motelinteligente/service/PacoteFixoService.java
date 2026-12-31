package com.motelinteligente.service;

import com.motelinteligente.dados.CheckSincronia;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fazconexao;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gerencia solicitações e aprovações de Diária / Pacote Fixo em locações ativas
 * (ex: Booking 2 diárias, pacotes fechados, convênios).
 */
public class PacoteFixoService {

    private static final Logger logger = LoggerFactory.getLogger(PacoteFixoService.class);

    public static class PacoteInfo {
        public int idLocacao;
        public String status; // PENDENTE, APROVADO, RECUSADO
        public float valorFixo;
        public int diarias;
        public String motivo;
        public String solicitadoPor;
        public String aprovadoPor;
        public Timestamp aprovadoEm;
        public Timestamp limiteSaida;

        public boolean isAprovado() {
            return "APROVADO".equalsIgnoreCase(status) && valorFixo > 0f;
        }

        public boolean isPendente() {
            return "PENDENTE".equalsIgnoreCase(status);
        }

        public boolean isRecusado() {
            return "RECUSADO".equalsIgnoreCase(status);
        }

        public String getDescricaoPeriodo() {
            String lim = "";
            if (limiteSaida != null) {
                lim = " até " + new java.text.SimpleDateFormat("dd/MM HH:mm").format(limiteSaida);
            }
            if (motivo != null && !motivo.trim().isEmpty()) {
                return "Pacote Fixo (" + motivo.trim() + lim + ")";
            }
            return "Pacote Fixo" + lim;
        }

        public String getLimiteFormatado() {
            if (limiteSaida == null) return "Sem limite";
            return new java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm").format(limiteSaida);
        }
    }

    /**
     * Calcula o valor de horas adicionais caso o horário atual ultrapasse o limite do pacote + 10 min de tolerância.
     */
    public static float calcularExcedenteAposLimite(Timestamp limiteSaida, float valorHoraAdicional) {
        if (limiteSaida == null || valorHoraAdicional <= 0f) return 0f;
        long toleranciaMs = 10L * 60L * 1000L;
        long excedenteMs = System.currentTimeMillis() - (limiteSaida.getTime() + toleranciaMs);
        if (excedenteMs <= 0L) return 0f;
        long horasExtras = (excedenteMs / (60L * 60L * 1000L)) + 1L;
        return horasExtras * valorHoraAdicional;
    }

    /**
     * Retorna o valor do Pernoite configurado para o quarto (usado como piso mínimo para Pacote Fixo).
     */
    public static float buscarValorPernoiteQuarto(int numeroQuarto) {
        if (numeroQuarto <= 0) return 0f;
        try {
            com.motelinteligente.dados.fquartos dao = new com.motelinteligente.dados.fquartos();
            java.util.List<com.motelinteligente.dados.PeriodoQuarto> periodos = dao.getPeriodos(numeroQuarto);
            float maiorPernoite = 0f;
            if (periodos != null) {
                for (com.motelinteligente.dados.PeriodoQuarto p : periodos) {
                    if (p.isPernoite() && p.getValor() > maiorPernoite) {
                        maiorPernoite = p.getValor();
                    }
                }
            }
            if (maiorPernoite > 0f) return maiorPernoite;
            return dao.getValorQuarto(numeroQuarto, "pernoite");
        } catch (Exception e) {
            logger.debug("[PACOTE] Erro ao obter valor de pernoite do quarto {}: {}", numeroQuarto, e.getMessage());
            return 0f;
        }
    }

    public static PacoteInfo buscarPorLocacao(int idLocacao) {
        if (idLocacao <= 0) return null;
        try (Connection conn = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(conn);
            String sql = "SELECT pacote_status, pacote_valor_fixo, pacote_diarias, pacote_motivo, " +
                         "pacote_solicitado_por, pacote_aprovado_por, pacote_aprovado_em, pacote_limite_saida " +
                         "FROM registralocado WHERE idlocacao = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, idLocacao);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String st = rs.getString("pacote_status");
                        if (st == null || st.trim().isEmpty()) {
                            return null;
                        }
                        PacoteInfo info = new PacoteInfo();
                        info.idLocacao = idLocacao;
                        info.status = st.trim().toUpperCase();
                        info.valorFixo = rs.getFloat("pacote_valor_fixo");
                        info.diarias = Math.max(1, rs.getInt("pacote_diarias"));
                        info.motivo = rs.getString("pacote_motivo");
                        info.solicitadoPor = rs.getString("pacote_solicitado_por");
                        info.aprovadoPor = rs.getString("pacote_aprovado_por");
                        info.aprovadoEm = rs.getTimestamp("pacote_aprovado_em");
                        info.limiteSaida = rs.getTimestamp("pacote_limite_saida");
                        return info;
                    }
                }
            }
        } catch (Exception e) {
            logger.debug("[PACOTE] Erro ao consultar pacote da locação {}: {}", idLocacao, e.getMessage());
        }
        return null;
    }

    /**
     * Registra uma solicitação de Pacote Fixo (PENDENTE) ou aplica diretamente (APROVADO)
     * quando aprovadorDireto for informado.
     */
    public static boolean solicitarOuAplicar(int idLocacao, int numQuarto, float valorFixo, int diarias,
            String motivo, Timestamp limiteSaida, String solicitante, String aprovadorDireto) {
        if (idLocacao <= 0 || valorFixo <= 0f) return false;
        int d = Math.max(1, diarias);
        String mot = (motivo != null && !motivo.trim().isEmpty()) ? motivo.trim() : "Pacote Fixo";
        boolean aprovadoAgora = (aprovadorDireto != null && !aprovadorDireto.trim().isEmpty());
        String novoStatus = aprovadoAgora ? "APROVADO" : "PENDENTE";
        String limTxt = limiteSaida != null ? new java.text.SimpleDateFormat("dd/MM HH:mm").format(limiteSaida) : "sem limite";

        try (Connection conn = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(conn);
            String sql = "UPDATE registralocado SET pacote_status = ?, pacote_valor_fixo = ?, pacote_diarias = ?, " +
                         "pacote_motivo = ?, pacote_limite_saida = ?, pacote_solicitado_por = ?, pacote_aprovado_por = ?, pacote_aprovado_em = ? " +
                         "WHERE idlocacao = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, novoStatus);
                ps.setFloat(2, valorFixo);
                ps.setInt(3, d);
                ps.setString(4, mot);
                if (limiteSaida != null) {
                    ps.setTimestamp(5, limiteSaida);
                } else {
                    ps.setNull(5, java.sql.Types.TIMESTAMP);
                }
                ps.setString(6, solicitante);
                if (aprovadoAgora) {
                    ps.setString(7, aprovadorDireto.trim());
                    ps.setTimestamp(8, new Timestamp(System.currentTimeMillis()));
                } else {
                    ps.setNull(7, java.sql.Types.VARCHAR);
                    ps.setNull(8, java.sql.Types.TIMESTAMP);
                }
                ps.setInt(9, idLocacao);

                boolean ok = ps.executeUpdate() > 0;
                if (ok) {
                    if (aprovadoAgora) {
                        AuditoriaService.registrar(
                                "PACOTE_FIXO_APROVADO", "INFO", numQuarto, idLocacao, valorFixo,
                                String.format("Pacote Fixo APROVADO na Suíte %d: R$ %.2f até %s (%s). Solicitado por %s, aprovado por %s.",
                                        numQuarto, valorFixo, limTxt, mot, solicitante, aprovadorDireto));
                    } else {
                        AuditoriaService.registrar(
                                "PACOTE_FIXO_SOLICITADO", "INFO", numQuarto, idLocacao, valorFixo,
                                String.format("Solicitação de Pacote Fixo PENDENTE na Suíte %d: R$ %.2f até %s (%s) por %s.",
                                        numQuarto, valorFixo, limTxt, mot, solicitante));
                    }
                    dispararSincroniaEUi();
                }
                return ok;
            }
        } catch (Exception e) {
            logger.error("[PACOTE] Erro ao salvar pacote fixo na locação {}: {}", idLocacao, e.getMessage(), e);
            return false;
        }
    }

    public static boolean aprovarRemotamente(int idLocacao, Float novoValor, Integer novasDiarias, String aprovador) {
        if (idLocacao <= 0) return false;
        try (Connection conn = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(conn);
            int numQuarto = buscarNumeroQuarto(conn, idLocacao);
            PacoteInfo atual = buscarPorLocacao(idLocacao);
            float valFinal = (novoValor != null && novoValor > 0f) ? novoValor : (atual != null ? atual.valorFixo : 0f);
            int diaFinal = (novasDiarias != null && novasDiarias > 0) ? novasDiarias : (atual != null ? atual.diarias : 1);
            String mot = atual != null && atual.motivo != null ? atual.motivo : "Pacote Fixo";
            String aprov = (aprovador != null && !aprovador.trim().isEmpty()) ? aprovador.trim() : "admin";

            String sql = "UPDATE registralocado SET pacote_status = 'APROVADO', pacote_valor_fixo = ?, " +
                         "pacote_diarias = ?, pacote_aprovado_por = ?, pacote_aprovado_em = ? WHERE idlocacao = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setFloat(1, valFinal);
                ps.setInt(2, diaFinal);
                ps.setString(3, aprov);
                ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
                ps.setInt(5, idLocacao);
                boolean ok = ps.executeUpdate() > 0;
                if (ok) {
                    logger.info("[PACOTE] Pacote da locação {} APROVADO remotamente por {} (R$ {}, {} diária(s))", idLocacao, aprov, valFinal, diaFinal);
                    AuditoriaService.registrar(
                            "PACOTE_FIXO_APROVADO", "INFO", numQuarto > 0 ? numQuarto : null, idLocacao, valFinal,
                            String.format("Pacote Fixo APROVADO via celular/site por %s: %d diária(s) por R$ %.2f (%s).",
                                    aprov, diaFinal, valFinal, mot));
                    dispararSincroniaEUi();
                }
                return ok;
            }
        } catch (Exception e) {
            logger.error("[PACOTE] Erro ao aprovar pacote remotamente (locação {}): {}", idLocacao, e.getMessage(), e);
            return false;
        }
    }

    public static boolean recusarRemotamente(int idLocacao, String aprovador) {
        if (idLocacao <= 0) return false;
        try (Connection conn = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(conn);
            int numQuarto = buscarNumeroQuarto(conn, idLocacao);
            String aprov = (aprovador != null && !aprovador.trim().isEmpty()) ? aprovador.trim() : "admin";
            String sql = "UPDATE registralocado SET pacote_status = 'RECUSADO', pacote_aprovado_por = ?, " +
                         "pacote_aprovado_em = ? WHERE idlocacao = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, aprov);
                ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
                ps.setInt(3, idLocacao);
                boolean ok = ps.executeUpdate() > 0;
                if (ok) {
                    logger.info("[PACOTE] Pacote da locação {} RECUSADO remotamente por {}", idLocacao, aprov);
                    AuditoriaService.registrar(
                            "PACOTE_FIXO_RECUSADO", "MEDIA", numQuarto > 0 ? numQuarto : null, idLocacao, 0.0,
                            "Solicitação de Pacote Fixo RECUSADA via celular/site por " + aprov + ".");
                    dispararSincroniaEUi();
                }
                return ok;
            }
        } catch (Exception e) {
            logger.error("[PACOTE] Erro ao recusar pacote remotamente (locação {}): {}", idLocacao, e.getMessage(), e);
            return false;
        }
    }

    public static boolean removerPacote(int idLocacao, int numQuarto, String usuario) {
        if (idLocacao <= 0) return false;
        try (Connection conn = new fazconexao().conectar()) {
            configGlobal.garantirColunasComissaoLocal(conn);
            String sql = "UPDATE registralocado SET pacote_status = NULL, pacote_valor_fixo = NULL, pacote_diarias = 1, " +
                         "pacote_motivo = NULL, pacote_limite_saida = NULL, pacote_solicitado_por = NULL, pacote_aprovado_por = NULL, pacote_aprovado_em = NULL " +
                         "WHERE idlocacao = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, idLocacao);
                boolean ok = ps.executeUpdate() > 0;
                if (ok) {
                    AuditoriaService.registrar(
                            "PACOTE_FIXO_REMOVIDO", "MEDIA", numQuarto, idLocacao, 0.0,
                            "Pacote Fixo removido da Suíte " + numQuarto + " por " + usuario + " (voltou à cobrança normal).");
                    dispararSincroniaEUi();
                }
                return ok;
            }
        } catch (Exception e) {
            logger.error("[PACOTE] Erro ao remover pacote da locação {}: {}", idLocacao, e.getMessage(), e);
            return false;
        }
    }

    /**
     * Valida login e senha de um Admin ou Gerente para aprovação imediata na recepção.
     */
    public static String validarCredenciaisAprovador(String login, String senha) {
        if (login == null || senha == null || login.trim().isEmpty() || senha.trim().isEmpty()) {
            return null;
        }
        String sql = "SELECT loginfuncionario, cargofuncionario FROM funcionario WHERE loginfuncionario = ? AND senhafuncionario = ? LIMIT 1";
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, login.trim());
            ps.setString(2, senha.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String cargo = rs.getString("cargofuncionario");
                    if (cargo != null && (cargo.equalsIgnoreCase("admin") || cargo.equalsIgnoreCase("gerente"))) {
                        return rs.getString("loginfuncionario");
                    }
                }
            }
        } catch (Exception e) {
            logger.error("[PACOTE] Erro ao validar credenciais do aprovador: {}", e.getMessage());
        }
        return null;
    }

    private static int buscarNumeroQuarto(Connection conn, int idLocacao) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT numquarto FROM registralocado WHERE idlocacao = ?")) {
            ps.setInt(1, idLocacao);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private static void dispararSincroniaEUi() {
        configGlobal.getInstance().setMudanca(true);
        CheckSincronia sync = CheckSincronia.getInstance();
        if (sync != null) {
            sync.solicitarSincroniaImediata();
        }
    }
}
