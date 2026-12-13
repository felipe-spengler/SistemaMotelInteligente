package com.motelinteligente.telas.modernas;

import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.dados.vprodutos;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;

public class ProdutoModerno extends JFrame {

    private JTable tabela;
    private DefaultTableModel tableModel;
    private JButton btNovo, btEntradaEstoque, btEditar, btApagar;
    private JTextField txtBusca;
    private JCheckBox chkSomenteBaixo;

    public ProdutoModerno() {
        initUI();
        carregaTabela();
        aplicarPermissoes();
    }

    private void initUI() {
        setTitle("Catálogo de Produtos & Controle de Estoque");
        setSize(1080, 640);
        setLocationRelativeTo(null);
        EstiloModerno.aplicarEstiloFrame(this);

        JPanel main = new JPanel(new MigLayout("fill, insets 24", "[grow]", "[]16[grow][]"));
        main.setOpaque(false);

        // Header Flexível
        JPanel header = new JPanel(new MigLayout("insets 0, fillx", "[]16[grow]12[]10[]10[]"));
        header.setOpaque(false);

        JLabel lblTitulo = EstiloModerno.criarTitulo("Produtos & Estoque");
        header.add(lblTitulo);

        txtBusca = new JTextField(20);
        txtBusca.putClientProperty("JTextField.placeholderText", "Pesquisar por nome, categoria, ID ou código de barras...");
        txtBusca.putClientProperty("JTextField.showClearButton", true);
        txtBusca.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { carregaTabela(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { carregaTabela(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { carregaTabela(); }
        });
        header.add(txtBusca, "growx");

        chkSomenteBaixo = new JCheckBox("Estoque Baixo");
        chkSomenteBaixo.setOpaque(false);
        chkSomenteBaixo.setFont(new Font("Segoe UI", Font.BOLD, 12));
        chkSomenteBaixo.setForeground(new Color(185, 28, 28));
        chkSomenteBaixo.addActionListener(e -> carregaTabela());
        header.add(chkSomenteBaixo);

        btEntradaEstoque = EstiloModerno.criarBotaoPrincipal("+ Entrada Compra", null);
        btEntradaEstoque.setBackground(new Color(5, 150, 105));
        btEntradaEstoque.addActionListener(e -> abrirEntradaEstoque());
        header.add(btEntradaEstoque);

        btNovo = EstiloModerno.criarBotaoPrincipal("Novo Produto",
                new ImageIcon(getClass().getResource("/imagens/icon_bot_salvar.png")));
        btNovo.addActionListener(e -> novoProduto());
        header.add(btNovo);

        main.add(header, "growx, wrap");

        // Tabela em Card
        JPanel cardTable = EstiloModerno.criarCard();
        cardTable.setLayout(new BorderLayout());

        String[] cols = { "ID", "Cód. Barras", "Categoria", "Produto / Serviço", "Venda (R$)", "Custo (R$)", "Estoque", "Mínimo", "Última Compra" };
        tableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };

        tabela = new JTable(tableModel);
        tabela.setAutoCreateRowSorter(true);
        tabela.setFillsViewportHeight(true);
        tabela.setRowHeight(34);
        tabela.setShowVerticalLines(false);
        tabela.setGridColor(new Color(240, 240, 240));
        tabela.getTableHeader().putClientProperty("FlatLaf.style",
                "font:bold; background:#F9FAFB; border: 0,0,1,0, #E5E7EB");

        DefaultTableCellRenderer centerRenderer = new DefaultTableCellRenderer();
        centerRenderer.setHorizontalAlignment(JLabel.CENTER);
        tabela.getColumnModel().getColumn(0).setCellRenderer(centerRenderer);
        tabela.getColumnModel().getColumn(4).setCellRenderer(centerRenderer);
        tabela.getColumnModel().getColumn(5).setCellRenderer(centerRenderer);
        tabela.getColumnModel().getColumn(7).setCellRenderer(centerRenderer);

        // Destaque visual vermelho na coluna Estoque quando <= Estoque Mínimo
        tabela.getColumnModel().getColumn(6).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                    boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(JLabel.CENTER);
                if (!isSelected) {
                    c.setForeground(new Color(15, 23, 42));
                    setFont(getFont().deriveFont(Font.PLAIN));
                    try {
                        int modelRow = table.convertRowIndexToModel(row);
                        String estStr = String.valueOf(tableModel.getValueAt(modelRow, 6)).trim();
                        int minVal = Integer.parseInt(String.valueOf(tableModel.getValueAt(modelRow, 7)).trim());
                        if (!estStr.equals("-") && !estStr.isEmpty()) {
                            int estVal = Integer.parseInt(estStr);
                            if (minVal > 0 && estVal <= minVal) {
                                c.setForeground(new Color(220, 38, 38));
                                setFont(getFont().deriveFont(Font.BOLD));
                            }
                        }
                    } catch (Exception ignored) {}
                }
                return c;
            }
        });

        JScrollPane scroll = new JScrollPane(tabela);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        cardTable.add(scroll, BorderLayout.CENTER);

        main.add(cardTable, "grow, wrap");

        // Footer Actions
        JPanel footer = new JPanel(new MigLayout("insets 0, fillx", "push[][]"));
        footer.setOpaque(false);

        btEditar = EstiloModerno.criarBotaoSecundario("Editar Selecionado",
                new ImageIcon(getClass().getResource("/imagens/icon_backup.png")));
        btEditar.addActionListener(e -> editarProduto());

        btApagar = EstiloModerno.criarBotaoPerigo("Remover",
                new ImageIcon(getClass().getResource("/imagens/icon_bot_excluir.png")));
        btApagar.addActionListener(e -> apagarProduto());

        footer.add(btEditar);
        footer.add(btApagar);

        main.add(footer, "growx");

        add(main);
    }

    public void atualizarTela() {
        carregaTabela();
    }

    private void carregaTabela() {
        tableModel.setRowCount(0);
        String busca = txtBusca != null ? txtBusca.getText().toLowerCase().trim() : "";
        boolean filtrarBaixo = chkSomenteBaixo != null && chkSomenteBaixo.isSelected();

        for (vprodutos p : new fprodutos().mostrarProduto()) {
            String desc = p.getDescricao() != null ? p.getDescricao() : "";
            String cat = p.getCategoria() != null ? p.getCategoria() : "";
            String codBar = p.getCodigoBarras() != null ? p.getCodigoBarras() : "";
            String estStr = p.getEstoque() != null ? p.getEstoque().trim() : "-";

            boolean baixo = false;
            if (!estStr.equals("-") && !estStr.isEmpty() && p.getEstoqueMinimo() > 0) {
                try {
                    baixo = Integer.parseInt(estStr) <= p.getEstoqueMinimo();
                } catch (NumberFormatException ignored) {}
            }
            if (filtrarBaixo && !baixo) continue;

            boolean bateBusca = busca.isEmpty()
                    || desc.toLowerCase().contains(busca)
                    || cat.toLowerCase().contains(busca)
                    || String.valueOf(p.getIdProduto()).equals(busca)
                    || codBar.toLowerCase().contains(busca);

            if (bateBusca) {
                tableModel.addRow(new Object[] {
                        p.getIdProduto(),
                        codBar.isEmpty() ? "—" : codBar,
                        cat,
                        desc,
                        String.format("%.2f", p.getValor()),
                        p.getPrecoCusto() > 0 ? String.format("%.2f", p.getPrecoCusto()) : "—",
                        estStr,
                        p.getEstoqueMinimo(),
                        p.getDataCompra()
                });
            }
        }
    }

    private void abrirEntradaEstoque() {
        Integer idSel = null;
        int row = tabela.getSelectedRow();
        if (row != -1) {
            int modelRow = tabela.convertRowIndexToModel(row);
            idSel = Integer.parseInt(tableModel.getValueAt(modelRow, 0).toString());
        }
        new EntradaEstoqueDialog(this, idSel, this::carregaTabela).setVisible(true);
    }

    private void novoProduto() {
        new CadastraProdutoModerno(this, 0).setVisible(true);
    }

    private void editarProduto() {
        int row = tabela.getSelectedRow();
        if (row != -1) {
            int modelRow = tabela.convertRowIndexToModel(row);
            int id = Integer.parseInt(tableModel.getValueAt(modelRow, 0).toString());
            new CadastraProdutoModerno(this, id).setVisible(true);
        }
    }

    private void apagarProduto() {
        int row = tabela.getSelectedRow();
        if (row != -1) {
            int modelRow = tabela.convertRowIndexToModel(row);
            int id = Integer.parseInt(tableModel.getValueAt(modelRow, 0).toString());
            if (EstiloModerno.confirmarSimNao(this, "Confirmar Exclusão", "Deseja realmente apagar este produto?")) {
                new fprodutos().exclusao(id);
                carregaTabela();
            }
        }
    }

    private void aplicarPermissoes() {
        if ("comum".equals(configGlobal.getInstance().getCargoUsuario())) {
            btNovo.setEnabled(false);
            btEntradaEstoque.setEnabled(false);
            btEditar.setEnabled(false);
            btApagar.setEnabled(false);
        }
    }
}
