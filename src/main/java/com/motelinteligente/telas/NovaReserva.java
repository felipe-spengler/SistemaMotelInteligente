package com.motelinteligente.telas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.telas.modernas.EstiloModerno;
import com.toedter.calendar.JDateChooser;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class NovaReserva extends JFrame {

    private static final String COMBO_STYLE = "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6";
    private static final Locale LOCALE_BR = new Locale("pt", "BR");
    private static final DateTimeFormatter FMT_DATA_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FMT_HORA_BR = DateTimeFormatter.ofPattern("HH:mm");

    private JComboBox<QuartoItem> comboQuartos;
    private JDateChooser campoData;
    private JComboBox<String> comboHora;
    private JComboBox<String> comboMinuto;
    private JComboBox<PermanenciaItem> comboPermanencia;
    private JTextField campoValor;
    private JTextArea campoObs;
    private JButton btnSalvar;
    private JButton btnCancelar;
    private final int idReserva;

    public NovaReserva() {
        this(0);
    }

    public NovaReserva(int idReserva) {
        this.idReserva = idReserva;
        boolean editando = idReserva > 0;

        setTitle(editando ? "Editar Reserva #" + idReserva : "Nova Reserva");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setResizable(false);
        EstiloModerno.aplicarEstiloFrame(this);

        JPanel painelRaiz = new JPanel(new MigLayout("fill, insets 20 22 20 22", "[grow]", "[]14[grow]16[]"));
        painelRaiz.setBackground(EstiloModerno.BG_BACKGROUND);

        // Cabeçalho
        JPanel painelHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow]", "[]2[]"));
        painelHeader.setOpaque(false);

        JLabel lblTitulo = EstiloModerno.criarTitulo(editando ? "Editar Reserva #" + idReserva : "Nova Reserva");
        JLabel lblSubtitulo = new JLabel(editando
                ? "Atualize a suíte, data, horário ou observações da reserva"
                : "Preencha os dados para agendar uma suíte");
        lblSubtitulo.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblSubtitulo.putClientProperty(FlatClientProperties.STYLE, "font: 13");

        painelHeader.add(lblTitulo, "wrap");
        painelHeader.add(lblSubtitulo);
        painelRaiz.add(painelHeader, "growx, wrap");

        // Card do formulário
        JPanel card = EstiloModerno.criarCard();
        card.setLayout(new MigLayout("fillx, insets 18 20 18 20", "[grow, sg col]16[grow, sg col]", "[]"));

        // Suíte / Quarto
        card.add(EstiloModerno.criarLabel("Suíte / Quarto"), "span 2, wrap 4");
        comboQuartos = new JComboBox<>();
        comboQuartos.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboQuartos.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        card.add(comboQuartos, "span 2, growx, h 38!, wrap 14");

        // Data e Horário lado a lado
        card.add(EstiloModerno.criarLabel("Data de Entrada"), "");
        card.add(EstiloModerno.criarLabel("Horário de Entrada"), "wrap 4");

        campoData = new JDateChooser();
        campoData.setDateFormatString("dd/MM/yyyy");
        campoData.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        campoData.setDate(new java.util.Date());
        if (campoData.getDateEditor() != null && campoData.getDateEditor().getUiComponent() instanceof JTextField) {
            JTextField editorData = (JTextField) campoData.getDateEditor().getUiComponent();
            editorData.putClientProperty(FlatClientProperties.STYLE,
                    "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6; margin: 4,8,4,8");
        }
        card.add(campoData, "growx, h 38!");

        // Seletor de Hora e Minuto (dropdowns sem precisar digitar)
        JPanel painelHorario = new JPanel(new MigLayout("insets 0, fillx", "[grow]6[]6[grow]", "[]"));
        painelHorario.setOpaque(false);

        String[] horas = new String[24];
        for (int h = 0; h < 24; h++) {
            horas[h] = String.format("%02d", h);
        }
        comboHora = new JComboBox<>(horas);
        comboHora.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboHora.setFont(new Font("Segoe UI", Font.BOLD, 14));
        comboHora.setMaximumRowCount(12);

        JLabel lblDoisPontos = new JLabel(":", SwingConstants.CENTER);
        lblDoisPontos.setFont(new Font("Segoe UI", Font.BOLD, 16));
        lblDoisPontos.setForeground(EstiloModerno.TEXT_PRIMARY);

        String[] minutos = {"00", "05", "10", "15", "20", "25", "30", "35", "40", "45", "50", "55"};
        comboMinuto = new JComboBox<>(minutos);
        comboMinuto.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboMinuto.setFont(new Font("Segoe UI", Font.BOLD, 14));
        comboMinuto.setMaximumRowCount(12);

        painelHorario.add(comboHora, "growx, h 38!");
        painelHorario.add(lblDoisPontos, "w 10!");
        painelHorario.add(comboMinuto, "growx, h 38!");
        card.add(painelHorario, "growx, wrap 14");

        // Permanência e Valor Pago lado a lado
        card.add(EstiloModerno.criarLabel("Permanência"), "");
        card.add(EstiloModerno.criarLabel("Valor Pago / Sinal (R$)"), "wrap 4");

        comboPermanencia = new JComboBox<>(new PermanenciaItem[]{
                new PermanenciaItem("periodo", "Período"),
                new PermanenciaItem("pernoite", "Pernoite")
        });
        comboPermanencia.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboPermanencia.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        card.add(comboPermanencia, "growx, h 38!");

        campoValor = EstiloModerno.criarInput();
        campoValor.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        campoValor.setText("0,00");
        campoValor.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "0,00");
        card.add(campoValor, "growx, h 38!, wrap 14");

        // Observação
        card.add(EstiloModerno.criarLabel("Observação / Cliente"), "span 2, wrap 4");
        campoObs = new JTextArea(4, 30);
        campoObs.setLineWrap(true);
        campoObs.setWrapStyleWord(true);
        campoObs.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        campoObs.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                "Ex: Nome do cliente, telefone/WhatsApp, placa ou detalhes...");
        campoObs.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        JScrollPane scrollObs = new JScrollPane(campoObs);
        scrollObs.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        scrollObs.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: #D1D5DB");
        card.add(scrollObs, "span 2, growx, h 96!");

        painelRaiz.add(card, "grow, wrap");

        // Botões do rodapé
        JPanel painelBotoes = new JPanel(new MigLayout("insets 0, fillx", "[grow][]10[]", "[]"));
        painelBotoes.setOpaque(false);

        btnCancelar = EstiloModerno.criarBotaoSecundario("Cancelar", null);
        btnCancelar.addActionListener(e -> dispose());

        btnSalvar = EstiloModerno.criarBotaoPrincipal(editando ? "Atualizar Reserva" : "Salvar Reserva", null);
        btnSalvar.addActionListener(e -> salvarReserva());

        painelBotoes.add(new JLabel(), "growx");
        painelBotoes.add(btnCancelar, "h 40!, w 120!");
        painelBotoes.add(btnSalvar, "h 40!, w 170!");

        painelRaiz.add(painelBotoes, "growx");

        setContentPane(painelRaiz);

        // Atalho ESC fecha a janela
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        definirHorarioPadrao();
        carregarQuartos();

        if (editando) {
            carregarDadosReserva(idReserva);
        }

        pack();
        setMinimumSize(new Dimension(520, getPreferredSize().height));
        setSize(520, getPreferredSize().height);
        setLocationRelativeTo(null);
    }

    private void definirHorarioPadrao() {
        LocalDateTime sugerido = LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0);
        java.util.Date dataSugerida = java.util.Date.from(sugerido.toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant());
        campoData.setDate(dataSugerida);
        selecionarHorario(sugerido.toLocalTime());
    }

    private void selecionarHorario(LocalTime hora) {
        if (hora == null) {
            return;
        }
        String hh = String.format("%02d", hora.getHour());
        String mm = String.format("%02d", hora.getMinute());
        comboHora.setSelectedItem(hh);

        boolean encontrouMinuto = false;
        for (int i = 0; i < comboMinuto.getItemCount(); i++) {
            if (mm.equals(comboMinuto.getItemAt(i))) {
                encontrouMinuto = true;
                break;
            }
        }
        if (!encontrouMinuto) {
            comboMinuto.addItem(mm);
        }
        comboMinuto.setSelectedItem(mm);
    }

    private void carregarQuartos() {
        String sql = "SELECT numeroquarto, tipoquarto FROM quartos ORDER BY numeroquarto";
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                int numero = rs.getInt("numeroquarto");
                String tipo = rs.getString("tipoquarto");
                comboQuartos.addItem(new QuartoItem(numero, tipo));
            }
        } catch (Exception e) {
            EstiloModerno.mensagemErro(this, "Erro ao Carregar Suítes", e.getMessage());
        }
    }

    private void selecionarQuarto(int numeroQuarto) {
        for (int i = 0; i < comboQuartos.getItemCount(); i++) {
            QuartoItem item = comboQuartos.getItemAt(i);
            if (item != null && item.numero == numeroQuarto) {
                comboQuartos.setSelectedIndex(i);
                return;
            }
        }
        // Fallback caso o quarto não esteja na listagem
        QuartoItem extra = new QuartoItem(numeroQuarto, "");
        comboQuartos.addItem(extra);
        comboQuartos.setSelectedItem(extra);
    }

    private void selecionarPermanencia(String valorDb) {
        if (valorDb == null) {
            return;
        }
        String limpo = valorDb.trim().toLowerCase(LOCALE_BR);
        for (int i = 0; i < comboPermanencia.getItemCount(); i++) {
            PermanenciaItem item = comboPermanencia.getItemAt(i);
            if (item != null && item.valorDb.equalsIgnoreCase(limpo)) {
                comboPermanencia.setSelectedIndex(i);
                return;
            }
        }
    }

    private void carregarDadosReserva(int id) {
        String sql = "SELECT numero_quarto, data_entrada, horario_entrada, tempo_permanencia, valor_pago, observacao FROM reservas WHERE id_reserva = ?";
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    selecionarQuarto(rs.getInt("numero_quarto"));
                    Date dataSql = rs.getDate("data_entrada");
                    if (dataSql != null) {
                        campoData.setDate(new java.util.Date(dataSql.getTime()));
                    }
                    Time horaSql = rs.getTime("horario_entrada");
                    if (horaSql != null) {
                        selecionarHorario(horaSql.toLocalTime());
                    }
                    selecionarPermanencia(rs.getString("tempo_permanencia"));
                    campoValor.setText(String.format(LOCALE_BR, "%.2f", rs.getDouble("valor_pago")));
                    String obs = rs.getString("observacao");
                    campoObs.setText(obs != null ? obs : "");
                }
            }
        } catch (Exception e) {
            EstiloModerno.mensagemErro(this, "Erro ao Carregar Reserva", e.getMessage());
        }
    }

    private String verificarConflitoHorario(int numeroQuarto, LocalDate data, LocalTime hora) {
        String sql = "SELECT id_reserva, data_entrada, horario_entrada, observacao " +
                     "FROM reservas " +
                     "WHERE numero_quarto = ? " +
                     "AND id_reserva <> ? " +
                     "AND ABS(TIMESTAMPDIFF(MINUTE, TIMESTAMP(data_entrada, horario_entrada), ?)) < 180 " +
                     "ORDER BY data_entrada ASC, horario_entrada ASC LIMIT 1";
        LocalDateTime alvo = LocalDateTime.of(data, hora);
        try (Connection conn = new fazconexao().conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, numeroQuarto);
            stmt.setInt(2, idReserva);
            stmt.setTimestamp(3, java.sql.Timestamp.valueOf(alvo));
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    Date dt = rs.getDate("data_entrada");
                    Time hr = rs.getTime("horario_entrada");
                    String obs = rs.getString("observacao");
                    String dataStr = dt != null ? dt.toLocalDate().format(FMT_DATA_BR) : "";
                    String horaStr = hr != null ? hr.toLocalTime().format(FMT_HORA_BR) : "";
                    String obsStr = (obs != null && !obs.trim().isEmpty()) ? obs.trim() : "Sem observação";
                    return "Já existe outra reserva para a Suíte " + numeroQuarto +
                           " próxima desse horário:<br><b>" + dataStr + " às " + horaStr + "</b> — " + obsStr;
                }
            }
        } catch (Exception ignored) {
            // Não impede o salvamento se a checagem falhar
        }
        return null;
    }

    private void salvarReserva() {
        try {
            QuartoItem quartoSelecionado = (QuartoItem) comboQuartos.getSelectedItem();
            if (quartoSelecionado == null) {
                EstiloModerno.mensagemAviso(this, "Suíte Obrigatória", "Selecione uma suíte para a reserva.");
                return;
            }
            int numero = quartoSelecionado.numero;

            java.util.Date dataUtil = campoData.getDate();
            if (dataUtil == null) {
                EstiloModerno.mensagemAviso(this, "Data Inválida", "Selecione uma data de entrada válida.");
                return;
            }
            LocalDate data = new java.sql.Date(dataUtil.getTime()).toLocalDate();

            int hh = Integer.parseInt(String.valueOf(comboHora.getSelectedItem()));
            int mm = Integer.parseInt(String.valueOf(comboMinuto.getSelectedItem()));
            LocalTime hora = LocalTime.of(hh, mm);

            PermanenciaItem permItem = (PermanenciaItem) comboPermanencia.getSelectedItem();
            String permanencia = permItem != null ? permItem.valorDb : "periodo";

            String valorTxt = campoValor.getText().replace("R$", "").replace(" ", "").trim();
            double valor = 0.0;
            if (!valorTxt.isEmpty()) {
                // Aceita "150,50", "1.250,50" ou "150.50"
                if (valorTxt.contains(",") && valorTxt.contains(".")) {
                    valorTxt = valorTxt.replace(".", "").replace(",", ".");
                } else {
                    valorTxt = valorTxt.replace(",", ".");
                }
                valor = Double.parseDouble(valorTxt);
                if (valor < 0) {
                    EstiloModerno.mensagemAviso(this, "Valor Inválido", "O valor pago não pode ser negativo.");
                    return;
                }
            }

            String obs = campoObs.getText().trim();

            // Avisa se já existe reserva próxima para a mesma suíte (±3h)
            String conflito = verificarConflitoHorario(numero, data, hora);
            if (conflito != null) {
                boolean continuar = EstiloModerno.confirmarSimNao(
                        this,
                        "Conflito de Horário",
                        conflito + "<br><br>Deseja salvar mesmo assim?"
                );
                if (!continuar) {
                    return;
                }
            }

            if (idReserva == 0) {
                String sql = "INSERT INTO reservas (numero_quarto, data_entrada, horario_entrada, tempo_permanencia, valor_pago, observacao) VALUES (?, ?, ?, ?, ?, ?)";
                try (Connection conn = new fazconexao().conectar();
                     PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setInt(1, numero);
                    stmt.setDate(2, Date.valueOf(data));
                    stmt.setTime(3, Time.valueOf(hora));
                    stmt.setString(4, permanencia);
                    stmt.setDouble(5, valor);
                    stmt.setString(6, obs.isEmpty() ? null : obs);
                    stmt.executeUpdate();
                }
                EstiloModerno.mensagemSucesso(this, "Reserva Salva", "Reserva agendada com sucesso!");
            } else {
                String sql = "UPDATE reservas SET numero_quarto = ?, data_entrada = ?, horario_entrada = ?, tempo_permanencia = ?, valor_pago = ?, observacao = ? WHERE id_reserva = ?";
                try (Connection conn = new fazconexao().conectar();
                     PreparedStatement stmt = conn.prepareStatement(sql)) {
                    stmt.setInt(1, numero);
                    stmt.setDate(2, Date.valueOf(data));
                    stmt.setTime(3, Time.valueOf(hora));
                    stmt.setString(4, permanencia);
                    stmt.setDouble(5, valor);
                    stmt.setString(6, obs.isEmpty() ? null : obs);
                    stmt.setInt(7, idReserva);
                    stmt.executeUpdate();
                }
                EstiloModerno.mensagemSucesso(this, "Reserva Atualizada", "Dados da reserva atualizados com sucesso!");
            }

            dispose();
        } catch (NumberFormatException ex) {
            EstiloModerno.mensagemAviso(this, "Valor Inválido", "Informe um valor pago válido (ex: 0,00 ou 120,00).");
        } catch (Exception ex) {
            EstiloModerno.mensagemErro(this, "Erro ao Salvar Reserva", ex.getMessage());
        }
    }

    private static class QuartoItem {
        final int numero;
        final String tipo;

        QuartoItem(int numero, String tipo) {
            this.numero = numero;
            this.tipo = tipo != null ? tipo.trim() : "";
        }

        @Override
        public String toString() {
            return tipo.isEmpty() ? "Suíte " + numero : "Suíte " + numero + " — " + tipo;
        }
    }

    private static class PermanenciaItem {
        final String valorDb;
        final String label;

        PermanenciaItem(String valorDb, String label) {
            this.valorDb = valorDb;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new NovaReserva().setVisible(true));
    }
}
