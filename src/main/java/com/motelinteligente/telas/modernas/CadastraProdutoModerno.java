package com.motelinteligente.telas.modernas;

import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.dados.vprodutos;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;

import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Date;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.awt.Cursor;
import org.json.JSONArray;
import org.json.JSONObject;

public class CadastraProdutoModerno extends JDialog {

    private JTextField txtId;
    private JTextField txtCodigoBarras;
    private JTextField txtDescricao;
    private JTextField txtValor;
    private JTextField txtCusto;
    private JTextField txtEstoque;
    private JTextField txtEstoqueMinimo;
    private JCheckBox chkControlarEstoque;
    private JTextField txtCategoria;
    private JTextField txtImagem;
    private JTextArea txtDetalhes;
    private JTextField txtNCM;
    private JTextField txtCEST;
    private JTextField txtCSOSN;
    private boolean atualizar = false;
    private JButton btnSalvar;

    public CadastraProdutoModerno(Window parent, int idPassado) { // Aceita Window (JFrame ou JDialog)
        super(parent, ModalityType.APPLICATION_MODAL);
        initUI();

        if (idPassado != 0) {
            carregarDados(idPassado);
        }
    }

    private void initUI() {
        setTitle(atualizar ? "Editar Produto" : "Novo Produto");
        setSize(540, 720);
        setLocationRelativeTo(getParent());
        EstiloModerno.aplicarEstiloDialog(this);

        JPanel pnlPrincipal = new JPanel(
                new MigLayout("fillx, insets 24, wrap 1", "[grow, fill]", "[]12[]6[]8[]6[]8[]6[]8[]6[]8[]6[]8[]6[]8[]14[]"));
        pnlPrincipal.setBackground(EstiloModerno.BG_BACKGROUND);

        pnlPrincipal.add(EstiloModerno.criarTitulo("Detalhes do Produto"), "center");

        // Código ID + Código de Barras lado a lado
        JPanel codPanel = new JPanel(new MigLayout("insets 0, fillx", "[120!]12[grow]", "[][]"));
        codPanel.setOpaque(false);
        codPanel.add(EstiloModerno.criarLabel("Código (ID)"));
        codPanel.add(EstiloModerno.criarLabel("Código de Barras (EAN-13)"), "wrap");
        txtId = EstiloModerno.criarInput();
        txtCodigoBarras = EstiloModerno.criarInput();
        txtCodigoBarras.putClientProperty("JTextField.placeholderText", "Bipe com leitor USB (opcional)");
        codPanel.add(txtId, "growx");
        codPanel.add(txtCodigoBarras, "growx");
        pnlPrincipal.add(codPanel, "growx");

        pnlPrincipal.add(EstiloModerno.criarLabel("Descrição / Nome"));
        txtDescricao = EstiloModerno.criarInput();
        pnlPrincipal.add(txtDescricao);

        // Valor de Venda + Preço de Custo lado a lado
        JPanel precoPanel = new JPanel(new MigLayout("insets 0, fillx", "[grow]12[grow]", "[][]"));
        precoPanel.setOpaque(false);
        precoPanel.add(EstiloModerno.criarLabel("Valor de Venda (R$)"));
        precoPanel.add(EstiloModerno.criarLabel("Preço de Custo (R$)"), "wrap");
        txtValor = EstiloModerno.criarInput();
        txtCusto = EstiloModerno.criarInput();
        txtCusto.setText("0,00");
        precoPanel.add(txtValor, "growx");
        precoPanel.add(txtCusto, "growx");
        pnlPrincipal.add(precoPanel, "growx");

        pnlPrincipal.add(EstiloModerno.criarLabel("Categoria"));
        txtCategoria = EstiloModerno.criarInput();
        txtCategoria.setText("Diversos");
        pnlPrincipal.add(txtCategoria);

        pnlPrincipal.add(EstiloModerno.criarLabel("Imagem (URL ou Biblioteca)"));
        JPanel imgPanel = new JPanel(new MigLayout("insets 0", "[grow]10[]", "[]"));
        imgPanel.setOpaque(false);
        txtImagem = EstiloModerno.criarInput();
        imgPanel.add(txtImagem, "growx");

        JButton btnBiblioteca = EstiloModerno.criarBotaoPrincipal("Visualizar Biblioteca", null);
        btnBiblioteca.addActionListener(e -> abrirGaleria());
        imgPanel.add(btnBiblioteca);

        pnlPrincipal.add(imgPanel);

        pnlPrincipal.add(EstiloModerno.criarLabel("Descrição Detalhada / Detalhes"));
        txtDetalhes = new JTextArea(4, 20);
        txtDetalhes.setLineWrap(true);
        txtDetalhes.setWrapStyleWord(true);
        JScrollPane scrollDetalhes = new JScrollPane(txtDetalhes);
        pnlPrincipal.add(scrollDetalhes, "growx, height 80!");

        JPanel pnlFiscal = new JPanel(new MigLayout("insets 0", "[grow]10[grow]10[grow]", "[][]"));
        pnlFiscal.setOpaque(false);
        pnlFiscal.add(EstiloModerno.criarLabel("NCM"));
        pnlFiscal.add(EstiloModerno.criarLabel("CEST"));
        pnlFiscal.add(EstiloModerno.criarLabel("CSOSN"), "wrap");
        
        txtNCM = EstiloModerno.criarInput();
        txtCEST = EstiloModerno.criarInput();
        txtCSOSN = EstiloModerno.criarInput();
        
        pnlFiscal.add(txtNCM, "growx");
        pnlFiscal.add(txtCEST, "growx");
        pnlFiscal.add(txtCSOSN, "growx");
        // pnlPrincipal.add(pnlFiscal, "growx"); // Ocultado módulo fiscal do cadastro de produtos

        JPanel stockPanel = new JPanel(new MigLayout("insets 0, fillx", "[]10[grow]10[]6[80!]", "[]"));
        stockPanel.setOpaque(false);

        chkControlarEstoque = new JCheckBox("Controlar Estoque?");
        chkControlarEstoque.setOpaque(false);
        stockPanel.add(chkControlarEstoque);

        txtEstoque = EstiloModerno.criarInput();
        txtEstoque.setText("-");
        txtEstoque.setEnabled(false);
        stockPanel.add(txtEstoque, "growx");

        stockPanel.add(EstiloModerno.criarLabel("Mínimo:"));
        txtEstoqueMinimo = EstiloModerno.criarInput();
        txtEstoqueMinimo.setText("0");
        txtEstoqueMinimo.setEnabled(false);
        stockPanel.add(txtEstoqueMinimo, "growx");

        pnlPrincipal.add(EstiloModerno.criarLabel("Estoque Disponível e Alerta Mínimo"));
        pnlPrincipal.add(stockPanel, "growx");

        // Logic for Checkbox
        chkControlarEstoque.addActionListener(e -> {
            if (chkControlarEstoque.isSelected()) {
                txtEstoque.setEnabled(true);
                txtEstoqueMinimo.setEnabled(true);
                if ("-".equals(txtEstoque.getText().trim())) txtEstoque.setText("0");
                txtEstoque.requestFocus();
            } else {
                txtEstoque.setEnabled(false);
                txtEstoqueMinimo.setEnabled(false);
                txtEstoque.setText("-");
                txtEstoqueMinimo.setText("0");
            }
        });

        // Botões
        JPanel btnPanel = new JPanel(new MigLayout("insets 0, fillx", "[grow]10[grow]", "[]"));
        btnPanel.setOpaque(false);

        JButton btnVoltar = EstiloModerno.criarBotaoSecundario("Cancelar", null);
        btnVoltar.addActionListener(e -> dispose());

        btnSalvar = EstiloModerno.criarBotaoPrincipal(atualizar ? "Salvar Alterações" : "Cadastrar Produto",
                null);
        btnSalvar.addActionListener(e -> salvarProduto());

        btnPanel.add(btnVoltar, "growx");
        btnPanel.add(btnSalvar, "growx");

        pnlPrincipal.add(btnPanel, "growx, pushy, bottom");

        add(pnlPrincipal);
    }

