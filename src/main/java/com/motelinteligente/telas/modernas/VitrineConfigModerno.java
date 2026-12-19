package com.motelinteligente.telas.modernas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.CarregarVariaveis;
import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.fazconexao;
import net.miginfocom.swing.MigLayout;
import org.json.JSONArray;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tela nativa para configurar a Vitrine Online & Reservas Próprias diretamente no banco remoto
 * (Identidade, Pagamento PIX / Webhook e Categorias/Descrições), com atalhos diretos para abrir
 * a vitrine pública e gerenciar a galeria de fotos no servidor web.
 */
public class VitrineConfigModerno extends JFrame {

    private static final String COMBO_STYLE = "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6";
    private static final Locale LOCALE_BR = new Locale("pt", "BR");

    private final String filial;
    private final String linkPublico;
    private String mpTokenAtual = "";

    // Aba 1: Identidade & PIX
    private JTextField txtNome;
    private JTextField txtSlogan;
    private JTextField txtWhats;
    private JTextField txtEndereco;
    private JTextField txtMaps;
    private JTextField txtCor;
    private JButton btnCorPreview;
    private JSpinner spnTempo;
    private JCheckBox chkAtivas;

    private JComboBox<Opcao> comboGateway;
    private JComboBox<Opcao> comboModoPix;
    private JTextField txtSinal;
    private JLabel lblSinal;
    private JPasswordField txtMpToken;
    private JTextField txtWebhookSecret;
    private JTextField txtWebhookUrl;
    private JButton btnSalvarGeral;

    // Aba 2: Categorias
    private DefaultListModel<CategoriaItem> modeloCategorias;
    private JList<CategoriaItem> listaCategorias;
    private JTextField txtCatTitulo;
    private JSpinner spnCatOrdem;
    private JCheckBox chkCatVisivel;
    private JTextArea txtCatDesc;
    private JTextField txtCatComod;
    private JLabel lblCatFotos;
    private JButton btnSalvarCat;

    private JLabel lblStatus;

    public VitrineConfigModerno() {
        String f = CarregarVariaveis.getFilial();
        this.filial = (f != null && !f.trim().isEmpty()) ? f.trim().toLowerCase(Locale.ROOT) : "toledo";
        this.linkPublico = "https://motelinteligente.com/vitrine.php?filial=" + urlEncode(filial);

        setTitle("Configurar Vitrine Online • " + filial.toUpperCase(Locale.ROOT));
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(940, 680);
        setMinimumSize(new Dimension(840, 600));
        setLocationRelativeTo(null);
        EstiloModerno.aplicarEstiloFrame(this);

        JPanel raiz = new JPanel(new MigLayout("fill, insets 18 20 16 20", "[grow]", "[]12[grow]8[]"));
        raiz.setBackground(EstiloModerno.BG_BACKGROUND);

        // Cabeçalho + Atalhos
        JPanel header = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]2[]"));
        header.setOpaque(false);

        JLabel lblTit = EstiloModerno.criarTitulo("Vitrine Online & Reservas Próprias");
        JLabel lblSub = new JLabel("Edita direto no banco remoto da filial " + filial.toUpperCase(Locale.ROOT) + " • Fotos são enviadas pelo botão Galeria no Site");
        lblSub.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblSub.putClientProperty(FlatClientProperties.STYLE, "font: 13");

        JPanel pnlAtalhos = new JPanel(new MigLayout("insets 0", "[]6[]6[]6[]", "[]"));
        pnlAtalhos.setOpaque(false);

        JButton btnCopiarLink = EstiloModerno.criarBotaoSecundario("Copiar Link", null);
        btnCopiarLink.addActionListener(e -> copiarParaClipboard(linkPublico, "Link público da vitrine copiado!"));

        JButton btnAbrirVitrine = EstiloModerno.criarBotaoPrincipal("Abrir Vitrine", null);
        btnAbrirVitrine.addActionListener(e -> abrirNavegador(linkPublico));

        JButton btnFotosSite = EstiloModerno.criarBotaoSecundario("Fotos no Site", null);
        btnFotosSite.addActionListener(e -> abrirNavegador("https://motelinteligente.com/VitrineConfig.php"));

        JButton btnRecarregar = EstiloModerno.criarBotaoSecundario("Atualizar", null);
        btnRecarregar.addActionListener(e -> carregarTudoRemoto());

        pnlAtalhos.add(btnCopiarLink, "h 34!");
        pnlAtalhos.add(btnFotosSite, "h 34!");
        pnlAtalhos.add(btnAbrirVitrine, "h 34!");
        pnlAtalhos.add(btnRecarregar, "h 34!");

        header.add(lblTit);
        header.add(pnlAtalhos, "spany 2, aligny center, wrap");
        header.add(lblSub, "growx");
        raiz.add(header, "growx, wrap");

        // Abas
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(new Font("Segoe UI", Font.BOLD, 13));
        tabs.addTab("Identidade & PIX / Webhook", criarAbaGeral());
        tabs.addTab("Categorias & Textos das Suítes", criarAbaCategorias());
        raiz.add(tabs, "grow, wrap");

