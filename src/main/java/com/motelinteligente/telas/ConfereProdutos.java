package com.motelinteligente.telas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.pdf.Relatorio;
import com.motelinteligente.pdf.RelatorioProdutosPDF;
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
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;

/**
 * Relatório Premium de Produtos Vendidos (Desktop).
 * Suporta busca instantânea por código/nome, filtro por categoria e origem (Suítes / Avulsas),
 * presets rápidos de período, alternância entre visão Consolidada e Histórico Detalhado,
 * ordenação tipada clicável em qualquer coluna, KPIs em tempo real e histórico individual do produto.
 */
public class ConfereProdutos extends JFrame {

    private static final Logger logger = LoggerFactory.getLogger(ConfereProdutos.class);

    // Paleta moderna consistente com TelaPrincipal / FlatLaf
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
    private static final Color ACCENT_RED = new Color(220, 38, 38);
    private static final Color ROW_ALT = new Color(248, 250, 252);
    private static final Color ROW_SEL_BG = new Color(219, 234, 254);

    private static final NumberFormat CURRENCY_FMT = NumberFormat.getCurrencyInstance(new Locale("pt", "BR"));
    private static final SimpleDateFormat DATETIME_FMT = new SimpleDateFormat("dd/MM/yyyy HH:mm");
    private static final SimpleDateFormat DATE_FMT = new SimpleDateFormat("dd/MM/yyyy");

    // Estrutura de uma venda individual carregada do banco
    private static class VendaRegistro {
        final int idProduto;
        final String descricao;
        final String categoria;
        final int quantidade;
        final double valorUnitario;
        final double valorTotal;
        final Timestamp dataHora;
        final String origem; // "Suíte" ou "Avulsa"
        final String detalheOrigem; // "Suíte 105" ou "Avulsa (PIX)"
        final int idCaixa;
        final int idLocacao; // 0 para venda avulsa
        final int estoqueAtual;

        VendaRegistro(int idProduto, String descricao, String categoria, int quantidade,
                      double valorUnitario, double valorTotal, Timestamp dataHora,
                      String origem, String detalheOrigem, int idCaixa, int idLocacao, int estoqueAtual) {
            this.idProduto = idProduto;
            this.descricao = descricao != null && !descricao.trim().isEmpty() ? descricao.trim() : ("Produto #" + idProduto);
            this.categoria = categoria != null && !categoria.trim().isEmpty() ? categoria.trim() : "Sem categoria";
            this.quantidade = quantidade;
            this.valorUnitario = valorUnitario;
            this.valorTotal = valorTotal;
            this.dataHora = dataHora;
            this.origem = origem;
            this.detalheOrigem = detalheOrigem;
            this.idCaixa = idCaixa;
            this.idLocacao = idLocacao;
            this.estoqueAtual = estoqueAtual;
        }
    }

    // Agregação consolidada por produto
    private static class ProdutoConsolidado {
        int idProduto;
        String descricao;
        String categoria;
        int quantidadeTotal;
        int qtdVendas;
        double valorTotal;
        Timestamp ultimaVenda;
        int estoqueAtual;
    }

    // Componentes de filtro
    private JDateChooser dateChooserInicio;
    private JDateChooser dateChooserFim;
    private JTextField txtBusca;
    private JComboBox<String> cmbCategoria;
    private JComboBox<String> cmbOrigem;
    private JComboBox<String> cmbModo;
    private JButton btnBuscar;
    private JButton btnLimparFiltros;
    private JButton btnVerHistorico;
    private JButton btnGerarPDF;
    private JButton btnExportarCSV;
    private final List<JButton> presetButtons = new ArrayList<>();
    private String presetAtivo = "ESTE_MES";

    // KPIs
    private JLabel lblKpiFaturamento;
    private JLabel lblKpiUnidades;
    private JLabel lblKpiItens;
    private JLabel lblKpiDestaqueValor;
    private JLabel lblKpiDestaqueSub;
    private JLabel lblStatus;

    // Tabela e dados
    private JTable table;
    private DefaultTableModel tableModel;
    private TableRowSorter<DefaultTableModel> sorter;
    private final List<VendaRegistro> vendasPeriodo = new ArrayList<>();
    private boolean atualizandoCombos = false;

    public ConfereProdutos() {
        setTitle("Relatório de Produtos Vendidos - Motel Inteligente");
        setSize(1240, 780);
        setMinimumSize(new Dimension(1020, 640));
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

        // Período padrão: Este Mês (muito mais útil para análise rápida do usuário)
        aplicarPresetPeriodo("ESTE_MES", true);
    }

