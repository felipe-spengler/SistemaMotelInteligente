package com.motelinteligente.telas;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatIntelliJLaf;
import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.LoggingInitializer;
import com.motelinteligente.dados.MotelInteligenteApplication;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.ffuncionario;
import net.miginfocom.swing.MigLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Tela de Login principal do sistema Motel Inteligente.
 *
 * @author felipespengler
 */
public class TelaLogin extends javax.swing.JFrame {

    private static final Logger logger = LoggerFactory.getLogger(TelaLogin.class);
    private static volatile boolean iconeGlobalRegistrado = false;
    private static List<Image> iconesOficiais = Collections.emptyList();

    public String cargo = null;
    private String texto_login;
    private String texto_senha;
    JProgressBar barraProgesso = new javax.swing.JProgressBar();

    public TelaLogin() throws IOException {
        aplicarTemaModernoGlobal();
        initComponents();
        insereIcone(this);

        // Enter no campo usuário avança para a senha; Enter na senha aciona o botão padrão (Entrar)
        txt_login.addActionListener(e -> txt_senha.requestFocusInWindow());

        getRootPane().setDefaultButton(bt_entrar);
        SwingUtilities.invokeLater(() -> txt_login.requestFocusInWindow());
    }

    public static void aplicarTemaModernoGlobal() {
        try {
            FlatIntelliJLaf.setup();
            UIManager.put("Button.arc", 10);
            UIManager.put("Component.arc", 10);
            UIManager.put("TextComponent.arc", 10);
            UIManager.put("ProgressBar.arc", 10);
            UIManager.put("ScrollBar.thumbArc", 999);
            UIManager.put("ScrollBar.width", 10);
            UIManager.put("ScrollBar.showButtons", false);
            UIManager.put("Component.focusWidth", 1);
            UIManager.put("Component.innerFocusWidth", 0);
            UIManager.put("TabbedPane.showTabSeparators", false);
            UIManager.put("Table.showHorizontalLines", true);
            UIManager.put("Table.showVerticalLines", false);
            UIManager.put("MenuBar.background", Color.WHITE);
        } catch (Exception ex) {
            logger.warn("Não foi possível configurar propriedades globais do FlatLaf", ex);
        }

        registrarIconeGlobalJanelas();
    }