        // Barra de status
        JPanel rodape = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]"));
        rodape.setOpaque(false);
        lblStatus = new JLabel("Conectando ao servidor remoto...");
        lblStatus.setForeground(EstiloModerno.TEXT_SECONDARY);
        lblStatus.putClientProperty(FlatClientProperties.STYLE, "font: 12");

        JButton btnDatas = EstiloModerno.criarBotaoSecundario("Abrir Datas Especiais", null);
        btnDatas.addActionListener(e -> new DatasEspeciaisModerno().setVisible(true));

        rodape.add(lblStatus, "growx");
        rodape.add(btnDatas, "h 34!");
        raiz.add(rodape, "growx");

        setContentPane(raiz);

        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        carregarTudoRemoto();
    }

    private JComponent criarAbaGeral() {
        JPanel container = new JPanel(new MigLayout("fillx, insets 14 14 14 14", "[grow]", "[]14[]14[]"));
        container.setBackground(EstiloModerno.BG_BACKGROUND);

        // Card Identidade
        JPanel cardId = EstiloModerno.criarCard();
        cardId.setLayout(new MigLayout("fillx, insets 16 18 16 18", "[grow, sg a]12[grow, sg a]12[grow, sg a]", "[]"));

        JLabel titId = new JLabel("Identidade da Vitrine Pública");
        titId.putClientProperty(FlatClientProperties.STYLE, "font: bold 14");
        cardId.add(titId, "span 3, wrap 10");

        cardId.add(EstiloModerno.criarLabel("Nome do Motel na Vitrine"), "");
        cardId.add(EstiloModerno.criarLabel("Slogan / Frase de Destaque"), "span 2, wrap 4");

        txtNome = EstiloModerno.criarInput();
        txtSlogan = EstiloModerno.criarInput();
        cardId.add(txtNome, "growx, h 36!");
        cardId.add(txtSlogan, "span 2, growx, h 36!, wrap 10");

        cardId.add(EstiloModerno.criarLabel("WhatsApp (com DDD)"), "");
        cardId.add(EstiloModerno.criarLabel("Endereço"), "");
        cardId.add(EstiloModerno.criarLabel("Link Google Maps"), "wrap 4");

        txtWhats = EstiloModerno.criarInput();
        txtWhats.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Ex: 64999998888");
        txtEndereco = EstiloModerno.criarInput();
        txtMaps = EstiloModerno.criarInput();
        txtMaps.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "https://maps.google.com/...");
        cardId.add(txtWhats, "growx, h 36!");
        cardId.add(txtEndereco, "growx, h 36!");
        cardId.add(txtMaps, "growx, h 36!, wrap 10");

        cardId.add(EstiloModerno.criarLabel("Cor Destaque (#Hex)"), "");
        cardId.add(EstiloModerno.criarLabel("Segurar Reserva (minutos)"), "");
        cardId.add(new JLabel(""), "wrap 4");

        JPanel pnlCor = new JPanel(new MigLayout("insets 0, fillx", "[grow]6[38!]", "[]"));
        pnlCor.setOpaque(false);
        txtCor = EstiloModerno.criarInput();
        txtCor.setText("#e11d48");
        btnCorPreview = new JButton("");
        btnCorPreview.setBackground(Color.decode("#e11d48"));
        btnCorPreview.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnCorPreview.setToolTipText("Escolher cor");
        btnCorPreview.addActionListener(e -> escolherCor());
        pnlCor.add(txtCor, "growx, h 36!");
        pnlCor.add(btnCorPreview, "h 36!, w 38!");
        cardId.add(pnlCor, "growx");

        spnTempo = new JSpinner(new SpinnerNumberModel(30, 10, 120, 5));
        cardId.add(spnTempo, "growx, h 36!");

        chkAtivas = new JCheckBox("Reservas Online Ativas", true);
        chkAtivas.setOpaque(false);
        chkAtivas.setFont(new Font("Segoe UI", Font.BOLD, 13));
        cardId.add(chkAtivas, "aligny center");

        container.add(cardId, "growx, wrap");

        // Card PIX & Webhook
        JPanel cardPix = EstiloModerno.criarCard();
        cardPix.setLayout(new MigLayout("fillx, insets 16 18 16 18", "[grow, sg b]12[grow, sg b]12[grow, sg b]", "[]"));

        JLabel titPix = new JLabel("Pagamento PIX Obrigatório & Webhook (Mercado Pago)");
        titPix.putClientProperty(FlatClientProperties.STYLE, "font: bold 14");
        cardPix.add(titPix, "span 3, wrap 10");

        cardPix.add(EstiloModerno.criarLabel("Gateway PIX"), "");
        cardPix.add(EstiloModerno.criarLabel("Valor Cobrado no PIX"), "");
        lblSinal = EstiloModerno.criarLabel("Valor do Sinal (R$ ou %)");
        cardPix.add(lblSinal, "wrap 4");

        comboGateway = new JComboBox<>(new Opcao[]{
                new Opcao("nenhum", "Desativado (somente WhatsApp)"),
                new Opcao("mercadopago", "Mercado Pago (PIX Automático)")
        });
        comboGateway.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboGateway.addActionListener(e -> atualizarCamposPix());
        cardPix.add(comboGateway, "growx, h 36!");

        comboModoPix = new JComboBox<>(new Opcao[]{
                new Opcao("integral", "Valor integral do período (100%)"),
                new Opcao("sinal_fixo", "Sinal fixo (R$)"),
                new Opcao("sinal_percentual", "Sinal percentual (%)")
        });
        comboModoPix.putClientProperty(FlatClientProperties.STYLE, COMBO_STYLE);
        comboModoPix.addActionListener(e -> atualizarCamposPix());
        cardPix.add(comboModoPix, "growx, h 36!");

        txtSinal = EstiloModerno.criarInput();
        txtSinal.setText("0,00");
        cardPix.add(txtSinal, "growx, h 36!, wrap 10");

        cardPix.add(EstiloModerno.criarLabel("Access Token Mercado Pago (APP_USR-...)"), "span 2");
        cardPix.add(EstiloModerno.criarLabel("Chave Secreta do Webhook"), "wrap 4");

        txtMpToken = new JPasswordField();
        txtMpToken.putClientProperty(FlatClientProperties.STYLE,
                "arc: 8; borderColor: #D1D5DB; focusWidth: 2; focusColor: #3B82F6; margin: 6,10,6,10");
        txtMpToken.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "APP_USR-...");
        cardPix.add(txtMpToken, "span 2, growx, h 36!");

        txtWebhookSecret = EstiloModerno.criarInput();
        txtWebhookSecret.setFont(new Font("Consolas", Font.PLAIN, 12));
        cardPix.add(txtWebhookSecret, "growx, h 36!, wrap 10");

        cardPix.add(EstiloModerno.criarLabel("URL do Webhook (para cadastrar no painel Mercado Pago)"), "span 3, wrap 4");
        JPanel pnlWh = new JPanel(new MigLayout("insets 0, fillx", "[grow]8[]", "[]"));
        pnlWh.setOpaque(false);
        txtWebhookUrl = EstiloModerno.criarInput();
        txtWebhookUrl.setEditable(false);
        txtWebhookUrl.setFont(new Font("Consolas", Font.PLAIN, 12));
        JButton btnCopiarWh = EstiloModerno.criarBotaoSecundario("Copiar URL", null);
        btnCopiarWh.addActionListener(e -> copiarParaClipboard(txtWebhookUrl.getText(), "URL do Webhook copiada!"));
        pnlWh.add(txtWebhookUrl, "growx, h 36!");
        pnlWh.add(btnCopiarWh, "h 36!");
        cardPix.add(pnlWh, "span 3, growx");

        container.add(cardPix, "growx, wrap");

        // Botão Salvar Geral
        JPanel pnlSalvar = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]"));
        pnlSalvar.setOpaque(false);
        btnSalvarGeral = EstiloModerno.criarBotaoPrincipal("Salvar Identidade e PIX no Remoto", null);
        btnSalvarGeral.addActionListener(e -> salvarConfigGeralRemoto());
        pnlSalvar.add(new JLabel(), "growx");
        pnlSalvar.add(btnSalvarGeral, "h 40!, w 280!");
        container.add(pnlSalvar, "growx");

        JScrollPane scroll = new JScrollPane(container);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    private JComponent criarAbaCategorias() {
        JPanel painel = new JPanel(new MigLayout("fill, insets 14 14 14 14", "[250!]14[grow]", "[grow]"));
        painel.setBackground(EstiloModerno.BG_BACKGROUND);

        // Lista à esquerda
        JPanel cardLista = EstiloModerno.criarCard();
        cardLista.setLayout(new MigLayout("fill, insets 12", "[grow]", "[]8[grow]"));
        JLabel lblCat = new JLabel("Categorias de Suítes");
        lblCat.putClientProperty(FlatClientProperties.STYLE, "font: bold 14");
        cardLista.add(lblCat, "wrap");

        modeloCategorias = new DefaultListModel<>();
        listaCategorias = new JList<>(modeloCategorias);
        listaCategorias.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        listaCategorias.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        listaCategorias.setFixedCellHeight(34);
        listaCategorias.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                preencherEditorCategoria(listaCategorias.getSelectedValue());
            }
        });
        cardLista.add(new JScrollPane(listaCategorias), "grow");
        painel.add(cardLista, "grow");

        // Editor à direita
        JPanel cardEdit = EstiloModerno.criarCard();
        cardEdit.setLayout(new MigLayout("fillx, insets 16 18 16 18", "[grow]12[110!]12[]", "[]"));

        JLabel lblEd = new JLabel("Detalhes da Categoria na Vitrine");
        lblEd.putClientProperty(FlatClientProperties.STYLE, "font: bold 14");
        cardEdit.add(lblEd, "span 3, wrap 12");

        cardEdit.add(EstiloModerno.criarLabel("Título de Exibição na Vitrine"), "");
        cardEdit.add(EstiloModerno.criarLabel("Ordem"), "");
        cardEdit.add(new JLabel(""), "wrap 4");

        txtCatTitulo = EstiloModerno.criarInput();
        cardEdit.add(txtCatTitulo, "growx, h 36!");

        spnCatOrdem = new JSpinner(new SpinnerNumberModel(1, 0, 999, 1));
        cardEdit.add(spnCatOrdem, "growx, h 36!");

        chkCatVisivel = new JCheckBox("Visível na Vitrine", true);
        chkCatVisivel.setOpaque(false);
        chkCatVisivel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        cardEdit.add(chkCatVisivel, "aligny center, wrap 12");

        cardEdit.add(EstiloModerno.criarLabel("Descrição Comercial"), "span 3, wrap 4");
        txtCatDesc = new JTextArea(4, 30);
        txtCatDesc.setLineWrap(true);
        txtCatDesc.setWrapStyleWord(true);
        txtCatDesc.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        txtCatDesc.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        JScrollPane scDesc = new JScrollPane(txtCatDesc);
        scDesc.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderColor: #D1D5DB");
        cardEdit.add(scDesc, "span 3, growx, h 96!, wrap 12");

        cardEdit.add(EstiloModerno.criarLabel("Itens / Comodidades (separados por vírgula)"), "span 3, wrap 4");
        txtCatComod = EstiloModerno.criarInput();
        txtCatComod.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Garagem Privativa, Hidro, Ar-Condicionado, Wi-Fi, Smart TV");
        cardEdit.add(txtCatComod, "span 3, growx, h 36!, wrap 14");

        // Galeria info + botão fotos no site
        JPanel pnlFotos = new JPanel(new MigLayout("insets 10 12 10 12, fillx", "[grow][]", "[]"));
        pnlFotos.setBackground(new Color(248, 250, 252));
        pnlFotos.putClientProperty(FlatClientProperties.STYLE, "arc: 10; border: 1,1,1,1,#E2E8F0");
        lblCatFotos = new JLabel("Selecione uma categoria ao lado.");
        lblCatFotos.setForeground(EstiloModerno.TEXT_SECONDARY);
        JButton btnUploadFotos = EstiloModerno.criarBotaoSecundario("Gerenciar Fotos no Site", null);
        btnUploadFotos.addActionListener(e -> abrirNavegador("https://motelinteligente.com/VitrineConfig.php"));
        pnlFotos.add(lblCatFotos, "growx");
        pnlFotos.add(btnUploadFotos, "h 34!");
        cardEdit.add(pnlFotos, "span 3, growx, wrap 16");

        btnSalvarCat = EstiloModerno.criarBotaoPrincipal("Salvar Categoria no Remoto", null);
        btnSalvarCat.addActionListener(e -> salvarCategoriaRemoto());
        cardEdit.add(btnSalvarCat, "span 3, align right, h 40!, w 240!");

        painel.add(cardEdit, "grow");
        return painel;
    }

    private void escolherCor() {
        Color atual = Color.decode("#e11d48");
        try {
            atual = Color.decode(txtCor.getText().trim());
        } catch (Exception ignored) {
        }
        Color escolhida = JColorChooser.showDialog(this, "Escolher Cor Destaque da Vitrine", atual);
        if (escolhida != null) {
            String hex = String.format("#%02x%02x%02x", escolhida.getRed(), escolhida.getGreen(), escolhida.getBlue());
            txtCor.setText(hex);
            btnCorPreview.setBackground(escolhida);
        }
    }

    private void atualizarCamposPix() {
        Opcao gw = (Opcao) comboGateway.getSelectedItem();
        Opcao modo = (Opcao) comboModoPix.getSelectedItem();
        boolean mpAtivo = gw != null && "mercadopago".equals(gw.valor);
        boolean temSinal = mpAtivo && modo != null && !"integral".equals(modo.valor);

        txtSinal.setEnabled(temSinal);
        lblSinal.setText(modo != null && "sinal_percentual".equals(modo.valor)
                ? "Percentual do Sinal (%)" : "Valor do Sinal Fixo (R$)");
        txtMpToken.setEnabled(mpAtivo);
        txtWebhookSecret.setEnabled(mpAtivo);
        atualizarWebhookUrl();
    }

    private void atualizarWebhookUrl() {
        String secret = txtWebhookSecret.getText().trim();
        txtWebhookUrl.setText("https://motelinteligente.com/api/webhook_vitrine.php?filial="
                + urlEncode(filial) + "&gateway=mercadopago&secret=" + urlEncode(secret));
    }

    private void garantirTabelasVitrineRemoto(Connection rem) {
        try (Statement st = rem.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS vitrine_config (" +
                    "id INT NOT NULL PRIMARY KEY DEFAULT 1," +
                    "nome_exibicao VARCHAR(120) DEFAULT NULL," +
                    "slogan VARCHAR(220) DEFAULT 'Conforto, discrição e privacidade 24 horas'," +
                    "whatsapp VARCHAR(30) DEFAULT ''," +
                    "endereco VARCHAR(255) DEFAULT ''," +
                    "maps_url VARCHAR(400) DEFAULT ''," +
                    "capa_url VARCHAR(400) DEFAULT ''," +
                    "cor_destaque VARCHAR(20) DEFAULT '#e11d48'," +
                    "tempo_reserva_min INT DEFAULT 30," +
                    "reservas_ativas TINYINT(1) DEFAULT 1," +
                    "pix_gateway VARCHAR(30) DEFAULT 'nenhum'," +
                    "pix_modo_cobranca VARCHAR(25) DEFAULT 'integral'," +
                    "pix_valor_sinal DECIMAL(10,2) DEFAULT 0.00," +
                    "mp_access_token VARCHAR(255) DEFAULT ''," +
                    "webhook_secret VARCHAR(80) DEFAULT ''" +
                    ") ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS vitrine_categorias (" +
                    "tipoquarto VARCHAR(80) NOT NULL PRIMARY KEY," +
                    "titulo_exibicao VARCHAR(120) DEFAULT NULL," +
                    "descricao TEXT DEFAULT NULL," +
                    "comodidades TEXT DEFAULT NULL," +
                    "fotos_json TEXT DEFAULT NULL," +
                    "ordem INT DEFAULT 0," +
                    "visivel TINYINT(1) DEFAULT 1" +
                    ") ENGINE=InnoDB");
        } catch (Exception ignored) {
        }
    }

    private void carregarTudoRemoto() {
        lblStatus.setText("Carregando configurações da vitrine no servidor remoto...");

        new SwingWorker<DadosVitrine, Void>() {
            private Exception erro;

            @Override
            protected DadosVitrine doInBackground() {
                DadosVitrine d = new DadosVitrine();
                // 1. Lê categorias reais de quartos do banco local
                Map<String, Integer> qtdPorTipo = new LinkedHashMap<>();
                try (Connection loc = new fazconexao().conectar()) {
                    if (loc != null) {
                        try (PreparedStatement ps = loc.prepareStatement(
                                "SELECT COALESCE(NULLIF(TRIM(tipoquarto), ''), 'Padrão') AS tipo, COUNT(*) AS qtd " +
                                        "FROM quartos GROUP BY tipo ORDER BY MIN(valorquarto) ASC");
                             ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                qtdPorTipo.put(rs.getString("tipo"), rs.getInt("qtd"));
                            }
                        }
                    }
                } catch (Exception ignored) {
                }

                // 2. Lê vitrine_config e vitrine_categorias do banco REMOTO
                try (Connection rem = ConexaoRemota.getConnection()) {
                    if (rem == null) {
                        throw new IllegalStateException("Conexão remota indisponível.");
                    }
                    garantirTabelasVitrineRemoto(rem);

                    try (PreparedStatement ps = rem.prepareStatement("SELECT * FROM vitrine_config WHERE id = 1 LIMIT 1");
                         ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            d.nome = nvl(rs.getString("nome_exibicao"), "Motel " + capitalize(filial));
                            d.slogan = nvl(rs.getString("slogan"), "Conforto, discrição e privacidade 24 horas");
                            d.whatsapp = nvl(rs.getString("whatsapp"), "");
                            d.endereco = nvl(rs.getString("endereco"), "");
                            d.mapsUrl = nvl(rs.getString("maps_url"), "");
                            d.corDestaque = nvl(rs.getString("cor_destaque"), "#e11d48");
                            d.tempoReservaMin = Math.max(10, rs.getInt("tempo_reserva_min"));
                            d.reservasAtivas = rs.getInt("reservas_ativas") == 1;
                            d.pixGateway = nvl(rs.getString("pix_gateway"), "nenhum");
                            d.pixModo = nvl(rs.getString("pix_modo_cobranca"), "integral");
                            d.pixSinal = rs.getDouble("pix_valor_sinal");
                            d.mpToken = nvl(rs.getString("mp_access_token"), "");
                            d.webhookSecret = nvl(rs.getString("webhook_secret"), "");
                        } else {
                            d.nome = "Motel " + capitalize(filial);
                        }
                    }

                    if (d.webhookSecret == null || d.webhookSecret.isEmpty()) {
                        d.webhookSecret = gerarSecretHex();
                    }

                    // Se banco local estava vazio, tenta ler categorias do remoto também
                    if (qtdPorTipo.isEmpty()) {
                        try (PreparedStatement ps = rem.prepareStatement(
                                "SELECT COALESCE(NULLIF(TRIM(tipoquarto), ''), 'Padrão') AS tipo, COUNT(*) AS qtd " +
                                        "FROM quartos GROUP BY tipo ORDER BY MIN(valorquarto) ASC");
                             ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                qtdPorTipo.put(rs.getString("tipo"), rs.getInt("qtd"));
                            }
                        } catch (Exception ignored) {
                        }
                    }

                    Map<String, CategoriaItem> metaRemoto = new LinkedHashMap<>();
                    try (PreparedStatement ps = rem.prepareStatement("SELECT * FROM vitrine_categorias");
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String tipo = nvl(rs.getString("tipoquarto"), "");
                            int qtdFotos = 0;
                            String fj = rs.getString("fotos_json");
                            if (fj != null && !fj.trim().isEmpty()) {
                                try {
                                    qtdFotos = new JSONArray(fj).length();
                                } catch (Exception ignored) {
                                }
                            }
                            metaRemoto.put(tipo.toLowerCase(Locale.ROOT), new CategoriaItem(
                                    tipo,
                                    0,
                                    nvl(rs.getString("titulo_exibicao"), "Suíte " + capitalize(tipo)),
                                    nvl(rs.getString("descricao"), ""),
                                    nvl(rs.getString("comodidades"), "Garagem Privativa, Ar-Condicionado, Wi-Fi Grátis, Smart TV"),
                                    rs.getInt("ordem"),
                                    rs.getInt("visivel") == 1,
                                    qtdFotos
                            ));
                        }
                    }

                    int ord = 1;
                    for (Map.Entry<String, Integer> e : qtdPorTipo.entrySet()) {
                        String tipo = e.getKey();
                        int qtd = e.getValue();
                        CategoriaItem m = metaRemoto.get(tipo.toLowerCase(Locale.ROOT));
                        if (m != null) {
                            d.categorias.add(new CategoriaItem(tipo, qtd, m.titulo, m.descricao, m.comodidades, m.ordem, m.visivel, m.qtdFotos));
                        } else {
                            d.categorias.add(new CategoriaItem(tipo, qtd, "Suíte " + capitalize(tipo), "",
                                    "Garagem Privativa, Ar-Condicionado, Wi-Fi Grátis, Smart TV", ord, true, 0));
                        }
                        ord++;
                    }
                } catch (Exception e) {
                    this.erro = e;
                    return null;
                }
                return d;
            }

            @Override
            protected void done() {
                if (erro != null) {
                    lblStatus.setText("Erro ao conectar no servidor remoto.");
                    EstiloModerno.mensagemErro(VitrineConfigModerno.this, "Conexão Remota",
                            "Não foi possível carregar as configurações da vitrine:<br>" + erro.getMessage());
                    return;
                }
                try {
                    DadosVitrine d = get();
                    if (d == null) return;
                    txtNome.setText(d.nome);
                    txtSlogan.setText(d.slogan);
                    txtWhats.setText(d.whatsapp);
                    txtEndereco.setText(d.endereco);
                    txtMaps.setText(d.mapsUrl);
                    txtCor.setText(d.corDestaque);
                    try {
                        btnCorPreview.setBackground(Color.decode(d.corDestaque));
                    } catch (Exception ignored) {
                    }
                    spnTempo.setValue(Math.max(10, Math.min(120, d.tempoReservaMin)));
                    chkAtivas.setSelected(d.reservasAtivas);

                    selecionarOpcao(comboGateway, "mercadopago".equals(d.pixGateway) ? "mercadopago" : "nenhum");
                    selecionarOpcao(comboModoPix, d.pixModo);
                    txtSinal.setText(String.format(LOCALE_BR, "%.2f", d.pixSinal));
                    mpTokenAtual = d.mpToken;
                    txtMpToken.setText(d.mpToken.isEmpty() ? "" : "********");
                    txtWebhookSecret.setText(d.webhookSecret);
                    atualizarCamposPix();

                    int selAnt = listaCategorias.getSelectedIndex();
                    modeloCategorias.clear();
                    for (CategoriaItem ci : d.categorias) {
                        modeloCategorias.addElement(ci);
                    }
                    if (!modeloCategorias.isEmpty()) {
                        listaCategorias.setSelectedIndex(selAnt >= 0 && selAnt < modeloCategorias.size() ? selAnt : 0);
                    }
                    lblStatus.setText("Conectado ao banco remoto • " + d.categorias.size() + " categoria(s) carregada(s)");
                } catch (Exception ignored) {
                }
            }
        }.execute();
    }

    private void preencherEditorCategoria(CategoriaItem c) {
        if (c == null) return;
        txtCatTitulo.setText(c.titulo);
        spnCatOrdem.setValue(c.ordem);
        chkCatVisivel.setSelected(c.visivel);
        txtCatDesc.setText(c.descricao);
        txtCatComod.setText(c.comodidades);
        lblCatFotos.setText(c.qtdFotos > 0
                ? "Esta categoria possui " + c.qtdFotos + " foto(s) publicada(s) na vitrine."
                : "Nenhuma foto enviada ainda — clique em 'Gerenciar Fotos no Site' para subir.");
    }

    private void salvarConfigGeralRemoto() {
        String nome = txtNome.getText().trim();
        String slogan = txtSlogan.getText().trim();
        String whats = txtWhats.getText().trim();
        String end = txtEndereco.getText().trim();
        String maps = txtMaps.getText().trim();
        String cor = txtCor.getText().trim().isEmpty() ? "#e11d48" : txtCor.getText().trim();
        int tempo = (Integer) spnTempo.getValue();
        int ativas = chkAtivas.isSelected() ? 1 : 0;

        String gw = ((Opcao) comboGateway.getSelectedItem()).valor;
        String modo = ((Opcao) comboModoPix.getSelectedItem()).valor;
        double sinal = 0.0;
        try {
            String s = txtSinal.getText().replace("R$", "").replace("%", "").replace(" ", "").trim();
            if (!s.isEmpty()) {
                if (s.contains(",") && s.contains(".")) s = s.replace(".", "").replace(",", ".");
                else s = s.replace(",", ".");
                sinal = Double.parseDouble(s);
            }
        } catch (Exception ex) {
            EstiloModerno.mensagemAviso(this, "Valor do Sinal Inválido", "Informe um número válido no campo de sinal.");
            return;
        }

        String tokenDig = new String(txtMpToken.getPassword()).trim();
        String tokenFinal = "********".equals(tokenDig) ? mpTokenAtual : tokenDig;
        String secret = txtWebhookSecret.getText().trim();
        if (secret.isEmpty()) {
            secret = gerarSecretHex();
            txtWebhookSecret.setText(secret);
        }
        final String secretFinal = secret;
        final double sinalFinal = sinal;

        btnSalvarGeral.setEnabled(false);
        btnSalvarGeral.setText("Salvando no remoto...");

        new SwingWorker<Void, Void>() {
            private Exception erro;

            @Override
            protected Void doInBackground() {
                try (Connection rem = ConexaoRemota.getConnection()) {
                    if (rem == null) throw new IllegalStateException("Conexão remota indisponível.");
                    garantirTabelasVitrineRemoto(rem);
                    String sql = "INSERT INTO vitrine_config " +
                            "(id, nome_exibicao, slogan, whatsapp, endereco, maps_url, cor_destaque, tempo_reserva_min, reservas_ativas, " +
                            "pix_gateway, pix_modo_cobranca, pix_valor_sinal, mp_access_token, webhook_secret) " +
                            "VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                            "ON DUPLICATE KEY UPDATE " +
                            "nome_exibicao=VALUES(nome_exibicao), slogan=VALUES(slogan), whatsapp=VALUES(whatsapp), " +
                            "endereco=VALUES(endereco), maps_url=VALUES(maps_url), cor_destaque=VALUES(cor_destaque), " +
                            "tempo_reserva_min=VALUES(tempo_reserva_min), reservas_ativas=VALUES(reservas_ativas), " +
                            "pix_gateway=VALUES(pix_gateway), pix_modo_cobranca=VALUES(pix_modo_cobranca), " +
                            "pix_valor_sinal=VALUES(pix_valor_sinal), mp_access_token=VALUES(mp_access_token), " +
                            "webhook_secret=VALUES(webhook_secret)";
                    try (PreparedStatement ps = rem.prepareStatement(sql)) {
                        ps.setString(1, nome);
                        ps.setString(2, slogan);
                        ps.setString(3, whats);
                        ps.setString(4, end);
                        ps.setString(5, maps);
                        ps.setString(6, cor);
                        ps.setInt(7, tempo);
                        ps.setInt(8, ativas);
                        ps.setString(9, gw);
                        ps.setString(10, modo);
                        ps.setDouble(11, sinalFinal);
                        ps.setString(12, tokenFinal);
                        ps.setString(13, secretFinal);
                        ps.executeUpdate();
                    }
                } catch (Exception e) {
                    this.erro = e;
                }
                return null;
            }

            @Override
            protected void done() {
                btnSalvarGeral.setEnabled(true);
                btnSalvarGeral.setText("Salvar Identidade e PIX no Remoto");
                if (erro != null) {
                    EstiloModerno.mensagemErro(VitrineConfigModerno.this, "Erro ao Salvar", erro.getMessage());
                    return;
                }
                mpTokenAtual = tokenFinal;
                if (!tokenFinal.isEmpty()) txtMpToken.setText("********");
                atualizarWebhookUrl();
                EstiloModerno.mensagemSucesso(VitrineConfigModerno.this, "Vitrine Atualizada",
                        "Identidade e configurações de PIX/Webhook salvas no servidor remoto!");
            }
        }.execute();
    }

    private void salvarCategoriaRemoto() {
        CategoriaItem sel = listaCategorias.getSelectedValue();
        if (sel == null) {
            EstiloModerno.mensagemAviso(this, "Selecione uma Categoria", "Escolha uma categoria na lista ao lado.");
            return;
        }
        String titulo = txtCatTitulo.getText().trim();
        int ordem = (Integer) spnCatOrdem.getValue();
        int visivel = chkCatVisivel.isSelected() ? 1 : 0;
        String desc = txtCatDesc.getText().trim();
        String comod = txtCatComod.getText().trim();

        btnSalvarCat.setEnabled(false);
        btnSalvarCat.setText("Salvando...");

        new SwingWorker<Void, Void>() {
            private Exception erro;

            @Override
            protected Void doInBackground() {
                try (Connection rem = ConexaoRemota.getConnection()) {
                    if (rem == null) throw new IllegalStateException("Conexão remota indisponível.");
                    garantirTabelasVitrineRemoto(rem);
                    String sql = "INSERT INTO vitrine_categorias (tipoquarto, titulo_exibicao, descricao, comodidades, ordem, visivel) " +
                            "VALUES (?, ?, ?, ?, ?, ?) " +
                            "ON DUPLICATE KEY UPDATE " +
                            "titulo_exibicao=VALUES(titulo_exibicao), descricao=VALUES(descricao), " +
                            "comodidades=VALUES(comodidades), ordem=VALUES(ordem), visivel=VALUES(visivel)";
                    try (PreparedStatement ps = rem.prepareStatement(sql)) {
                        ps.setString(1, sel.tipoquarto);
                        ps.setString(2, titulo);
                        ps.setString(3, desc);
                        ps.setString(4, comod);
                        ps.setInt(5, ordem);
                        ps.setInt(6, visivel);
                        ps.executeUpdate();
                    }
                } catch (Exception e) {
                    this.erro = e;
                }
                return null;
            }

            @Override
            protected void done() {
                btnSalvarCat.setEnabled(true);
                btnSalvarCat.setText("Salvar Categoria no Remoto");
                if (erro != null) {
                    EstiloModerno.mensagemErro(VitrineConfigModerno.this, "Erro ao Salvar Categoria", erro.getMessage());
                    return;
                }
                sel.titulo = titulo;
                sel.ordem = ordem;
                sel.visivel = visivel == 1;
                sel.descricao = desc;
                sel.comodidades = comod;
                listaCategorias.repaint();
                EstiloModerno.mensagemSucesso(VitrineConfigModerno.this, "Categoria Salva",
                        "Categoria \"" + sel.tipoquarto + "\" atualizada no servidor remoto!");
            }
        }.execute();
    }

    private void selecionarOpcao(JComboBox<Opcao> combo, String valor) {
        for (int i = 0; i < combo.getItemCount(); i++) {
            Opcao o = combo.getItemAt(i);
            if (o != null && o.valor.equalsIgnoreCase(valor)) {
                combo.setSelectedIndex(i);
                return;
            }
        }
    }

    private void copiarParaClipboard(String texto, String msgOk) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(texto), null);
            EstiloModerno.mensagemSucesso(this, "Copiado", msgOk);
        } catch (Exception e) {
            EstiloModerno.mensagemAviso(this, "Copiar", texto);
        }
    }

    private void abrirNavegador(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            } else {
                Runtime.getRuntime().exec(new String[]{"cmd", "/c", "start", "", url});
            }
        } catch (Exception e) {
            EstiloModerno.mensagemErro(this, "Abrir Navegador", "Acesse: " + url);
        }
    }

    private static String gerarSecretHex() {
        byte[] b = new byte[12];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s != null ? s : "", StandardCharsets.UTF_8);
    }

    private static String nvl(String s, String padrao) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : padrao;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.substring(0, 1).toUpperCase(LOCALE_BR) + s.substring(1);
    }

    private static class Opcao {
        final String valor;
        final String label;

        Opcao(String valor, String label) {
            this.valor = valor;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static class DadosVitrine {
        String nome = "";
        String slogan = "Conforto, discrição e privacidade 24 horas";
        String whatsapp = "";
        String endereco = "";
        String mapsUrl = "";
        String corDestaque = "#e11d48";
        int tempoReservaMin = 30;
        boolean reservasAtivas = true;
        String pixGateway = "nenhum";
        String pixModo = "integral";
        double pixSinal = 0.0;
        String mpToken = "";
        String webhookSecret = "";
        List<CategoriaItem> categorias = new ArrayList<>();
    }

    private static class CategoriaItem {
        final String tipoquarto;
        final int qtdSuites;
        String titulo;
        String descricao;
        String comodidades;
        int ordem;
        boolean visivel;
        int qtdFotos;

        CategoriaItem(String tipoquarto, int qtdSuites, String titulo, String descricao,
                      String comodidades, int ordem, boolean visivel, int qtdFotos) {
            this.tipoquarto = tipoquarto;
            this.qtdSuites = qtdSuites;
            this.titulo = titulo;
            this.descricao = descricao;
            this.comodidades = comodidades;
            this.ordem = ordem;
            this.visivel = visivel;
            this.qtdFotos = qtdFotos;
        }

        @Override
        public String toString() {
            String vis = visivel ? "" : " (oculta)";
            return tipoquarto + " [" + qtdSuites + "]" + vis;
        }
    }
}
