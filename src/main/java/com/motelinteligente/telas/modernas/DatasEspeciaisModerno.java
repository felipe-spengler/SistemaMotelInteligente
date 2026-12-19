package com.motelinteligente.telas.modernas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.service.TarifaEspecialService;
import com.motelinteligente.service.TarifaEspecialService.TarifaEspecial;
import com.toedter.calendar.JDateChooser;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tela nativa para gerenciar Datas Especiais e Tarifas de Pico diretamente no banco remoto.
 * Atualiza automaticamente o cache local do ERP e a Vitrine Online.
 */
public class DatasEspeciaisModerno extends JFrame {

    private static final String COMBO_STYLE = "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6";
    private static final DateTimeFormatter FMT_DT_BR = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Locale LOCALE_BR = new Locale("pt", "BR");

    private int idEditando = 0;
    private List<TarifaEspecial> listaAtual = new ArrayList<>();

    private JTextField campoNome;
    private JDateChooser dataInicio;
    private JComboBox<String> horaInicio;
    private JComboBox<String> minInicio;
    private JDateChooser dataFim;
    private JComboBox<String> horaFim;
    private JComboBox<String> minFim;
    private JComboBox<OpcaoItem> comboTipo;
    private JComboBox<OpcaoItem> comboPeriodo;
    private JComboBox<OpcaoItem> comboAplicarEm;
    private JComboBox<OpcaoItem> comboModo;
    private JTextField campoValor;
    private JLabel lblValor;
    private JLabel lblHint;
    private JLabel lblStatusRemoto;
    private JButton btnSalvar;
    private JButton btnCancelarEdicao;
    private JButton btnAtualizar;

    private JTable tabela;
    private DefaultTableModel modeloTabela;

    public DatasEspeciaisModerno() {
        setTitle("Datas Especiais & Tarifas de Pico");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(980, 680);
        setMinimumSize(new Dimension(880, 600));
        setLocationRelativeTo(null);
        EstiloModerno.aplicarEstiloFrame(this);

        JPanel raiz = new JPanel(new MigLayout("fill, insets 18 20 18 20", "[grow]", "[]12[]14[grow]10[]"));
        raiz.setBackground(EstiloModerno.BG_BACKGROUND);

        // Cabeçalho
        JPanel header = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]2[]"));
        header.setOpaque(false);

        JLabel lblTit = EstiloModerno.criarTitulo("Datas Especiais & Tarifas de Pico");
        JLabel lblSub = new JLabel("Edita direto no banco remoto — sincroniza automaticamente com a Vitrine Online e com o fechamento de suítes");
        lblSub.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblSub.putClientProperty(FlatClientProperties.STYLE, "font: 13");

        btnAtualizar = EstiloModerno.criarBotaoSecundario("Atualizar", null);
        btnAtualizar.addActionListener(e -> carregarTarifasRemoto());

        header.add(lblTit, "split 1");
        header.add(btnAtualizar, "spany 2, aligny center, h 36!, wrap");
        header.add(lblSub, "growx");
        raiz.add(header, "growx, wrap");

        // Card Formulário
        JPanel cardForm = EstiloModerno.criarCard();
        cardForm.setLayout(new MigLayout("fillx, insets 16 18 16 18", "[grow, sg c1]12[grow, sg c2]12[grow, sg c3]", "[]"));

        // Linha 1: Nome | Início | Fim
        cardForm.add(EstiloModerno.criarLabel("Nome da Data / Evento *"), "");
        cardForm.add(EstiloModerno.criarLabel("Início (Data e Hora) *"), "");
        cardForm.add(EstiloModerno.criarLabel("Fim (Data e Hora) *"), "wrap 4");

        campoNome = EstiloModerno.criarInput();
        campoNome.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: Ano Novo - Madrugada Pico");
        cardForm.add(campoNome, "growx, h 36!");

