package com.motelinteligente.service;

import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.CarregaQuarto;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.dados.fquartos;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Time;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.SwingWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ReservaService {

    private static final Logger logger = LoggerFactory.getLogger(ReservaService.class);
    private static final ReservaService INSTANCE = new ReservaService();
    private static final DateTimeFormatter FMT_DATA = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter FMT_HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final Locale LOCALE_BR = new Locale("pt", "BR");

    public static ReservaService getInstance() {
        return INSTANCE;
    }

    /**
     * Consulta reservas próximas (próximas 24 horas), atualiza status do quarto para "reservado"
     * quando faltar até 12 horas, e retorna o texto HTML formatado para o painel da tela principal.
     */
    public String verificarReservasProximas(Consumer<Integer> callbackMudaStatusCache) {
        String sql = "SELECT numero_quarto, data_entrada, horario_entrada, valor_pago, observacao, " +
                     "(TIMESTAMP(data_entrada, horario_entrada) <= DATE_ADD(NOW(), INTERVAL 12 HOUR)) AS dentro_12h " +
                     "FROM reservas " +
                     "WHERE TIMESTAMP(data_entrada, horario_entrada) BETWEEN DATE_SUB(NOW(), INTERVAL 1 HOUR) AND DATE_ADD(NOW(), INTERVAL 24 HOUR) " +
                     "ORDER BY data_entrada ASC, horario_entrada ASC";

        try (Connection conn = new fazconexao().conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            CacheDados cache = CacheDados.getInstancia();
            StringBuilder textoHTML = new StringBuilder("<html>");
            boolean temReservas = false;

            while (rs.next()) {
                temReservas = true;

                int numQuartoInt = rs.getInt("numero_quarto");
                String numero = String.valueOf(numQuartoInt);
                Date dataSql = rs.getDate("data_entrada");
                Time horaSql = rs.getTime("horario_entrada");
                double valorPagoNum = rs.getDouble("valor_pago");
                String nome = rs.getString("observacao");
                boolean dentro12h = rs.getBoolean("dentro_12h");

                String dataFmt = dataSql != null ? dataSql.toLocalDate().format(FMT_DATA) : "";
                String horaFmt = horaSql != null ? horaSql.toLocalTime().format(FMT_HORA) : "";
                String valorFmt = String.format(LOCALE_BR, "%.2f", valorPagoNum);
                String obsEscapada = escaparHtml(nome != null && !nome.trim().isEmpty() ? nome.trim() : "Sem observação");

                CarregaQuarto quarto = cache.getCacheQuarto().get(numQuartoInt);

                // Só marca a suíte automaticamente como "reservado" nas próximas 12h
                if (dentro12h && quarto != null) {
                    String statusAtual = quarto.getStatusQuarto() != null ? quarto.getStatusQuarto() : "";
                    if (!statusAtual.contains("ocupado") && !statusAtual.equals("reservado")) {
                        if (callbackMudaStatusCache != null) {
                            callbackMudaStatusCache.accept(numQuartoInt);
                        }

                        // Atualiza no banco de dados em background
                        new SwingWorker<Void, Void>() {
                            @Override
                            protected Void doInBackground() throws Exception {
                                new fquartos().setStatus(numQuartoInt, "reservado");
                                return null;
                            }
                        }.execute();
                    }
                }

                String dataHora = horaFmt + " • " + dataFmt;
                textoHTML.append("<div style='font-family: Segoe UI, sans-serif; font-size: 12px; color: #334155; padding: 2px 0;'>")
                        .append("<span style='color: #2563EB;'>&#9679;</span> <b>Suíte ")
                        .append(numero)
                        .append("</b> &nbsp;|&nbsp; <b style='color: #DC2626;'>")
                        .append(dataHora)
                        .append("</b> &nbsp;|&nbsp; Pago: <b style='color: #15803D;'>R$ ")
                        .append(valorFmt)
                        .append("</b> &nbsp;-&nbsp; <span style='color: #0F172A;'>")
                        .append(obsEscapada)
                        .append("</span></div>");
            }

            if (!temReservas) {
                textoHTML.append("<div style='font-family: Segoe UI, sans-serif; font-size: 13px; color: #64748B;'>Nenhuma reserva programada nas próximas 24h.</div>");
            }

            textoHTML.append("</html>");
            return textoHTML.toString();

        } catch (Exception e) {
            logger.error("Erro ao verificar reservas próximas no ReservaService: {}", e.getMessage(), e);
            return "<html><div style='font-family: Segoe UI, sans-serif; font-size: 13px; color: #64748B;'>Nenhuma reserva programada nas próximas 24h.</div></html>";
        }
    }

    private String escaparHtml(String texto) {
        return texto.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
