package com.motelinteligente.telas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.pdf.Relatorio;
import com.motelinteligente.pdf.RelatorioLocacoesPDF;
import com.toedter.calendar.JDateChooser;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Relatório Premium de Locações (Desktop).
 * Consulta única otimizada em background (sem loop N+1), filtros instantâneos por suíte, categoria,
 * caixa, forma de pagamento, consumo e modalidade, ordenação tipada clicável em qualquer coluna,
 * KPIs gerenciais, abertura direta de VerDadosLocacao por ID e exportação PDF/CSV.
 */
public class ConfereLocacoes extends JFrame {

    private static final Logger logger = LoggerFactory.getLogger(ConfereLocacoes.class);

    private static final Color BG_PAGE = new Color(248, 250, 252);
    private static final Color BG_HEADER = new Color(15, 23, 42);
    private static final Color BG_CARD = Color.WHITE;
    private static final Color BORDER_SUBTLE = new Color(226, 232, 240);
    private static final Color TEXT_PRIMARY = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);
    private static final Color ACCENT_BLUE = new Color(37, 99, 235);
    private static final Color ACCENT_GREEN = new Color(5, 150, 105);
    private static final Color ACCENT_PURPLE = new Color(124, 58, 237);
    private static final Color ACCENT_AMBER = new Color(217, 119, 6);
    private static final Color ACCENT_CYAN = new Color(8, 145, 178);
    private static final Color ROW_ALT = new Color(248, 250, 252);
    private static final Color ROW_SEL_BG = new Color(219, 234, 254);

    private static final NumberFormat CURRENCY_FMT = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    private static final SimpleDateFormat DATETIME_FMT = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final SimpleDateFormat DATE_FMT = new SimpleDateFormat("dd/MM/yyyy");

    private static class LocacaoRegistro {
        final int idLocacao;
        final int idCaixa;
        final int numQuarto;
        final String categoria;
        final Timestamp horaInicio;
        final Timestamp horaFim;
        final int duracaoMin;
        final String modalidade; // "Período" ou "Pernoite"
        final double valorQuarto;
        final double valorConsumo;
        final double valorTotal;
        final double pagoDinheiro;
        final double pagoPix;
        final double pagoCartao;
        final String resumoPagamento;

        LocacaoRegistro(int idLocacao, int idCaixa, int numQuarto, String categoria,
                        Timestamp horaInicio, Timestamp horaFim,
                        double valorQuarto, double valorConsumo,
                        double pagoDinheiro, double pagoPix, double pagoCartao,
                        String periodoLocado) {
            this.idLocacao = idLocacao;
            this.idCaixa = idCaixa;
            this.numQuarto = numQuarto;
            this.categoria = (categoria != null && !categoria.trim().isEmpty()) ? categoria.trim() : "Padrão";
            this.horaInicio = horaInicio;
            this.horaFim = horaFim;

            int dur = 0;
            if (horaInicio != null && horaFim != null && horaFim.after(horaInicio)) {
                dur = (int) Math.max(1, Math.round((horaFim.getTime() - horaInicio.getTime()) / 60000.0));
            }
            this.duracaoMin = dur;

            String pStr = periodoLocado != null ? periodoLocado.toLowerCase(Locale.ROOT) : "";
            boolean isPernoite = pStr.contains("pernoite") || dur >= 360;
            this.modalidade = isPernoite ? "Pernoite" : "Período";

            this.valorQuarto = valorQuarto;
            this.valorConsumo = valorConsumo;
            this.valorTotal = valorQuarto + valorConsumo;
            this.pagoDinheiro = pagoDinheiro;
            this.pagoPix = pagoPix;
            this.pagoCartao = pagoCartao;
            this.resumoPagamento = calcularResumoPagamento(pagoDinheiro, pagoPix, pagoCartao);
        }

        private static String calcularResumoPagamento(double din, double pix, double car) {
            List<String> formas = new ArrayList<>();
            if (pix > 0.009) formas.add("PIX");
            if (car > 0.009) formas.add("Cartão");
            if (din > 0.009) formas.add("Dinheiro");
            if (formas.isEmpty()) return "—";
            if (formas.size() == 1) return formas.get(0);
            return String.join(" + ", formas);
        }
    }

    // Filtros
    private JDateChooser dateChooserInicio;
    private JDateChooser dateChooserFim;
    private JTextField txtBusca;
    private JComboBox<String> cmbSuite;
    private JComboBox<String> cmbCategoria;
    private JComboBox<String> cmbCaixa;
    private JComboBox<String> cmbPagamento;
    private JComboBox<String> cmbConsumo;
    private JComboBox<String> cmbModalidade;
    private JButton btnBuscar;
    private JButton btnLimparFiltros;
    private JButton btnMaisDetalhes;
    private JButton btnGerarPDF;
    private JButton btnExportarCSV;
    private final List<JButton> presetButtons = new ArrayList<>();
    private String presetAtivo = "ESTE_MES";

    // KPIs
    private JLabel lblKpiQtd;
    private JLabel lblKpiQtdSub;
    private JLabel lblKpiTotal;
    private JLabel lblKpiTotalSub;
    private JLabel lblKpiQuartos;
    private JLabel lblKpiQuartosSub;
    private JLabel lblKpiConsumo;
    private JLabel lblKpiConsumoSub;
    private JLabel lblKpiTicket;
    private JLabel lblKpiTicketSub;
    private JLabel lblStatus;

    // Tabela
    private JTable table;
    private DefaultTableModel tableModel;
    private TableRowSorter<DefaultTableModel> sorter;
    private final List<LocacaoRegistro> locacoesPeriodo = new ArrayList<>();
    private boolean atualizandoCombos = false;

    public ConfereLocacoes() {
        setTitle("Relatório de Locações - Motel Inteligente");
        setSize(1280, 790);
        setMinimumSize(new Dimension(1040, 640));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        getContentPane().setBackground(BG_PAGE);
        setLayout(new BorderLayout(0, 0));

        add(criarCabecalho(), BorderLayout.NORTH);

        JPanel centerContainer = new JPanel(new MigLayout("fill, insets 14 18 10 18, gapy 12", "[grow, fill]", "[]10[]10[grow, fill]"));
        centerContainer.setBackground(BG_PAGE);
        centerContainer.add(criarPainelFiltros(), "wrap");
        centerContainer.add(criarPainelKpis(), "wrap");
        centerContainer.add(criarPainelTabela(), "grow");
        add(centerContainer, BorderLayout.CENTER);

        add(criarRodape(), BorderLayout.SOUTH);

        aplicarPresetPeriodo("ESTE_MES", true);
    }

    private JPanel criarCabecalho() {
        JPanel header = new JPanel(new MigLayout("fillx, insets 14 20 14 20", "[grow][]"));
        header.setBackground(BG_HEADER);

        JPanel titleBox = new JPanel(new MigLayout("insets 0, gapy 2", "[left]"));
        titleBox.setOpaque(false);

        JLabel lblTitulo = new JLabel("Relatório de Locações");
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 20));
        lblTitulo.setForeground(Color.WHITE);

        JLabel lblSub = new JLabel("Filtre por suíte, categoria, pagamento, caixa ou consumo • Ordene clicando em qualquer coluna • Duplo clique para detalhes");
        lblSub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblSub.setForeground(new Color(148, 163, 184));

        titleBox.add(lblTitulo, "wrap");
        titleBox.add(lblSub);

        lblStatus = new JLabel("Pronto");
        lblStatus.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lblStatus.setForeground(new Color(203, 213, 225));
        lblStatus.setBorder(new EmptyBorder(4, 12, 4, 12));
        lblStatus.setOpaque(true);
        lblStatus.setBackground(new Color(30, 41, 59));
        lblStatus.putClientProperty(FlatClientProperties.STYLE, "arc: 999");

        header.add(titleBox, "growx");
        header.add(lblStatus, "right");
        return header;
    }

    private JPanel criarPainelFiltros() {
        JPanel card = new JPanel(new MigLayout("fillx, insets 12 14 12 14, gapy 10", "[grow, fill]"));
        card.setBackground(BG_CARD);
        card.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE, 1, true));
        card.putClientProperty(FlatClientProperties.STYLE, "arc: 12");

        // Linha 1: Presets de período + Datas + Consultar
        JPanel rowPeriodo = new JPanel(new MigLayout("insets 0, gapx 6", "[]6[]6[]6[]6[]6[]push[]4[]10[]4[]10[]"));
        rowPeriodo.setOpaque(false);

        rowPeriodo.add(criarBotaoPreset("Hoje", "HOJE"));
        rowPeriodo.add(criarBotaoPreset("7 dias", "7_DIAS"));
        rowPeriodo.add(criarBotaoPreset("Este Mês", "ESTE_MES"));
        rowPeriodo.add(criarBotaoPreset("Mês Passado", "MES_PASSADO"));
        rowPeriodo.add(criarBotaoPreset("Este Ano", "ESTE_ANO"));
        rowPeriodo.add(criarBotaoPreset("Tudo", "TUDO"));

        dateChooserInicio = criarDateChooser();
        dateChooserFim = criarDateChooser();

        btnBuscar = new JButton("Consultar");
        btnBuscar.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btnBuscar.setBackground(ACCENT_BLUE);
        btnBuscar.setForeground(Color.WHITE);
        btnBuscar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnBuscar.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 6,16,6,16");
        btnBuscar.addActionListener(e -> {
            presetAtivo = "CUSTOM";
            atualizarEstiloPresets();
            consultarBancoAsync();
        });

        rowPeriodo.add(criarLabelCampo("De:"));
        rowPeriodo.add(dateChooserInicio, "w 130!");
        rowPeriodo.add(criarLabelCampo("Até:"));
        rowPeriodo.add(dateChooserFim, "w 130!");
        rowPeriodo.add(btnBuscar);

        // Linha 2: Filtros instantâneos
        JPanel rowFiltros = new JPanel(new MigLayout("fillx, insets 0, gapx 8", "[grow 28, fill][grow 12, fill][grow 15, fill][grow 11, fill][grow 13, fill][grow 12, fill][grow 12, fill][]"));
        rowFiltros.setOpaque(false);

        txtBusca = new JTextField();
        txtBusca.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        txtBusca.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "ID, suíte, caixa, categoria...");
        txtBusca.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        txtBusca.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 5,10,5,10");
        txtBusca.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
            @Override public void removeUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
            @Override public void changedUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
        });

        cmbSuite = new JComboBox<>(new String[]{"Todas"});
        estilizarCombo(cmbSuite);
        cmbSuite.addActionListener(e -> { if (!atualizandoCombos) aplicarFiltrosNaTabela(); });

        cmbCategoria = new JComboBox<>(new String[]{"Todas"});
        estilizarCombo(cmbCategoria);
        cmbCategoria.addActionListener(e -> { if (!atualizandoCombos) aplicarFiltrosNaTabela(); });

        cmbCaixa = new JComboBox<>(new String[]{"Todos"});
        estilizarCombo(cmbCaixa);
        cmbCaixa.addActionListener(e -> { if (!atualizandoCombos) aplicarFiltrosNaTabela(); });

        cmbPagamento = new JComboBox<>(new String[]{"Todos", "PIX", "Cartão", "Dinheiro", "Misto"});
        estilizarCombo(cmbPagamento);
        cmbPagamento.addActionListener(e -> aplicarFiltrosNaTabela());

        cmbConsumo = new JComboBox<>(new String[]{"Todos", "Com Consumo", "Sem Consumo"});
        estilizarCombo(cmbConsumo);
        cmbConsumo.addActionListener(e -> aplicarFiltrosNaTabela());

        cmbModalidade = new JComboBox<>(new String[]{"Todas", "Período", "Pernoite"});
        estilizarCombo(cmbModalidade);
        cmbModalidade.addActionListener(e -> aplicarFiltrosNaTabela());

        btnLimparFiltros = new JButton("Limpar");
        btnLimparFiltros.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btnLimparFiltros.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnLimparFiltros.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 6,10,6,10");
        btnLimparFiltros.addActionListener(e -> {
            txtBusca.setText("");
            atualizandoCombos = true;
            cmbSuite.setSelectedIndex(0);
            cmbCategoria.setSelectedIndex(0);
            cmbCaixa.setSelectedIndex(0);
            cmbPagamento.setSelectedIndex(0);
            cmbConsumo.setSelectedIndex(0);
            cmbModalidade.setSelectedIndex(0);
            atualizandoCombos = false;
            aplicarFiltrosNaTabela();
        });

        rowFiltros.add(criarCampoComLabel("Busca Rápida", txtBusca));
        rowFiltros.add(criarCampoComLabel("Suíte", cmbSuite));
        rowFiltros.add(criarCampoComLabel("Categoria", cmbCategoria));
        rowFiltros.add(criarCampoComLabel("Caixa", cmbCaixa));
        rowFiltros.add(criarCampoComLabel("Pagamento", cmbPagamento));
        rowFiltros.add(criarCampoComLabel("Consumo", cmbConsumo));
        rowFiltros.add(criarCampoComLabel("Modalidade", cmbModalidade));
        rowFiltros.add(btnLimparFiltros, "bottom");

        card.add(rowPeriodo, "wrap");
        JSeparator sep = new JSeparator();
        sep.setForeground(BORDER_SUBTLE);
        card.add(sep, "growx, wrap");
        card.add(rowFiltros);
        return card;
    }

    private JPanel criarPainelKpis() {
        JPanel kpis = new JPanel(new MigLayout("fillx, insets 0, gapx 10", "[grow, fill][grow, fill][grow, fill][grow, fill][grow, fill]"));
        kpis.setOpaque(false);

        lblKpiQtd = new JLabel("0");
        lblKpiQtdSub = new JLabel("0 pernoites");
        lblKpiTotal = new JLabel("R$ 0,00");
        lblKpiTotalSub = new JLabel("Quartos + Consumo");
        lblKpiQuartos = new JLabel("R$ 0,00");
        lblKpiQuartosSub = new JLabel("0,0% do total");
        lblKpiConsumo = new JLabel("R$ 0,00");
        lblKpiConsumoSub = new JLabel("0% com consumo");
        lblKpiTicket = new JLabel("R$ 0,00");
        lblKpiTicketSub = new JLabel("Permanência: 0m");

        kpis.add(criarCardKpi("TOTAL LOCAÇÕES", lblKpiQtd, lblKpiQtdSub, ACCENT_BLUE));
        kpis.add(criarCardKpi("FATURAMENTO TOTAL", lblKpiTotal, lblKpiTotalSub, ACCENT_GREEN));
        kpis.add(criarCardKpi("RECEITA QUARTOS", lblKpiQuartos, lblKpiQuartosSub, ACCENT_CYAN));
        kpis.add(criarCardKpi("RECEITA CONSUMO", lblKpiConsumo, lblKpiConsumoSub, ACCENT_PURPLE));
        kpis.add(criarCardKpi("TICKET MÉDIO", lblKpiTicket, lblKpiTicketSub, ACCENT_AMBER));
        return kpis;
    }

    private JPanel criarCardKpi(String titulo, JLabel valorLabel, JLabel subLabel, Color accent) {
        JPanel card = new JPanel(new MigLayout("fillx, insets 10 12 10 12, gapy 2", "[grow, fill]"));
        card.setBackground(BG_CARD);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 4, 0, 0, accent),
                BorderFactory.createMatteBorder(1, 0, 1, 1, BORDER_SUBTLE)
        ));

        JLabel lblTitle = new JLabel(titulo);
        lblTitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        lblTitle.setForeground(TEXT_MUTED);

        valorLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
        valorLabel.setForeground(TEXT_PRIMARY);

        subLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        subLabel.setForeground(TEXT_MUTED);

        card.add(lblTitle, "wrap");
        card.add(valorLabel, "wrap");
        card.add(subLabel);
        return card;
    }

    private JPanel criarPainelTabela() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG_CARD);
        panel.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE, 1, true));

        String[] cols = {
                "ID", "Caixa", "Início", "Término", "Duração", "Suíte",
                "Categoria", "Modalidade", "Vlr Quarto", "Consumo", "Vlr Total", "Pagamento"
        };
        Class<?>[] types = {
                Integer.class, Integer.class, Timestamp.class, Timestamp.class, Integer.class, Integer.class,
                String.class, String.class, Double.class, Double.class, Double.class, String.class
        };

        tableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return types[columnIndex];
            }
        };

        table = new JTable(tableModel);
        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(2, SortOrder.DESCENDING)));

        table.setRowHeight(32);
        table.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setGridColor(new Color(241, 245, 249));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSelectionAllowed(true);
        table.setColumnSelectionAllowed(false);
        table.setFillsViewportHeight(true);
        table.setIntercellSpacing(new Dimension(6, 0));

        table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        table.getTableHeader().setBackground(new Color(241, 245, 249));
        table.getTableHeader().setForeground(TEXT_PRIMARY);
        table.getTableHeader().setPreferredSize(new Dimension(0, 36));
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        table.getTableHeader().setToolTipText("Clique em qualquer coluna para ordenar");

        int[] widths = {60, 62, 138, 138, 78, 60, 115, 85, 100, 95, 108, 130};
        LocacaoCellRenderer renderer = new LocacaoCellRenderer();
        for (int i = 0; i < cols.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.getColumnModel().getColumn(i).setCellRenderer(renderer);
        }

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() != -1) {
                    abrirDetalhesLocacaoSelecionada();
                }
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && btnMaisDetalhes != null) {
                btnMaisDetalhes.setEnabled(table.getSelectedRow() != -1);
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Color.WHITE);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel criarRodape() {
        JPanel footer = new JPanel(new MigLayout("fillx, insets 10 18 12 18", "[]8[]8[]push[]"));
        footer.setBackground(Color.WHITE);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_SUBTLE));

        btnMaisDetalhes = new JButton("Mais Detalhes");
        btnMaisDetalhes.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btnMaisDetalhes.setBackground(BG_HEADER);
        btnMaisDetalhes.setForeground(Color.WHITE);
        btnMaisDetalhes.setEnabled(false);
        try {
            java.net.URL iconUrl = getClass().getResource("/imagens/search_locate_find_6278.png");
            if (iconUrl != null) btnMaisDetalhes.setIcon(new ImageIcon(iconUrl));
        } catch (Exception ignored) {}
        btnMaisDetalhes.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnMaisDetalhes.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 6,14,6,14");
        btnMaisDetalhes.addActionListener(e -> abrirDetalhesLocacaoSelecionada());

        btnGerarPDF = new JButton("Gerar PDF");
        btnGerarPDF.setFont(new Font("Segoe UI", Font.BOLD, 13));
        try {
            java.net.URL iconUrl = getClass().getResource("/imagens/pdf_icon.png");
            if (iconUrl != null) btnGerarPDF.setIcon(new ImageIcon(iconUrl));
        } catch (Exception ignored) {}
        btnGerarPDF.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnGerarPDF.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 6,14,6,14");
        btnGerarPDF.addActionListener(e -> {
            if (table.getRowCount() > 0) {
                prepararPDF();
            } else {
                JOptionPane.showMessageDialog(this, "Nenhum dado exibido na tabela para gerar PDF.", "Aviso", JOptionPane.WARNING_MESSAGE);
            }
        });

        btnExportarCSV = new JButton("Exportar Excel (CSV)");
        btnExportarCSV.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btnExportarCSV.setBackground(ACCENT_GREEN);
        btnExportarCSV.setForeground(Color.WHITE);
        btnExportarCSV.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnExportarCSV.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 7,14,7,14");
        btnExportarCSV.addActionListener(e -> exportarCSV());

        JLabel lblDica = new JLabel("Clique em qualquer coluna para ordenar  •  Duplo clique na locação para ver itens e pagamentos");
        lblDica.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblDica.setForeground(TEXT_MUTED);

        footer.add(btnMaisDetalhes);
        footer.add(btnGerarPDF);
        footer.add(btnExportarCSV);
        footer.add(lblDica, "right");
        return footer;
    }

    private void abrirDetalhesLocacaoSelecionada() {
        int viewRow = table.getSelectedRow();
        if (viewRow == -1) {
            JOptionPane.showMessageDialog(this, "Nenhuma locação selecionada!", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int modelRow = table.convertRowIndexToModel(viewRow);
        Object idObj = tableModel.getValueAt(modelRow, 0);
        if (idObj instanceof Integer) {
            new VerDadosLocacao((Integer) idObj).setVisible(true);
        }
    }

    private JButton criarBotaoPreset(String texto, String codigo) {
        JButton btn = new JButton(texto);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setActionCommand(codigo);
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 5,11,5,11");
        btn.addActionListener(e -> aplicarPresetPeriodo(codigo, true));
        presetButtons.add(btn);
        return btn;
    }

    private void atualizarEstiloPresets() {
        for (JButton b : presetButtons) {
            boolean ativo = b.getActionCommand().equals(presetAtivo);
            if (ativo) {
                b.setBackground(BG_HEADER);
                b.setForeground(Color.WHITE);
            } else {
                b.setBackground(new Color(241, 245, 249));
                b.setForeground(TEXT_PRIMARY);
            }
        }
    }

    private void aplicarPresetPeriodo(String codigo, boolean consultar) {
        presetAtivo = codigo;
        Calendar ini = Calendar.getInstance();
        Calendar fim = Calendar.getInstance();

        switch (codigo) {
            case "HOJE":
                break;
            case "7_DIAS":
                ini.add(Calendar.DAY_OF_MONTH, -6);
                break;
            case "ESTE_MES":
                ini.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case "MES_PASSADO":
                ini.add(Calendar.MONTH, -1);
                ini.set(Calendar.DAY_OF_MONTH, 1);
                fim.add(Calendar.MONTH, -1);
                fim.set(Calendar.DAY_OF_MONTH, fim.getActualMaximum(Calendar.DAY_OF_MONTH));
                break;
            case "ESTE_ANO":
                ini.set(Calendar.MONTH, Calendar.JANUARY);
                ini.set(Calendar.DAY_OF_MONTH, 1);
                break;
            case "TUDO":
                ini.set(2020, Calendar.JANUARY, 1);
                break;
            default:
                break;
        }

        dateChooserInicio.setDate(ini.getTime());
        dateChooserFim.setDate(fim.getTime());
        atualizarEstiloPresets();
        if (consultar) {
            consultarBancoAsync();
        }
    }

    private JDateChooser criarDateChooser() {
        JDateChooser dc = new JDateChooser();
        dc.setDateFormatString("dd/MM/yyyy");
        dc.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        dc.setPreferredSize(new Dimension(130, 32));
        Component editorComp = dc.getDateEditor().getUiComponent();
        if (editorComp instanceof JTextField) {
            JTextField tf = (JTextField) editorComp;
            tf.setBackground(Color.WHITE);
            tf.setForeground(TEXT_PRIMARY);
            tf.setCaretColor(TEXT_PRIMARY);
            tf.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        }
        return dc;
    }

    private void estilizarCombo(JComboBox<String> combo) {
        combo.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        combo.putClientProperty(FlatClientProperties.STYLE, "arc: 8");
    }

    private JLabel criarLabelCampo(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        l.setForeground(TEXT_MUTED);
        return l;
    }

    private JPanel criarCampoComLabel(String titulo, JComponent comp) {
        JPanel p = new JPanel(new MigLayout("fillx, insets 0, gapy 3", "[grow, fill]"));
        p.setOpaque(false);
        JLabel l = new JLabel(titulo);
        l.setFont(new Font("Segoe UI", Font.BOLD, 11));
        l.setForeground(TEXT_MUTED);
        p.add(l, "wrap");
        p.add(comp, "h 32!");
        return p;
    }

    private void consultarBancoAsync() {
        Date dataInicio = dateChooserInicio.getDate();
        Date dataFim = dateChooserFim.getDate();

        if (dataInicio == null) {
            Calendar calStart = Calendar.getInstance();
            calStart.set(Calendar.DAY_OF_MONTH, 1);
            dataInicio = calStart.getTime();
            dateChooserInicio.setDate(dataInicio);
        }
        if (dataFim == null) {
            dataFim = new Date();
            dateChooserFim.setDate(dataFim);
        }

        Calendar calIni = Calendar.getInstance();
        calIni.setTime(dataInicio);
        calIni.set(Calendar.HOUR_OF_DAY, 0);
        calIni.set(Calendar.MINUTE, 0);
        calIni.set(Calendar.SECOND, 0);
        calIni.set(Calendar.MILLISECOND, 0);

        Calendar calFim = Calendar.getInstance();
        calFim.setTime(dataFim);
        calFim.set(Calendar.HOUR_OF_DAY, 23);
        calFim.set(Calendar.MINUTE, 59);
        calFim.set(Calendar.SECOND, 59);
        calFim.set(Calendar.MILLISECOND, 999);

        final Timestamp tsInicio = new Timestamp(calIni.getTimeInMillis());
        final Timestamp tsFim = new Timestamp(calFim.getTimeInMillis());

        btnBuscar.setEnabled(false);
        lblStatus.setText("Consultando banco...");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

        SwingWorker<List<LocacaoRegistro>, Void> worker = new SwingWorker<List<LocacaoRegistro>, Void>() {
            @Override
            protected List<LocacaoRegistro> doInBackground() throws Exception {
                List<LocacaoRegistro> lista = new ArrayList<>();
                String sql =
                        "SELECT rl.idlocacao, rl.idcaixaatual, rl.numquarto, " +
                        "       COALESCE(NULLIF(TRIM(q.tipoquarto), ''), 'Padrão') AS tipoquarto, " +
                        "       rl.horainicio, rl.horafim, " +
                        "       COALESCE(rl.valorquarto, 0) AS valorquarto, " +
                        "       COALESCE(rl.valorconsumo, 0) AS valorconsumo, " +
                        "       COALESCE(rl.pagodinheiro, 0) AS pagodinheiro, " +
                        "       COALESCE(rl.pagopix, 0) AS pagopix, " +
                        "       COALESCE(rl.pagocartao, 0) AS pagocartao, " +
                        "       rl.periodo_locado " +
                        "FROM registralocado rl " +
                        "LEFT JOIN quartos q ON rl.numquarto = q.numeroquarto " +
                        "WHERE rl.horainicio >= ? AND rl.horainicio <= ? " +
                        "  AND rl.valorquarto IS NOT NULL " +
                        "ORDER BY rl.horainicio DESC";

                try (Connection conn = new fazconexao().conectar();
                     PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setTimestamp(1, tsInicio);
                    ps.setTimestamp(2, tsFim);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            lista.add(new LocacaoRegistro(
                                    rs.getInt("idlocacao"),
                                    rs.getInt("idcaixaatual"),
                                    rs.getInt("numquarto"),
                                    rs.getString("tipoquarto"),
                                    rs.getTimestamp("horainicio"),
                                    rs.getTimestamp("horafim"),
                                    rs.getDouble("valorquarto"),
                                    rs.getDouble("valorconsumo"),
                                    rs.getDouble("pagodinheiro"),
                                    rs.getDouble("pagopix"),
                                    rs.getDouble("pagocartao"),
                                    rs.getString("periodo_locado")
                            ));
                        }
                    }
                }
                return lista;
            }

            @Override
            protected void done() {
                btnBuscar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    List<LocacaoRegistro> resultado = get();
                    locacoesPeriodo.clear();
                    locacoesPeriodo.addAll(resultado);
                    atualizarCombosDinamicos();
                    aplicarFiltrosNaTabela();
                    lblStatus.setText(DATE_FMT.format(tsInicio) + " até " + DATE_FMT.format(tsFim));
                } catch (Exception ex) {
                    logger.error("Erro ao consultar locações", ex);
                    lblStatus.setText("Erro na consulta");
                    JOptionPane.showMessageDialog(ConfereLocacoes.this,
                            "Erro ao carregar locações:\n" + ex.getMessage(),
                            "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
    }

    private void atualizarCombosDinamicos() {
        String suiteAnt = cmbSuite.getSelectedItem() != null ? cmbSuite.getSelectedItem().toString() : "Todas";
        String catAnt = cmbCategoria.getSelectedItem() != null ? cmbCategoria.getSelectedItem().toString() : "Todas";
        String caixaAnt = cmbCaixa.getSelectedItem() != null ? cmbCaixa.getSelectedItem().toString() : "Todos";

        Set<Integer> suites = new TreeSet<>();
        Set<String> categorias = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<Integer> caixas = new TreeSet<>(Collections.reverseOrder());

        for (LocacaoRegistro l : locacoesPeriodo) {
            suites.add(l.numQuarto);
            categorias.add(l.categoria);
            if (l.idCaixa > 0) caixas.add(l.idCaixa);
        }

        atualizandoCombos = true;
        cmbSuite.removeAllItems();
        cmbSuite.addItem("Todas");
        for (Integer s : suites) cmbSuite.addItem("Suíte " + s);
        selecionarOuPadrao(cmbSuite, suiteAnt);

        cmbCategoria.removeAllItems();
        cmbCategoria.addItem("Todas");
        for (String c : categorias) cmbCategoria.addItem(c);
        selecionarOuPadrao(cmbCategoria, catAnt);

        cmbCaixa.removeAllItems();
        cmbCaixa.addItem("Todos");
        for (Integer cx : caixas) cmbCaixa.addItem("Caixa " + cx);
        selecionarOuPadrao(cmbCaixa, caixaAnt);
        atualizandoCombos = false;
    }

    private void selecionarOuPadrao(JComboBox<String> combo, String valor) {
        combo.setSelectedItem(valor);
        if (combo.getSelectedIndex() == -1 && combo.getItemCount() > 0) {
            combo.setSelectedIndex(0);
        }
    }

    private void aplicarFiltrosNaTabela() {
        String busca = txtBusca != null ? txtBusca.getText().trim().toLowerCase(Locale.ROOT) : "";
        String suiteSel = cmbSuite.getSelectedItem() != null ? cmbSuite.getSelectedItem().toString() : "Todas";
        String catSel = cmbCategoria.getSelectedItem() != null ? cmbCategoria.getSelectedItem().toString() : "Todas";
        String caixaSel = cmbCaixa.getSelectedItem() != null ? cmbCaixa.getSelectedItem().toString() : "Todos";
        String pagSel = cmbPagamento.getSelectedItem() != null ? cmbPagamento.getSelectedItem().toString() : "Todos";
        int idxConsumo = cmbConsumo.getSelectedIndex();
        int idxMod = cmbModalidade.getSelectedIndex();

        List<? extends RowSorter.SortKey> sortKeysAtuais = sorter != null ? new ArrayList<>(sorter.getSortKeys()) : null;
        tableModel.setRowCount(0);

        int count = 0;
        int pernoites = 0;
        int comConsumo = 0;
        long somaDuracao = 0;
        double somaQuartos = 0;
        double somaConsumo = 0;
        double somaPix = 0, somaCartao = 0, somaDin = 0;

        for (LocacaoRegistro l : locacoesPeriodo) {
            if (!"Todas".equals(suiteSel) && !("Suíte " + l.numQuarto).equals(suiteSel)) continue;
            if (!"Todas".equals(catSel) && !l.categoria.equalsIgnoreCase(catSel)) continue;
            if (!"Todos".equals(caixaSel) && !("Caixa " + l.idCaixa).equals(caixaSel)) continue;

            if ("PIX".equals(pagSel) && l.pagoPix <= 0.009) continue;
            if ("Cartão".equals(pagSel) && l.pagoCartao <= 0.009) continue;
            if ("Dinheiro".equals(pagSel) && l.pagoDinheiro <= 0.009) continue;
            if ("Misto".equals(pagSel) && !l.resumoPagamento.contains("+")) continue;

            if (idxConsumo == 1 && l.valorConsumo <= 0.009) continue;
            if (idxConsumo == 2 && l.valorConsumo > 0.009) continue;

            if (idxMod == 1 && !"Período".equals(l.modalidade)) continue;
            if (idxMod == 2 && !"Pernoite".equals(l.modalidade)) continue;

            if (!busca.isEmpty()) {
                boolean match = String.valueOf(l.idLocacao).contains(busca)
                        || String.valueOf(l.numQuarto).contains(busca)
                        || String.valueOf(l.idCaixa).contains(busca)
                        || l.categoria.toLowerCase(Locale.ROOT).contains(busca)
                        || l.resumoPagamento.toLowerCase(Locale.ROOT).contains(busca)
                        || l.modalidade.toLowerCase(Locale.ROOT).contains(busca);
                if (!match) continue;
            }

            tableModel.addRow(new Object[]{
                    l.idLocacao,
                    l.idCaixa,
                    l.horaInicio,
                    l.horaFim,
                    l.duracaoMin,
                    l.numQuarto,
                    l.categoria,
                    l.modalidade,
                    l.valorQuarto,
                    l.valorConsumo,
                    l.valorTotal,
                    l.resumoPagamento
            });

            count++;
            if ("Pernoite".equals(l.modalidade)) pernoites++;
            if (l.valorConsumo > 0.009) comConsumo++;
            somaDuracao += l.duracaoMin;
            somaQuartos += l.valorQuarto;
            somaConsumo += l.valorConsumo;
            somaPix += l.pagoPix;
            somaCartao += l.pagoCartao;
            somaDin += l.pagoDinheiro;
        }

        if (sortKeysAtuais != null && !sortKeysAtuais.isEmpty()) {
            sorter.setSortKeys(sortKeysAtuais);
            sorter.sort();
        }

        double somaTotal = somaQuartos + somaConsumo;
        double pctQuartos = somaTotal > 0 ? (somaQuartos / somaTotal) * 100.0 : 0.0;
        double pctConsumo = somaTotal > 0 ? (somaConsumo / somaTotal) * 100.0 : 0.0;
        double pctComConsumo = count > 0 ? (comConsumo * 100.0 / count) : 0.0;
        double ticketMedio = count > 0 ? (somaTotal / count) : 0.0;
        int durMedia = count > 0 ? (int) Math.round((double) somaDuracao / count) : 0;

        lblKpiQtd.setText(String.valueOf(count));
        lblKpiQtdSub.setText(pernoites + (pernoites == 1 ? " pernoite" : " pernoites") + " • " + (count - pernoites) + " períodos");
        lblKpiTotal.setText(CURRENCY_FMT.format(somaTotal));
        lblKpiTotalSub.setText(String.format(new Locale("pt", "BR"), "PIX %.0f | Cart %.0f | Din %.0f", somaPix, somaCartao, somaDin));
        lblKpiQuartos.setText(CURRENCY_FMT.format(somaQuartos));
        lblKpiQuartosSub.setText(String.format(new Locale("pt", "BR"), "%.1f%% do faturamento", pctQuartos));
        lblKpiConsumo.setText(CURRENCY_FMT.format(somaConsumo));
        lblKpiConsumoSub.setText(String.format(new Locale("pt", "BR"), "%.1f%% do fat. • %.0f%% consumiram", pctConsumo, pctComConsumo));
        lblKpiTicket.setText(CURRENCY_FMT.format(ticketMedio));
        lblKpiTicketSub.setText("Permanência média: " + formatarDuracao(durMedia));
        btnMaisDetalhes.setEnabled(table.getSelectedRow() != -1);
    }

    private static String formatarDuracao(int minutos) {
        if (minutos <= 0) return "—";
        int h = minutos / 60;
        int m = minutos % 60;
        if (h == 0) return m + "m";
        return String.format("%dh %02dm", h, m);
    }

    /**
     * Compatibilidade preservada com RelatorioLocacoesPDF (6 colunas: Início, Término, Nº Quarto, Vlr Quarto, Vlr Consumo, Vlr Total).
     * Exporta respeitando os filtros e a ordenação ativa na tabela.
     */
    public void prepararPDF() {
        Date dataInicio = dateChooserInicio.getDate();
        Date dataFim = dateChooserFim.getDate();
        String dataA1 = (dataInicio != null) ? DATE_FMT.format(dataInicio) : "Início";
        String dataA2 = (dataFim != null) ? DATE_FMT.format(dataFim) : "Fim";
        String dataPassar = "Locações de " + dataA1 + " até " + dataA2;

        List<List<Object>> dadosDasColunas = new ArrayList<>();
        for (int viewRow = 0; viewRow < table.getRowCount(); viewRow++) {
            int mr = table.convertRowIndexToModel(viewRow);
            List<Object> linha = new ArrayList<>();
            linha.add(tableModel.getValueAt(mr, 2)); // Início (Timestamp)
            linha.add(tableModel.getValueAt(mr, 3)); // Término (Timestamp)
            linha.add(tableModel.getValueAt(mr, 5)); // Nº Quarto
            linha.add(String.format(Locale.US, "%.2f", ((Number) tableModel.getValueAt(mr, 8)).doubleValue()));
            linha.add(String.format(Locale.US, "%.2f", ((Number) tableModel.getValueAt(mr, 9)).doubleValue()));
            linha.add(String.format(Locale.US, "%.2f", ((Number) tableModel.getValueAt(mr, 10)).doubleValue()));
            dadosDasColunas.add(linha);
        }

        try {
            Relatorio relatorioPdf = new RelatorioLocacoesPDF();
            relatorioPdf.gerarCabecalho(dataPassar);
            relatorioPdf.gerarCorpo(dadosDasColunas);
            relatorioPdf.gerarRodape();
            relatorioPdf.imprimir();
        } catch (NullPointerException cancelado) {
            // Usuário cancelou o JFileChooser interno
        } catch (Exception ex) {
            logger.error("Erro ao gerar PDF de locações", ex);
            JOptionPane.showMessageDialog(this, "Erro ao gerar PDF: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void exportarCSV() {
        if (table.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Nenhum dado para exportar.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Salvar Relatório CSV (Excel)");
        fc.setSelectedFile(new File("relatorio_locacoes_" + new SimpleDateFormat("yyyyMMdd_HHmm").format(new Date()) + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File file = fc.getSelectedFile();
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            file = new File(file.getAbsolutePath() + ".csv");
        }

        try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            bw.write('\uFEFF');
            int colCount = table.getColumnCount();
            for (int c = 0; c < colCount; c++) {
                if (c > 0) bw.write(';');
                bw.write(csvEscape(table.getColumnName(c)));
            }
            bw.newLine();

            for (int r = 0; r < table.getRowCount(); r++) {
                int mr = table.convertRowIndexToModel(r);
                for (int c = 0; c < colCount; c++) {
                    if (c > 0) bw.write(';');
                    Object v = tableModel.getValueAt(mr, c);
                    String str;
                    if (v == null) {
                        str = "";
                    } else if (c == 4 && v instanceof Number) {
                        str = formatarDuracao(((Number) v).intValue());
                    } else if (v instanceof Timestamp) {
                        str = DATETIME_FMT.format((Timestamp) v);
                    } else if (v instanceof Double) {
                        str = String.format(new Locale("pt", "BR"), "%.2f", (Double) v);
                    } else {
                        str = v.toString();
                    }
                    bw.write(csvEscape(str));
                }
                bw.newLine();
            }
            JOptionPane.showMessageDialog(this, "Arquivo exportado com sucesso:\n" + file.getAbsolutePath(),
                    "Exportação Concluída", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            logger.error("Erro ao exportar CSV de locações", ex);
            JOptionPane.showMessageDialog(this, "Erro ao exportar CSV: " + ex.getMessage(), "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private String csvEscape(String s) {
        if (s == null) return "";
        if (s.contains(";") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private class LocacaoCellRenderer extends DefaultTableCellRenderer {
        LocacaoCellRenderer() {
            setBorder(new EmptyBorder(0, 8, 0, 8));
        }

        @Override
        public Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, row, column);
            setFont(new Font("Segoe UI", Font.PLAIN, 13));

            if (isSelected) {
                setBackground(ROW_SEL_BG);
                setForeground(TEXT_PRIMARY);
            } else {
                setBackground(row % 2 == 0 ? Color.WHITE : ROW_ALT);
                setForeground(TEXT_PRIMARY);
            }

            switch (column) {
                case 0: // ID
                case 1: // Caixa
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                    setText(value != null ? String.valueOf(value) : "");
                    break;
                case 2: // Início
                case 3: // Término
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setText(value instanceof Timestamp ? DATETIME_FMT.format((Timestamp) value) : "—");
                    break;
                case 4: // Duração
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                    setText(value instanceof Number ? formatarDuracao(((Number) value).intValue()) : "—");
                    break;
                case 5: // Suíte
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setFont(new Font("Segoe UI", Font.BOLD, 13));
                    setForeground(isSelected ? TEXT_PRIMARY : ACCENT_BLUE);
                    setText(value != null ? String.valueOf(value) : "");
                    break;
                case 6: // Categoria
                    setHorizontalAlignment(SwingConstants.LEFT);
                    setText(value != null ? value.toString() : "");
                    break;
                case 7: // Modalidade
                    setHorizontalAlignment(SwingConstants.CENTER);
                    String mod = value != null ? value.toString() : "";
                    setText(mod);
                    if (!isSelected && "Pernoite".equals(mod)) {
                        setForeground(ACCENT_PURPLE);
                        setFont(new Font("Segoe UI", Font.BOLD, 12));
                    }
                    break;
                case 8: // Vlr Quarto
                    setHorizontalAlignment(SwingConstants.RIGHT);
                    setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                    break;
                case 9: // Consumo
                    setHorizontalAlignment(SwingConstants.RIGHT);
                    double cons = value instanceof Number ? ((Number) value).doubleValue() : 0.0;
                    setText(CURRENCY_FMT.format(cons));
                    if (!isSelected && cons <= 0.009) {
                        setForeground(new Color(148, 163, 184));
                    }
                    break;
                case 10: // Total
                    setHorizontalAlignment(SwingConstants.RIGHT);
                    setFont(new Font("Segoe UI", Font.BOLD, 13));
                    setForeground(isSelected ? TEXT_PRIMARY : ACCENT_GREEN);
                    setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                    break;
                case 11: // Pagamento
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setFont(new Font("Segoe UI", Font.PLAIN, 12));
                    setText(value != null ? value.toString() : "—");
                    break;
                default:
                    setText(value != null ? value.toString() : "");
            }
            return this;
        }
    }

    /**
     * Mantido por compatibilidade caso alguma tela chame detalhes de um caixa específico.
     */
    public void mostraDetalhes(int idCaixa) throws SQLException {
        JFrame detalhesFrame = new JFrame("Detalhes do Caixa #" + idCaixa);
        detalhesFrame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        detalhesFrame.setSize(1200, 760);
        detalhesFrame.setLocationRelativeTo(null);

        String query = "SELECT idlocacao, numquarto, horainicio, horafim, valorquarto, valorconsumo, pagodinheiro, pagopix, pagocartao " +
                       "FROM registralocado WHERE idcaixaatual = ? ORDER BY horainicio DESC";
        List<Object[]> dados = new ArrayList<>();

        try (Connection link = new fazconexao().conectar();
             PreparedStatement preparedStatement = link.prepareStatement(query)) {
            preparedStatement.setInt(1, idCaixa);
            try (ResultSet resultSet = preparedStatement.executeQuery()) {
                while (resultSet.next()) {
                    dados.add(new Object[]{
                            resultSet.getInt("idlocacao"),
                            resultSet.getInt("numquarto"),
                            resultSet.getTimestamp("horainicio"),
                            resultSet.getTimestamp("horafim"),
                            resultSet.getDouble("valorquarto"),
                            resultSet.getDouble("valorconsumo"),
                            resultSet.getDouble("pagodinheiro"),
                            resultSet.getDouble("pagopix"),
                            resultSet.getDouble("pagocartao")
                    });
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao carregar detalhes do caixa {}: {}", idCaixa, e.getMessage());
            throw e;
        }

        String[] colunas = {"ID Locação", "Quarto", "Hora Início", "Hora Fim", "Valor Quarto", "Valor Consumo", "Dinheiro", "PIX", "Cartão"};
        Class<?>[] types = {Integer.class, Integer.class, Timestamp.class, Timestamp.class, Double.class, Double.class, Double.class, Double.class, Double.class};

        DefaultTableModel modelDetalhes = new DefaultTableModel(dados.toArray(new Object[0][]), colunas) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
            @Override public Class<?> getColumnClass(int columnIndex) { return types[columnIndex]; }
        };

        JTable tabelaDetalhes = new JTable(modelDetalhes);
        tabelaDetalhes.setRowHeight(30);
        tabelaDetalhes.setAutoCreateRowSorter(true);
        tabelaDetalhes.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent evt) {
                if (evt.getClickCount() == 2 && tabelaDetalhes.getSelectedRow() != -1) {
                    int mr = tabelaDetalhes.convertRowIndexToModel(tabelaDetalhes.getSelectedRow());
                    int idLocacao = (Integer) modelDetalhes.getValueAt(mr, 0);
                    new VerDadosLocacao(idLocacao).setVisible(true);
                }
            }
        });

        detalhesFrame.add(new JScrollPane(tabelaDetalhes));
        detalhesFrame.setVisible(true);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ConfereLocacoes().setVisible(true));
    }
}
