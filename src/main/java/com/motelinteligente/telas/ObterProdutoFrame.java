package com.motelinteligente.telas;

import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.CacheDados.DadosVendidos;
import com.motelinteligente.dados.DadosOcupados;
import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.dados.fquartos;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.table.DefaultTableModel;

public class ObterProdutoFrame extends JFrame {

    private JTextField txtCodProduto;
    private JLabel lblDigitado;
    private JSpinner spinnerQuantidade;
    private DefaultTableModel modelo;
    private int numeroQuarto;
    private Runnable callback; // Função que será chamada após inserir o produto

    public ObterProdutoFrame(DefaultTableModel modelo, int numeroQuarto, Runnable callback) {
        this.modelo = modelo;
        this.numeroQuarto = numeroQuarto;
        this.callback = callback;
        setTitle("Inserir Produto");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(400, 150);
        getContentPane().setBackground(Color.BLACK);
        setLayout(new GridLayout(3, 3, 10, 10)); // 3 colunas, espaçamento de 10px

        // Primeira linha
        JLabel lblCodProduto = new JLabel("Cód Produto:");
        lblCodProduto.setForeground(Color.WHITE);
        lblCodProduto.setFont(new Font("Arial", Font.PLAIN, 14));

        txtCodProduto = new JTextField(8);
        txtCodProduto.setFont(new Font("Arial", Font.PLAIN, 14));
        txtCodProduto.setMargin(new Insets(2, 2, 2, 2)); // Reduzir as margens internas
        txtCodProduto.setPreferredSize(new Dimension(txtCodProduto.getPreferredSize().width, 25)); // Definir a altura

        lblDigitado = new JLabel();
        lblDigitado.setForeground(Color.WHITE);
        lblDigitado.setFont(new Font("Arial", Font.PLAIN, 14));

        txtCodProduto.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                if (!txtCodProduto.getText().isEmpty()) {
                    atualizarDescricaoProduto();
                }
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                if (!txtCodProduto.getText().isEmpty()) {
                    atualizarDescricaoProduto();
                }
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }

            private void atualizarDescricaoProduto() {
                com.motelinteligente.dados.vprodutos p = new fprodutos().buscarPorCodigoOuBarras(txtCodProduto.getText());
                lblDigitado.setText(p != null ? p.getDescricao() : "");
            }
        });

        // Adicionando os componentes à tela
        add(lblCodProduto);
        add(txtCodProduto);
        add(lblDigitado);

        // Segunda linha
        JLabel lblQuantidade = new JLabel("Quantidade:");
        lblQuantidade.setForeground(Color.WHITE);
        lblQuantidade.setFont(new Font("Arial", Font.PLAIN, 14));

        spinnerQuantidade = new JSpinner(new SpinnerNumberModel(1, 1, 100, 1));
        spinnerQuantidade.setFont(new Font("Arial", Font.PLAIN, 14));
        JSpinner.DefaultEditor spinnerEditor = (JSpinner.DefaultEditor) spinnerQuantidade.getEditor();
        spinnerEditor.getTextField().setMargin(new Insets(2, 2, 2, 2)); // Reduzir as margens internas do campo de texto
        spinnerQuantidade.setPreferredSize(new Dimension(spinnerQuantidade.getPreferredSize().width, 25)); // Definir a altura

        add(lblQuantidade);
        add(spinnerQuantidade);

        // Preencher o espaço na segunda linha
        add(new JLabel()); // Espaço vazio para o layout

        // Terceira linha
        JButton btnVoltar = new JButton("Voltar");
        btnVoltar.setFont(new Font("Arial", Font.PLAIN, 14));
        btnVoltar.addActionListener(e -> dispose());

        JButton btnInserir = new JButton("Inserir");
        btnInserir.setFont(new Font("Arial", Font.PLAIN, 14));
        btnInserir.addActionListener(e -> inserirProduto());

        add(btnVoltar);
        add(btnInserir);

        txtCodProduto.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    String digitado = txtCodProduto.getText().trim();
                    // Se leu um código de barras longo (EAN >= 8 dígitos) com leitor USB, já insere direto!
                    if (digitado.length() >= 8 && new fprodutos().buscarPorCodigoOuBarras(digitado) != null) {
                        inserirProduto();
                    } else {
                        spinnerQuantidade.requestFocus();
                    }
                }
            }
        });
        JComponent editor = spinnerQuantidade.getEditor();
        if (editor instanceof JSpinner.DefaultEditor) {
            JTextField spinnerTextField = ((JSpinner.DefaultEditor) editor).getTextField();
            spinnerTextField.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                        btnInserir.requestFocus(); // Mover o foco para o botão "Inserir"
                    }
                }
            });
        }
        

        setLocationRelativeTo(null); // Centralizar a tela
        setVisible(true);
    }

    private void inserirProduto() {
    String codigoDigitado = txtCodProduto.getText().trim();
    int quantidade = (Integer) spinnerQuantidade.getValue();

    if (!codigoDigitado.isEmpty()) {
        fprodutos produtodao = new fprodutos();
        com.motelinteligente.dados.vprodutos prod = produtodao.buscarPorCodigoOuBarras(codigoDigitado);
        
        if (prod != null) {
            String texto = prod.getDescricao();
            int idProdInt = prod.getIdProduto();
            if (quantidade != 0) {
                boolean inseriu = false;
                float valor = prod.getValor();
                float valorSoma = valor * quantidade;

                if (numeroQuarto != 0) {
                    CacheDados cache = CacheDados.getInstancia();
                    int idLoca = cache.getCacheOcupado().get(numeroQuarto).getIdLoca();
                    
                    if (idLoca == 0) {
                        DadosOcupados quartoOcupado = cache.getCacheOcupado().get(numeroQuarto);
                        int novoID = new fquartos().getIdLocacao(numeroQuarto);
                        quartoOcupado.setIdLoca(novoID);
                        
                        if (numeroQuarto != 0) {
                            cache.getCacheOcupado().put(numeroQuarto, quartoOcupado);
                        }
                        idLoca = novoID; 
                    }

                    if (idLoca != 0) {
                        produtodao.inserirPrevendido(idLoca, idProdInt, quantidade);
                        inseriu = true;
                    }
                    
                } else {
                    modelo.addRow(new Object[]{
                        String.valueOf(idProdInt),
                        quantidade,
                        texto,
                        valor,
                        valorSoma
                    });
                    inseriu = true;
                    System.out.println("produto inserido");
                }
                
                if (inseriu) {
                    callback.run();
                }
                this.dispose();
            } else {
                JOptionPane.showMessageDialog(rootPane, "Quantidade inválida!");
            }
        } else {
            JOptionPane.showMessageDialog(rootPane, "Código / Código de barras não encontrado!");
        }
    } else {
        JOptionPane.showMessageDialog(rootPane, "Digite ou bipe um código válido!");
    }
}

    private boolean isInteger(String str) {
        try {
            Integer.parseInt(str);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

}