    private JPanel criarCabecalho() {
        JPanel header = new JPanel(new MigLayout("fillx, insets 14 20 14 20", "[grow][]"));
        header.setBackground(BG_HEADER);

        JPanel titleBox = new JPanel(new MigLayout("insets 0, gapy 2", "[left]"));
        titleBox.setOpaque(false);

        JLabel lblTitulo = new JLabel("Relatório de Produtos Vendidos");
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 20));
        lblTitulo.setForeground(Color.WHITE);

        JLabel lblSub = new JLabel("Busque produtos por nome ou código, veja a data da última venda e clique nas colunas para ordenar");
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
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SUBTLE, 1, true),
                new EmptyBorder(0, 0, 0, 0)
        ));
        card.putClientProperty(FlatClientProperties.STYLE, "arc: 12");

        // Linha 1: Atalhos de período + datas personalizadas + botão consultar
        JPanel rowPeriodo = new JPanel(new MigLayout("insets 0, gapx 6", "[]6[]6[]6[]6[]6[]push[]4[]10[]4[]10[]"));
        rowPeriodo.setOpaque(false);

        rowPeriodo.add(criarBotaoPreset("Hoje", "HOJE"));
        rowPeriodo.add(criarBotaoPreset("7 dias", "7_DIAS"));
        rowPeriodo.add(criarBotaoPreset("Este Mês", "ESTE_MES"));
        rowPeriodo.add(criarBotaoPreset("Mês Passado", "MES_PASSADO"));
        rowPeriodo.add(criarBotaoPreset("Este Ano", "ESTE_ANO"));
        rowPeriodo.add(criarBotaoPreset("Tudo", "TUDO"));

        JLabel lblDe = criarLabelCampo("De:");
        dateChooserInicio = criarDateChooser();
        JLabel lblAte = criarLabelCampo("Até:");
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

        rowPeriodo.add(lblDe);
        rowPeriodo.add(dateChooserInicio, "w 130!");
        rowPeriodo.add(lblAte);
        rowPeriodo.add(dateChooserFim, "w 130!");
        rowPeriodo.add(btnBuscar);

        // Linha 2: Filtros instantâneos em memória
        JPanel rowFiltros = new JPanel(new MigLayout("fillx, insets 0, gapx 10", "[grow 55, fill][grow 18, fill][grow 15, fill][grow 20, fill][]"));
        rowFiltros.setOpaque(false);

        txtBusca = new JTextField();
        txtBusca.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        txtBusca.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Buscar produto por nome ou código (ex: cigarro, cerveja, 12)...");
        txtBusca.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        txtBusca.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 5,10,5,10");
        txtBusca.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
            @Override public void removeUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
            @Override public void changedUpdate(DocumentEvent e) { aplicarFiltrosNaTabela(); }
        });

        cmbCategoria = new JComboBox<>(new String[]{"Todas as Categorias"});
        estilizarCombo(cmbCategoria);
        cmbCategoria.addActionListener(e -> {
            if (!atualizandoCombos) aplicarFiltrosNaTabela();
        });

        cmbOrigem = new JComboBox<>(new String[]{"Todas as Origens", "Somente Suítes", "Somente Avulsas"});
        estilizarCombo(cmbOrigem);
        cmbOrigem.addActionListener(e -> aplicarFiltrosNaTabela());

        cmbModo = new JComboBox<>(new String[]{"Consolidado por Produto", "Histórico Detalhado (Venda a Venda)"});
        estilizarCombo(cmbModo);
        cmbModo.addActionListener(e -> reconstruirTabelaParaModoAtual());

        btnLimparFiltros = new JButton("Limpar");
        btnLimparFiltros.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        btnLimparFiltros.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnLimparFiltros.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 6,12,6,12");
        btnLimparFiltros.addActionListener(e -> {
            txtBusca.setText("");
            atualizandoCombos = true;
            cmbCategoria.setSelectedIndex(0);
            cmbOrigem.setSelectedIndex(0);
            atualizandoCombos = false;
            aplicarFiltrosNaTabela();
        });

        rowFiltros.add(criarCampoComLabel("Buscar Produto (instantâneo)", txtBusca));
        rowFiltros.add(criarCampoComLabel("Categoria", cmbCategoria));
        rowFiltros.add(criarCampoComLabel("Origem da Venda", cmbOrigem));
        rowFiltros.add(criarCampoComLabel("Modo de Visualização", cmbModo));
        rowFiltros.add(btnLimparFiltros, "bottom");

        card.add(rowPeriodo, "wrap");
        JSeparator sep = new JSeparator();
        sep.setForeground(BORDER_SUBTLE);
        card.add(sep, "growx, wrap");
        card.add(rowFiltros);
        return card;
    }

    private JPanel criarPainelKpis() {
        JPanel kpis = new JPanel(new MigLayout("fillx, insets 0, gapx 12", "[grow, fill][grow, fill][grow, fill][grow, fill]"));
        kpis.setOpaque(false);

        lblKpiFaturamento = new JLabel("R$ 0,00");
        lblKpiUnidades = new JLabel("0 un");
        lblKpiItens = new JLabel("0 itens");
        lblKpiDestaqueValor = new JLabel("—");
        lblKpiDestaqueSub = new JLabel("Sem vendas no filtro");

        kpis.add(criarCardKpi("FATURAMENTO FILTRADO", lblKpiFaturamento, new JLabel("Total em produtos exibidos"), ACCENT_GREEN));
        kpis.add(criarCardKpi("UNIDADES VENDIDAS", lblKpiUnidades, new JLabel("Soma das quantidades"), ACCENT_BLUE));
        kpis.add(criarCardKpi("PRODUTOS / REGISTROS", lblKpiItens, new JLabel("Itens no resultado atual"), ACCENT_PURPLE));
        kpis.add(criarCardKpi("DESTAQUE / ÚLTIMA VENDA", lblKpiDestaqueValor, lblKpiDestaqueSub, ACCENT_AMBER));
        return kpis;
    }

    private JPanel criarCardKpi(String titulo, JLabel valorLabel, JLabel subLabel, Color accent) {
        JPanel card = new JPanel(new MigLayout("fillx, insets 10 14 10 14, gapy 2", "[grow, fill]"));
        card.setBackground(BG_CARD);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 4, 0, 0, accent),
                BorderFactory.createMatteBorder(1, 0, 1, 1, BORDER_SUBTLE)
        ));

        JLabel lblTitle = new JLabel(titulo);
        lblTitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        lblTitle.setForeground(TEXT_MUTED);

        valorLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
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

        table = new JTable();
        table.setRowHeight(32);
        table.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setGridColor(new Color(241, 245, 249));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSelectionAllowed(true);
        table.setColumnSelectionAllowed(false);
        table.setFillsViewportHeight(true);
        table.setIntercellSpacing(new Dimension(8, 0));

        table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        table.getTableHeader().setBackground(new Color(241, 245, 249));
        table.getTableHeader().setForeground(TEXT_PRIMARY);
        table.getTableHeader().setPreferredSize(new Dimension(0, 36));
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        table.getTableHeader().setToolTipText("Clique em qualquer coluna para ordenar (crescente / decrescente)");

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() != -1) {
                    abrirHistoricoProdutoSelecionado();
                }
            }
        });

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && btnVerHistorico != null) {
                btnVerHistorico.setEnabled(table.getSelectedRow() != -1);
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Color.WHITE);
        panel.add(scroll, BorderLayout.CENTER);

        configurarModeloConsolidado();
        return panel;
    }

    private JPanel criarRodape() {
        JPanel footer = new JPanel(new MigLayout("fillx, insets 10 18 12 18", "[]8[]8[]push[]"));
        footer.setBackground(Color.WHITE);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_SUBTLE));

        btnVerHistorico = new JButton("Histórico do Produto");
        btnVerHistorico.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btnVerHistorico.setBackground(new Color(15, 23, 42));
        btnVerHistorico.setForeground(Color.WHITE);
        btnVerHistorico.setEnabled(false);
        btnVerHistorico.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnVerHistorico.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 7,14,7,14");
        btnVerHistorico.addActionListener(e -> abrirHistoricoProdutoSelecionado());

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

        JLabel lblDica = new JLabel("Clique em qualquer coluna para ordenar  •  Duplo clique no item para ver quando foi vendido");
        lblDica.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblDica.setForeground(TEXT_MUTED);

        footer.add(btnVerHistorico);
        footer.add(btnGerarPDF);
        footer.add(btnExportarCSV);
        footer.add(lblDica, "right");
        return footer;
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

    private boolean isModoDetalhado() {
        return cmbModo != null && cmbModo.getSelectedIndex() == 1;
    }

    private void configurarModeloConsolidado() {
        String[] cols = {"Cód", "Produto", "Categoria", "Qtd Vendida", "Vendas", "Vlr Unit.", "Vlr Total", "% Fat.", "Última Venda", "Estoque"};
        Class<?>[] types = {Integer.class, String.class, String.class, Integer.class, Integer.class, Double.class, Double.class, Double.class, Timestamp.class, Integer.class};

        tableModel = criarModeloTipado(cols, types);
        table.setModel(tableModel);
        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        int[] widths = {65, 270, 130, 95, 70, 100, 115, 75, 145, 75};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }

        DefaultTableCellRenderer cellRenderer = new ProdutoCellRenderer(false);
        for (int i = 0; i < cols.length; i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }

        // Ordenação padrão: Qtd Vendida decrescente
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(3, SortOrder.DESCENDING)));
    }

    private void configurarModeloDetalhado() {
        String[] cols = {"Data / Hora", "Cód", "Produto", "Categoria", "Origem", "Caixa", "Qtd", "Vlr Unit.", "Vlr Total"};
        Class<?>[] types = {Timestamp.class, Integer.class, String.class, String.class, String.class, Integer.class, Integer.class, Double.class, Double.class};

        tableModel = criarModeloTipado(cols, types);
        table.setModel(tableModel);
        sorter = new TableRowSorter<>(tableModel);
        table.setRowSorter(sorter);

        int[] widths = {145, 65, 260, 125, 150, 70, 70, 100, 115};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }

        DefaultTableCellRenderer cellRenderer = new ProdutoCellRenderer(true);
        for (int i = 0; i < cols.length; i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }

        // Ordenação padrão: Data / Hora mais recente primeiro
        sorter.setSortKeys(Collections.singletonList(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
    }

    private DefaultTableModel criarModeloTipado(String[] cols, Class<?>[] types) {
        return new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return types[columnIndex];
            }
        };
    }

    private void reconstruirTabelaParaModoAtual() {
        if (isModoDetalhado()) {
            configurarModeloDetalhado();
        } else {
            configurarModeloConsolidado();
        }
        aplicarFiltrosNaTabela();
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

        SwingWorker<List<VendaRegistro>, Void> worker = new SwingWorker<List<VendaRegistro>, Void>() {
            @Override
            protected List<VendaRegistro> doInBackground() throws Exception {
                List<VendaRegistro> lista = new ArrayList<>();
                try (Connection conn = new fazconexao().conectar()) {
                    // 1) Vendas nas Suítes (registravendido + registralocado + produtos)
                    String sqlSuites =
                            "SELECT rv.idproduto, " +
                            "       COALESCE(p.descricao, CONCAT('Produto #', rv.idproduto)) AS descricao, " +
                            "       COALESCE(NULLIF(TRIM(p.categoria), ''), 'Sem categoria') AS categoria, " +
                            "       COALESCE(p.estoque, 0) AS estoque, " +
                            "       rv.quantidade, rv.valorunidade, rv.valortotal, " +
                            "       COALESCE(rl.horafim, rl.horainicio) AS data_venda, " +
                            "       rl.numquarto, rl.idcaixaatual, rl.idlocacao " +
                            "FROM registravendido rv " +
                            "INNER JOIN registralocado rl ON rv.idlocacao = rl.idlocacao " +
                            "LEFT JOIN produtos p ON rv.idproduto = p.idproduto " +
                            "WHERE rl.horainicio >= ? AND rl.horainicio <= ? " +
                            "  AND rl.valorquarto IS NOT NULL";

                    try (PreparedStatement ps = conn.prepareStatement(sqlSuites)) {
                        ps.setTimestamp(1, tsInicio);
                        ps.setTimestamp(2, tsFim);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                int idProd = rs.getInt("idproduto");
                                int qtd = rs.getInt("quantidade");
                                double vUnit = rs.getDouble("valorunidade");
                                double vTot = rs.getDouble("valortotal");
                                if (vTot <= 0 && qtd > 0 && vUnit > 0) {
                                    vTot = qtd * vUnit;
                                }
                                int numQuarto = rs.getInt("numquarto");
                                lista.add(new VendaRegistro(
                                        idProd,
                                        rs.getString("descricao"),
                                        rs.getString("categoria"),
                                        qtd,
                                        vUnit,
                                        vTot,
                                        rs.getTimestamp("data_venda"),
                                        "Suíte",
                                        "Suíte " + numQuarto,
                                        rs.getInt("idcaixaatual"),
                                        rs.getInt("idlocacao"),
                                        rs.getInt("estoque")
                                ));
                            }
                        }
                    }

                    // 2) Vendas Avulsas (balcão/recepção, excluindo adiantamentos)
                    String sqlAvulsas =
                            "SELECT va.idproduto, " +
                            "       COALESCE(NULLIF(TRIM(va.descricao), ''), p.descricao, CONCAT('Produto #', va.idproduto)) AS descricao, " +
                            "       COALESCE(NULLIF(TRIM(p.categoria), ''), 'Avulsa') AS categoria, " +
                            "       COALESCE(p.estoque, 0) AS estoque, " +
                            "       va.quantidade, va.valorunidade, va.valortotal, " +
                            "       va.horario, va.formapagamento, va.idcaixa " +
                            "FROM vendas_avulsas va " +
                            "LEFT JOIN produtos p ON va.idproduto = p.idproduto " +
                            "WHERE va.horario >= ? AND va.horario <= ? " +
                            "  AND COALESCE(va.tipo, '') != 'adiantamento'";

                    try (PreparedStatement psAv = conn.prepareStatement(sqlAvulsas)) {
                        psAv.setTimestamp(1, tsInicio);
                        psAv.setTimestamp(2, tsFim);
                        try (ResultSet rsAv = psAv.executeQuery()) {
                            while (rsAv.next()) {
                                int idProd = rsAv.getInt("idproduto");
                                int qtd = rsAv.getInt("quantidade");
                                double vUnit = rsAv.getDouble("valorunidade");
                                double vTot = rsAv.getDouble("valortotal");
                                if (vTot <= 0 && qtd > 0 && vUnit > 0) {
                                    vTot = qtd * vUnit;
                                }
                                String forma = rsAv.getString("formapagamento");
                                String det = (forma != null && !forma.trim().isEmpty())
                                        ? "Avulsa (" + forma.trim() + ")"
                                        : "Avulsa";
                                lista.add(new VendaRegistro(
                                        idProd,
                                        rsAv.getString("descricao"),
                                        rsAv.getString("categoria"),
                                        qtd,
                                        vUnit,
                                        vTot,
                                        rsAv.getTimestamp("horario"),
                                        "Avulsa",
                                        det,
                                        rsAv.getInt("idcaixa"),
                                        0,
                                        rsAv.getInt("estoque")
                                ));
                            }
                        }
                    } catch (Exception exAv) {
                        logger.warn("Tabela vendas_avulsas indisponível ou sem dados: {}", exAv.getMessage());
                    }
                }
                return lista;
            }

            @Override
            protected void done() {
                btnBuscar.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    List<VendaRegistro> resultado = get();
                    vendasPeriodo.clear();
                    vendasPeriodo.addAll(resultado);
                    atualizarComboCategorias();
                    aplicarFiltrosNaTabela();
                    lblStatus.setText(DATE_FMT.format(tsInicio) + " até " + DATE_FMT.format(tsFim));
                } catch (Exception ex) {
                    logger.error("Erro ao consultar produtos vendidos", ex);
                    lblStatus.setText("Erro na consulta");
                    JOptionPane.showMessageDialog(ConfereProdutos.this,
                            "Erro ao carregar produtos vendidos:\n" + ex.getMessage(),
                            "Erro de Banco de Dados", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
    }

    private void atualizarComboCategorias() {
        String selecionadaAnterior = cmbCategoria.getSelectedItem() != null
                ? cmbCategoria.getSelectedItem().toString()
                : "Todas as Categorias";

        Set<String> categorias = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (VendaRegistro v : vendasPeriodo) {
            categorias.add(v.categoria);
        }

        atualizandoCombos = true;
        cmbCategoria.removeAllItems();
        cmbCategoria.addItem("Todas as Categorias");
        for (String cat : categorias) {
            cmbCategoria.addItem(cat);
        }
        cmbCategoria.setSelectedItem(selecionadaAnterior);
        if (cmbCategoria.getSelectedIndex() == -1) {
            cmbCategoria.setSelectedIndex(0);
        }
        atualizandoCombos = false;
    }

    private void aplicarFiltrosNaTabela() {
        String busca = txtBusca != null ? txtBusca.getText().trim().toLowerCase(Locale.ROOT) : "";
        String catSelecionada = cmbCategoria != null && cmbCategoria.getSelectedItem() != null
                ? cmbCategoria.getSelectedItem().toString()
                : "Todas as Categorias";
        int idxOrigem = cmbOrigem != null ? cmbOrigem.getSelectedIndex() : 0;

        List<VendaRegistro> filtradas = new ArrayList<>();
        double totalValor = 0.0;
        int totalUnidades = 0;
        Timestamp ultimaVendaGeralFiltro = null;

        for (VendaRegistro v : vendasPeriodo) {
            if (idxOrigem == 1 && !"Suíte".equals(v.origem)) continue;
            if (idxOrigem == 2 && !"Avulsa".equals(v.origem)) continue;
            if (!"Todas as Categorias".equals(catSelecionada) && !v.categoria.equalsIgnoreCase(catSelecionada)) continue;
            if (!busca.isEmpty()) {
                boolean matchNome = v.descricao.toLowerCase(Locale.ROOT).contains(busca);
                boolean matchCod = String.valueOf(v.idProduto).contains(busca);
                boolean matchCat = v.categoria.toLowerCase(Locale.ROOT).contains(busca);
                if (!matchNome && !matchCod && !matchCat) continue;
            }
            filtradas.add(v);
            totalValor += v.valorTotal;
            totalUnidades += v.quantidade;
            if (v.dataHora != null && (ultimaVendaGeralFiltro == null || v.dataHora.after(ultimaVendaGeralFiltro))) {
                ultimaVendaGeralFiltro = v.dataHora;
            }
        }

        // Preserva ordenação escolhida pelo usuário
        List<? extends RowSorter.SortKey> sortKeysAtuais = sorter != null ? new ArrayList<>(sorter.getSortKeys()) : null;
        tableModel.setRowCount(0);

        if (isModoDetalhado()) {
            for (VendaRegistro v : filtradas) {
                tableModel.addRow(new Object[]{
                        v.dataHora,
                        v.idProduto,
                        v.descricao,
                        v.categoria,
                        v.detalheOrigem,
                        v.idCaixa,
                        v.quantidade,
                        v.valorUnitario,
                        v.valorTotal
                });
            }
            lblKpiItens.setText(filtradas.size() + " vendas");
            if (ultimaVendaGeralFiltro != null) {
                lblKpiDestaqueValor.setText(DATETIME_FMT.format(ultimaVendaGeralFiltro));
                lblKpiDestaqueSub.setText("Última venda no filtro atual");
            } else {
                lblKpiDestaqueValor.setText("—");
                lblKpiDestaqueSub.setText("Nenhuma venda encontrada");
            }
        } else {
            Map<Integer, ProdutoConsolidado> mapa = new LinkedHashMap<>();
            for (VendaRegistro v : filtradas) {
                ProdutoConsolidado pc = mapa.computeIfAbsent(v.idProduto, k -> {
                    ProdutoConsolidado novo = new ProdutoConsolidado();
                    novo.idProduto = v.idProduto;
                    novo.descricao = v.descricao;
                    novo.categoria = v.categoria;
                    novo.estoqueAtual = v.estoqueAtual;
                    return novo;
                });
                pc.quantidadeTotal += v.quantidade;
                pc.qtdVendas += 1;
                pc.valorTotal += v.valorTotal;
                if (v.dataHora != null && (pc.ultimaVenda == null || v.dataHora.after(pc.ultimaVenda))) {
                    pc.ultimaVenda = v.dataHora;
                }
            }

            ProdutoConsolidado topQtd = null;
            for (ProdutoConsolidado pc : mapa.values()) {
                double vlrUnitMedio = pc.quantidadeTotal > 0 ? (pc.valorTotal / pc.quantidadeTotal) : 0.0;
                double pctFat = totalValor > 0 ? (pc.valorTotal / totalValor) * 100.0 : 0.0;
                tableModel.addRow(new Object[]{
                        pc.idProduto,
                        pc.descricao,
                        pc.categoria,
                        pc.quantidadeTotal,
                        pc.qtdVendas,
                        vlrUnitMedio,
                        pc.valorTotal,
                        pctFat,
                        pc.ultimaVenda,
                        pc.estoqueAtual
                });
                if (topQtd == null || pc.quantidadeTotal > topQtd.quantidadeTotal) {
                    topQtd = pc;
                }
            }

            lblKpiItens.setText(mapa.size() + (mapa.size() == 1 ? " produto" : " produtos"));
            if (topQtd != null) {
                if (!busca.isEmpty() && ultimaVendaGeralFiltro != null) {
                    lblKpiDestaqueValor.setText(DATETIME_FMT.format(ultimaVendaGeralFiltro));
                    lblKpiDestaqueSub.setText("Última venda • Top: " + truncar(topQtd.descricao, 22));
                } else {
                    lblKpiDestaqueValor.setText(truncar(topQtd.descricao, 18));
                    lblKpiDestaqueSub.setText(topQtd.quantidadeTotal + " un • " + CURRENCY_FMT.format(topQtd.valorTotal));
                }
            } else {
                lblKpiDestaqueValor.setText("—");
                lblKpiDestaqueSub.setText("Nenhuma venda encontrada");
            }
        }

        if (sortKeysAtuais != null && !sortKeysAtuais.isEmpty()) {
            sorter.setSortKeys(sortKeysAtuais);
            sorter.sort();
        }

        lblKpiFaturamento.setText(CURRENCY_FMT.format(totalValor));
        lblKpiUnidades.setText(totalUnidades + " un");
        btnVerHistorico.setEnabled(table.getSelectedRow() != -1);
    }

    private void abrirHistoricoProdutoSelecionado() {
        int viewRow = table.getSelectedRow();
        if (viewRow == -1) return;
        int modelRow = table.convertRowIndexToModel(viewRow);

        int idProduto = isModoDetalhado()
                ? (Integer) tableModel.getValueAt(modelRow, 1)
                : (Integer) tableModel.getValueAt(modelRow, 0);
        String nomeProduto = isModoDetalhado()
                ? String.valueOf(tableModel.getValueAt(modelRow, 2))
                : String.valueOf(tableModel.getValueAt(modelRow, 1));

        // Filtra as vendas deste produto dentro do período já carregado
        List<VendaRegistro> historicoPeriodo = new ArrayList<>();
        int somaQtd = 0;
        double somaVal = 0;
        int estoque = 0;
        String categoria = "Sem categoria";
        for (VendaRegistro v : vendasPeriodo) {
            if (v.idProduto == idProduto) {
                historicoPeriodo.add(v);
                somaQtd += v.quantidade;
                somaVal += v.valorTotal;
                estoque = v.estoqueAtual;
                categoria = v.categoria;
            }
        }
        historicoPeriodo.sort((a, b) -> {
            if (a.dataHora == null && b.dataHora == null) return 0;
            if (a.dataHora == null) return 1;
            if (b.dataHora == null) return -1;
            return b.dataHora.compareTo(a.dataHora);
        });

        // Busca última venda de TODOS OS TEMPOS no banco (mesmo fora do período selecionado)
        Timestamp ultimaVendaGeral = buscarUltimaVendaHistorica(idProduto);

        JDialog dialog = new JDialog(this, "Histórico do Produto #" + idProduto + " — " + nomeProduto, true);
        dialog.setSize(860, 560);
        dialog.setLocationRelativeTo(this);
        dialog.setLayout(new BorderLayout());
        dialog.getContentPane().setBackground(BG_PAGE);

        // Cabeçalho do modal
        JPanel top = new JPanel(new MigLayout("fillx, insets 14 18 14 18", "[grow][]"));
        top.setBackground(BG_HEADER);
        JLabel t1 = new JLabel("#" + idProduto + "  " + nomeProduto);
        t1.setFont(new Font("Segoe UI", Font.BOLD, 17));
        t1.setForeground(Color.WHITE);
        JLabel t2 = new JLabel("Categoria: " + categoria + "  •  Estoque atual: " + estoque + " un");
        t2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        t2.setForeground(new Color(148, 163, 184));
        JPanel tBox = new JPanel(new MigLayout("insets 0, gapy 2"));
        tBox.setOpaque(false);
        tBox.add(t1, "wrap");
        tBox.add(t2);
        top.add(tBox, "growx");
        dialog.add(top, BorderLayout.NORTH);

        // KPIs do produto
        JPanel body = new JPanel(new MigLayout("fill, insets 14 16 14 16, gapy 10", "[grow, fill]", "[]10[grow, fill]"));
        body.setBackground(BG_PAGE);

        JPanel cards = new JPanel(new MigLayout("fillx, insets 0, gapx 10", "[grow, fill][grow, fill][grow, fill]"));
        cards.setOpaque(false);
        JLabel lQtd = new JLabel(somaQtd + " un (" + historicoPeriodo.size() + " vendas)");
        JLabel lVal = new JLabel(CURRENCY_FMT.format(somaVal));
        JLabel lUlt = new JLabel(ultimaVendaGeral != null ? DATETIME_FMT.format(ultimaVendaGeral) : "Nunca vendido");
        cards.add(criarCardKpi("NO PERÍODO SELECIONADO", lQtd, new JLabel("Quantidade total vendida"), ACCENT_BLUE));
        cards.add(criarCardKpi("FATURAMENTO NO PERÍODO", lVal, new JLabel("Receita deste produto"), ACCENT_GREEN));
        cards.add(criarCardKpi("ÚLTIMA VENDA (HISTÓRICO GERAL)", lUlt, new JLabel("Registro mais recente no sistema"), ACCENT_AMBER));
        body.add(cards, "wrap");

        // Tabela de ocorrências individuais
        String[] cols = {"Data / Hora", "Origem", "Caixa", "Locação", "Qtd", "Vlr Unit.", "Vlr Total"};
        Class<?>[] types = {Timestamp.class, String.class, Integer.class, Integer.class, Integer.class, Double.class, Double.class};
        DefaultTableModel mHist = criarModeloTipado(cols, types);
        for (VendaRegistro v : historicoPeriodo) {
            mHist.addRow(new Object[]{
                    v.dataHora,
                    v.detalheOrigem,
                    v.idCaixa,
                    v.idLocacao > 0 ? v.idLocacao : null,
                    v.quantidade,
                    v.valorUnitario,
                    v.valorTotal
            });
        }

        JTable tblHist = new JTable(mHist);
        tblHist.setRowHeight(30);
        tblHist.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        tblHist.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        tblHist.setAutoCreateRowSorter(true);
        tblHist.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean foc, int r, int c) {
                super.getTableCellRendererComponent(t, val, sel, foc, r, c);
                if (val instanceof Timestamp) {
                    setText(DATETIME_FMT.format((Timestamp) val));
                    setHorizontalAlignment(SwingConstants.CENTER);
                } else if (val instanceof Double) {
                    setText(CURRENCY_FMT.format((Double) val));
                    setHorizontalAlignment(SwingConstants.RIGHT);
                } else if (val instanceof Integer) {
                    setText(String.valueOf(val));
                    setHorizontalAlignment(SwingConstants.CENTER);
                } else {
                    setText(val == null ? "—" : val.toString());
                    setHorizontalAlignment(c == 1 ? SwingConstants.LEFT : SwingConstants.CENTER);
                }
                if (!sel) {
                    setBackground(r % 2 == 0 ? Color.WHITE : ROW_ALT);
                    setForeground(TEXT_PRIMARY);
                }
                return this;
            }
        });
        tblHist.setDefaultRenderer(Timestamp.class, tblHist.getDefaultRenderer(Object.class));
        tblHist.setDefaultRenderer(Double.class, tblHist.getDefaultRenderer(Object.class));
        tblHist.setDefaultRenderer(Integer.class, tblHist.getDefaultRenderer(Object.class));

        // Duplo clique abre a locação se for venda de suíte
        tblHist.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && tblHist.getSelectedRow() != -1) {
                    int mr = tblHist.convertRowIndexToModel(tblHist.getSelectedRow());
                    Object locObj = mHist.getValueAt(mr, 3);
                    if (locObj instanceof Integer && (Integer) locObj > 0) {
                        new VerDadosLocacao((Integer) locObj).setVisible(true);
                    }
                }
            }
        });

        JScrollPane sp = new JScrollPane(tblHist);
        sp.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE));
        body.add(sp, "grow");
        dialog.add(body, BorderLayout.CENTER);

        JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 8));
        foot.setBackground(Color.WHITE);
        foot.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER_SUBTLE));
        JLabel hint = new JLabel("Duplo clique em uma venda de suíte para abrir os detalhes da locação   ");
        hint.setForeground(TEXT_MUTED);
        hint.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        JButton btnFechar = new JButton("Fechar");
        btnFechar.addActionListener(e -> dialog.dispose());
        foot.add(hint);
        foot.add(btnFechar);
        dialog.add(foot, BorderLayout.SOUTH);

        dialog.setVisible(true);
    }

    private Timestamp buscarUltimaVendaHistorica(int idProduto) {
        Timestamp ultima = null;
        try (Connection conn = new fazconexao().conectar()) {
            String sqlSuite =
                    "SELECT MAX(COALESCE(rl.horafim, rl.horainicio)) AS ult " +
                    "FROM registravendido rv " +
                    "INNER JOIN registralocado rl ON rv.idlocacao = rl.idlocacao " +
                    "WHERE rv.idproduto = ?";
            try (PreparedStatement ps = conn.prepareStatement(sqlSuite)) {
                ps.setInt(1, idProduto);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        ultima = rs.getTimestamp("ult");
                    }
                }
            }

            String sqlAv =
                    "SELECT MAX(horario) AS ult FROM vendas_avulsas " +
                    "WHERE idproduto = ? AND COALESCE(tipo, '') != 'adiantamento'";
            try (PreparedStatement ps = conn.prepareStatement(sqlAv)) {
                ps.setInt(1, idProduto);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Timestamp ultAv = rs.getTimestamp("ult");
                        if (ultAv != null && (ultima == null || ultAv.after(ultima))) {
                            ultima = ultAv;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        } catch (Exception ex) {
            logger.warn("Erro ao buscar última venda histórica do produto {}: {}", idProduto, ex.getMessage());
        }
        return ultima;
    }

    /**
     * Compatibilidade preservada com RelatorioProdutosPDF (5 colunas: ID, Produto, Quantidade, Vlr Unit, Vlr Total).
     * Exporta respeitando os filtros e a ordenação ativa na tabela.
     */
    public void prepararPDF() {
        Date dataInicio = dateChooserInicio.getDate();
        Date dataFim = dateChooserFim.getDate();
        String dataA1 = (dataInicio != null) ? DATE_FMT.format(dataInicio) : "Início";
        String dataA2 = (dataFim != null) ? DATE_FMT.format(dataFim) : "Fim";
        String tituloData = "Produtos vendidos de " + dataA1 + " até " + dataA2;
        if (!txtBusca.getText().trim().isEmpty()) {
            tituloData += "  |  Filtro: \"" + txtBusca.getText().trim() + "\"";
        }

        List<List<Object>> dadosDasColunas = new ArrayList<>();
        boolean detalhado = isModoDetalhado();

        for (int viewRow = 0; viewRow < table.getRowCount(); viewRow++) {
            int mr = table.convertRowIndexToModel(viewRow);
            List<Object> linha = new ArrayList<>();
            if (detalhado) {
                Object cod = tableModel.getValueAt(mr, 1);
                String prod = tableModel.getValueAt(mr, 2) + " (" + tableModel.getValueAt(mr, 4) + ")";
                Object qtd = tableModel.getValueAt(mr, 6);
                double vUnit = ((Number) tableModel.getValueAt(mr, 7)).doubleValue();
                double vTot = ((Number) tableModel.getValueAt(mr, 8)).doubleValue();
                linha.add(cod);
                linha.add(prod);
                linha.add(qtd);
                linha.add(String.format(Locale.US, "%.2f", vUnit));
                linha.add(String.format(Locale.US, "%.2f", vTot));
            } else {
                Object cod = tableModel.getValueAt(mr, 0);
                Object prod = tableModel.getValueAt(mr, 1);
                Object qtd = tableModel.getValueAt(mr, 3);
                double vUnit = ((Number) tableModel.getValueAt(mr, 5)).doubleValue();
                double vTot = ((Number) tableModel.getValueAt(mr, 6)).doubleValue();
                linha.add(cod);
                linha.add(prod);
                linha.add(qtd);
                linha.add(String.format(Locale.US, "%.2f", vUnit));
                linha.add(String.format(Locale.US, "%.2f", vTot));
            }
            dadosDasColunas.add(linha);
        }

        try {
            Relatorio relatorioPdf = new RelatorioProdutosPDF();
            relatorioPdf.gerarCabecalho(tituloData);
            relatorioPdf.gerarCorpo(dadosDasColunas);
            relatorioPdf.gerarRodape();
            relatorioPdf.imprimir();
        } catch (NullPointerException cancelado) {
            // Usuário cancelou o JFileChooser interno do RelatorioProdutosPDF
        } catch (Exception ex) {
            logger.error("Erro ao gerar PDF de produtos", ex);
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
        fc.setSelectedFile(new File("relatorio_produtos_" + new SimpleDateFormat("yyyyMMdd_HHmm").format(new Date()) + ".csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File file = fc.getSelectedFile();
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            file = new File(file.getAbsolutePath() + ".csv");
        }

        try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            bw.write('\uFEFF'); // BOM para Excel reconhecer acentos UTF-8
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
            logger.error("Erro ao exportar CSV de produtos", ex);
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

    private String truncar(String s, int max) {
        if (s == null) return "—";
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }

    // Renderer customizado para alinhamento, zebra, moeda, datas e destaque visual
    private class ProdutoCellRenderer extends DefaultTableCellRenderer {
        private final boolean detalhado;

        ProdutoCellRenderer(boolean detalhado) {
            this.detalhado = detalhado;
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

            if (!detalhado) {
                switch (column) {
                    case 0: // Cód
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                        setText(value != null ? String.valueOf(value) : "");
                        break;
                    case 1: // Produto
                        setHorizontalAlignment(SwingConstants.LEFT);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setText(value != null ? value.toString() : "");
                        break;
                    case 2: // Categoria
                        setHorizontalAlignment(SwingConstants.LEFT);
                        setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                        setText(value != null ? value.toString() : "");
                        break;
                    case 3: // Qtd Vendida
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setForeground(isSelected ? TEXT_PRIMARY : ACCENT_BLUE);
                        setText(value != null ? String.valueOf(value) : "0");
                        break;
                    case 4: // Vendas
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setText(value != null ? String.valueOf(value) : "0");
                        break;
                    case 5: // Vlr Unit
                        setHorizontalAlignment(SwingConstants.RIGHT);
                        setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                        break;
                    case 6: // Vlr Total
                        setHorizontalAlignment(SwingConstants.RIGHT);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setForeground(isSelected ? TEXT_PRIMARY : ACCENT_GREEN);
                        setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                        break;
                    case 7: // % Fat
                        setHorizontalAlignment(SwingConstants.RIGHT);
                        setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                        setText(value instanceof Number ? String.format(new Locale("pt", "BR"), "%.1f%%", ((Number) value).doubleValue()) : "0,0%");
                        break;
                    case 8: // Última Venda
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setText(value instanceof Timestamp ? DATETIME_FMT.format((Timestamp) value) : "—");
                        break;
                    case 9: // Estoque
                        setHorizontalAlignment(SwingConstants.CENTER);
                        int est = value instanceof Number ? ((Number) value).intValue() : 0;
                        setText(String.valueOf(est));
                        if (!isSelected && est <= 5) {
                            setForeground(est <= 0 ? ACCENT_RED : ACCENT_AMBER);
                            setFont(new Font("Segoe UI", Font.BOLD, 13));
                        }
                        break;
                    default:
                        setText(value != null ? value.toString() : "");
                }
            } else {
                switch (column) {
                    case 0: // Data/Hora
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setText(value instanceof Timestamp ? DATETIME_FMT.format((Timestamp) value) : "—");
                        break;
                    case 1: // Cód
                    case 5: // Caixa
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                        setText(value != null ? String.valueOf(value) : "");
                        break;
                    case 2: // Produto
                        setHorizontalAlignment(SwingConstants.LEFT);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setText(value != null ? value.toString() : "");
                        break;
                    case 3: // Categoria
                        setHorizontalAlignment(SwingConstants.LEFT);
                        setForeground(isSelected ? TEXT_PRIMARY : TEXT_MUTED);
                        setText(value != null ? value.toString() : "");
                        break;
                    case 4: // Origem
                        setHorizontalAlignment(SwingConstants.CENTER);
                        String orig = value != null ? value.toString() : "";
                        setText(orig);
                        if (!isSelected && orig.startsWith("Avulsa")) {
                            setForeground(ACCENT_PURPLE);
                            setFont(new Font("Segoe UI", Font.BOLD, 12));
                        }
                        break;
                    case 6: // Qtd
                        setHorizontalAlignment(SwingConstants.CENTER);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setForeground(isSelected ? TEXT_PRIMARY : ACCENT_BLUE);
                        setText(value != null ? String.valueOf(value) : "0");
                        break;
                    case 7: // Vlr Unit
                        setHorizontalAlignment(SwingConstants.RIGHT);
                        setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                        break;
                    case 8: // Vlr Total
                        setHorizontalAlignment(SwingConstants.RIGHT);
                        setFont(new Font("Segoe UI", Font.BOLD, 13));
                        setForeground(isSelected ? TEXT_PRIMARY : ACCENT_GREEN);
                        setText(value instanceof Number ? CURRENCY_FMT.format(((Number) value).doubleValue()) : "");
                        break;
                    default:
                        setText(value != null ? value.toString() : "");
                }
            }
            return this;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ConfereProdutos().setVisible(true));
    }
}