    private void carregarDados(int id) {
        vprodutos produto = new fprodutos().getProduto(id);
        if (produto != null) {
            txtId.setText(String.valueOf(id));
            txtCodigoBarras.setText(produto.getCodigoBarras() != null ? produto.getCodigoBarras() : "");
            txtDescricao.setText(produto.getDescricao() != null ? produto.getDescricao() : "");
            txtValor.setText(String.valueOf(produto.getValor()));
            txtCusto.setText(String.format("%.2f", produto.getPrecoCusto()).replace(".", ","));
            txtEstoque.setText(produto.getEstoque() != null ? produto.getEstoque() : "-");
            txtEstoqueMinimo.setText(String.valueOf(produto.getEstoqueMinimo()));
            txtCategoria.setText(produto.getCategoria() != null ? produto.getCategoria() : "Diversos");
            txtImagem.setText(produto.getImagem() != null ? produto.getImagem() : "");
            txtDetalhes.setText(produto.getDetalhes() != null ? produto.getDetalhes() : "");
            txtNCM.setText(produto.getNcm() != null ? produto.getNcm() : "");
            txtCEST.setText(produto.getCest() != null ? produto.getCest() : "");
            txtCSOSN.setText(produto.getCsosn() != null ? produto.getCsosn() : "");

            if (produto.getEstoque() != null && !produto.getEstoque().equals("-")) {
                chkControlarEstoque.setSelected(true);
                txtEstoque.setEnabled(true);
                txtEstoqueMinimo.setEnabled(true);
            } else {
                chkControlarEstoque.setSelected(false);
                txtEstoque.setEnabled(false);
                txtEstoqueMinimo.setEnabled(false);
            }

            txtId.setEditable(false);
            txtId.putClientProperty("FlatLaf.style", "background: #F3F4F6"); // Disabled look

            atualizar = true;
            setTitle("Editar Produto");
            if (btnSalvar != null) {
                btnSalvar.setText("Salvar Alterações");
            }
        }
    }