        dataInicio = criarDateChooser();
        horaInicio = criarComboHoras();
        minInicio = criarComboMinutos();
        cardForm.add(montarPainelDataHora(dataInicio, horaInicio, minInicio), "growx, h 36!");

        dataFim = criarDateChooser();
        horaFim = criarComboHoras();
        minFim = criarComboMinutos();
        cardForm.add(montarPainelDataHora(dataFim, horaFim, minFim), "growx, h 36!, wrap 12");

        // Linha 2: Categoria | Período | Aplicar em
        cardForm.add(EstiloModerno.criarLabel("Categoria de Suíte"), "");
        cardForm.add(EstiloModerno.criarLabel("Período"), "");
        cardForm.add(EstiloModerno.criarLabel("Aplicar em (Canal)"), "wrap 4");

        comboTipo = new JComboBox<>();
        comboTipo.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        cardForm.add(comboTipo, "growx, h 36!");

        comboPeriodo = new JComboBox<>();
        comboPeriodo.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        cardForm.add(comboPeriodo, "growx, h 36!");

        comboAplicarEm = new JComboBox<>(new OpcaoItem[]{
                new OpcaoItem("todos", "Todos (Vitrine + Portaria na hora)"),
                new OpcaoItem("somente_reservas", "Somente Reservas (Vitrine + ERP)"),
                new OpcaoItem("somente_vitrine", "Somente Reservas Online (Vitrine)")
        });
        comboAplicarEm.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        cardForm.add(comboAplicarEm, "growx, h 36!, wrap 12");

        // Linha 3: Tipo de Regra | Valor | Botões
        cardForm.add(EstiloModerno.criarLabel("Tipo de Regra"), "");
        lblValor = EstiloModerno.criarLabel("Percentual (%)");
        cardForm.add(lblValor, "");
        cardForm.add(new JLabel(""), "wrap 4");

        comboModo = new JComboBox<>(new OpcaoItem[]{
                new OpcaoItem("percentual", "Acréscimo Percentual (%)"),
                new OpcaoItem("acrescimo", "Acréscimo Fixo (+ R$)"),
                new OpcaoItem("fixo", "Valor Fixo Especial (R$)")
        });
        comboModo.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboModo.addActionListener(e -> atualizarLabelsRegra());
        cardForm.add(comboModo, "growx, h 36!");

        campoValor = EstiloModerno.criarInput();
        campoValor.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: 50");
        cardForm.add(campoValor, "growx, h 36!");