    /**
     * Garante que TODAS as janelas (JFrame e JDialog) abertas pelo sistema
     * recebam automaticamente o ícone oficial do Motel Inteligente (em múltiplas
     * resoluções para barra de título, barra de tarefas e Alt+Tab), eliminando o
     * ícone padrão do Java.
     */
    public static synchronized void registrarIconeGlobalJanelas() {
        if (iconeGlobalRegistrado) {
            return;
        }
        iconesOficiais = carregarIconesMultiresolucao("/imagens/iconeMotel.png");
        if (!iconesOficiais.isEmpty()) {
            Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                if (event instanceof WindowEvent we) {
                    int id = we.getID();
                    if (id == WindowEvent.WINDOW_OPENED || id == WindowEvent.WINDOW_ACTIVATED) {
                        Window w = we.getWindow();
                        if (w != null && (w.getIconImages() == null || w.getIconImages().isEmpty())) {
                            w.setIconImages(iconesOficiais);
                        }
                    }
                }
            }, AWTEvent.WINDOW_EVENT_MASK);
        }
        iconeGlobalRegistrado = true;
    }

    private static List<Image> carregarIconesMultiresolucao(String resourcePath) {
        List<Image> lista = new ArrayList<>();
        try {
            URL url = TelaLogin.class.getResource(resourcePath);
            if (url == null) {
                return lista;
            }
            BufferedImage original = ImageIO.read(url);
            if (original == null) {
                return lista;
            }
            int[] tamanhos = {16, 24, 32, 48, 64, 128};
            for (int size : tamanhos) {
                lista.add(redimensionarBicubico(original, size, size));
            }
        } catch (Exception e) {
            logger.warn("Falha ao carregar ícones multiresolução de {}", resourcePath, e);
        }
        return lista;
    }

    private static BufferedImage redimensionarBicubico(BufferedImage original, int width, int height) {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = scaled.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.drawImage(original, 0, 0, width, height, null);
        g2.dispose();
        return scaled;
    }

    private ImageIcon carregarLogoRedimensionada(String resourcePath, int width, int height) {
        try {
            URL url = getClass().getResource(resourcePath);
            if (url == null) {
                return null;
            }
            BufferedImage original = ImageIO.read(url);
            if (original == null) {
                return new ImageIcon(url);
            }
            return new ImageIcon(redimensionarBicubico(original, width, height));
        } catch (Exception e) {
            logger.warn("Falha ao redimensionar logo {}", resourcePath, e);
            try {
                ImageIcon fallback = new ImageIcon(getClass().getResource(resourcePath));
                Image img = fallback.getImage().getScaledInstance(width, height, Image.SCALE_SMOOTH);
                return new ImageIcon(img);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private void initComponents() {
        setDefaultCloseOperation(javax.swing.WindowConstants.EXIT_ON_CLOSE);
        setTitle("Motel Inteligente - Acesso ao Sistema");
        setResizable(false);

        // Painel principal limpo (branco puro, sem borda escura externa) com faixa vermelha fina no topo
        jPanel1 = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();

                // Faixa superior vermelha da marca (4px rente ao topo)
                GradientPaint barPaint = new GradientPaint(
                        0, 0, new Color(220, 38, 38),
                        w, 0, new Color(185, 28, 28));
                g2.setPaint(barPaint);
                g2.fillRect(0, 0, w, 4);
                g2.dispose();
            }
        };
        jPanel1.setBackground(Color.WHITE);
        jPanel1.setLayout(new MigLayout(
                "fillx, insets 34 44 22 44",
                "[grow, fill]",
                "[]14[]4[]26[]8[]16[]8[]28[]push[]"
        ));

        // Logo oficial centralizada e maior
        jLabel1 = new JLabel();
        jLabel1.setHorizontalAlignment(SwingConstants.CENTER);
        jLabel1.setVerticalAlignment(SwingConstants.CENTER);
        ImageIcon logoIcon = carregarLogoRedimensionada("/imagens/iconeMotel.png", 116, 116);
        if (logoIcon != null) {
            jLabel1.setIcon(logoIcon);
        }
        jPanel1.add(jLabel1, "alignx center, wrap");

        // Título e subtítulo centralizados com tipografia ampla e nítida
        JLabel lblTitulo = new JLabel("Motel Inteligente", SwingConstants.CENTER);
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 27));
        lblTitulo.setForeground(new Color(15, 23, 42));
        jPanel1.add(lblTitulo, "alignx center, wrap");

        JLabel lblSubtitulo = new JLabel("Entre com suas credenciais para continuar", SwingConstants.CENTER);
        lblSubtitulo.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        lblSubtitulo.setForeground(new Color(100, 116, 139));
        jPanel1.add(lblSubtitulo, "alignx center, wrap");

        // Campo Usuário
        jLabel2 = new JLabel("Usuário");
        jLabel2.setFont(new Font("Segoe UI", Font.BOLD, 14));
        jLabel2.setForeground(new Color(51, 65, 85));
        jPanel1.add(jLabel2, "wrap");

        txt_login = new JTextField();
        txt_login.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        txt_login.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Digite seu usuário");
        txt_login.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        txt_login.putClientProperty(FlatClientProperties.STYLE,
                "arc: 10; " +
                "background: #F8FAFC; " +
                "borderColor: #CBD5E1; " +
                "focusedBorderColor: #DC2626; " +
                "focusWidth: 2; " +
                "innerFocusWidth: 0; " +
                "margin: 8,14,8,14");
        txt_login.setPreferredSize(new Dimension(0, 50));
        jPanel1.add(txt_login, "growx, h 50!, wrap");

        // Campo Senha
        jLabel3 = new JLabel("Senha");
        jLabel3.setFont(new Font("Segoe UI", Font.BOLD, 14));
        jLabel3.setForeground(new Color(51, 65, 85));
        jPanel1.add(jLabel3, "wrap");

        txt_senha = new JPasswordField();
        txt_senha.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        txt_senha.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Digite sua senha");
        txt_senha.putClientProperty(FlatClientProperties.STYLE,
                "arc: 10; " +
                "background: #F8FAFC; " +
                "borderColor: #CBD5E1; " +
                "focusedBorderColor: #DC2626; " +
                "focusWidth: 2; " +
                "innerFocusWidth: 0; " +
                "showRevealButton: true; " +
                "margin: 8,14,8,14");
        txt_senha.setPreferredSize(new Dimension(0, 50));
        jPanel1.add(txt_senha, "growx, h 50!, wrap");

        // Painel de botões maiores e confortáveis
        JPanel painelBotoes = new JPanel(new MigLayout("fillx, insets 0", "[35%, fill]12[65%, fill]", "[]"));
        painelBotoes.setOpaque(false);

        bt_sair = new JButton("Sair");
        bt_sair.setFont(new Font("Segoe UI", Font.BOLD, 15));
        bt_sair.setCursor(new Cursor(Cursor.HAND_CURSOR));
        bt_sair.putClientProperty(FlatClientProperties.STYLE,
                "arc: 10; " +
                "background: #F1F5F9; " +
                "foreground: #475569; " +
                "hoverBackground: #E2E8F0; " +
                "pressedBackground: #CBD5E1; " +
                "borderColor: #CBD5E1; " +
                "borderWidth: 1; " +
                "focusWidth: 0");
        bt_sair.addActionListener(this::bt_sairActionPerformed);

        bt_entrar = new JButton("Entrar");
        bt_entrar.setFont(new Font("Segoe UI", Font.BOLD, 16));
        bt_entrar.setCursor(new Cursor(Cursor.HAND_CURSOR));
        bt_entrar.putClientProperty(FlatClientProperties.STYLE,
                "arc: 10; " +
                "background: #DC2626; " +
                "foreground: #FFFFFF; " +
                "hoverBackground: #B91C1C; " +
                "pressedBackground: #991B1B; " +
                "default.background: #DC2626; " +
                "default.foreground: #FFFFFF; " +
                "default.hoverBackground: #B91C1C; " +
                "default.pressedBackground: #991B1B; " +
                "default.borderWidth: 0; " +
                "borderWidth: 0; " +
                "focusWidth: 0");
        bt_entrar.addActionListener(this::bt_entrarActionPerformed);

        painelBotoes.add(bt_sair, "h 50!");
        painelBotoes.add(bt_entrar, "h 50!");
        jPanel1.add(painelBotoes, "growx, wrap");

        // Rodapé discreto
        JLabel lblRodape = new JLabel("Motel Inteligente  •  Sistema de Gestão", SwingConstants.CENTER);
        lblRodape.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblRodape.setForeground(new Color(148, 163, 184));
        lblRodape.setBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0));
        jPanel1.add(lblRodape, "alignx center");

        setContentPane(jPanel1);
        setSize(490, 595);
        setLocationRelativeTo(null);
    }

    public void insereIcone(JFrame frame) {
        try {
            if (!iconesOficiais.isEmpty()) {
                frame.setIconImages(iconesOficiais);
            } else {
                frame.setIconImage(Toolkit.getDefaultToolkit().getImage(getClass().getResource("/imagens/iconeMotel.png")));
            }
            txt_login.grabFocus();
        } catch (Exception e) {
            logger.warn("Não foi possível definir ícone na janela de login", e);
        }
    }

    public void setTexto_login(String texto_login) {
        this.texto_login = texto_login;
    }

    public void setTexto_senha(String texto_senha) {
        this.texto_senha = texto_senha;
    }

    public void setBt_entrar(JButton bt_entrar) {
        this.bt_entrar = bt_entrar;
    }

    public void setBt_sair(JButton bt_sair) {
        this.bt_sair = bt_sair;
    }

    public void setjLabel1(JLabel jLabel1) {
        this.jLabel1 = jLabel1;
    }

    public void setjLabel2(JLabel jLabel2) {
        this.jLabel2 = jLabel2;
    }

    public void setjLabel3(JLabel jLabel3) {
        this.jLabel3 = jLabel3;
    }

    public void setjPanel1(JPanel jPanel1) {
        this.jPanel1 = jPanel1;
    }

    public void setTxt_login(JTextField txt_login) {
        this.txt_login = txt_login;
    }

    public void setTxt_senha(JPasswordField txt_senha) {
        this.txt_senha = txt_senha;
    }

    private void bt_entrarActionPerformed(java.awt.event.ActionEvent evt) {
        texto_login = txt_login.getText().trim();
        barraProgesso.setValue(0);
        texto_senha = new String(txt_senha.getPassword());

        if (texto_login.isEmpty() || texto_senha.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Por favor, informe o usuário e a senha para entrar.",
                    "Campos obrigatórios",
                    JOptionPane.WARNING_MESSAGE);
            if (texto_login.isEmpty()) {
                txt_login.requestFocusInWindow();
            } else {
                txt_senha.requestFocusInWindow();
            }
            return;
        }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        bt_entrar.setEnabled(false);
        bt_sair.setEnabled(false);

        try {
            logger.info("[LOGIN] Tentativa de login com usuário='{}'", texto_login);
            String cargoEncontrado = new ffuncionario().verificaLogin(texto_login, texto_senha);
            if (cargoEncontrado != null) {
                // Validação de licença (online com espelho assinado no banco local + regra dos 90 dias)
                com.motelinteligente.service.LicencaService.StatusLicenca statusLicenca =
                        com.motelinteligente.service.LicencaService.getInstance().verificarLicenca(true);
                if (statusLicenca.isBloqueado()) {
                    logger.warn("[LOGIN] Acesso bloqueado pela licença (estado={})", statusLicenca.getEstado());
                    setCursor(Cursor.getDefaultCursor());
                    boolean liberado = DialogLicenca.mostrarBloqueio(this, statusLicenca, false);
                    if (!liberado) {
                        return;
                    }
                    statusLicenca = com.motelinteligente.service.LicencaService.getInstance().getUltimoStatus();
                }

                this.cargo = cargoEncontrado;
                logger.info("[LOGIN] Login bem-sucedido para usuário='{}', cargo='{}'", texto_login, cargoEncontrado);

                CacheDados cache = CacheDados.getInstancia();
                configGlobal configuracoes = configGlobal.getInstance();

                configuracoes.carregarInformacoes(cargoEncontrado, texto_login);
                cache.carregarDadosQuarto();

                // Carrega Arduino em todas as filiais com monitor de resiliência ativo
                if (!configuracoes.isFlagArduino()) {
                    new Thread(() -> {
                        try {
                            CacheDados.carregaArduino();
                            CacheDados.iniciarMonitorArduino();
                            configuracoes.setFlagArduino(true);
                        } catch (Exception ex) {
                            logger.error("[LOGIN] Erro ao carregar Arduino em background", ex);
                        }
                    }, "ArduinoInit").start();
                }

                // Iniciar sistema Spring, se ainda não foi iniciado
                if (!configuracoes.isFlagSistemaSpring()) {
                    new Thread(() -> {
                        MotelInteligenteApplication.main(new String[] {});
                    }).start();
                    configuracoes.setFlagSistemaSpring(true);
                }

                // Abrir diretamente a tela principal (garantindo que não haja outra TelaPrincipal aberta na mesma JVM)
                try {
                    TelaPrincipal existente = null;
                    for (Window w : Window.getWindows()) {
                        if (w instanceof TelaPrincipal tp && tp.isDisplayable()) {
                            existente = tp;
                            break;
                        }
                    }

                    final TelaPrincipal tela;
                    if (existente != null) {
                        tela = existente;
                        com.motelinteligente.service.InstanciaUnicaService.focarJanela(tela);
                    } else {
                        tela = new TelaPrincipal();
                        tela.setVisible(true);
                    }

                    // Fechar a tela de login (e qualquer outra TelaLogin residual)
                    dispose();
                    for (Window w : Window.getWindows()) {
                        if (w instanceof TelaLogin tl && tl != this && tl.isDisplayable()) {
                            tl.dispose();
                        }
                    }

                    // Salvar sessão para caso de atualização automática
                    configuracoes.setSenhaTemporaria(texto_senha);

                    // Se estiver nos últimos 15 dias antes do bloqueio, exibir alerta vermelho
                    final com.motelinteligente.service.LicencaService.StatusLicenca stAviso =
                            com.motelinteligente.service.LicencaService.getInstance().getUltimoStatus();
                    if (stAviso != null && stAviso.isAvisoCritico()) {
                        SwingUtilities.invokeLater(() -> DialogLicenca.mostrarAvisoCritico(tela, stAviso));
                    }
                } catch (Exception ex) {
                    logger.error("[LOGIN] Erro ao abrir tela principal", ex);
                    JOptionPane.showMessageDialog(this, "Erro ao abrir a tela principal: " + ex.getMessage(),
                            "Erro", JOptionPane.ERROR_MESSAGE);
                }
            } else {
                logger.info("[LOGIN] Credenciais inválidas para usuário='{}'", texto_login);
                JOptionPane.showMessageDialog(
                        this,
                        "Usuário ou senha incorretos. Tente novamente.",
                        "Erro no login",
                        JOptionPane.ERROR_MESSAGE);
                txt_senha.selectAll();
                txt_senha.requestFocusInWindow();
            }
        } finally {
            setCursor(Cursor.getDefaultCursor());
            bt_entrar.setEnabled(true);
            bt_sair.setEnabled(true);
        }
    }

    private void bt_sairActionPerformed(java.awt.event.ActionEvent evt) {
        System.exit(0);
    }

    /**
     * @param args the command line arguments
     */
    public static void main(String args[]) throws IOException {
        boolean isAfterUpdate = false;
        if (args != null) {
            for (String arg : args) {
                if ("--after-update".equals(arg)) {
                    isAfterUpdate = true;
                    break;
                }
            }
        }

        aplicarTemaModernoGlobal();

        // Bloqueia segunda instância ANTES de inicializar logs, conexões, Arduino ou telas
        if (!com.motelinteligente.service.InstanciaUnicaService.adquirirOuFocarExistente(isAfterUpdate)) {
            System.exit(0);
            return;
        }

        LoggingInitializer.init();
        com.motelinteligente.service.ErroRemotoService.instalarCapturaGlobal();

        final String[] arguments = args;
        final boolean isAuto = isAfterUpdate;
        java.awt.EventQueue.invokeLater(() -> {
            try {
                TelaLogin login = new TelaLogin();

                if (!isAuto) {
                    login.setVisible(true);
                }

                login.checkAutoLogin(arguments);

                if (isAuto && !login.isVisible() && !login.isDisplayable()) {
                    // Já logou e deu dispose, sucesso!
                } else if (isAuto) {
                    login.setVisible(true);
                }
            } catch (IOException ex) {
                java.util.logging.Logger.getLogger(TelaLogin.class.getName())
                        .log(java.util.logging.Level.SEVERE, null, ex);
            }
        });
    }

    private void checkAutoLogin(String[] args) {
        boolean afterUpdate = false;
        if (args != null) {
            for (String arg : args) {
                if ("--after-update".equals(arg)) {
                    afterUpdate = true;
                    break;
                }
            }
        }

        try {
            if (afterUpdate) {
                // Lê, valida expiração (2 min) e APAGA imediatamente do disco antes do login
                String[] credenciais = com.motelinteligente.dados.SessaoSegura.consumirSessao();
                if (credenciais != null && credenciais.length == 2) {
                    txt_login.setText(credenciais[0]);
                    txt_senha.setText(credenciais[1]);
                    bt_entrar.doClick();
                }
            } else {
                // Em inicializações normais, garante que nenhum arquivo de sessão permaneça no disco
                com.motelinteligente.dados.SessaoSegura.limparQualquerSessaoResidual();
            }
        } catch (Exception e) {
            com.motelinteligente.dados.SessaoSegura.limparQualquerSessaoResidual();
        }
    }

    private javax.swing.JButton bt_entrar;
    private javax.swing.JButton bt_sair;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JLabel jLabel2;
    private javax.swing.JLabel jLabel3;
    private javax.swing.JPanel jPanel1;
    private javax.swing.JTextField txt_login;
    private javax.swing.JPasswordField txt_senha;
}
