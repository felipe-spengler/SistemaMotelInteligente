package com.motelinteligente.telas.modernas;

import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fcaixa;
import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.dados.vprodutos;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;

/**
 * Tela de Entrada de Mercadoria / Compras com suporte a leitor de código de barras (USB).
 * Bipe o código ou digite o ID do produto, informe quantidade e custo unitário.
 */
public class EntradaEstoqueDialog extends JDialog {

    private JTextField txtCodigo;
    private JLabel lblProdutoEncontrado;
    private JLabel lblEstoqueAtual;
    private JSpinner spnQuantidade;
    private JTextField txtCustoUnit;
    private JTextField txtFornecedor;
    private JTextField txtObs;
    private JCheckBox chkLancarDespesa;
    private JComboBox<String> cbFormaPgto;
    private JButton btnConfirmar;

    private vprodutos produtoAtual;
    private final Runnable onSuccess;

    public EntradaEstoqueDialog(Window parent, Integer idInicial, Runnable onSuccess) {
        super(parent, "Entrada de Mercadoria / Compra", ModalityType.APPLICATION_MODAL);
        this.onSuccess = onSuccess;
        initUI();
        if (idInicial != null && idInicial > 0) {
            txtCodigo.setText(String.valueOf(idInicial));
            buscarProduto();
        }
    }