        JPanel pnlAcoesForm = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]"));
        pnlAcoesForm.setOpaque(false);
        btnCancelarEdicao = EstiloModerno.criarBotaoSecundario("Cancelar", null);
        btnCancelarEdicao.setVisible(false);
        btnCancelarEdicao.addActionListener(e -> limparFormulario());

        btnSalvar = EstiloModerno.criarBotaoPrincipal("Adicionar Tarifa", null);
        btnSalvar.addActionListener(e -> salvarTarifa());

        pnlAcoesForm.add(btnCancelarEdicao, "h 36!, hidemode 3");
        pnlAcoesForm.add(btnSalvar, "growx, h 36!");
        cardForm.add(pnlAcoesForm, "growx, wrap 6");

        lblHint = new JLabel("Ex.: 50 aumenta 50% sobre o preço normal da suíte (aceita valor negativo para desconto).");
        lblHint.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblHint.putClientProperty(FlatClientProperties.STYLE, "font: 12");
        cardForm.add(lblHint, "span 3, growx");

        raiz.add(cardForm, "growx, wrap");

        // Card Tabela
        JPanel cardTabela = EstiloModerno.criarCard();
        cardTabela.setLayout(new MigLayout("fill, insets 14 16 14 16", "[grow]", "[]8[grow]"));

        JPanel topoTab = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]"));
        topoTab.setOpaque(false);
        JLabel lblLista = new JLabel("Datas Especiais Cadastradas no Servidor Remoto");
        lblLista.putClientProperty(FlatClientProperties.STYLE, "font: bold 14");
        lblStatusRemoto = new JLabel("Carregando...");
        lblStatusRemoto.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblStatusRemoto.putClientProperty(FlatClientProperties.STYLE, "font: 12");
        topoTab.add(lblLista, "growx");
        topoTab.add(lblStatusRemoto);
        cardTabela.add(topoTab, "growx, wrap");

        modeloTabela = new DefaultTableModel(
                new Object[]{"ID", "Evento", "Início", "Fim", "Suíte / Período", "Aplicar em", "Regra", "Status"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        tabela = new JTable(modeloTabela);
        tabela.setRowHeight(30);
        tabela.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tabela.setFillsViewportHeight(true);
        tabela.getTableHeader().putClientProperty(FlatClientProperties.STYLE, "font: bold");
        tabela.getColumnModel().getColumn(0).setPreferredWidth(42);
        tabela.getColumnModel().getColumn(0).setMaxWidth(55);
        tabela.getColumnModel().getColumn(1).setPreferredWidth(180);
        tabela.getColumnModel().getColumn(2).setPreferredWidth(115);
        tabela.getColumnModel().getColumn(3).setPreferredWidth(115);
        tabela.getColumnModel().getColumn(4).setPreferredWidth(150);
        tabela.getColumnModel().getColumn(5).setPreferredWidth(120);
        tabela.getColumnModel().getColumn(6).setPreferredWidth(95);
        tabela.getColumnModel().getColumn(7).setPreferredWidth(95);

        tabela.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && tabela.getSelectedRow() >= 0) {
                    editarSelecionada();
                }
            }
        });

        JScrollPane scroll = new JScrollPane(tabela);
        scroll.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240)));
        cardTabela.add(scroll, "grow");
        raiz.add(cardTabela, "grow, wrap");

        // Rodapé de ações da tabela
        JPanel rodape = new JPanel(new MigLayout("insets 0, fillx", "[]8[]8[][grow][]", "[]"));
        rodape.setOpaque(false);

        JButton btnEditar = EstiloModerno.criarBotaoSecundario("Editar Selecionada", null);
        btnEditar.addActionListener(e -> editarSelecionada());

        JButton btnPausar = EstiloModerno.criarBotaoSecundario("Ativar / Pausar", null);
        btnPausar.addActionListener(e -> alternarSelecionada());

        JButton btnExcluir = EstiloModerno.criarBotaoPerigo("Excluir", null);
        btnExcluir.addActionListener(e -> excluirSelecionada());

        JButton btnFechar = EstiloModerno.criarBotaoSecundario("Fechar", null);
        btnFechar.addActionListener(e -> dispose());

        rodape.add(btnEditar, "h 36!");
        rodape.add(btnPausar, "h 36!");
        rodape.add(btnExcluir, "h 36!");
        rodape.add(new JLabel(), "growx");
        rodape.add(btnFechar, "h 36!");

        raiz.add(rodape, "growx");
        setContentPane(raiz);

        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        definirDatasPadrao();
        carregarOpcoesLocais();
        atualizarLabelsRegra();
        carregarTarifasRemoto();
    }

    private JDateChooser criarDateChooser() {
        JDateChooser dc = new JDateChooser();
        dc.setDateFormatString("dd/MM/yyyy");
        dc.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        if (dc.getDateEditor() != null && dc.getDateEditor().getUiComponent() instanceof JTextField) {
            ((JTextField) dc.getDateEditor().getUiComponent()).putClientProperty(FlatClientProperties.STYLE,
                    "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6; margin: 2,6,2,6");
        }
        return dc;
    }

    private JComboBox<String> criarComboHoras() {
        String[] h = new String[24];
        for (int i = 0; i < 24; i++) h[i] = String.format("%02d", i);
        JComboBox<String> cb = new JComboBox<>(h);
        cb.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        cb.setMaximumRowCount(12);
        return cb;
    }

    private JComboBox<String> criarComboMinutos() {
        String[] m = {"00", "05", "10", "15", "20", "25", "30", "35", "40", "45", "50", "55"};
        JComboBox<String> cb = new JComboBox<>(m);
        cb.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        cb.setMaximumRowCount(12);
        return cb;
    }

    private JPanel montarPainelDataHora(JDateChooser dc, JComboBox<String> cbH, JComboBox<String> cbM) {
        JPanel p = new JPanel(new MigLayout("insets 0, fillx", "[grow]4[54!]2[]2[54!]", "[]"));
        p.setOpaque(false);
        JLabel sep = new JLabel(":", SwingConstants.CENTER);
        sep.setFont(new Font("Segoe UI", Font.BOLD, 14));
        p.add(dc, "growx, h 36!");
        p.add(cbH, "h 36!");
        p.add(sep, "w 8!");
        p.add(cbM, "h 36!");
        return p;
    }

    private void definirDatasPadrao() {
        Date hoje = new Date();
        dataInicio.setDate(hoje);
        horaInicio.setSelectedItem("00");
        minInicio.setSelectedItem("00");
        dataFim.setDate(hoje);
        horaFim.setSelectedItem("08");
        minFim.setSelectedItem("00");
    }

    private void carregarOpcoesLocais() {
        comboTipo.removeAllItems();
        comboTipo.addItem(new OpcaoItem("", "Todas as suítes"));

        comboPeriodo.removeAllItems();
        comboPeriodo.addItem(new OpcaoItem("", "Todos os períodos"));

        try (Connection conn = new fazconexao().conectar()) {
            if (conn == null) return;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT DISTINCT TRIM(tipoquarto) AS t FROM quartos WHERE COALESCE(TRIM(tipoquarto), '') <> '' ORDER BY t");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String t = rs.getString("t");
                    comboTipo.addItem(new OpcaoItem(t, t));
                }
            }
            boolean achouPer = false;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT TRIM(descricao) AS d FROM periodos_quarto WHERE COALESCE(TRIM(descricao), '') <> '' GROUP BY TRIM(descricao) ORDER BY MIN(ordem) ASC, d ASC");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String d = rs.getString("d");
                    comboPeriodo.addItem(new OpcaoItem(d, d));
                    achouPer = true;
                }
            } catch (Exception ignored) {
            }
            if (!achouPer) {
                comboPeriodo.addItem(new OpcaoItem("Período", "Período"));
                comboPeriodo.addItem(new OpcaoItem("Pernoite", "Pernoite"));
            }
        } catch (Exception ignored) {
        }
    }

    private void atualizarLabelsRegra() {
        OpcaoItem item = (OpcaoItem) comboModo.getSelectedItem();
        String modo = item != null ? item.valor : "percentual";
        if ("fixo".equals(modo)) {
            lblValor.setText("Valor Fixo Especial (R$)");
            campoValor.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: 350,00");
            lblHint.setText("Substitui o valor normal por este preço exato (recomendado ao escolher categoria/período específicos).");
        } else if ("acrescimo".equals(modo)) {
            lblValor.setText("Acréscimo Fixo (R$)");
            campoValor.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: 80,00");
            lblHint.setText("Soma este valor em reais sobre o preço normal da suíte (aceita negativo para desconto).");
        } else {
            lblValor.setText("Percentual (%)");
            campoValor.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: 50");
            lblHint.setText("Ex.: 50 aumenta 50% sobre o preço normal da suíte (aceita valor negativo para promoção).");
        }
    }

    private void carregarTarifasRemoto() {
        lblStatusRemoto.setText("Sincronizando com o banco remoto...");
        btnAtualizar.setEnabled(false);

        new SwingWorker<List<TarifaEspecial>, Void>() {
            private Exception erro;

            @Override
            protected List<TarifaEspecial> doInBackground() {
                try {
                    return TarifaEspecialService.getInstance().listarTodasRemoto();
                } catch (Exception e) {
                    this.erro = e;
                    return null;
                }
            }

            @Override
            protected void done() {
                btnAtualizar.setEnabled(true);
                if (erro != null) {
                    lblStatusRemoto.setText("Falha ao conectar no remoto");
                    EstiloModerno.mensagemErro(DatasEspeciaisModerno.this, "Conexão Remota",
                            "Não foi possível carregar as datas especiais do servidor remoto:<br>" + erro.getMessage());
                    return;
                }
                try {
                    listaAtual = get();
                    if (listaAtual == null) listaAtual = new ArrayList<>();
                    preencherTabela();
                    lblStatusRemoto.setText(listaAtual.size() + " regra(s) sincronizada(s) com o remoto");
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void preencherTabela() {
        modeloTabela.setRowCount(0);
        LocalDateTime agora = LocalDateTime.now();
        for (TarifaEspecial t : listaAtual) {
            String escopo = (t.tipoQuarto.isEmpty() ? "Todas" : t.tipoQuarto) + " • " +
                    (t.periodo.isEmpty() ? "Todos" : t.periodo);
            String canal;
            if ("somente_vitrine".equals(t.aplicarEm)) {
                canal = "Só Vitrine";
            } else if ("somente_reservas".equals(t.aplicarEm)) {
                canal = "Só Reservas";
            } else {
                canal = "Todos";
            }
            String regra = formatarRegra(t.modoAjuste, t.valorAjuste);
            String status;
            if (!t.ativo) {
                status = "Pausada";
            } else if (!agora.isBefore(t.inicio) && !agora.isAfter(t.fim)) {
                status = "Em vigor agora";
            } else if (agora.isBefore(t.inicio)) {
                status = "Agendada";
            } else {
                status = "Encerrada";
            }
            modeloTabela.addRow(new Object[]{
                    t.id,
                    t.nome,
                    t.inicio.format(FMT_DT_BR),
                    t.fim.format(FMT_DT_BR),
                    escopo,
                    canal,
                    regra,
                    status
            });
        }
    }

    private String formatarRegra(String modo, float val) {
        if ("fixo".equals(modo)) {
            return String.format(LOCALE_BR, "Fixo R$ %.2f", val);
        }
        if ("acrescimo".equals(modo)) {
            return String.format(LOCALE_BR, "%s R$ %.2f", val >= 0 ? "+" : "-", Math.abs(val));
        }
        if (val == Math.floor(val)) {
            return String.format(LOCALE_BR, "%s%.0f%%", val >= 0 ? "+" : "", val);
        }
        return String.format(LOCALE_BR, "%s%.1f%%", val >= 0 ? "+" : "", val);
    }

    private LocalDateTime lerDataHora(JDateChooser dc, JComboBox<String> cbH, JComboBox<String> cbM) {
        Date d = dc.getDate();
        if (d == null) return null;
        LocalDate ld = d.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        int hh = Integer.parseInt(String.valueOf(cbH.getSelectedItem()));
        int mm = Integer.parseInt(String.valueOf(cbM.getSelectedItem()));
        return LocalDateTime.of(ld, LocalTime.of(hh, mm));
    }

    private void selecionarComboPorValor(JComboBox<OpcaoItem> combo, String valor) {
        String alvo = valor != null ? valor.trim() : "";
        for (int i = 0; i < combo.getItemCount(); i++) {
            OpcaoItem it = combo.getItemAt(i);
            if (it != null && it.valor.equalsIgnoreCase(alvo)) {
                combo.setSelectedIndex(i);
                return;
            }
        }
        if (!alvo.isEmpty()) {
            OpcaoItem extra = new OpcaoItem(alvo, alvo);
            combo.addItem(extra);
            combo.setSelectedItem(extra);
        }
    }

    private void selecionarMinuto(JComboBox<String> cbM, int minuto) {
        String mm = String.format("%02d", minuto);
        for (int i = 0; i < cbM.getItemCount(); i++) {
            if (mm.equals(cbM.getItemAt(i))) {
                cbM.setSelectedIndex(i);
                return;
            }
        }
        cbM.addItem(mm);
        cbM.setSelectedItem(mm);
    }

    private void editarSelecionada() {
        int row = tabela.getSelectedRow();
        if (row < 0) {
            EstiloModerno.mensagemAviso(this, "Selecione uma Regra", "Clique em uma data especial na tabela para editar.");
            return;
        }
        int id = (int) modeloTabela.getValueAt(row, 0);
        TarifaEspecial alvo = null;
        for (TarifaEspecial t : listaAtual) {
            if (t.id == id) {
                alvo = t;
                break;
            }
        }
        if (alvo == null) return;

        idEditando = alvo.id;
        campoNome.setText(alvo.nome);
        dataInicio.setDate(Date.from(alvo.inicio.toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()));
        horaInicio.setSelectedItem(String.format("%02d", alvo.inicio.getHour()));
        selecionarMinuto(minInicio, alvo.inicio.getMinute());

        dataFim.setDate(Date.from(alvo.fim.toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant()));
        horaFim.setSelectedItem(String.format("%02d", alvo.fim.getHour()));
        selecionarMinuto(minFim, alvo.fim.getMinute());

        selecionarComboPorValor(comboTipo, alvo.tipoQuarto);
        selecionarComboPorValor(comboPeriodo, alvo.periodo);
        selecionarComboPorValor(comboAplicarEm, alvo.aplicarEm);
        selecionarComboPorValor(comboModo, alvo.modoAjuste);
        atualizarLabelsRegra();
        campoValor.setText(String.format(LOCALE_BR, "%.2f", alvo.valorAjuste));

        btnSalvar.setText("Atualizar Tarifa");
        btnCancelarEdicao.setVisible(true);
    }

    private void limparFormulario() {
        idEditando = 0;
        campoNome.setText("");
        campoValor.setText("");
        comboTipo.setSelectedIndex(0);
        comboPeriodo.setSelectedIndex(0);
        comboAplicarEm.setSelectedIndex(0);
        comboModo.setSelectedIndex(0);
        definirDatasPadrao();
        atualizarLabelsRegra();
        btnSalvar.setText("Adicionar Tarifa");
        btnCancelarEdicao.setVisible(false);
    }

    private void salvarTarifa() {
        String nome = campoNome.getText().trim();
        if (nome.isEmpty()) {
            EstiloModerno.mensagemAviso(this, "Campo Obrigatório", "Informe o nome da data especial (ex: Ano Novo Madrugada).");
            return;
        }
        LocalDateTime ini = lerDataHora(dataInicio, horaInicio, minInicio);
        LocalDateTime fim = lerDataHora(dataFim, horaFim, minFim);
        if (ini == null || fim == null || !fim.isAfter(ini)) {
            EstiloModerno.mensagemAviso(this, "Janela Inválida", "A data/hora final deve ser maior que a data/hora inicial.");
            return;
        }

        String tipoQ = ((OpcaoItem) comboTipo.getSelectedItem()).valor;
        String perQ = ((OpcaoItem) comboPeriodo.getSelectedItem()).valor;
        String aplicarEm = ((OpcaoItem) comboAplicarEm.getSelectedItem()).valor;
        String modo = ((OpcaoItem) comboModo.getSelectedItem()).valor;

        String valTxt = campoValor.getText().replace("R$", "").replace("%", "").replace(" ", "").trim();
        float valor;
        try {
            if (valTxt.contains(",") && valTxt.contains(".")) {
                valTxt = valTxt.replace(".", "").replace(",", ".");
            } else {
                valTxt = valTxt.replace(",", ".");
            }
            valor = Float.parseFloat(valTxt);
        } catch (Exception ex) {
            EstiloModerno.mensagemAviso(this, "Valor Inválido", "Informe um número válido para o ajuste ou valor fixo.");
            return;
        }
        if ("fixo".equals(modo) && valor <= 0f) {
            EstiloModerno.mensagemAviso(this, "Valor Fixo Inválido", "Para valor fixo especial, informe um valor maior que zero.");
            return;
        }

        final int idAlvo = idEditando;
        btnSalvar.setEnabled(false);
        btnSalvar.setText("Salvando...");

        new SwingWorker<Void, Void>() {
            private Exception erro;

            @Override
            protected Void doInBackground() {
                try {
                    TarifaEspecialService.getInstance().salvarNoRemoto(
                            idAlvo, nome, ini, fim, tipoQ, perQ, modo, valor, aplicarEm, true);
                } catch (Exception e) {
                    this.erro = e;
                }
                return null;
            }

            @Override
            protected void done() {
                btnSalvar.setEnabled(true);
                if (erro != null) {
                    btnSalvar.setText(idAlvo > 0 ? "Atualizar Tarifa" : "Adicionar Tarifa");
                    EstiloModerno.mensagemErro(DatasEspeciaisModerno.this, "Erro ao Salvar no Remoto", erro.getMessage());
                    return;
                }
                limparFormulario();
                carregarTarifasRemoto();
                EstiloModerno.mensagemSucesso(DatasEspeciaisModerno.this, "Salvo no Servidor",
                        idAlvo > 0 ? "Tarifa especial atualizada no remoto e sincronizada!"
                                : "Data especial criada no remoto e sincronizada!");
            }
        }.execute();
    }

    private void alternarSelecionada() {
        int row = tabela.getSelectedRow();
        if (row < 0) {
            EstiloModerno.mensagemAviso(this, "Selecione uma Regra", "Selecione uma data especial na tabela.");
            return;
        }
        int id = (int) modeloTabela.getValueAt(row, 0);
        TarifaEspecial alvo = null;
        for (TarifaEspecial t : listaAtual) {
            if (t.id == id) {
                alvo = t;
                break;
            }
        }
        if (alvo == null) return;
        boolean novoAtivo = !alvo.ativo;

        new SwingWorker<Void, Void>() {
            private Exception erro;

            @Override
            protected Void doInBackground() {
                try {
                    TarifaEspecialService.getInstance().alternarAtivoRemoto(id, novoAtivo);
                } catch (Exception e) {
                    this.erro = e;
                }
                return null;
            }

            @Override
            protected void done() {
                if (erro != null) {
                    EstiloModerno.mensagemErro(DatasEspeciaisModerno.this, "Erro", erro.getMessage());
                    return;
                }
                carregarTarifasRemoto();
            }
        }.execute();
    }

    private void excluirSelecionada() {
        int row = tabela.getSelectedRow();
        if (row < 0) {
            EstiloModerno.mensagemAviso(this, "Selecione uma Regra", "Selecione uma data especial para excluir.");
            return;
        }
        int id = (int) modeloTabela.getValueAt(row, 0);
        String nome = String.valueOf(modeloTabela.getValueAt(row, 1));
        if (!EstiloModerno.confirmarSimNao(this, "Excluir Data Especial",
                "Deseja excluir permanentemente a regra <b>" + nome + "</b> do servidor remoto?")) {
            return;
        }

        new SwingWorker<Void, Void>() {
            private Exception erro;

            @Override
            protected Void doInBackground() {
                try {
                    TarifaEspecialService.getInstance().excluirNoRemoto(id);
                } catch (Exception e) {
                    this.erro = e;
                }
                return null;
            }

            @Override
            protected void done() {
                if (erro != null) {
                    EstiloModerno.mensagemErro(DatasEspeciaisModerno.this, "Erro ao Excluir", erro.getMessage());
                    return;
                }
                if (idEditando == id) {
                    limparFormulario();
                }
                carregarTarifasRemoto();
            }
        }.execute();
    }

    private static class OpcaoItem {
        final String valor;
        final String label;

        OpcaoItem(String valor, String label) {
            this.valor = valor;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