    private void salvarProduto() {
        // Lógica de salvamento idêntica à original, mas num corpo bonito
        int idProduto = 0;
        String descricao = txtDescricao.getText();
        float valor = 0;
        float precoCusto = 0;
        int estoqueMinimo = 0;
        String codigoBarras = txtCodigoBarras.getText() != null ? txtCodigoBarras.getText().trim() : "";
        String estoque = txtEstoque.getText();
        String categoria = txtCategoria.getText();
        String imagem = txtImagem.getText();
        String detalhes = txtDetalhes.getText();
        String ncm = txtNCM.getText();
        String cest = txtCEST.getText();
        String csosn = txtCSOSN.getText();

        if (descricao.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Descrição obrigatória");
            return;
        }

        try {
            idProduto = Integer.parseInt(txtId.getText().trim());
            valor = Float.parseFloat(txtValor.getText().replace(",", ".").trim());
            String custoStr = txtCusto.getText().replace(",", ".").trim();
            if (!custoStr.isEmpty()) precoCusto = Float.parseFloat(custoStr);
            if (chkControlarEstoque.isSelected() && !txtEstoqueMinimo.getText().trim().isEmpty()) {
                estoqueMinimo = Integer.parseInt(txtEstoqueMinimo.getText().trim());
            }
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Verifique os campos numéricos (ID, Valor, Custo e Estoque Mínimo).");
            return;
        }

        fprodutos dao = new fprodutos();
        if (!atualizar && dao.verExiste(idProduto)) {
            if (JOptionPane.showConfirmDialog(this, "ID já existe. Sobrescrever?", "Atenção",
                    JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
                return;
            }
        }

        Date dataAtual = new Date();
        java.sql.Timestamp data = new java.sql.Timestamp(dataAtual.getTime());
        dao.exclusao(idProduto); // Remove anterior (logica legado)

        vprodutos novo = new vprodutos(idProduto, descricao, valor, estoque, data, categoria, imagem, detalhes);
        novo.setNcm(ncm);
        novo.setCest(cest);
        novo.setCsosn(csosn);
        novo.setCodigoBarras(codigoBarras);
        novo.setPrecoCusto(precoCusto);
        novo.setEstoqueMinimo(estoqueMinimo);
        if (dao.insercao(novo)) {
            JOptionPane.showMessageDialog(this, "Salvo com sucesso!");
            dispose();
            // Notifica pai se for ProdutoModerno
            Window parent = getOwner();
            if (parent instanceof ProdutoModerno) {
                ((ProdutoModerno) parent).atualizarTela();
            }
        }
    }
    private void selecionarFazerUpload() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Selecionar Foto do Produto");
        fileChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Imagens", "jpg", "jpeg", "png", "webp", "jfif"));

        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            
            // Define a URL base automaticamente ou usa o padrão
            String siteUrl = "https://motelinteligente.com/";
            
            final String finalUrl = siteUrl + "api/upload_foto.php";
            
            // Mostra loading
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));

            new Thread(() -> {
                try {
                    String response = uploadImage(finalUrl, selectedFile);
                    JSONObject json = new JSONObject(response);
                    
                    SwingUtilities.invokeLater(() -> {
                        setCursor(Cursor.getDefaultCursor());
                        if (json.optBoolean("success")) {
                            String url = json.getString("url");
                            txtImagem.setText(url);
                            JOptionPane.showMessageDialog(this, "Foto enviada e compartilhada com sucesso!");
                        } else {
                            String errorMsg = json.optString("message", "Erro desconhecido no servidor.");
                            JOptionPane.showMessageDialog(this, "Erro no upload:\n" + errorMsg, "Houve um Problema", JOptionPane.ERROR_MESSAGE);
                        }
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        setCursor(Cursor.getDefaultCursor());
                        JOptionPane.showMessageDialog(this, "Erro técnico na conexão:\n" + ex.getMessage());
                    });
                }
            }).start();
        }
    }

    private String uploadImage(String targetURL, File file) throws Exception {
        String boundary = "---" + System.currentTimeMillis() + "---";
        URL url = new URL(targetURL);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("X-Api-Key", "MotelInteligente_Secret_Key_2024");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        try (OutputStream out = conn.getOutputStream();
             PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, "UTF-8"), true)) {
            
            writer.println("--" + boundary);
            writer.println("Content-Disposition: form-data; name=\"foto\"; filename=\"" + file.getName() + "\"");
            writer.println("Content-Type: image/jpeg");
            writer.println();
            writer.flush();

            Files.copy(file.toPath(), out);
            out.flush();
            
            writer.println();
            writer.println("--" + boundary + "--");
        }

        StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) response.append(line);
        }
        return response.toString();
    }

    private void abrirGaleria() {
        JanelaGaleria galeria = new JanelaGaleria(this);
        galeria.setVisible(true);
        
        String selecionada = galeria.getUrlSelecionada();
        if (selecionada != null) {
            txtImagem.setText(selecionada);
        }
    }

    // Método auxiliar para a JanelaGaleria chamar
    public String executarUploadDireto(File selectedFile) throws Exception {
        String siteUrl = "https://motelinteligente.com/";
        String finalUrl = siteUrl + "api/upload_foto.php";
        return uploadImage(finalUrl, selectedFile);
    }
}