    private void initUI() {
        setSize(520, 480);
        setLocationRelativeTo(getParent());
        EstiloModerno.aplicarEstiloDialog(this);

        JPanel main = new JPanel(new MigLayout("fillx, insets 24, wrap 1", "[grow, fill]", "[]14[]6[]10[]10[]10[]10[]12[]16[]"));
        main.setBackground(EstiloModerno.BG_BACKGROUND);

        main.add(EstiloModerno.criarTitulo("Entrada de Estoque / Compras"), "center");

        // Busca por código de barras ou ID
        main.add(EstiloModerno.criarLabel("Código de Barras (bipe aqui) ou ID do Produto"));
        JPanel pBusca = new JPanel(new MigLayout("insets 0, fillx", "[grow]8[]", "[]"));
        pBusca.setOpaque(false);
        txtCodigo = EstiloModerno.criarInput();
        txtCodigo.putClientProperty("JTextField.placeholderText", "Bipe o EAN-13 ou digite o ID e pressione Enter...");
        txtCodigo.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    buscarProduto();
                }
            }
        });
        JButton btnBuscar = EstiloModerno.criarBotaoSecundario("Buscar", null);
        btnBuscar.addActionListener(e -> buscarProduto());
        pBusca.add(txtCodigo, "growx");
        pBusca.add(btnBuscar);
        main.add(pBusca);

        // Card produto encontrado
        JPanel pInfo = new JPanel(new MigLayout("fillx, insets 10 14 10 14", "[grow][]", "[]"));
        pInfo.setBackground(new Color(241, 245, 249));
        pInfo.setBorder(BorderFactory.createLineBorder(new Color(203, 213, 225), 1, true));
        lblProdutoEncontrado = new JLabel("Nenhum produto selecionado");
        lblProdutoEncontrado.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblProdutoEncontrado.setForeground(new Color(71, 85, 105));
        lblEstoqueAtual = new JLabel("Estoque: —");
        lblEstoqueAtual.setFont(new Font("Segoe UI", Font.BOLD, 13));
        lblEstoqueAtual.setForeground(new Color(37, 99, 235));
        pInfo.add(lblProdutoEncontrado, "growx");
        pInfo.add(lblEstoqueAtual);
        main.add(pInfo);

        // Quantidade + Custo Unitário
        JPanel pValores = new JPanel(new MigLayout("insets 0, fillx", "[grow]12[grow]", "[][]"));
        pValores.setOpaque(false);
        pValores.add(EstiloModerno.criarLabel("Quantidade Recebida"));
        pValores.add(EstiloModerno.criarLabel("Custo Unitário (R$)"), "wrap");

        spnQuantidade = new JSpinner(new SpinnerNumberModel(1, 1, 9999, 1));
        spnQuantidade.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txtCustoUnit = EstiloModerno.criarInput();
        txtCustoUnit.setText("0,00");
        pValores.add(spnQuantidade, "growx, h 36!");
        pValores.add(txtCustoUnit, "growx");
        main.add(pValores);

        // Fornecedor + Observação
        JPanel pForn = new JPanel(new MigLayout("insets 0, fillx", "[grow]12[grow]", "[][]"));
        pForn.setOpaque(false);
        pForn.add(EstiloModerno.criarLabel("Fornecedor (opcional)"));
        pForn.add(EstiloModerno.criarLabel("Obs / Nº Nota (opcional)"), "wrap");
        txtFornecedor = EstiloModerno.criarInput();
        txtObs = EstiloModerno.criarInput();
        pForn.add(txtFornecedor, "growx");
        pForn.add(txtObs, "growx");
        main.add(pForn);

        // Lançar automaticamente nas despesas
        JPanel pDesp = new JPanel(new MigLayout("insets 0, fillx", "[grow][140!]", "[]"));
        pDesp.setOpaque(false);
        chkLancarDespesa = new JCheckBox("Lançar valor total como despesa no Fluxo de Caixa");
        chkLancarDespesa.setOpaque(false);
        chkLancarDespesa.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        cbFormaPgto = new JComboBox<>(new String[]{"dinheiro", "pix", "cartao", "boleto"});
        cbFormaPgto.setEnabled(false);
        chkLancarDespesa.addActionListener(e -> cbFormaPgto.setEnabled(chkLancarDespesa.isSelected()));
        pDesp.add(chkLancarDespesa, "growx");
        pDesp.add(cbFormaPgto, "growx");
        main.add(pDesp);

        // Botões
        JPanel pBtns = new JPanel(new MigLayout("insets 0, fillx", "[grow]10[grow]", "[]"));
        pBtns.setOpaque(false);
        JButton btnFechar = EstiloModerno.criarBotaoSecundario("Fechar", null);
        btnFechar.addActionListener(e -> dispose());
        btnConfirmar = EstiloModerno.criarBotaoPrincipal("Registrar Entrada", null);
        btnConfirmar.setEnabled(false);
        btnConfirmar.addActionListener(e -> confirmarEntrada());
        pBtns.add(btnFechar, "growx");
        pBtns.add(btnConfirmar, "growx");
        main.add(pBtns, "growx");

        add(main);
    }

    private void buscarProduto() {
        String cod = txtCodigo.getText().trim();
        if (cod.isEmpty()) return;

        vprodutos encontrado = new fprodutos().buscarPorCodigoOuBarras(cod);
        if (encontrado == null) {
            produtoAtual = null;
            lblProdutoEncontrado.setText("Produto não encontrado para: " + cod);
            lblProdutoEncontrado.setForeground(new Color(220, 38, 38));
            lblEstoqueAtual.setText("Estoque: —");
            btnConfirmar.setEnabled(false);
            return;
        }

        produtoAtual = encontrado;
        lblProdutoEncontrado.setText("#" + encontrado.getIdProduto() + " - " + encontrado.getDescricao());
        lblProdutoEncontrado.setForeground(new Color(15, 23, 42));
        lblEstoqueAtual.setText("Atual: " + (encontrado.getEstoque() != null ? encontrado.getEstoque() : "—"));
        if (encontrado.getPrecoCusto() > 0) {
            txtCustoUnit.setText(String.format("%.2f", encontrado.getPrecoCusto()).replace(".", ","));
        }
        btnConfirmar.setEnabled(true);
        spnQuantidade.requestFocus();
    }

    private void confirmarEntrada() {
        if (produtoAtual == null) {
            JOptionPane.showMessageDialog(this, "Busque um produto antes de registrar a entrada.");
            return;
        }
        int qtd = (Integer) spnQuantidade.getValue();
        float custoUnit = 0f;
        try {
            String raw = txtCustoUnit.getText().trim().replace("R$", "").replace(".", "").replace(",", ".").trim();
            if (!raw.isEmpty()) custoUnit = Float.parseFloat(raw);
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Informe um custo unitário válido (ex: 3,50).");
            return;
        }

        String fornecedor = txtFornecedor.getText().trim();
        String obs = txtObs.getText().trim();

        boolean ok = new fprodutos().registrarEntradaEstoque(
                produtoAtual.getIdProduto(), qtd, custoUnit, fornecedor, obs);
        if (!ok) {
            return;
        }

        if (chkLancarDespesa.isSelected() && custoUnit > 0) {
            float totalCompra = custoUnit * qtd;
            int idCaixa = configGlobal.getInstance().getCaixa();
            String descDesp = "Compra estoque: " + qtd + "x " + produtoAtual.getDescricao()
                    + (!fornecedor.isEmpty() ? " (" + fornecedor + ")" : "");
            String pgto = String.valueOf(cbFormaPgto.getSelectedItem());
            try {
                new fcaixa().salvarDespesa(idCaixa, descDesp, "Estoque / Compras", totalCompra, pgto, "pago", null);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Estoque atualizado, mas houve aviso ao lançar despesa: " + ex.getMessage());
            }
        }

        JOptionPane.showMessageDialog(this,
                "Entrada registrada! +" + qtd + " un. de \"" + produtoAtual.getDescricao() + "\".",
                "Estoque Atualizado", JOptionPane.INFORMATION_MESSAGE);

        if (onSuccess != null) {
            onSuccess.run();
        }
        // Limpa para bipar o próximo produto em sequência!
        produtoAtual = null;
        txtCodigo.setText("");
        spnQuantidade.setValue(1);
        txtCustoUnit.setText("0,00");
        txtObs.setText("");
        lblProdutoEncontrado.setText("Pronto para o próximo item...");
        lblProdutoEncontrado.setForeground(new Color(5, 150, 105));
        lblEstoqueAtual.setText("Estoque: —");
        btnConfirmar.setEnabled(false);
        txtCodigo.requestFocus();
    }
}
