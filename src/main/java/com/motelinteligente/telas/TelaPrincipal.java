package com.motelinteligente.telas;

import com.motelinteligente.dados.TelaSistema;
import com.motelinteligente.alarme.AlarmAppModerno;
import com.motelinteligente.arduino.ConectaArduino;
import com.motelinteligente.dados.BackupExecutor;
import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.CarregaQuarto;
import com.motelinteligente.dados.CheckSincronia;
import com.motelinteligente.dados.ConexaoRemota;
import com.motelinteligente.dados.DadosOcupados;
import com.motelinteligente.dados.PeriodoQuarto;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.dados.fpedidos;
import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.dados.fquartos;
import com.motelinteligente.dados.playSound;
import com.motelinteligente.telas.Quadrado.QuartoClickListener;
import com.motelinteligente.telas.modernas.ConfiguracoesModerno;
import com.motelinteligente.telas.modernas.GerenciarReservasModerno;
import com.motelinteligente.telas.modernas.ConfigAutoAtendModerno;
import com.motelinteligente.telas.modernas.CaixaFrameModerno;
import java.awt.BorderLayout;
import javax.swing.table.JTableHeader;
import java.awt.Color;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Calendar;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.sql.Timestamp;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.SwingWorker;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.FileInputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.text.ParseException;
import javax.swing.JLabel;
import com.motelinteligente.dados.TelaSistemaModerno;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.PlainDocument;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import org.slf4j.LoggerFactory;

/**
 *
 */
public class TelaPrincipal extends javax.swing.JFrame implements QuartoClickListener {

    private String user = null;
    private String cargo = null;
    private int quartoEmFoco = 0;
    private JPopupMenu popupMenu;
    private JMenuItem itemPortaoManualPopup;
    private boolean isClickable = true;
    private Timer refreshTimer; // Timer para atualizar a tela
    private Timer pedidosTimer; // Timer para pedidos online
    private Timer logoffTimer; // Timer para logoff após fechar caixa
    private Timer statusConexaoTimer; // Timer leve para monitorar Internet e Sincronia no rodapé
    private JLabel lblStatusInternet;
    private JLabel lblStatusSincronia;
    private JPanel painelStatusConexao;
    private volatile boolean internetOnline = true;
    private long lastUpdate = 0;
    private static final org.slf4j.Logger logger = LoggerFactory.getLogger(TelaPrincipal.class);
    private com.motelinteligente.telas.EncerraQuarto encerraQuarto;
    private CaixaFrameModerno caixaFrame;
    private java.util.Map<Integer, Quadrado> mapaQuadrados = new java.util.HashMap<>();
    private com.motelinteligente.telas.controller.TelaPrincipalController controller;
    private final java.util.concurrent.atomic.AtomicLong painelLoadSeq = new java.util.concurrent.atomic.AtomicLong(0);
    private int ultimoQuartoExibido = -1;
    private Runnable listenerMudanca;

    private class NumOnly extends PlainDocument {

        @Override
        public void insertString(int offs, String str, AttributeSet a) throws BadLocationException {
            if (str != null) {
                // Verifique se a string inserida contém apenas números (0 a 9)
                for (char c : str.toCharArray()) {
                    if (!Character.isDigit(c)) {
                        return; // Não insira caracteres não numéricos
                    }
                }

                // Se a string contém apenas números, insira-a normalmente
                super.insertString(offs, str, a);
            }
        }
    }

    /**
     * Creates new form TelaPrincipal
     */
    public TelaPrincipal() {
        logger.info("[TELAPRINCIPAL] Iniciando construtor");
        initComponents();
        logger.info("[TELAPRINCIPAL] initComponents concluído");
        controller = new com.motelinteligente.telas.controller.TelaPrincipalController(this, mapaQuadrados);
        logger.info("[TELAPRINCIPAL] controller criado");
        inicializarPopupMenu();
        logger.info("[TELAPRINCIPAL] popup menu inicializado");

        // Inicializa o BackupExecutor
        new BackupExecutor().start();
        logger.info("[TELAPRINCIPAL] BackupExecutor iniciado");
        com.motelinteligente.service.TarifaEspecialService.getInstance().iniciarSincronizacaoPeriodica();
        CheckSincronia.start();
        logger.info("[TELAPRINCIPAL] CheckSincronia iniciado");

        // Carga inicial imediata dos quartos
        try {
            logger.info("[TELAPRINCIPAL] Antes de carregarDadosQuarto");
            CacheDados.getInstancia().carregarDadosQuarto();
            logger.info("[TELAPRINCIPAL] Depois de carregarDadosQuarto");
            mostraQuartos();
            logger.info("[TELAPRINCIPAL] mostraQuartos concluído");
        } catch (Exception e) {
            logger.error("Erro na carga inicial de quartos", e);
        }

        // Timer para atualizar o status dos quartos a cada 20 segundos
        refreshTimer = new Timer();
        refreshTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                try {
                    CacheDados.getInstancia().carregarDadosQuarto();
                    SwingUtilities.invokeLater(() -> mostraQuartos());
                } catch (Exception e) {
                    logger.error("Erro ao atualizar quartos automaticamente", e);
                }
            }
        }, 20000, 20000); // Já carregamos acima, então inicia após 20s

        // Timer dedicado para detectar logoff imediato após fechamento do caixa (a cada 2s)
        logoffTimer = new Timer(true);
        logoffTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (configGlobal.getInstance().getFlagFechar()) {
                    configGlobal.getInstance().setFlagFechar(false);
                    SwingUtilities.invokeLater(() -> {
                        try {
                            fecharTela();
                        } catch (Exception ex) {
                            logger.error("Erro ao fazer logoff após fechamento de caixa", ex);
                        }
                    });
                }
            }
        }, 2000, 2000);

        // Timer para verificar pedidos online a cada 10 segundos
        pedidosTimer = new Timer();
        pedidosTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (configGlobal.getInstance().isPedidosOnlineAtivo()) {
                    verificarPedidosOnline();
                }
            }
        }, 10000, 10000);

        setExtendedState(MAXIMIZED_BOTH);
        iniciar();
        insereIcone(this);
        tabela1.getColumn(tabela1.getColumnName(0)).setPreferredWidth(35);
        tabela1.getColumn(tabela1.getColumnName(1)).setPreferredWidth(80);
        tabela1.getColumn(tabela1.getColumnName(2)).setPreferredWidth(35);
        tabela1.getColumn(tabela1.getColumnName(3)).setPreferredWidth(70);
        txtPessoas.setDocument(new NumOnly());

        this.setVisible(true);
        int idCaixaAtual = new fazconexao().verificaCaixa();

        if (idCaixaAtual > 0) {
            configGlobal configuracao = configGlobal.getInstance();
            configuracao.setCaixa(idCaixaAtual);
        }
        // Configurando o Key Binding para F2 diretamente no JFrame (this)
        InputMap inputMap = this.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = this.getRootPane().getActionMap();

        // Mapeia a tecla F2
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "playSound");

        // Define a ação quando F2 for pressionada
        actionMap.put("playSound", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                // Executa o código para tocar o som
                new playSound().playSound("som/mensagem conferencia.wav");
            }
        });

        adicionarMenuMensalidade();
        customizarAbas();
        aplicarEstiloModernoTelaPrincipal();
    }

    public void setLabel(String ini_user, String ini_cargo) {
        cargo = ini_cargo;
        user = ini_user;

        lblUsuario.setText(user);
        String cargoExibir = "comum".equalsIgnoreCase(cargo) ? "Padrão" : cargo;
        lblCargo.setText(cargoExibir);
    }

    public int getQuartoEmFoco() {
        return quartoEmFoco;
    }

    public void atualizarTelaInstantaneo() {
        Runnable r = () -> {
            mostraQuartos();
            focoQuarto();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    public void focoQuarto() {
        Runnable r = () -> {
            if (quartoEmFoco == 0) {
                quartoEmFoco = 0;
            }
            if (controller != null) {
                controller.destacarQuartoSelecionado(quartoEmFoco);
            }
            alteraPainel();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    // Métodos de lógica movidos para o controller

    public void showAlarmAlert(int idAlarme, String description) {
        playSound soundPlayer = new playSound();
        soundPlayer.playSoundLoop("som/despertador.mp3"); // Caminho relativo

        JOptionPane.showMessageDialog(
                null,
                "<html><span style='font-size:32px;'>  " + description + " </span></html>",
                "Atenção!",
                JOptionPane.WARNING_MESSAGE);

        soundPlayer.stopSound(); // Para o som quando o alerta é fechado
        controller.removerAlarme(idAlarme);
    }



    public void mostrarAlertaPedidoExterno(int quarto, String itens, String hora) {
        controller.mostrarAlertaPedidoExterno(quarto, itens, hora);
    }

    public void mostrarAlertaPedido(fpedidos.PedidoOnline p) {
        playSound soundPlayer = new playSound();
        soundPlayer.playSoundLoop("som/despertador.mp3");
        String mensagem = "<html><body style='width: 300px; padding: 10px;'>"
                + "<h2 style='color: #e11d48; margin: 0;'>NOVO PEDIDO ONLINE!</h2>"
                + "<hr style='border: 0; border-top: 1px solid #ddd; margin: 10px 0;'>"
                + "<p style='font-size: 1.1em;'><b>Suíte:</b> " + p.numeroQuarto + "</p>"
                + "<p style='font-size: 1.1em;'><b>Itens:</b><br>" + p.itens + "</p>";
        
        mensagem += "<p style='font-size: 1.1em; color: #2563eb;'><b>Valor Total:</b> R$ " + String.format("%.2f", p.valorTotal) + "</p>"
                + "</body></html>";

        int opcao = JOptionPane.showOptionDialog(this,
                mensagem,
                "Pedido Online - Suíte " + p.numeroQuarto,
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE,
                null, 
                new Object[]{"Marcar como Visto", "Fechar"}, 
                "Marcar como Visto");

        soundPlayer.stopSound();

        if (opcao == 0) { // Marcar como Visto
            controller.marcarPedidoVisto(p.id);
        }
    }

    public void setaLabel() {
        lblEntrada.setText("Informações");

        if (lblValorConsumo.getText() != "-") {
            lblValorConsumo.setText("-");
        }
        if (lblValorQuarto.getText() != "-") {
            lblValorQuarto.setText("-");
        }
        if (lblHoraAdicional.getText() != "-") {
            lblHoraAdicional.setText("-");
        }
    }

    public void alteraPainel() {
        final long seq = painelLoadSeq.incrementAndGet();
        final int alvoQuarto = quartoEmFoco;

        txtPessoas.setText("2");
        CacheDados cache = CacheDados.getInstancia();
        CarregaQuarto quarto = cache.getCacheQuarto().get(alvoQuarto);
        if (alvoQuarto <= 0 || quarto == null) {
            return;
        }

        final String status = quarto.getStatusQuarto() != null ? quarto.getStatusQuarto() : "";
        final String horaStatusSnapshot = quarto.getHoraStatus();
        DefaultTableModel modelo = (DefaultTableModel) tabela1.getModel();

        // 1) Pintura IMEDIATA (0 ms, sem consultas ao banco) para feedback visual instantâneo
        Color corStatus;
        if ("livre".equals(status)) {
            corStatus = new Color(34, 197, 94); // Green-500 (Livre)
        } else if ("manutencao".equals(status)) {
            corStatus = new Color(100, 116, 139); // Slate-500 (Manutenção)
        } else if ("reservado".equals(status)) {
            corStatus = new Color(59, 130, 246); // Blue-500 (Reservado)
        } else if ("limpeza".equals(status)) {
            corStatus = new Color(250, 204, 21); // Yellow-400 (Limpeza)
        } else if (status.contains("ocupado")) {
            corStatus = status.contains("pernoite")
                    ? new Color(147, 51, 234) // Purple-600 (Pernoite)
                    : new Color(239, 68, 68); // Red-500 (Período)
        } else {
            corStatus = this.painelSecundario.getBackground();
        }

        this.painelSecundario.setBackground(corStatus);
        this.painelSecundario2.setBackground(Color.WHITE);
        aplicarContrastePainelSecundario(corStatus);
        lblNumero.setText(String.format("%02d", alvoQuarto));

        if (!status.contains("ocupado")) {
            ultimoQuartoExibido = alvoQuarto;
            modelo.setNumRows(0);
            txtDescontoNegociado.setText("0,00");
            txtAntecipado.setText("0,00");
            setaLabel();
            botaoTroca.setVisible(false);
            txtPessoas.setEnabled(false);
            botaoStatus.setEnabled(true);
            alteradorPaineis.setEnabledAt(1, false);
            iniciar();
            painelSecundario.revalidate();
            painelSecundario.repaint();
            return;
        }

        // Ocupado: exibe controles e cor imediatamente e carrega detalhes financeiros sem travar a tela
        boolean trocouDeQuarto = (ultimoQuartoExibido != alvoQuarto);
        ultimoQuartoExibido = alvoQuarto;
        if (trocouDeQuarto) {
            modelo.setNumRows(0);
            txtDescontoNegociado.setText("0,00");
            txtAntecipado.setText("0,00");
            lblValorConsumo.setText("-");
            lblValorQuarto.setText("-");
            lblHoraAdicional.setText("-");
        }

        finalizar();
        botaoTroca.setVisible(true);
        alteradorPaineis.setEnabledAt(1, true);
        botaoStatus.setEnabled(true);
        txtPessoas.setEnabled(true);

        DadosOcupados ocupCache = cache.getCacheOcupado().get(alvoQuarto);
        int pessoasIniciais = 2;
        if (ocupCache != null) {
            if (ocupCache.getNumeroPessoas() == 0) {
                ocupCache.setNumeroPessoas(2);
            }
            pessoasIniciais = ocupCache.getNumeroPessoas();
        }
        txtPessoas.setText(String.valueOf(pessoasIniciais));
        if (horaStatusSnapshot != null && !horaStatusSnapshot.isEmpty()) {
            lblEntrada.setText(formatarData(horaStatusSnapshot));
        }

        painelSecundario.revalidate();
        painelSecundario.repaint();

        final int numPessoasFinal = pessoasIniciais;
        new javax.swing.SwingWorker<java.util.Map<String, Object>, Void>() {
            @Override
            protected java.util.Map<String, Object> doInBackground() {
                java.util.Map<String, Object> res = new java.util.HashMap<>();
                DadosOcupados ocup = cache.getCacheOcupado().get(alvoQuarto);
                if (ocup == null) {
                    cache.carregarOcupado(alvoQuarto);
                    ocup = cache.getCacheOcupado().get(alvoQuarto);
                }
                int idLoca = 0;
                if (ocup != null) {
                    idLoca = ocup.getIdLoca();
                    if (idLoca == 0) {
                        idLoca = new fquartos().getIdLocacao(alvoQuarto);
                        ocup.setIdLoca(idLoca);
                        cache.getCacheOcupado().put(alvoQuarto, ocup);
                    }
                }
                res.put("antecipado", controller.buscarDadosAntecipado(idLoca));
                res.put("periodoAtual", new fquartos().getPeriodoAtual(alvoQuarto));
                res.put("resumo", controller.calcularResumoFinanceiro(alvoQuarto, horaStatusSnapshot, numPessoasFinal));
                res.put("produtos", controller.getProdutosConsumidos(idLoca));
                return res;
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                if (painelLoadSeq.get() != seq || quartoEmFoco != alvoQuarto) {
                    return; // Descarta resposta antiga se o usuário já trocou de suíte ou status
                }
                CarregaQuarto qAtual = cache.getCacheQuarto().get(alvoQuarto);
                if (qAtual == null || qAtual.getStatusQuarto() == null || !qAtual.getStatusQuarto().contains("ocupado")) {
                    return;
                }
                try {
                    java.util.Map<String, Object> res = get();

                    float[] ant = (float[]) res.get("antecipado");
                    if (ant != null) {
                        if (ant[2] > 0) {
                            setLabelNegociadoText("Acréscimo Negociado:");
                            txtDescontoNegociado.setText(String.format("R$ %.2f", ant[2]));
                        } else {
                            setLabelNegociadoText("Desconto Negociado:");
                            txtDescontoNegociado.setText(String.format("R$ %.2f", ant[1]));
                        }
                        txtAntecipado.setText(String.format("R$ %.2f", ant[0]));
                    }

                    PeriodoQuarto pAtual = (PeriodoQuarto) res.get("periodoAtual");
                    boolean ehPernoite = (pAtual != null && pAtual.isPernoite()) || qAtual.getStatusQuarto().contains("pernoite");
                    Color corFinal = ehPernoite ? new Color(147, 51, 234) : new Color(239, 68, 68);
                    if (!corFinal.equals(painelSecundario.getBackground())) {
                        painelSecundario.setBackground(corFinal);
                        aplicarContrastePainelSecundario(corFinal);
                    }

                    java.util.Map<String, Object> resumo = (java.util.Map<String, Object>) res.get("resumo");
                    if (resumo != null && !resumo.isEmpty()) {
                        lblEntrada.setText((String) resumo.get("entradaFormatada"));
                        lblValorQuarto.setText(String.format("%.2f", (float) resumo.get("valorTotalQuarto")));
                        lblHoraAdicional.setText(String.format("%.2f", (float) resumo.get("valorExcedente")));
                    }

                    List<java.util.Map<String, Object>> produtos = (List<java.util.Map<String, Object>>) res.get("produtos");
                    DefaultTableModel m = (DefaultTableModel) tabela1.getModel();
                    m.setNumRows(0);
                    float totalVendido = 0;
                    if (produtos != null) {
                        for (java.util.Map<String, Object> p : produtos) {
                            float total = (float) p.get("valorTotal");
                            totalVendido += total;
                            m.addRow(new Object[]{
                                p.get("quantidade"),
                                p.get("descricao"),
                                p.get("valorUnitario"),
                                total
                            });
                        }
                    }
                    lblValorConsumo.setText("R$ " + String.format("%.2f", totalVendido));
                    painelSecundario.repaint();
                } catch (Exception e) {
                    logger.error("Erro ao atualizar detalhes do painel secundário da suíte {}", alvoQuarto, e);
                }
            }
        }.execute();
    }

    public void populaPrevendidos() {
        DefaultTableModel modelo = (DefaultTableModel) tabela1.getModel();
        CacheDados cache = CacheDados.getInstancia();
        modelo.setNumRows(0);
        int locacao = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();
        
        List<Map<String, Object>> produtos = controller.getProdutosConsumidos(locacao);
        float totalVendido = 0;
        
        for (Map<String, Object> p : produtos) {
            float total = (float) p.get("valorTotal");
            totalVendido += total;
            modelo.addRow(new Object[] {
                p.get("quantidade"),
                p.get("descricao"),
                p.get("valorUnitario"),
                total
            });
        }
        lblValorConsumo.setText("R$ " + String.format("%.2f", totalVendido));
        lblValorConsumo.repaint();
    }

    public String formatarData(String dataOriginal) {
        return controller.formatarData(dataOriginal);
    }

    public void setValorQuarto() {
        CacheDados cache = CacheDados.getInstancia();
        CarregaQuarto quarto = cache.getCacheQuarto().get(quartoEmFoco);
        String horarioQuarto = quarto.getHoraStatus();
        int numPessoas = Integer.parseInt(txtPessoas.getText());
        
        Map<String, Object> resumo = controller.calcularResumoFinanceiro(quartoEmFoco, horarioQuarto, numPessoas);
        
        if (!resumo.isEmpty()) {
            lblEntrada.setText((String) resumo.get("entradaFormatada"));
            lblValorQuarto.setText(String.format("%.2f", (float) resumo.get("valorTotalQuarto")));
            lblHoraAdicional.setText(String.format("%.2f", (float) resumo.get("valorExcedente")));
        }
    }

    public float calculaAdicionalPessoa(int numeroPessoas) {
        return controller.calculaAdicionalPessoa(numeroPessoas);
    }

    public int subtrairHora(int numeroQuarto, String horarioQuarto, String ondeEncaixa) {
        return controller.subtrairHora(numeroQuarto, horarioQuarto, ondeEncaixa);
    }

    public void iniciar() {
        Runnable r = () -> {
            botaoEncerrar.setVisible(false);
            botaoIniciar.setVisible(true);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    public void finalizar() {
        Runnable r = () -> {
            botaoEncerrar.setVisible(true);
            botaoIniciar.setVisible(false);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated
    // Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jSeparator2 = new javax.swing.JSeparator();
        jFrame1 = new javax.swing.JFrame();
        jFrame2 = new javax.swing.JFrame();
        jFrame3 = new javax.swing.JFrame();
        jFrame4 = new javax.swing.JFrame();
        jMenuItem2 = new javax.swing.JMenuItem();
        menuStatus = new javax.swing.JPopupMenu();
        itemReserva = new javax.swing.JMenuItem();
        itemManutencao = new javax.swing.JMenuItem();
        menuLimpeza = new javax.swing.JPopupMenu();
        limpezaDisponivel = new javax.swing.JMenuItem();
        limpezaManutencao = new javax.swing.JMenuItem();
        limpezaReserva = new javax.swing.JMenuItem();
        menuOcupado = new javax.swing.JPopupMenu();
        radioPernoite = new javax.swing.JRadioButtonMenuItem();
        radioPeriodo = new javax.swing.JRadioButtonMenuItem();
        jTextField2 = new javax.swing.JTextField();
        jScrollPane1 = new javax.swing.JScrollPane();
        jPanel2 = new javax.swing.JPanel();
        jLabel2 = new javax.swing.JLabel();
        jSeparator3 = new javax.swing.JSeparator();
        jSeparator5 = new javax.swing.JSeparator();
        jLabel5 = new javax.swing.JLabel();
        lblPermissao = new javax.swing.JLabel();
        lblUsuario = new javax.swing.JLabel();
        lblCargo = new javax.swing.JLabel();
        painelSecundario2 = new javax.swing.JDesktopPane();
        alteradorPaineis = new javax.swing.JTabbedPane();
        painelSecundario = new javax.swing.JPanel();
        jLabel11 = new javax.swing.JLabel();
        jLabel12 = new javax.swing.JLabel();
        jPanel3 = new javax.swing.JPanel();
        lblNumero = new javax.swing.JLabel();
        botaoStatus = new javax.swing.JButton();
        lblEntrada = new javax.swing.JLabel();
        jLabel7 = new javax.swing.JLabel();
        jLabel8 = new javax.swing.JLabel();
        botaoEncerrar = new javax.swing.JButton();
        jLabel9 = new javax.swing.JLabel();
        botaoIniciar = new javax.swing.JButton();
        jLabel10 = new javax.swing.JLabel();
        jLabel13 = new javax.swing.JLabel();
        lblValorQuarto = new javax.swing.JLabel();
        txtPessoas = new javax.swing.JTextField();
        lblValorConsumo = new javax.swing.JLabel();
        jButton4 = new javax.swing.JButton();
        lblHoraAdicional = new javax.swing.JLabel();
        botaoTroca = new javax.swing.JButton();
        jPanel5 = new javax.swing.JPanel();
        jScrollPane2 = new javax.swing.JScrollPane();
        tabela1 = new javax.swing.JTable();
        bt_apagarProduto = new javax.swing.JButton();
        btBuscarProdutoAntecipado = new javax.swing.JButton();
        bt_inserirProduto = new javax.swing.JButton();
        jPanel6 = new javax.swing.JPanel();
        jLabel1 = new javax.swing.JLabel();
        jLabel3 = new javax.swing.JLabel();
        txtAntecipado = new javax.swing.JTextField();
        txtDescontoNegociado = new javax.swing.JTextField();
        bt_Antecipado = new javax.swing.JButton();
        btNegociar = new javax.swing.JButton();
        jButton1 = new javax.swing.JButton();
        jButton3 = new javax.swing.JButton();
        jButton2 = new javax.swing.JButton();
        painelQuartos = new javax.swing.JPanel();
        tabela = new javax.swing.JPanel();
        srPane = new javax.swing.JDesktopPane();
        painelBotton = new javax.swing.JPanel();
        labelHora = new javax.swing.JLabel();
        labelData = new javax.swing.JLabel();
        lblAlarmeAtivo = new javax.swing.JLabel();
        painelReservasProximas = new javax.swing.JPanel();
        labelReservas = new javax.swing.JLabel();
        jMenuBar1 = new javax.swing.JMenuBar();
        btCadastros = new javax.swing.JMenu();
        btQuartos = new javax.swing.JMenu();
        btFuncionario = new javax.swing.JMenu();
        jMenu2 = new javax.swing.JMenu();
        menuCadastraProduto = new javax.swing.JMenuItem();
        menuVerProdutos = new javax.swing.JMenuItem();
        menuCaixaBt = new javax.swing.JMenu();
        jMenu5 = new javax.swing.JMenu();
        jMenu16 = new javax.swing.JMenu();
        btConfereCaixa = new javax.swing.JMenuItem();
        btConfereLocacao = new javax.swing.JMenuItem();
        jMenu18 = new javax.swing.JMenu();
        menuRelaVenProdutos = new javax.swing.JMenuItem();
        btConferencia = new javax.swing.JMenu();
        btFerramentas = new javax.swing.JMenu();
        menuConfigAd = new javax.swing.JMenu();
        menuSobSistema = new javax.swing.JMenuItem();
        btDespertador = new javax.swing.JMenu();
        menuReservas = new javax.swing.JMenu();
        menuSistema = new javax.swing.JMenu();
        menuResBackup = new javax.swing.JMenuItem();
        jMenuItem1 = new javax.swing.JMenuItem();
        

        javax.swing.GroupLayout jFrame1Layout = new javax.swing.GroupLayout(jFrame1.getContentPane());
        jFrame1.getContentPane().setLayout(jFrame1Layout);
        jFrame1Layout.setHorizontalGroup(
                jFrame1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 400, Short.MAX_VALUE));
        jFrame1Layout.setVerticalGroup(
                jFrame1Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 300, Short.MAX_VALUE));

        javax.swing.GroupLayout jFrame2Layout = new javax.swing.GroupLayout(jFrame2.getContentPane());
        jFrame2.getContentPane().setLayout(jFrame2Layout);
        jFrame2Layout.setHorizontalGroup(
                jFrame2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 400, Short.MAX_VALUE));
        jFrame2Layout.setVerticalGroup(
                jFrame2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 300, Short.MAX_VALUE));

        javax.swing.GroupLayout jFrame3Layout = new javax.swing.GroupLayout(jFrame3.getContentPane());
        jFrame3.getContentPane().setLayout(jFrame3Layout);
        jFrame3Layout.setHorizontalGroup(
                jFrame3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 400, Short.MAX_VALUE));
        jFrame3Layout.setVerticalGroup(
                jFrame3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 300, Short.MAX_VALUE));

        javax.swing.GroupLayout jFrame4Layout = new javax.swing.GroupLayout(jFrame4.getContentPane());
        jFrame4.getContentPane().setLayout(jFrame4Layout);
        jFrame4Layout.setHorizontalGroup(
                jFrame4Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 400, Short.MAX_VALUE));
        jFrame4Layout.setVerticalGroup(
                jFrame4Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 300, Short.MAX_VALUE));

        jMenuItem2.setText("jMenuItem2");

        itemReserva.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/reservas.png"))); // NOI18N
        itemReserva.setText("Reservar Quarto");
        itemReserva.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                itemReservaActionPerformed(evt);
            }
        });
        menuStatus.add(itemReserva);

        itemManutencao.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/ferramentas.png"))); // NOI18N
        itemManutencao.setText("Iniciar Manutenção");
        itemManutencao.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                itemManutencaoActionPerformed(evt);
            }
        });
        menuStatus.add(itemManutencao);

        limpezaDisponivel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        limpezaDisponivel
                .setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/sign-check-icon_34365.png"))); // NOI18N
        limpezaDisponivel.setText("Disponibilizar Quarto");
        limpezaDisponivel.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                limpezaDisponivelActionPerformed(evt);
            }
        });
        menuLimpeza.add(limpezaDisponivel);

        limpezaManutencao.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        limpezaManutencao.setIcon(
                new javax.swing.ImageIcon(getClass().getResource("/imagens/bill_payment_note_icon_143263.png"))); // NOI18N
        limpezaManutencao.setText("Iniciar Manutencao");
        limpezaManutencao.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                limpezaManutencaoActionPerformed(evt);
            }
        });
        menuLimpeza.add(limpezaManutencao);

        limpezaReserva.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        limpezaReserva.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/calendar_30000.png"))); // NOI18N
        limpezaReserva.setText("Reservar Quarto");
        limpezaReserva.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                limpezaReservaActionPerformed(evt);
            }
        });
        menuLimpeza.add(limpezaReserva);

        radioPernoite.setSelected(true);
        radioPernoite.setText("Pernoite");
        radioPernoite.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                radioPernoiteActionPerformed(evt);
            }
        });
        menuOcupado.add(radioPernoite);

        radioPeriodo.setSelected(true);
        radioPeriodo.setText("Período");
        radioPeriodo.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                radioPeriodoActionPerformed(evt);
            }
        });
        menuOcupado.add(radioPeriodo);

        menuOcupado.addSeparator();
        javax.swing.JMenuItem itemPacoteFixo = new javax.swing.JMenuItem("Pacote Fixo...");
        itemPacoteFixo.setFont(new Font("Segoe UI", Font.BOLD, 13));
        itemPacoteFixo.addActionListener(evt -> abrirDialogPacoteFixo());
        menuOcupado.add(itemPacoteFixo);

        jTextField2.setText("jTextField1");

        setDefaultCloseOperation(javax.swing.WindowConstants.EXIT_ON_CLOSE);
        setTitle("Motel Inteligente - Principal");
        addWindowListener(new java.awt.event.WindowAdapter() {
            public void windowClosed(java.awt.event.WindowEvent evt) {
                formWindowClosed(evt);
            }

            public void windowClosing(java.awt.event.WindowEvent evt) {
                formWindowClosing(evt);
            }

            public void windowOpened(java.awt.event.WindowEvent evt) {
                formWindowOpened(evt);
            }
        });

        jScrollPane1.setBorder(null);
        jScrollPane1.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        jPanel2.setBackground(new java.awt.Color(255, 255, 255));
        jPanel2.setMaximumSize(new java.awt.Dimension(473, 643));
        jPanel2.setRequestFocusEnabled(false);

        jLabel2.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/iconeMI.jpg"))); // NOI18N

        jLabel5.setFont(new java.awt.Font("Lucida Grande", 1, 14)); // NOI18N
        jLabel5.setText("Usuário:");

        lblPermissao.setFont(new java.awt.Font("Lucida Grande", 1, 14)); // NOI18N
        lblPermissao.setText("Permissão:");

        lblUsuario.setFont(new java.awt.Font("Lucida Grande", 3, 14)); // NOI18N
        lblUsuario.setForeground(new java.awt.Color(51, 51, 51));
        lblUsuario.setText("Nome");
        lblUsuario.addPropertyChangeListener(new java.beans.PropertyChangeListener() {
            public void propertyChange(java.beans.PropertyChangeEvent evt) {
                lblUsuarioPropertyChange(evt);
            }
        });

        lblCargo.setFont(new java.awt.Font("Lucida Grande", 3, 14)); // NOI18N
        lblCargo.setForeground(new java.awt.Color(51, 51, 51));
        lblCargo.setText("texto");

        painelSecundario2.setBackground(new java.awt.Color(204, 204, 204));

        alteradorPaineis.setBackground(new java.awt.Color(255, 255, 255));
        alteradorPaineis.setFont(new java.awt.Font("Sitka Small", 0, 14)); // NOI18N

        jLabel11.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel11.setText("Horas Adicionais");

        jLabel12.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel12.setText("R$");

        jPanel3.setBorder(new javax.swing.border.SoftBevelBorder(javax.swing.border.BevelBorder.RAISED));
        jPanel3.setOpaque(false);

        lblNumero.setFont(new java.awt.Font("Segoe UI", 1, 36)); // NOI18N
        lblNumero.setText(" ");

        botaoStatus.setFont(new java.awt.Font("Segoe UI", 2, 14)); // NOI18N
        botaoStatus.setIcon(new javax.swing.ImageIcon(
                getClass().getResource("/imagens/flat-style-circle-edit_icon-icons.com_66939.png"))); // NOI18N
        botaoStatus.setText("Alterar STATUS do Quarto");
        botaoStatus.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                botaoStatusActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout jPanel3Layout = new javax.swing.GroupLayout(jPanel3);
        jPanel3.setLayout(jPanel3Layout);
        jPanel3Layout.setHorizontalGroup(
                jPanel3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel3Layout.createSequentialGroup()
                                .addGap(23, 23, 23)
                                .addComponent(lblNumero)
                                .addGap(18, 18, 18)
                                .addComponent(botaoStatus, javax.swing.GroupLayout.PREFERRED_SIZE, 310,
                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)));
        jPanel3Layout.setVerticalGroup(
                jPanel3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel3Layout.createSequentialGroup()
                                .addGap(0, 0, Short.MAX_VALUE)
                                .addGroup(jPanel3Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(lblNumero)
                                        .addComponent(botaoStatus, javax.swing.GroupLayout.PREFERRED_SIZE, 35,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))));

        lblEntrada.setFont(new java.awt.Font("Nunito", 1, 18)); // NOI18N
        lblEntrada.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        lblEntrada.setText("Informações");
        lblEntrada.setHorizontalTextPosition(javax.swing.SwingConstants.LEADING);

        jLabel7.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel7.setText("Valor Quarto:");

        jLabel8.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel8.setText("R$");

        botaoEncerrar.setFont(new java.awt.Font("Segoe UI", 3, 18)); // NOI18N
        botaoEncerrar.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/Save_37110.png"))); // NOI18N
        botaoEncerrar.setText("   Encerrar");
        botaoEncerrar.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                botaoEncerrarActionPerformed(evt);
            }
        });

        jLabel9.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel9.setText("Valor Consumo:");

        botaoIniciar.setFont(new java.awt.Font("Segoe UI", 3, 18)); // NOI18N
        botaoIniciar.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/ic_hotel_128_28520.png"))); // NOI18N
        botaoIniciar.setText("   Iniciar");
        botaoIniciar.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                botaoIniciarActionPerformed(evt);
            }
        });

        jLabel10.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel10.setText("R$");

        jLabel13.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        jLabel13.setText("Pessoas no Quarto:");

        lblValorQuarto.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        lblValorQuarto.setText("0,00");

        txtPessoas.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        txtPessoas.setText("2");
        txtPessoas.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                txtPessoasActionPerformed(evt);
            }
        });

        lblValorConsumo.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        lblValorConsumo.setText("0,00");

        jButton4.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/portao_fechado.png"))); // NOI18N
        jButton4.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jButton4ActionPerformed(evt);
            }
        });

        lblHoraAdicional.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        lblHoraAdicional.setText("0,00");

        botaoTroca.setFont(new java.awt.Font("Segoe UI", 3, 18)); // NOI18N
        botaoTroca.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_quarto.png"))); // NOI18N
        botaoTroca.setText("Trocar Quarto");
        botaoTroca.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                botaoTrocaActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout painelSecundarioLayout = new javax.swing.GroupLayout(painelSecundario);
        painelSecundario.setLayout(painelSecundarioLayout);
        painelSecundarioLayout.setHorizontalGroup(
                painelSecundarioLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                .addGap(12, 12, 12)
                                .addGroup(painelSecundarioLayout
                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addComponent(botaoEncerrar, javax.swing.GroupLayout.Alignment.TRAILING,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE,
                                                Short.MAX_VALUE)
                                        .addComponent(botaoIniciar, javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                        .addComponent(botaoTroca, javax.swing.GroupLayout.Alignment.TRAILING,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                .addGroup(painelSecundarioLayout
                                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                                .addComponent(jLabel9)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(jLabel10))
                                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                                .addComponent(jLabel7)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(jLabel8)))
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                .addGroup(painelSecundarioLayout
                                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                                        .addComponent(lblValorConsumo)
                                                        .addComponent(lblValorQuarto))
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                                .addGroup(painelSecundarioLayout
                                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING,
                                                                false)
                                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                                .addComponent(jLabel11)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(jLabel12)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(lblHoraAdicional))
                                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                                .addComponent(jLabel13)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(txtPessoas,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE, 43,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE))))
                                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                                .addComponent(jButton4)
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                .addComponent(lblEntrada, javax.swing.GroupLayout.DEFAULT_SIZE, 300,
                                                        Short.MAX_VALUE))
                                        .addComponent(jPanel3, javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                                .addGap(12, 12, 12)));
        painelSecundarioLayout.setVerticalGroup(
                painelSecundarioLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelSecundarioLayout.createSequentialGroup()
                                .addGap(5, 5, 5)
                                .addComponent(jPanel3, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addGroup(painelSecundarioLayout
                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING, false)
                                        .addComponent(jButton4)
                                        .addComponent(lblEntrada, javax.swing.GroupLayout.PREFERRED_SIZE, 39,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGap(18, 18, 18)
                                .addGroup(painelSecundarioLayout
                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jLabel7)
                                        .addComponent(jLabel8)
                                        .addComponent(lblValorQuarto)
                                        .addComponent(jLabel11)
                                        .addComponent(jLabel12)
                                        .addComponent(lblHoraAdicional))
                                .addGap(12, 12, 12)
                                .addGroup(painelSecundarioLayout
                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jLabel9)
                                        .addComponent(jLabel10)
                                        .addComponent(lblValorConsumo)
                                        .addComponent(jLabel13)
                                        .addComponent(txtPessoas,
                                                javax.swing.GroupLayout.PREFERRED_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGap(14, 14, 14)
                                .addComponent(botaoEncerrar)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(botaoIniciar)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(botaoTroca)
                                .addGap(5, 5, 5)));

        alteradorPaineis.addTab("Principal", painelSecundario);

        tabela1.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        tabela1.setModel(new javax.swing.table.DefaultTableModel(
                new Object[][] {
                        { null, null, null, null },
                        { null, null, null, null },
                        { null, null, null, null },
                        { null, null, null, null }
                },
                new String[] {
                        "Qnt", "Descrição", "Valor und", "Valor Total"
                }) {
            Class[] types = new Class[] {
                    java.lang.Integer.class, java.lang.String.class, java.lang.Float.class, java.lang.Float.class
            };
            boolean[] canEdit = new boolean[] {
                    false, false, false, false
            };

            public Class getColumnClass(int columnIndex) {
                return types[columnIndex];
            }

            public boolean isCellEditable(int rowIndex, int columnIndex) {
                return canEdit[columnIndex];
            }
        });
        tabela1.setAutoResizeMode(javax.swing.JTable.AUTO_RESIZE_ALL_COLUMNS);
        jScrollPane2.setViewportView(tabela1);
        if (tabela1.getColumnModel().getColumnCount() > 0) {
            tabela1.getColumnModel().getColumn(0).setPreferredWidth(15);
            tabela1.getColumnModel().getColumn(2).setResizable(false);
            tabela1.getColumnModel().getColumn(2).setPreferredWidth(35);
            tabela1.getColumnModel().getColumn(3).setResizable(false);
            tabela1.getColumnModel().getColumn(3).setPreferredWidth(35);
        }

        bt_apagarProduto.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_bot_excluir.png"))); // NOI18N
        bt_apagarProduto.setText("Apagar Produto");
        bt_apagarProduto.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "borderWidth: 0; " +
                        "background: #f44336; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #da190b; " +
                        "pressedBackground: #c62828; " +
                        "font: bold");
        bt_apagarProduto.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                bt_apagarProdutoActionPerformed(evt);
            }
        });

        btBuscarProdutoAntecipado.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/buscar.png"))); // NOI18N
        btBuscarProdutoAntecipado.setText("Buscar Produto");
        btBuscarProdutoAntecipado.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "borderWidth: 0; " +
                        "background: #2196F3; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #1976D2; " +
                        "pressedBackground: #1565C0; " +
                        "font: bold");
        btBuscarProdutoAntecipado.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btBuscarProdutoAntecipadoActionPerformed(evt);
            }
        });

        bt_inserirProduto.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_bot_editar.png"))); // NOI18N
        bt_inserirProduto.setText("Inserir Produto");
        bt_inserirProduto.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "borderWidth: 0; " +
                        "background: #2196F3; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #1976D2; " +
                        "pressedBackground: #1565C0; " +
                        "font: bold");
        bt_inserirProduto.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                bt_inserirProdutoActionPerformed(evt);
            }
        });

        jPanel6.setBackground(new java.awt.Color(204, 204, 204));

        jLabel1.setFont(new java.awt.Font("Palatino Linotype", 0, 14)); // NOI18N
        jLabel1.setText("Já recebeu:");

        jLabel3.setFont(new java.awt.Font("Palatino Linotype", 0, 14)); // NOI18N
        jLabel3.setText("Desconto Negociado:");

        txtAntecipado.setFont(new java.awt.Font("Palatino Linotype", 0, 14)); // NOI18N
        txtAntecipado.setText("0.00");
        txtAntecipado.setFocusable(false);
        txtAntecipado.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                txtAntecipadoActionPerformed(evt);
            }
        });

        txtDescontoNegociado.setFont(new java.awt.Font("Palatino Linotype", 0, 14)); // NOI18N
        txtDescontoNegociado.setText("0,00");
        txtDescontoNegociado.setFocusable(false);
        txtDescontoNegociado.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                txtDescontoNegociadoActionPerformed(evt);
            }
        });

        bt_Antecipado.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_conta_recebe.png"))); // NOI18N
        bt_Antecipado.setText("Receber Antecipado");
        bt_Antecipado.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "borderWidth: 0; " +
                        "background: #4CAF50; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #45A049; " +
                        "pressedBackground: #3D8B40; " +
                        "font: bold");
        bt_Antecipado.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                bt_AntecipadoActionPerformed(evt);
            }
        });

        btNegociar.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_conta_paga.png"))); // NOI18N
        btNegociar.setText("Negociar Valor");
        btNegociar.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "borderWidth: 0; " +
                        "background: #FF9800; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #F57C00; " +
                        "pressedBackground: #E65100; " +
                        "font: bold");
        btNegociar.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btNegociarActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout jPanel6Layout = new javax.swing.GroupLayout(jPanel6);
        jPanel6.setLayout(jPanel6Layout);
        jPanel6Layout.setHorizontalGroup(
                jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel6Layout.createSequentialGroup()
                                .addGap(29, 29, 29)
                                .addGroup(jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addGroup(jPanel6Layout
                                                .createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING, false)
                                                .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel6Layout
                                                        .createSequentialGroup()
                                                        .addComponent(jLabel3, javax.swing.GroupLayout.DEFAULT_SIZE,
                                                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                                        .addPreferredGap(
                                                                javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                                        .addComponent(txtDescontoNegociado,
                                                                javax.swing.GroupLayout.PREFERRED_SIZE, 157,
                                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                                .addGroup(jPanel6Layout.createSequentialGroup()
                                                        .addComponent(jLabel1, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                                158, javax.swing.GroupLayout.PREFERRED_SIZE)
                                                        .addPreferredGap(
                                                                javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                        .addComponent(txtAntecipado,
                                                                javax.swing.GroupLayout.PREFERRED_SIZE, 157,
                                                                javax.swing.GroupLayout.PREFERRED_SIZE)))
                                        .addGroup(jPanel6Layout.createSequentialGroup()
                                                .addComponent(bt_Antecipado, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                        175, javax.swing.GroupLayout.PREFERRED_SIZE)
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                                .addComponent(btNegociar, javax.swing.GroupLayout.PREFERRED_SIZE, 175,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE)))
                                .addContainerGap(45, Short.MAX_VALUE)));
        jPanel6Layout.setVerticalGroup(
                jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel6Layout.createSequentialGroup()
                                .addContainerGap(24, Short.MAX_VALUE)
                                .addGroup(jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(bt_Antecipado)
                                        .addComponent(btNegociar))
                                .addGap(18, 18, 18)
                                .addGroup(jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jLabel1)
                                        .addComponent(txtAntecipado, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGap(18, 18, 18)
                                .addGroup(jPanel6Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jLabel3)
                                        .addComponent(txtDescontoNegociado, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGap(36, 36, 36)));

        javax.swing.GroupLayout jPanel5Layout = new javax.swing.GroupLayout(jPanel5);
        jPanel5.setLayout(jPanel5Layout);
        jPanel5Layout.setHorizontalGroup(
                jPanel5Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel5Layout.createSequentialGroup()
                                .addComponent(jPanel6, javax.swing.GroupLayout.DEFAULT_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                .addGap(10, 10, 10))
                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel5Layout.createSequentialGroup()
                                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                .addComponent(btBuscarProdutoAntecipado)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(bt_inserirProduto)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(bt_apagarProduto)
                                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                        .addGroup(jPanel5Layout.createSequentialGroup()
                                .addContainerGap()
                                .addComponent(jScrollPane2, javax.swing.GroupLayout.PREFERRED_SIZE, 386,
                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)));
        jPanel5Layout.setVerticalGroup(
                jPanel5Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel5Layout.createSequentialGroup()
                                .addContainerGap()
                                .addComponent(jScrollPane2, javax.swing.GroupLayout.PREFERRED_SIZE, 135,
                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                .addGroup(jPanel5Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(btBuscarProdutoAntecipado)
                                        .addComponent(bt_inserirProduto)
                                        .addComponent(bt_apagarProduto))
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(jPanel6, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)));

        alteradorPaineis.addTab("Antecipado", jPanel5);

        painelSecundario2.setLayer(alteradorPaineis, javax.swing.JLayeredPane.DEFAULT_LAYER);

        javax.swing.GroupLayout painelSecundario2Layout = new javax.swing.GroupLayout(painelSecundario2);
        painelSecundario2.setLayout(painelSecundario2Layout);
        painelSecundario2Layout.setHorizontalGroup(
                painelSecundario2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelSecundario2Layout.createSequentialGroup()
                                .addGap(0, 0, 0)
                                .addComponent(alteradorPaineis)));
        painelSecundario2Layout.setVerticalGroup(
                painelSecundario2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING,
                                painelSecundario2Layout.createSequentialGroup()
                                        .addGap(5, 5, 5)
                                        .addComponent(alteradorPaineis)));

        jButton1.setFont(new java.awt.Font("Segoe UI", 1, 18)); // NOI18N
        jButton1.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/bt_entrada_icone.png"))); // NOI18N
        jButton1.setText("ENTRADA");
        jButton1.setFocusable(false);
        jButton1.putClientProperty("FlatLaf.style",
                "arc: 15; " +
                        "borderWidth: 0; " +
                        "background: #4CAF50; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #45A049; " +
                        "pressedBackground: #3D8B40; " +
                        "font: bold 18");
        jButton1.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jButton1ActionPerformed(evt);
            }
        });

        jButton3.setFont(new java.awt.Font("Segoe UI", 1, 18)); // NOI18N
        jButton3.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/bt_saida_icone.png"))); // NOI18N
        jButton3.setText("SAÍDA");
        jButton3.putClientProperty("FlatLaf.style",
                "arc: 15; " +
                        "borderWidth: 0; " +
                        "background: #f44336; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #da190b; " +
                        "pressedBackground: #c62828; " +
                        "font: bold 18");
        jButton3.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jButton3ActionPerformed(evt);
            }
        });

        jButton2.setFont(new java.awt.Font("Segoe UI", 1, 16)); // NOI18N
        jButton2.setForeground(new java.awt.Color(255, 255, 255));
        jButton2.setText("CORTINA");
        jButton2.setFocusable(false);
        jButton2.putClientProperty("FlatLaf.style",
                "arc: 15; " +
                        "borderWidth: 0; " +
                        "background: #607D8B; " +
                        "foreground: #FFFFFF; " +
                        "hoverBackground: #546E7A; " +
                        "pressedBackground: #455A64; " +
                        "font: bold 16");
        jButton2.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jButton2ActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout jPanel2Layout = new javax.swing.GroupLayout(jPanel2);
        jPanel2.setLayout(jPanel2Layout);
        jPanel2Layout.setHorizontalGroup(
                jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel2Layout.createSequentialGroup()
                                .addContainerGap()
                                .addGroup(jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel2Layout
                                                .createSequentialGroup()
                                                .addGroup(jPanel2Layout
                                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING)
                                                        .addComponent(jSeparator5,
                                                                javax.swing.GroupLayout.Alignment.LEADING)
                                                        .addGroup(jPanel2Layout.createSequentialGroup()
                                                                .addGroup(jPanel2Layout.createParallelGroup(
                                                                        javax.swing.GroupLayout.Alignment.LEADING)
                                                                        .addComponent(jSeparator3,
                                                                                javax.swing.GroupLayout.Alignment.TRAILING)
                                                                        .addGroup(jPanel2Layout.createSequentialGroup()
                                                                                .addGap(132, 132, 132)
                                                                                .addGroup(jPanel2Layout
                                                                                        .createParallelGroup(
                                                                                                javax.swing.GroupLayout.Alignment.LEADING)
                                                                                        .addComponent(jLabel5)
                                                                                        .addComponent(lblPermissao))
                                                                                .addGap(32, 32, 32)
                                                                                .addGroup(jPanel2Layout
                                                                                        .createParallelGroup(
                                                                                                javax.swing.GroupLayout.Alignment.LEADING)
                                                                                        .addComponent(lblCargo)
                                                                                        .addComponent(lblUsuario))
                                                                                .addGap(0, 0, Short.MAX_VALUE)))
                                                                .addGap(35, 35, 35)))
                                                .addGap(17, 17, 17))
                                        .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, jPanel2Layout
                                                .createSequentialGroup()
                                                .addGroup(jPanel2Layout
                                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING)
                                                        .addGroup(jPanel2Layout.createSequentialGroup()
                                                                .addGap(6, 6, 6)
                                                                .addComponent(jButton1,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE, 164,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(jButton2,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE, 98,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                                                .addPreferredGap(
                                                                        javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                                .addComponent(jButton3,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE, 164,
                                                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                                                .addGap(0, 0, Short.MAX_VALUE))
                                                        .addComponent(painelSecundario2))
                                                .addGap(12, 12, 12))))
                        .addGroup(jPanel2Layout.createSequentialGroup()
                                .addGap(195, 195, 195)
                                .addComponent(jLabel2)
                                .addGap(0, 0, Short.MAX_VALUE)));
        jPanel2Layout.setVerticalGroup(
                jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(jPanel2Layout.createSequentialGroup()
                                .addGap(9, 9, 9)
                                .addComponent(jLabel2)
                                .addGap(18, 18, 18)
                                .addComponent(jSeparator3, javax.swing.GroupLayout.PREFERRED_SIZE, 10,
                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addGap(0, 0, 0)
                                .addGroup(jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jLabel5)
                                        .addComponent(lblUsuario))
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addGroup(jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(lblPermissao)
                                        .addComponent(lblCargo))
                                .addGap(0, 0, 0)
                                .addComponent(jSeparator5, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                .addGroup(jPanel2Layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                        .addComponent(jButton1)
                                        .addComponent(jButton3)
                                        .addComponent(jButton2, javax.swing.GroupLayout.PREFERRED_SIZE, 52,
                                                javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGap(1, 1, 1)
                                .addComponent(painelSecundario2, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addContainerGap()));

        jScrollPane1.setViewportView(jPanel2);

        painelQuartos.setBackground(new java.awt.Color(0, 0, 0));
        painelQuartos.setLayout(new java.awt.GridLayout(1, 0));

        tabela.setLayout(new java.awt.GridLayout(1, 0));

        srPane.setMaximumSize(new java.awt.Dimension(1500, 1500));
        srPane.setMinimumSize(new java.awt.Dimension(200, 200));

        javax.swing.GroupLayout srPaneLayout = new javax.swing.GroupLayout(srPane);
        srPane.setLayout(srPaneLayout);
        srPaneLayout.setHorizontalGroup(
                srPaneLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 981, Short.MAX_VALUE));
        srPaneLayout.setVerticalGroup(
                srPaneLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGap(0, 556, Short.MAX_VALUE));

        painelBotton.setBackground(new java.awt.Color(248, 249, 250)); // Bootstrap bg-light
        // painelBotton.putClientProperty("FlatLaf.style",
        // "background: linear-gradient(to bottom, #f8f9fa, #e9ecef)");
        painelBotton
                .setBorder(javax.swing.BorderFactory.createMatteBorder(1, 0, 0, 0, new java.awt.Color(222, 226, 230)));
        painelBotton.setMaximumSize(new java.awt.Dimension(3000, 82));
        painelBotton.setMinimumSize(new java.awt.Dimension(100, 74));

        labelHora.setFont(new java.awt.Font("Segoe UI", 1, 16)); // NOI18N
        labelHora.setForeground(new java.awt.Color(33, 37, 41)); // Bootstrap dark
        labelHora.setText("hora hora hora");

        labelData.setFont(new java.awt.Font("Segoe UI", 1, 16)); // NOI18N
        labelData.setForeground(new java.awt.Color(33, 37, 41)); // Bootstrap dark
        labelData.setText("data data data");

        lblAlarmeAtivo.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/bell.png"))); // NOI18N

        painelReservasProximas.setBackground(new java.awt.Color(255, 255, 255));
        painelReservasProximas.putClientProperty("FlatLaf.style",
                "arc: 10; " +
                        "border: 1,1,1,1,#dee2e6,1,10");
        painelReservasProximas.setMaximumSize(new java.awt.Dimension(760, 62));
        painelReservasProximas.setMinimumSize(new java.awt.Dimension(460, 52));
        painelReservasProximas.setPreferredSize(new java.awt.Dimension(620, 54));

        labelReservas.setFont(new java.awt.Font("Segoe UI", 0, 13)); // NOI18N
        labelReservas.setForeground(new java.awt.Color(73, 80, 87)); // Bootstrap secondary
        labelReservas.setText("txt");

        javax.swing.GroupLayout painelReservasProximasLayout = new javax.swing.GroupLayout(painelReservasProximas);
        painelReservasProximas.setLayout(painelReservasProximasLayout);
        painelReservasProximasLayout.setHorizontalGroup(
                painelReservasProximasLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelReservasProximasLayout.createSequentialGroup()
                                .addGap(14, 14, 14)
                                .addComponent(labelReservas, javax.swing.GroupLayout.DEFAULT_SIZE, 592,
                                        Short.MAX_VALUE)
                                .addGap(14, 14, 14)));
        painelReservasProximasLayout.setVerticalGroup(
                painelReservasProximasLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelReservasProximasLayout.createSequentialGroup()
                                .addGap(6, 6, 6)
                                .addComponent(labelReservas, javax.swing.GroupLayout.DEFAULT_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                .addGap(6, 6, 6)));

        painelStatusConexao = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        painelStatusConexao.setOpaque(false);
        lblStatusInternet = criarBadgeStatusRodape("Internet: Verificando...", new Color(241, 245, 249), new Color(203, 213, 225), new Color(71, 85, 105));
        lblStatusSincronia = criarBadgeStatusRodape("Sincronia: OK", new Color(240, 253, 244), new Color(187, 247, 208), new Color(22, 101, 52));
        painelStatusConexao.add(lblStatusInternet);
        painelStatusConexao.add(lblStatusSincronia);

        javax.swing.GroupLayout painelBottonLayout = new javax.swing.GroupLayout(painelBotton);
        painelBotton.setLayout(painelBottonLayout);
        painelBottonLayout.setHorizontalGroup(
                painelBottonLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelBottonLayout.createSequentialGroup()
                                .addGap(18, 18, 18)
                                .addComponent(painelReservasProximas, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 40,
                                        Short.MAX_VALUE)
                                .addComponent(lblAlarmeAtivo, javax.swing.GroupLayout.PREFERRED_SIZE, 44,
                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addGap(8, 8, 8)
                                .addComponent(painelStatusConexao, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addComponent(labelData)
                                .addComponent(labelHora)
                                .addGap(18, 18, 18)));
        painelBottonLayout.setVerticalGroup(
                painelBottonLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(painelBottonLayout.createSequentialGroup()
                                .addGap(10, 10, 10)
                                .addGroup(painelBottonLayout
                                        .createParallelGroup(javax.swing.GroupLayout.Alignment.CENTER)
                                        .addComponent(painelReservasProximas, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                54, javax.swing.GroupLayout.PREFERRED_SIZE)
                                        .addComponent(lblAlarmeAtivo)
                                        .addComponent(painelStatusConexao, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                        .addComponent(labelData)
                                        .addComponent(labelHora))
                                .addGap(10, 10, 10)));

        btCadastros.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/cadastro.png"))); // NOI18N
        btCadastros.setText("Geral    |");
        btCadastros.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));

        btQuartos.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_quarto.png"))); // NOI18N
        btQuartos.setText("Quartos");
        btQuartos.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btQuartos.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                btQuartosMouseClicked(evt);
            }
        });
        btQuartos.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btQuartosActionPerformed(evt);
            }
        });
        btCadastros.add(btQuartos);

        btFuncionario.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_funcionario.png"))); // NOI18N
        btFuncionario.setText("Funcionários");
        btFuncionario.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btFuncionario.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                btFuncionarioMouseClicked(evt);
            }
        });
        btFuncionario.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btFuncionarioActionPerformed(evt);
            }
        });
        btCadastros.add(btFuncionario);
        btCadastros.add(jMenu2);

        btCadastros.addSeparator();

        JMenuItem menuDatasEspeciais = new javax.swing.JMenuItem();
        menuDatasEspeciais.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_rela_financeiro.png")));
        menuDatasEspeciais.setText("Datas Especiais (Tarifas)");
        menuDatasEspeciais.addActionListener(evt -> {
            if (!isCargoAdmin()) {
                JOptionPane.showMessageDialog(this, "Apenas administradores podem gerenciar Datas Especiais.", "Acesso Negado", JOptionPane.WARNING_MESSAGE);
                return;
            }
            new com.motelinteligente.telas.modernas.DatasEspeciaisModerno().setVisible(true);
        });
        btCadastros.add(menuDatasEspeciais);

        JMenuItem menuVitrineOnline = new javax.swing.JMenuItem();
        menuVitrineOnline.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_editar.png")));
        menuVitrineOnline.setText("Vitrine Online (Configurar)");
        menuVitrineOnline.addActionListener(evt -> {
            if (!isCargoAdmin()) {
                JOptionPane.showMessageDialog(this, "Apenas administradores podem configurar a Vitrine Online.", "Acesso Negado", JOptionPane.WARNING_MESSAGE);
                return;
            }
            new com.motelinteligente.telas.modernas.VitrineConfigModerno().setVisible(true);
        });
        btCadastros.add(menuVitrineOnline);

        jMenuBar1.add(btCadastros);

        jMenu2.setIcon(new javax.swing.ImageIcon(
                getClass().getResource("/imagens/businesspackage_additionalpackage_box_add_insert_negoci_2335.png"))); // NOI18N
        jMenu2.setText("Produtos");
        jMenu2.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        jMenu2.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jMenu2ActionPerformed(evt);
            }
        });

        menuCadastraProduto.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_bot_editar.png"))); // NOI18N
        menuCadastraProduto.setText("Cadastro Produtos");
        menuCadastraProduto.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuCadastraProduto.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuCadastraProdutoActionPerformed(evt);
            }
        });
        jMenu2.add(menuCadastraProduto);

        menuVerProdutos.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_produtos.png"))); // NOI18N
        menuVerProdutos.setText("Ver Produtos");
        menuVerProdutos.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuVerProdutos.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuVerProdutosActionPerformed(evt);
            }
        });
        jMenu2.add(menuVerProdutos);

        menuCardapio = new javax.swing.JMenuItem();
        menuCardapio.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_produtos.png"))); 
        menuCardapio.setText("Cardápio Online");
        menuCardapio.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                abrirUrl("https://motelinteligente.com/cardapio.php?filial=" + com.motelinteligente.dados.CarregarVariaveis.getFilial());
            }
        });
        jMenu2.add(menuCardapio);

        menuQrCodeCardapio = new javax.swing.JMenuItem();
        menuQrCodeCardapio.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_hospede.png"))); 
        menuQrCodeCardapio.setText("Gerar QR Code Cardápio");
        menuQrCodeCardapio.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                abrirUrl("https://motelinteligente.com/qrcode.php?filial=" + com.motelinteligente.dados.CarregarVariaveis.getFilial());
            }
        });
        jMenu2.add(menuQrCodeCardapio);

        menuCaixaBt.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/financeiro.png"))); // NOI18N
        menuCaixaBt.setText("Caixa");
        menuCaixaBt.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuCaixaBt.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                menuCaixaBtMouseClicked(evt);
            }
        });
        menuCaixaBt.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuCaixaBtActionPerformed(evt);
            }
        });

        jMenu5.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/relatorios.png"))); // NOI18N
        jMenu5.setText("Financeiro   |");
        jMenu5.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));

        menuFinanceiroCaixa = new javax.swing.JMenuItem();
        menuFinanceiroCaixa.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_registradora.png"))); // NOI18N
        menuFinanceiroCaixa.setText("Caixa");
        menuFinanceiroCaixa.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuFinanceiroCaixa.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuFinanceiroCaixaActionPerformed(evt);
            }
        });
        jMenu5.add(menuFinanceiroCaixa);

        jMenu16.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_rela_financeiro.png"))); // NOI18N
        jMenu16.setText("Relatórios");
        jMenu16.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));

        btConfereCaixa.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_rela_financeiro.png"))); // NOI18N
        btConfereCaixa.setText("Conferencia de Caixas");
        btConfereCaixa.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btConfereCaixa.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btConfereCaixaActionPerformed(evt);
            }
        });
        jMenu16.add(btConfereCaixa);

        btConfereLocacao.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_hospede.png"))); // NOI18N
        btConfereLocacao.setText("Relatório de Locações");
        btConfereLocacao.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btConfereLocacao.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                btConfereLocacaoActionPerformed(evt);
            }
        });
        jMenu16.add(btConfereLocacao);

        menuRelaVenProdutos
                .setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_rela_produto.png"))); // NOI18N
        menuRelaVenProdutos.setText("Relatório Produtos Vendidos");
        menuRelaVenProdutos.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuRelaVenProdutos.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuRelaVenProdutosActionPerformed(evt);
            }
        });
        jMenu16.add(menuRelaVenProdutos);

        menuRelAuto = new javax.swing.JMenuItem();
        menuRelAuto.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_produtos.png"))); // NOI18N
        menuRelAuto.setText("Autoatendimento (Totem)");
        menuRelAuto.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuRelAuto.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                new TelaAutoAtendimento().setVisible(true);
            }
        });
        jMenu16.add(menuRelAuto);

        menuFluxoCaixa = new javax.swing.JMenuItem();
        menuFluxoCaixa.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_balanco.png"))); // NOI18N
        menuFluxoCaixa.setText("Fluxo de Caixa");
        menuFluxoCaixa.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuFluxoCaixa.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuFluxoCaixaActionPerformed(evt);
            }
        });
        jMenu16.add(menuFluxoCaixa);

        jMenu5.add(jMenu16);

        menuVendaAvulsa = new javax.swing.JMenuItem();
        menuVendaAvulsa.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_vender.png"))); // NOI18N
        menuVendaAvulsa.setText("Venda Avulsa");
        menuVendaAvulsa.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuVendaAvulsa.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuVendaAvulsaActionPerformed(evt);
            }
        });
        jMenu5.add(menuVendaAvulsa);

        menuDespesas = new javax.swing.JMenuItem();
        menuDespesas.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_conta_paga.png"))); // NOI18N
        menuDespesas.setText("Lançar Despesa");
        menuDespesas.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuDespesas.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuDespesasActionPerformed(evt);
            }
        });
        jMenu5.add(menuDespesas);

        jMenuBar1.add(jMenu5);

        btConferencia.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/musica.png"))); // NOI18N
        btConferencia.setText("Conferência (F2)");
        btConferencia.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btConferencia.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                btConferenciaMouseClicked(evt);
            }
        });
        jMenuBar1.add(btConferencia);

        btFerramentas.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/ferramentas.png"))); // NOI18N
        btFerramentas.setText("Ferramentas   |");
        btFerramentas.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));

        menuConfigAd.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_editar.png"))); // NOI18N
        menuConfigAd.setText("Configurações Adicionais");
        menuConfigAd.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuConfigAd.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                menuConfigAdMouseClicked(evt);
            }
        });
        menuConfigAd.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuConfigAdActionPerformed(evt);
            }
        });
        btFerramentas.add(menuConfigAd);

        menuSobSistema.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/icon_entrar.png"))); // NOI18N
        menuSobSistema.setText("Auto Atendimento");
        menuSobSistema.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuSobSistema.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                menuSobSistemaMouseClicked(evt);
            }
        });
        menuSobSistema.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuSobSistemaActionPerformed(evt);
            }
        });
        btFerramentas.add(menuSobSistema);

        jMenuBar1.add(btFerramentas);

        btDespertador.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/alarme.png"))); // NOI18N
        btDespertador.setText("Despertador");
        btDespertador.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        btDespertador.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                btDespertadorMouseClicked(evt);
            }
        });
        jMenuBar1.add(btDespertador);

        menuReservas.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/reservas.png"))); // NOI18N
        menuReservas.setText("Reservas");
        menuReservas.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuReservas.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                menuReservasMouseClicked(evt);
            }
        });
        menuReservas.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuReservasActionPerformed(evt);
            }
        });
        jMenuBar1.add(menuReservas);

        menuSistema.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/seguranca.png"))); // NOI18N
        menuSistema.setText("Sistema");
        menuSistema.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuSistema.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                menuSistemaMouseClicked(evt);
            }
        });
        menuSistema.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuSistemaActionPerformed(evt);
            }
        });

        /*
        menuResBackup.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/relatorios.png"))); // NOI18N
        menuResBackup.setText("Mostra Cache Atual");
        menuResBackup.setCursor(new java.awt.Cursor(java.awt.Cursor.DEFAULT_CURSOR));
        menuResBackup.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                menuResBackupActionPerformed(evt);
            }
        });
        menuSistema.add(menuResBackup);
        */

        jMenuItem1.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/consumo.png"))); // NOI18N
        jMenuItem1.setText("Atualizar & Sincronizar");
        jMenuItem1.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                jMenuItem1ActionPerformed(evt);
            }
        });
        menuSistema.add(jMenuItem1);

        jMenuBar1.add(menuSistema);

        

        setJMenuBar(jMenuBar1);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
                layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(layout.createSequentialGroup()
                                .addContainerGap()
                                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addGroup(layout.createSequentialGroup()
                                                .addComponent(srPane, 0,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE,
                                                        Short.MAX_VALUE)
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                .addComponent(painelQuartos, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                                .addGap(0, 0, 0)
                                                .addComponent(tabela, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE)
                                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                                .addComponent(jScrollPane1, javax.swing.GroupLayout.PREFERRED_SIZE, 468,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE))
                                        .addComponent(painelBotton, javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))));
        layout.setVerticalGroup(
                layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(layout.createSequentialGroup()
                                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addComponent(tabela, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                javax.swing.GroupLayout.PREFERRED_SIZE)
                                        .addGroup(layout.createSequentialGroup()
                                                .addGap(139, 139, 139)
                                                .addComponent(painelQuartos, javax.swing.GroupLayout.PREFERRED_SIZE,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE))
                                        .addComponent(jScrollPane1, 0,
                                                javax.swing.GroupLayout.DEFAULT_SIZE,
                                                Short.MAX_VALUE)
                                        .addGroup(layout.createSequentialGroup()
                                                .addContainerGap()
                                                .addComponent(srPane, 0,
                                                        javax.swing.GroupLayout.DEFAULT_SIZE,
                                                        javax.swing.GroupLayout.PREFERRED_SIZE)))
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                .addComponent(painelBotton, javax.swing.GroupLayout.DEFAULT_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                                .addContainerGap()));

        painelBotton.getAccessibleContext().setAccessibleName("");

        getAccessibleContext().setAccessibleDescription("");

        pack();
        setLocationRelativeTo(null);
    }// </editor-fold>//GEN-END:initComponents

    private void menuReservasMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_menuReservasMouseClicked
        new GerenciarReservasModerno().setVisible(true);
    }// GEN-LAST:event_menuReservasMouseClicked

    private void formWindowOpened(java.awt.event.WindowEvent evt) {// GEN-FIRST:event_formWindowOpened
        configGlobal config = configGlobal.getInstance();
        setLabel(config.getUsuario(), config.getCargoUsuario());
        // Mostra os quartos inicialmente
        mostraQuartos();
        if (config.getCaixa() == 0) {
            new CaixaFrameModerno().setVisible(true);
        }

        if (config.getCargoUsuario().equals("comum")) {
            btFerramentas.setEnabled(false);
            btCadastros.setEnabled(false);
            menuCadastraProduto.setEnabled(false);
        }

        String cargoUser = config.getCargoUsuario();
        if (!"admin".equals(cargoUser) && !"gerente".equals(cargoUser)) {
            jMenu16.setEnabled(false);
        }

        // carrega o numero de alarmes ativos ao iniciar o sistema
        try (Connection conn = new fazconexao().conectar();
                Statement stmt = conn.createStatement();
                ResultSet rs = stmt.executeQuery(" SELECT COUNT(*) AS total FROM alarmes ")) {
            if (rs.next()) {
                int alarmesAtivos = rs.getInt("total");
                config.setAlarmesAtivos(alarmesAtivos);
            }
        } catch (SQLException ex) {
            logger.error("Erro ao carregar número de alarmes ativos", ex);
        }

        // Atualiza a data na interface
        Date dataSistema = new Date();
        SimpleDateFormat formato = new SimpleDateFormat("dd/MM/yyyy");
        labelData.setText(formato.format(dataSistema));

        // Listener em tempo real: qualquer mudança (local, MQTT, totem, checkout) atualiza cards e painel imediatamente
        listenerMudanca = () -> SwingUtilities.invokeLater(() -> {
            configGlobal.getInstance().setMudanca(false);
            atualizarTelaInstantaneo();
        });
        config.adicionarListenerMudanca(listenerMudanca);

        // Utiliza java.util.Timer para atualizar a hora a cada 1 segundo de forma fluida
        Timer timer = new Timer();
        timer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                // 1. Atualização ultra-leve da hora (sempre roda)
                String horaFormatada = String.format("%1$tH:%1$tM:%1$tS", Calendar.getInstance());
                SwingUtilities.invokeLater(() -> labelHora.setText(horaFormatada));

                // 2. Fallback de segurança caso alguma flag ainda esteja ativa
                configGlobal config = configGlobal.getInstance();
                if (config.getMudanca()) {
                    SwingUtilities.invokeLater(() -> {
                        config.setMudanca(false);
                        atualizarTelaInstantaneo();
                    });
                }
            }
        }, 0, 1000);
        Timer alarmeTimer = new Timer();
        alarmeTimer.scheduleAtFixedRate(new TimerTask() {

            @Override
            public void run() {
                configGlobal config = configGlobal.getInstance();

                // Sincronizar contagem com o banco de dados
                try (Connection conn = new fazconexao().conectar();
                        Statement stmt = conn.createStatement();
                        ResultSet rs = stmt.executeQuery(" SELECT COUNT(*) AS total FROM alarmes ")) {
                    if (rs.next()) {
                        int alarmesAtivos = rs.getInt("total");
                        config.setAlarmesAtivos(alarmesAtivos);
                    }
                } catch (SQLException ex) {
                    logger.error("Erro ao sincronizar número de alarmes ativos", ex);
                }

                if (config.getAlarmesAtivos() > 0) {
                    lblAlarmeAtivo.setVisible(true);
                    checkAlarmsToRing();
                } else {
                    lblAlarmeAtivo.setVisible(false);
                }
            }
        }, 0, 60 * 1000); // Verifica a cada 1 minuto

        // Utiliza outro java.util.Timer para verificar os quartos a cada 20 segundos
        Timer outroTimer = new Timer();
        outroTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                SwingUtilities.invokeLater(() -> {
                    mostraQuartos();
                    focoQuarto();
                });
            }
        }, 20000, 20000); // Atualiza a cada 20 segundos na EDT sem destruir cards desnecessariamente
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);
        scheduler.scheduleAtFixedRate(() -> {
            verificarReservasProximas();
        }, 0, 1, TimeUnit.MINUTES);
        // Tarefa 2: Roda a cada 3 horas (a que você pediu)
        scheduler.scheduleAtFixedRate(() -> {
            verificarMensalidade();
        }, 0, 3, TimeUnit.HOURS);

        iniciarMonitorStatusRodape();
        com.motelinteligente.service.TelemetriaService.getInstance().iniciar();

        // verificarPopupFiscal();
    }

    private String getSistemaProperty() {
        return com.motelinteligente.service.MensalidadeService.getInstance().getSistemaProperty();
    }

    public void verificarMensalidade() {
        com.motelinteligente.service.MensalidadeService.getInstance().verificarMensalidade();
    }

    private void verificarPopupFiscal() {
        new Thread(() -> {
            try {
                Thread.sleep(5000); // Wait 5 seconds after startup
                try (java.sql.Connection link = new com.motelinteligente.dados.fazconexao().conectar()) {
                    String sqlConfig = "SELECT status_modulo_fiscal FROM configuracoes LIMIT 1";
                    try (java.sql.PreparedStatement stmt = link.prepareStatement(sqlConfig); java.sql.ResultSet rs = stmt.executeQuery()) {
                        if (rs.next()) {
                            boolean ativo = rs.getBoolean("status_modulo_fiscal");
                            SwingUtilities.invokeLater(() -> {
                                com.motelinteligente.telas.PopupFiscalAd.verificarExibicao(this, ativo);
                            });
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    private void adicionarMenuMensalidade() {
        JMenuItem itemMensalidade = new JMenuItem("Mensalidade");
        try {
            itemMensalidade.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/bill_payment_note_icon_143263.png")));
        } catch (Exception e) {
            // Caso o icone não exista, ignora
        }
        itemMensalidade.addActionListener(e -> new TelaMensalidade().setVisible(true));
        menuSistema.add(itemMensalidade);

        // Adiciona atalho para Painel de Testes Físicos da Controtec
        /*JMenuItem itemTesteControtec = new JMenuItem("Testes Físicos Controtec");
        itemTesteControtec.addActionListener(e -> new TelaTesteControtec().setVisible(true));
        menuSistema.add(itemTesteControtec);*/
    }

    private void customizarAbas() {
        // Estilização moderna para as abas do inspetor de suíte
        alteradorPaineis.putClientProperty("JTabbedPane.tabType", "card");
        alteradorPaineis.putClientProperty("JTabbedPane.showTabSeparators", false);
        alteradorPaineis.putClientProperty("JTabbedPane.tabHeight", 40);
        alteradorPaineis.putClientProperty("JTabbedPane.tabInsets", new Insets(0, 22, 0, 22));
        alteradorPaineis.putClientProperty("FlatLaf.style",
                "selectedBackground: #0F172A; " +
                "selectedForeground: #FFFFFF; " +
                "foreground: #475569; " +
                "hoverColor: #E2E8F0; " +
                "underlineColor: #0F172A");
        alteradorPaineis.setFont(new Font("Segoe UI", Font.BOLD, 13));
        alteradorPaineis.setCursor(new java.awt.Cursor(java.awt.Cursor.HAND_CURSOR));
    }

    /**
     * Aplica upgrade visual moderno à TelaPrincipal mantendo todas as posições
     * e fluxos operacionais intactos.
     */
    private void aplicarEstiloModernoTelaPrincipal() {
        Color bgCanvas = new Color(238, 242, 246);    // Slate-100 suave
        Color borderSubtle = new Color(226, 232, 240); // Slate-200
        Color slate900 = new Color(15, 23, 42);
        Color slate700 = new Color(51, 65, 85);
        Color slate500 = new Color(100, 116, 139);
        java.awt.Cursor handCursor = new java.awt.Cursor(java.awt.Cursor.HAND_CURSOR);

        // 1. Fundo geral da janela e áreas centrais
        getContentPane().setBackground(bgCanvas);
        srPane.setBackground(bgCanvas);
        painelQuartos.setBackground(bgCanvas);
        tabela.setBackground(bgCanvas);

        // 2. Barra de Menu superior limpa e moderna
        jMenuBar1.setBackground(Color.WHITE);
        jMenuBar1.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, borderSubtle),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)));

        btCadastros.setText("Geral");
        jMenu5.setText("Financeiro");
        btFerramentas.setText("Ferramentas");

        Font menuFont = new Font("Segoe UI", Font.BOLD, 13);
        for (int i = 0; i < jMenuBar1.getMenuCount(); i++) {
            javax.swing.JMenu m = jMenuBar1.getMenu(i);
            if (m != null) {
                m.setFont(menuFont);
                m.setForeground(slate900);
                m.setCursor(handCursor);
                m.setMargin(new Insets(5, 10, 5, 10));
            }
        }

        // 3. Painel Lateral Direito (Sidebar) - Logo nítida e tipografia moderna
        jScrollPane1.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, borderSubtle));
        jPanel2.setBackground(Color.WHITE);

        try {
            java.net.URL logoUrl = getClass().getResource("/imagens/iconeMotel.png");
            if (logoUrl != null) {
                java.awt.image.BufferedImage orig = javax.imageio.ImageIO.read(logoUrl);
                if (orig != null) {
                    int size = 58;
                    java.awt.image.BufferedImage scaled = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    java.awt.Graphics2D g2 = scaled.createGraphics();
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.drawImage(orig, 0, 0, size, size, null);
                    g2.dispose();
                    jLabel2.setIcon(new javax.swing.ImageIcon(scaled));
                }
            }
        } catch (Exception ex) {
            logger.warn("Não foi possível carregar logo em alta resolução na barra lateral", ex);
        }

        jSeparator3.setForeground(borderSubtle);
        jSeparator5.setForeground(borderSubtle);

        jLabel5.setFont(new Font("Segoe UI", Font.BOLD, 13));
        jLabel5.setForeground(slate500);
        lblPermissao.setFont(new Font("Segoe UI", Font.BOLD, 13));
        lblPermissao.setForeground(slate500);
        lblUsuario.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblUsuario.setForeground(slate900);
        lblCargo.setFont(new Font("Segoe UI", Font.BOLD, 14));
        lblCargo.setForeground(slate900);

        // 4. Botões de Portão (ENTRADA / CORTINA / SAÍDA) com cores refinadas
        jButton1.setCursor(handCursor);
        jButton1.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 0; focusWidth: 0; margin: 4,6,4,6; " +
                "background: #16A34A; foreground: #FFFFFF; " +
                "hoverBackground: #15803D; pressedBackground: #166534; " +
                "font: bold 14");

        jButton2.setCursor(handCursor);
        jButton2.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 0; focusWidth: 0; margin: 4,6,4,6; " +
                "background: #475569; foreground: #FFFFFF; " +
                "hoverBackground: #334155; pressedBackground: #1E293B; " +
                "font: bold 13");

        jButton3.setCursor(handCursor);
        jButton3.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 0; focusWidth: 0; margin: 4,6,4,6; " +
                "background: #DC2626; foreground: #FFFFFF; " +
                "hoverBackground: #B91C1C; pressedBackground: #991B1B; " +
                "font: bold 14");

        // 5. Inspetor da Suíte - Aba Principal
        Color bgInicialPainel = new Color(248, 250, 252);
        painelSecundario2.setBackground(Color.WHITE);
        painelSecundario.setBackground(bgInicialPainel);

        jPanel3.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(255, 255, 255, 70)),
                BorderFactory.createEmptyBorder(6, 4, 8, 4)));

        lblNumero.setFont(new Font("Segoe UI", Font.BOLD, 34));

        botaoStatus.setFont(new Font("Segoe UI", Font.BOLD, 13));
        botaoStatus.setCursor(handCursor);
        botaoStatus.putClientProperty("FlatLaf.style",
                "arc: 10; background: #FFFFFF; foreground: #0F172A; " +
                "hoverBackground: #F1F5F9; pressedBackground: #E2E8F0; " +
                "borderColor: #CBD5E1; borderWidth: 1; focusWidth: 0; font: bold 13");

        jButton4.setCursor(handCursor);
        jButton4.setToolTipText("Acionar portão da suíte selecionada");
        jButton4.putClientProperty("FlatLaf.style",
                "arc: 10; background: #FFFFFF; " +
                "hoverBackground: #F1F5F9; pressedBackground: #E2E8F0; " +
                "borderColor: #CBD5E1; borderWidth: 1; focusWidth: 0");

        lblEntrada.setFont(new Font("Segoe UI", Font.BOLD, 17));

        Font lblMetricFont = new Font("Segoe UI", Font.BOLD, 14);
        Font valMetricFont = new Font("Segoe UI", Font.BOLD, 14);
        jLabel7.setFont(lblMetricFont);
        jLabel8.setFont(lblMetricFont);
        jLabel9.setFont(lblMetricFont);
        jLabel10.setFont(lblMetricFont);
        jLabel11.setFont(lblMetricFont);
        jLabel12.setFont(lblMetricFont);
        jLabel13.setFont(lblMetricFont);
        lblValorQuarto.setFont(valMetricFont);
        lblValorConsumo.setFont(valMetricFont);
        lblHoraAdicional.setFont(valMetricFont);

        txtPessoas.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txtPessoas.setHorizontalAlignment(javax.swing.JTextField.CENTER);
        txtPessoas.putClientProperty("FlatLaf.style",
                "arc: 8; background: #FFFFFF; foreground: #0F172A; " +
                "borderColor: #CBD5E1; focusedBorderColor: #0F172A; focusWidth: 2");

        // Botões de ação da suíte (sem itálico antigo, alto contraste em qualquer cor de status)
        botaoIniciar.setFont(new Font("Segoe UI", Font.BOLD, 16));
        botaoIniciar.setCursor(handCursor);
        botaoIniciar.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 0; focusWidth: 0; " +
                "background: #0F172A; foreground: #FFFFFF; " +
                "hoverBackground: #1E293B; pressedBackground: #334155; " +
                "margin: 8,16,8,16; font: bold 16");

        botaoEncerrar.setFont(new Font("Segoe UI", Font.BOLD, 16));
        botaoEncerrar.setCursor(handCursor);
        botaoEncerrar.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 1; borderColor: #E2E8F0; focusWidth: 0; " +
                "background: #FFFFFF; foreground: #B91C1C; " +
                "hoverBackground: #FEF2F2; pressedBackground: #FEE2E2; " +
                "margin: 8,16,8,16; font: bold 16");

        botaoTroca.setFont(new Font("Segoe UI", Font.BOLD, 15));
        botaoTroca.setCursor(handCursor);
        botaoTroca.putClientProperty("FlatLaf.style",
                "arc: 12; borderWidth: 0; focusWidth: 0; " +
                "background: #1E293B; foreground: #FFFFFF; " +
                "hoverBackground: #334155; pressedBackground: #0F172A; " +
                "margin: 8,16,8,16; font: bold 15");

        aplicarContrastePainelSecundario(bgInicialPainel);

        // 6. Inspetor da Suíte - Aba Antecipado (Tabela e Card Financeiro)
        jPanel5.setBackground(new Color(248, 250, 252));
        jScrollPane2.setBorder(BorderFactory.createLineBorder(borderSubtle, 1));
        jScrollPane2.getViewport().setBackground(Color.WHITE);

        tabela1.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        tabela1.setRowHeight(28);
        tabela1.setShowHorizontalLines(true);
        tabela1.setShowVerticalLines(false);
        tabela1.setGridColor(borderSubtle);
        tabela1.setSelectionBackground(new Color(219, 234, 254));
        tabela1.setSelectionForeground(slate900);
        JTableHeader headerTabela1 = tabela1.getTableHeader();
        if (headerTabela1 != null) {
            headerTabela1.setFont(new Font("Segoe UI", Font.BOLD, 12));
            headerTabela1.setBackground(new Color(241, 245, 249));
            headerTabela1.setForeground(slate700);
            headerTabela1.setPreferredSize(new Dimension(headerTabela1.getPreferredSize().width, 32));
        }

        btBuscarProdutoAntecipado.setCursor(handCursor);
        btBuscarProdutoAntecipado.putClientProperty("FlatLaf.style",
                "arc: 8; borderWidth: 0; focusWidth: 0; " +
                "background: #2563EB; foreground: #FFFFFF; " +
                "hoverBackground: #1D4ED8; pressedBackground: #1E40AF; font: bold 12");

        bt_inserirProduto.setCursor(handCursor);
        bt_inserirProduto.putClientProperty("FlatLaf.style",
                "arc: 8; borderWidth: 0; focusWidth: 0; " +
                "background: #0284C7; foreground: #FFFFFF; " +
                "hoverBackground: #0369A1; pressedBackground: #075985; font: bold 12");

        bt_apagarProduto.setCursor(handCursor);
        bt_apagarProduto.putClientProperty("FlatLaf.style",
                "arc: 8; borderWidth: 0; focusWidth: 0; " +
                "background: #DC2626; foreground: #FFFFFF; " +
                "hoverBackground: #B91C1C; pressedBackground: #991B1B; font: bold 12");

        jPanel6.setBackground(Color.WHITE);
        jPanel6.putClientProperty("FlatLaf.style",
                "arc: 12; border: 1,1,1,1,#E2E8F0,1,12; background: #FFFFFF");

        jLabel1.setFont(new Font("Segoe UI", Font.BOLD, 13));
        jLabel1.setForeground(slate700);
        jLabel3.setFont(new Font("Segoe UI", Font.BOLD, 13));
        jLabel3.setForeground(slate700);

        String styleReadOnly = "arc: 8; background: #F8FAFC; foreground: #0F172A; borderColor: #CBD5E1; margin: 4,10,4,10";
        txtAntecipado.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txtAntecipado.putClientProperty("FlatLaf.style", styleReadOnly);
        txtDescontoNegociado.setFont(new Font("Segoe UI", Font.BOLD, 14));
        txtDescontoNegociado.putClientProperty("FlatLaf.style", styleReadOnly);

        bt_Antecipado.setCursor(handCursor);
        bt_Antecipado.putClientProperty("FlatLaf.style",
                "arc: 10; borderWidth: 0; focusWidth: 0; " +
                "background: #16A34A; foreground: #FFFFFF; " +
                "hoverBackground: #15803D; pressedBackground: #166534; font: bold 13");

        btNegociar.setCursor(handCursor);
        btNegociar.putClientProperty("FlatLaf.style",
                "arc: 10; borderWidth: 0; focusWidth: 0; " +
                "background: #D97706; foreground: #FFFFFF; " +
                "hoverBackground: #B45309; pressedBackground: #92400E; font: bold 13");

        // 7. Rodapé (Reservas + Alarme + Data e Hora em destaque)
        painelBotton.setBackground(Color.WHITE);
        painelBotton.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, borderSubtle));

        painelReservasProximas.setBackground(new Color(248, 250, 252));
        painelReservasProximas.putClientProperty("FlatLaf.style",
                "arc: 12; border: 1,1,1,1,#CBD5E1,1,12; background: #F8FAFC");
        labelReservas.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        labelReservas.setForeground(slate700);

        // Ocultar data e hora no rodapé por enquanto (espaço reservado para indicadores úteis)
        labelData.setVisible(false);
        labelHora.setVisible(false);

        if (lblStatusInternet != null) {
            lblStatusInternet.setCursor(handCursor);
            lblStatusInternet.setToolTipText("Clique para testar a conexão com a internet agora");
            lblStatusInternet.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    new Thread(() -> {
                        internetOnline = verificarConexaoInternet();
                        SwingUtilities.invokeLater(() -> atualizarBadgesStatusRodape());
                    }, "CheckInternetManual").start();
                }
            });
        }
        if (lblStatusSincronia != null) {
            lblStatusSincronia.setCursor(handCursor);
            lblStatusSincronia.setToolTipText("Clique para forçar a sincronização com a nuvem agora");
            lblStatusSincronia.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    CheckSincronia sync = CheckSincronia.getInstance();
                    if (sync != null) {
                        sync.solicitarSincroniaImediata();
                        SwingUtilities.invokeLater(() -> atualizarBadgeVisual(
                                lblStatusSincronia,
                                "●  Sincronizando...",
                                new Color(239, 246, 255),
                                new Color(191, 219, 254),
                                new Color(30, 64, 175)));
                    }
                }
            });
        }
    }

    private JLabel criarBadgeStatusRodape(String texto, Color bg, Color border, Color fg) {
        JLabel lbl = new JLabel(texto);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lbl.setOpaque(true);
        atualizarBadgeVisual(lbl, texto, bg, border, fg);
        return lbl;
    }

    private void atualizarBadgeVisual(JLabel lbl, String texto, Color bg, Color border, Color fg) {
        if (lbl == null) {
            return;
        }
        lbl.setText(texto);
        lbl.setBackground(bg);
        lbl.setForeground(fg);
        lbl.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(border, 1),
                BorderFactory.createEmptyBorder(7, 13, 7, 13)));
    }

    private void iniciarMonitorStatusRodape() {
        if (statusConexaoTimer != null) {
            statusConexaoTimer.cancel();
        }
        statusConexaoTimer = new Timer("StatusConexaoMonitor", true);
        final int[] tick = {0};
        statusConexaoTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                try {
                    // Verifica internet a cada 15s (a cada 5 ticks de 3s) e logo no primeiro tick
                    if (tick[0] % 5 == 0) {
                        internetOnline = verificarConexaoInternet();
                    }
                    tick[0]++;
                    SwingUtilities.invokeLater(() -> atualizarBadgesStatusRodape());
                } catch (Exception ex) {
                    logger.debug("Erro no monitor de status do rodapé: {}", ex.getMessage());
                }
            }
        }, 500, 3000);
    }

    private boolean verificarConexaoInternet() {
        String[] hosts = {"1.1.1.1", "8.8.8.8"};
        for (String host : hosts) {
            try (java.net.Socket socket = new java.net.Socket()) {
                socket.connect(new java.net.InetSocketAddress(host, 53), 2000);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private void atualizarBadgesStatusRodape() {
        // 1. Badge de Internet
        if (internetOnline) {
            atualizarBadgeVisual(
                    lblStatusInternet,
                    "●  Internet Online",
                    new Color(240, 253, 244),
                    new Color(187, 247, 208),
                    new Color(22, 101, 52));
            lblStatusInternet.setToolTipText("Conexão com a internet ativa (clique para testar novamente)");
        } else {
            atualizarBadgeVisual(
                    lblStatusInternet,
                    "●  Sem Internet",
                    new Color(254, 242, 242),
                    new Color(254, 202, 202),
                    new Color(153, 27, 27));
            lblStatusInternet.setToolTipText("Sem acesso à internet — dados salvos localmente até a conexão voltar");
        }

        // 2. Badge de Sincronia com a Nuvem
        boolean sincronizando = CheckSincronia.isSincronizandoAgora();
        int pendentes = CheckSincronia.getPendentesSincronia();
        boolean syncOk = CheckSincronia.isUltimaSincroniaOk();
        long ultimaTs = CheckSincronia.getUltimaSincroniaTimestamp();
        String ultimoErro = CheckSincronia.getUltimoErroSincronia();

        String horaSync = ultimaTs > 0
                ? new SimpleDateFormat("HH:mm").format(new Date(ultimaTs))
                : null;

        if (sincronizando) {
            atualizarBadgeVisual(
                    lblStatusSincronia,
                    "●  Sincronizando...",
                    new Color(239, 246, 255),
                    new Color(191, 219, 254),
                    new Color(30, 64, 175));
            lblStatusSincronia.setToolTipText("Enviando atualizações para a nuvem...");
        } else if (!internetOnline || !syncOk) {
            String txt = pendentes > 0
                    ? "●  Sincronia Offline (" + pendentes + ")"
                    : "●  Sincronia Offline";
            atualizarBadgeVisual(
                    lblStatusSincronia,
                    txt,
                    new Color(254, 242, 242),
                    new Color(254, 202, 202),
                    new Color(153, 27, 27));
            String detalhe = (ultimoErro != null && !ultimoErro.isEmpty()) ? ultimoErro : "Sem conexão com o servidor remoto";
            lblStatusSincronia.setToolTipText(detalhe + " — clique para tentar sincronizar agora");
        } else if (pendentes > 0) {
            atualizarBadgeVisual(
                    lblStatusSincronia,
                    "●  Sincronia: " + pendentes + " pendente(s)",
                    new Color(255, 251, 235),
                    new Color(253, 230, 138),
                    new Color(146, 64, 14));
            lblStatusSincronia.setToolTipText("Aguardando envio para a nuvem — clique para sincronizar agora");
        } else {
            String txt = (horaSync != null) ? "●  Sincronizado (" + horaSync + ")" : "●  Sincronia OK";
            atualizarBadgeVisual(
                    lblStatusSincronia,
                    txt,
                    new Color(240, 253, 244),
                    new Color(187, 247, 208),
                    new Color(22, 101, 52));
            lblStatusSincronia.setToolTipText("Banco local sincronizado com a nuvem — clique para sincronizar agora");
        }
    }

    private void aplicarContrastePainelSecundario(Color bg) {
        if (bg == null) {
            return;
        }
        double luminancia = (0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue()) / 255.0;
        Color fgPrincipal = (luminancia > 0.65) ? new Color(15, 23, 42) : Color.WHITE;
        Color fgSuave = (luminancia > 0.65) ? new Color(51, 65, 85) : new Color(255, 255, 255, 230);

        lblNumero.setForeground(fgPrincipal);
        lblEntrada.setForeground(fgPrincipal);
        lblValorQuarto.setForeground(fgPrincipal);
        lblValorConsumo.setForeground(fgPrincipal);
        lblHoraAdicional.setForeground(fgPrincipal);

        jLabel7.setForeground(fgSuave);
        jLabel8.setForeground(fgSuave);
        jLabel9.setForeground(fgSuave);
        jLabel10.setForeground(fgSuave);
        jLabel11.setForeground(fgSuave);
        jLabel12.setForeground(fgSuave);
        jLabel13.setForeground(fgSuave);
    }

    public static void abrirURL(String url) {
        if (Objects.requireNonNull(url, "A URL não pode ser nula").isEmpty()) {
            return;
        }

        // Verifica se o Desktop API é suportado (requer Java 1.6+)
        if (java.awt.Desktop.isDesktopSupported()) {
            java.awt.Desktop desktop = java.awt.Desktop.getDesktop();
            try {
                desktop.browse(new java.net.URI(url));
            } catch (Exception e) {
                // Log de erro se o navegador não puder ser aberto
                logger.error("Não foi possível abrir o navegador: " + e);
                JOptionPane.showMessageDialog(null,
                        "Não foi possível abrir o navegador. Copie e cole este link:\n" + url, "Erro",
                        JOptionPane.ERROR_MESSAGE);
            }
        } else {
            // Solução de fallback para ambientes sem suporte a Desktop API
            String os = System.getProperty("os.name").toLowerCase();
            try {
                if (os.contains("win")) {
                    new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
                } else if (os.contains("mac")) {
                    new ProcessBuilder("open", url).start();
                } else { // Linux/Unix
                    new ProcessBuilder("xdg-open", url).start();
                }
            } catch (Exception e) {
                logger.error("Não foi possível executar o comando de abertura de URL: " + e);
                JOptionPane.showMessageDialog(null,
                        "Não foi possível abrir o navegador. Copie e cole este link:\n" + url, "Erro",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void verificarReservasProximas() {
        final boolean[] alterou = {false};
        String textoHTML = com.motelinteligente.service.ReservaService.getInstance().verificarReservasProximas(numQuarto -> {
            mudaStatusNaCache(numQuarto, "reservado", null);
            alterou[0] = true;
        });
        SwingUtilities.invokeLater(() -> {
            labelReservas.setText(textoHTML);
            if (alterou[0]) {
                atualizarTelaInstantaneo();
            }
        });
    }

    public void mostraQuartos() {
        controller.atualizarQuartos(srPane);
    }

    private void checkAlarmsToRing() {
        controller.verificarAlarmes();
    }

    private void verificarPedidosOnline() {
        controller.verificarPedidosOnline();
    }

    public String calculaData(String dataBanco) {
        return controller.calculaData(dataBanco);
    }



    @Override
    public void quartoClicado(int numeroQuartoSelecionado) {
        if (quartoEmFoco != numeroQuartoSelecionado && alteradorPaineis.getSelectedIndex() != 0) {
            alteradorPaineis.setSelectedIndex(0);
        }
        quartoEmFoco = numeroQuartoSelecionado;
        focoQuarto();

    }

    private boolean isCargoAdmin() {
        if (cargo.equals("admin")) {
            return true;
        } // Supondo que seja admin por padrão
        return false;
    }

    public void clicDireito(int numeroQuartoSelecionado) {
        // Lógica para quando um quarto é clicado com o botão direito do mouse
        if (isCargoAdmin()) {
            popupMenu.getComponent(1).setEnabled(true); // Ativa a opção de editar apenas se for admin
        } else {
            popupMenu.getComponent(1).setEnabled(false); // Desativa a opção de editar se não for admin
        }
        quartoEmFoco = numeroQuartoSelecionado;
        atualizarTextoMenusPortaoManual(numeroQuartoSelecionado);
        popupMenu.show(this, MouseInfo.getPointerInfo().getLocation().x, MouseInfo.getPointerInfo().getLocation().y);
        quartoEmFoco = numeroQuartoSelecionado;

    }

    private void inicializarPopupMenu() {
        popupMenu = new JPopupMenu();

        JMenuItem verLocacaoItem = new JMenuItem("Ver última locação");
        verLocacaoItem.addActionListener((e) -> {
            new UltimaLocacao(false, quartoEmFoco).setVisible(true);
        });
        popupMenu.add(verLocacaoItem);

        JMenuItem editarLocacaoItem = new JMenuItem("Editar última locação");
        editarLocacaoItem.addActionListener((e) -> {

            if (isCargoAdmin()) {
                new UltimaLocacao(true, quartoEmFoco).setVisible(true);
            } else {
                JOptionPane.showMessageDialog(null, "Não possui permissão! Somente admin");
            }
        });
        verLocacaoItem.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        editarLocacaoItem.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        popupMenu.add(editarLocacaoItem);
        popupMenu.addSeparator();
        itemPortaoManualPopup = new JMenuItem("Definir Portão como Manual");
        itemPortaoManualPopup.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        try {
            itemPortaoManualPopup.setIcon(new javax.swing.ImageIcon(getClass().getResource("/imagens/ferramentas.png")));
        } catch (Exception ignored) {}
        itemPortaoManualPopup.addActionListener((e) -> alternarPortaoManualQuarto(quartoEmFoco));
        popupMenu.add(itemPortaoManualPopup);
    }

    private void atualizarTextoMenusPortaoManual(int numeroQuarto) {
        if (numeroQuarto <= 0) return;
        boolean isManual = CacheDados.getInstancia().isPortaoManual(numeroQuarto);
        String texto = isManual ? "Voltar Portão p/ Automático" : "Definir Portão como Manual";
        if (itemPortaoManualPopup != null) itemPortaoManualPopup.setText(texto);
    }

    private void alternarPortaoManualQuarto(int numeroQuarto) {
        if (numeroQuarto <= 0) return;
        CacheDados.getInstancia().alternarPortaoManual(numeroQuarto);
        atualizarTextoMenusPortaoManual(numeroQuarto);
        mostraQuartos();
        focoQuarto();

    }// GEN-LAST:event_formWindowOpened

    public void fecharTela() throws IOException {
        if (listenerMudanca != null) {
            configGlobal.getInstance().removerListenerMudanca(listenerMudanca);
            listenerMudanca = null;
        }
        if (refreshTimer != null) {
            try { refreshTimer.cancel(); } catch (Exception e) { logger.error("Erro ao cancelar refreshTimer", e); }
        }
        if (pedidosTimer != null) {
            try { pedidosTimer.cancel(); } catch (Exception e) { logger.error("Erro ao cancelar pedidosTimer", e); }
        }
        if (logoffTimer != null) {
            try { logoffTimer.cancel(); } catch (Exception e) { logger.error("Erro ao cancelar logoffTimer", e); }
        }
        if (statusConexaoTimer != null) {
            try { statusConexaoTimer.cancel(); } catch (Exception e) { logger.error("Erro ao cancelar statusConexaoTimer", e); }
        }
        this.dispose();

        // Fecha janelas secundárias da sessão encerrada e evita abrir TelaLogin duplicada
        TelaLogin loginExistente = null;
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            if (w == null || w == this || !w.isDisplayable()) {
                continue;
            }
            if (w instanceof TelaLogin tl) {
                if (loginExistente == null) {
                    loginExistente = tl;
                } else {
                    tl.dispose();
                }
            } else {
                w.dispose();
            }
        }

        if (loginExistente != null) {
            com.motelinteligente.service.InstanciaUnicaService.focarJanela(loginExistente);
        } else {
            new TelaLogin().setVisible(true);
        }
    }

    private void menuReservasActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuReservasActionPerformed
        // DEPOIS IMPLEMENTAR A PARTE DE RESERVAS AQUI

    }// GEN-LAST:event_menuReservasActionPerformed

    private void lblUsuarioPropertyChange(java.beans.PropertyChangeEvent evt) {// GEN-FIRST:event_lblUsuarioPropertyChange
        // TODO add your handling code here:
    }// GEN-LAST:event_lblUsuarioPropertyChange

    private void itemReservaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_itemReservaActionPerformed
        if (quartoEmFoco != 0) {
            controller.colocarReserva(quartoEmFoco);
        }
    }// GEN-LAST:event_itemReservaActionPerformed

    private void itemManutencaoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_itemManutencaoActionPerformed
        if (quartoEmFoco != 0) {
            controller.colocarManutencao(quartoEmFoco);
        }
    }// GEN-LAST:event_itemManutencaoActionPerformed

    private void btFuncionarioActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btFuncionarioActionPerformed

    }// GEN-LAST:event_btFuncionarioActionPerformed

    public void executarFinalizar() {
        configGlobal config = configGlobal.getInstance();
        int idCaixa = config.getCaixa();
        if (idCaixa == 0) {
            JOptionPane.showMessageDialog(null, "Precisa abrir o caixa!");
            new com.motelinteligente.telas.modernas.CaixaFrameModerno().setVisible(true);

        } else {
            // Abre uma caixa de diálogo de confirmação
            int confirmacao = JOptionPane.showConfirmDialog(null, "Deseja encerrar o quarto " + quartoEmFoco + "?",
                    "Confirmação", JOptionPane.YES_NO_OPTION);
            if (confirmacao == JOptionPane.YES_OPTION) {
                abrirEncerraQuarto(quartoEmFoco);

            }
        }
    }

    public void abrirEncerraQuarto(int quartoEmFoco) {
        abrirEncerraQuarto(quartoEmFoco, false);
    }

    public void abrirEncerraQuarto(int quartoEmFoco, boolean remoto) {
        if (encerraQuarto == null || !encerraQuarto.isVisible()) {
            encerraQuarto = new com.motelinteligente.telas.EncerraQuarto(this, quartoEmFoco);
            encerraQuarto.setAbertoRemotamente(remoto);
            encerraQuarto.setVisible(true);
        } else {
            Icon iconeAlerta = UIManager.getIcon("OptionPane.warningIcon");

            // Mensagem formatada com HTML
            String mensagem = "<html><body style='text-align: center; font-size: 12px;'>"
                    + "<b>Uma tela de encerramento já está aberta!</b><br>"
                    + "Se precisar, finalize a tela atual antes de abrir outra.</body></html>";

            // Exibe a JOptionPane com ícone e mensagem estilizada
            JOptionPane.showMessageDialog(this, mensagem, "Atenção!", JOptionPane.WARNING_MESSAGE, iconeAlerta);
            encerraQuarto.setExtendedState(JFrame.NORMAL); // Caso esteja minimizada, restaurar
            encerraQuarto.setAlwaysOnTop(true); // Coloca na frente de todas as janelas
            encerraQuarto.toFront(); // Traz para frente
            encerraQuarto.requestFocus(); // Dá foco na janela
            encerraQuarto.setAlwaysOnTop(false); // Remove o "always on top" depois

        }
    }

    public boolean mudaStatusNaCache(int quartoMudar, String statusColocar, Timestamp hora) {
        return controller.mudaStatusNaCache(quartoMudar, statusColocar, hora);
    }

    public void executaIniciar() {
        controller.executaIniciar(quartoEmFoco);
    }

    public void salvaAntecipado(int idLocacao, String tipo, float valor) {
        controller.salvaAntecipado(idLocacao, tipo, valor);
    }


    private void menuVerProdutosActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuVerProdutosActionPerformed
        new com.motelinteligente.telas.modernas.ProdutoModerno().setVisible(true);
    }// GEN-LAST:event_menuVerProdutosActionPerformed

    private void menuFinanceiroCaixaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuFinanceiroCaixaActionPerformed
        abrirCaixaFrame();
    }// GEN-LAST:event_menuFinanceiroCaixaActionPerformed

    private void menuVendaAvulsaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuVendaAvulsaActionPerformed
        new VendaAvulsaDialog(this, controller).setVisible(true);
    }// GEN-LAST:event_menuVendaAvulsaActionPerformed

    private void menuDespesasActionPerformed(java.awt.event.ActionEvent evt) {
        new DespesaDialog(this).setVisible(true);
    }

    private void menuFluxoCaixaActionPerformed(java.awt.event.ActionEvent evt) {
        if (cargo != null && (cargo.equals("admin") || cargo.equals("gerente"))) {
            new FluxoCaixaDialog(this).setVisible(true);
        } else {
            JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente gerência ou acima.");
        }
    }

    private void menuCadastraProdutoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuCadastraProdutoActionPerformed
        new com.motelinteligente.telas.modernas.CadastraProdutoModerno(this, 0).setVisible(true);
    }// GEN-LAST:event_menuCadastraProdutoActionPerformed

    private void limpezaDisponivelActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_limpezaDisponivelActionPerformed
        controller.colocarLivre(quartoEmFoco);
    }// GEN-LAST:event_limpezaDisponivelActionPerformed

    private void jMenu2ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jMenu2ActionPerformed
    }// GEN-LAST:event_jMenu2ActionPerformed

    public void insereIcone(JFrame frame) {
        try {
            frame.setIconImage(Toolkit.getDefaultToolkit().getImage(getClass().getResource("/imagens/iconeMotel.png")));
        } catch (Exception e) {
            logger.warn("Não foi possível definir o ícone da janela", e);
        }
    }

    private void btQuartosActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btQuartosActionPerformed

    }// GEN-LAST:event_btQuartosActionPerformed

    private void btConfereCaixaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btConfereCaixaActionPerformed
        // abre a conferencia de caixas
        new ConfereCaixa().setVisible(true);

    }// GEN-LAST:event_btConfereCaixaActionPerformed

    private void btConfereLocacaoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btConfereLocacaoActionPerformed
        if (cargo != null) {
            if (cargo.equals("admin") || cargo.equals("gerente")) {
                new ConfereLocacoes().setVisible(true);

            } else {
                JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente gerencia ou acima");
            }
        } else {
            JOptionPane.showMessageDialog(null, "Erro Grave no sistema! Nenhum Cargo");

        }
    }// GEN-LAST:event_btConfereLocacaoActionPerformed

    private void menuRelaVenProdutosActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuRelaVenProdutosActionPerformed
        new ConfereProdutos().setVisible(true);
    }// GEN-LAST:event_menuRelaVenProdutosActionPerformed

    private void menuConfigAdActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuConfigAdActionPerformed

    }// GEN-LAST:event_menuConfigAdActionPerformed

    private void menuConfigAdMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_menuConfigAdMouseClicked
        new ConfiguracoesModerno().setVisible(true);
    }// GEN-LAST:event_menuConfigAdMouseClicked

    private void menuSobSistemaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuSobSistemaActionPerformed
        new ConfigAutoAtendModerno().setVisible(true);
    }// GEN-LAST:event_menuSobSistemaActionPerformed

    private void menuSobSistemaMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_menuSobSistemaMouseClicked
        new ConfigAutoAtendModerno().setVisible(true);
    }// GEN-LAST:event_menuSobSistemaMouseClicked

    private void radioPernoiteActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_radioPernoiteActionPerformed
        controller.mudarParaPernoite(quartoEmFoco);
    }// GEN-LAST:event_radioPernoiteActionPerformed

    private void radioPeriodoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_radioPeriodoActionPerformed
        controller.mudarParaPeriodo(quartoEmFoco);
    }// GEN-LAST:event_radioPeriodoActionPerformed

    private void abrirDialogPacoteFixo() {
        if (quartoEmFoco <= 0) return;
        CacheDados cache = CacheDados.getInstancia();
        int idLoca = 0;
        if (cache.getCacheOcupado().containsKey(quartoEmFoco)) {
            idLoca = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();
        }
        if (idLoca <= 0) {
            idLoca = new fquartos().getIdLocacao(quartoEmFoco);
        }
        if (idLoca <= 0) {
            JOptionPane.showMessageDialog(this, "Não foi possível localizar a locação ativa desta suíte.", "Aviso", JOptionPane.WARNING_MESSAGE);
            return;
        }
        com.motelinteligente.telas.modernas.DialogPacoteFixo dlg =
                new com.motelinteligente.telas.modernas.DialogPacoteFixo(this, quartoEmFoco, idLoca);
        dlg.setVisible(true);
        if (dlg.isAlterado()) {
            atualizarTelaInstantaneo();
        }
    }

    class CentralizarCelulasRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                int row, int column) {
            Component cellComponent = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row,
                    column);
            // Configurando a centralização do texto
            if (cellComponent instanceof JLabel) {
                ((JLabel) cellComponent).setHorizontalAlignment(JLabel.CENTER);
            }
            return cellComponent;
        }
    }

    private void menuResBackupActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuResBackupActionPerformed
        CacheDados cache = CacheDados.getInstancia();
        cache.mostrarCacheQuarto();

    }// GEN-LAST:event_menuResBackupActionPerformed

    private void formWindowClosed(java.awt.event.WindowEvent evt) {// GEN-FIRST:event_formWindowClosed
        // TODO add your handling code here:
    }// GEN-LAST:event_formWindowClosed

    private void formWindowClosing(java.awt.event.WindowEvent evt) {// GEN-FIRST:event_formWindowClosing
        int confirmed = JOptionPane.showConfirmDialog(this,
                "Você tem certeza que deseja encerrar a aplicação?", "Confirmação de Encerramento",
                JOptionPane.YES_NO_OPTION);

        if (confirmed == JOptionPane.YES_OPTION) {
            setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            fazconexao.fecharPool();
            dispose(); // Fecha a janela e chama windowClosed
            System.exit(0);
        } else {
            setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        }
    }// GEN-LAST:event_formWindowClosing

    private void txtDescontoNegociadoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_txtDescontoNegociadoActionPerformed

    }// GEN-LAST:event_txtDescontoNegociadoActionPerformed

    private void txtAntecipadoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_txtAntecipadoActionPerformed
        float valorRecebido = 0;
        try {
            valorRecebido = Float.parseFloat(txtAntecipado.getText().replace(',', '.'));
            CacheDados cache = CacheDados.getInstancia();
            int idLocacao = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();

            salvaAntecipado(idLocacao, "recebido", valorRecebido);
            JOptionPane.showMessageDialog(null, "Recebimento Antecipado adicionado com Sucesso!");
        } catch (NumberFormatException e) {
            logger.warn("Valor inválido em txtAntecipadoActionPerformed: {}", txtAntecipado.getText(), e);
            JOptionPane.showMessageDialog(null, "Valor digitado não é monetário");
        }

    }// GEN-LAST:event_txtAntecipadoActionPerformed

    private void bt_inserirProdutoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_bt_inserirProdutoActionPerformed
        new ObterProdutoFrame((DefaultTableModel) tabela1.getModel(), quartoEmFoco, this::populaPrevendidos);
    }// GEN-LAST:event_bt_inserirProdutoActionPerformed

    private void bt_apagarProdutoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_bt_apagarProdutoActionPerformed
        DefaultTableModel modelo = (DefaultTableModel) tabela1.getModel();
        int linhaSelecionada = tabela1.getSelectedRow();

        if (linhaSelecionada != -1) {
            // 1. Coleta dos dados para exclusão no banco
            String desc = modelo.getValueAt(linhaSelecionada, 1).toString();
            int qntVendida = Integer.valueOf(modelo.getValueAt(linhaSelecionada, 0).toString());

            // 2. Remove o item visualmente da tabela
            modelo.removeRow(linhaSelecionada);

            // 3. Remove o registro do produto no banco de dados
            // Assumindo que 'fprodutos().removePreVendido' já cuida da lógica SQL
            new fprodutos().removePreVendido(quartoEmFoco, desc, qntVendida);

            JOptionPane.showMessageDialog(null, "Excluído com sucesso");

            // 4. Recalcula e atualiza o total na interface gráfica
            // (Você pode reusar a lógica de atualização que removeu do outro método)
            atualizaTotalConsumo(); // Método sugerido para recalcular e atualizar o lblValorConsumo

        } else {
            JOptionPane.showMessageDialog(null, "Nenhum produto selecionado");
        }
    }// GEN-LAST:event_bt_apagarProdutoActionPerformed

    private void btBuscarProdutoAntecipadoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btBuscarProdutoAntecipadoActionPerformed
        DialogBuscaProduto dialog = new DialogBuscaProduto(this);
        dialog.setVisible(true);
        if (dialog.isConfirmado()) {
            adicionarProdutoAntecipadoPorId(dialog.getIdProdutoSelecionado(), dialog.getQuantidadeSelecionada());
        }
    }// GEN-LAST:event_btBuscarProdutoAntecipadoActionPerformed

    public void adicionarProdutoAntecipadoPorId(int idProduto, int quantidade) {
        if (quartoEmFoco == 0) {
            JOptionPane.showMessageDialog(this, "Selecione um quarto ocupado primeiro.", "Atenção", JOptionPane.WARNING_MESSAGE);
            return;
        }

        CacheDados cache = CacheDados.getInstancia();
        if (!cache.getCacheOcupado().containsKey(quartoEmFoco)) {
            JOptionPane.showMessageDialog(this, "Quarto não está marcado como ocupado.", "Atenção", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int idLoca = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();
        if (idLoca == 0) {
            idLoca = new fquartos().getIdLocacao(quartoEmFoco);
            cache.getCacheOcupado().get(quartoEmFoco).setIdLoca(idLoca);
        }

        fprodutos dao = new fprodutos();
        String descricao = dao.getDescicao(String.valueOf(idProduto));
        if (descricao == null || descricao.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Produto não encontrado.", "Erro", JOptionPane.ERROR_MESSAGE);
            return;
        }

        dao.inserirPrevendido(idLoca, idProduto, quantidade);
        populaPrevendidos();
        JOptionPane.showMessageDialog(this, "Produto adicionado à antecipação.", "Sucesso", JOptionPane.INFORMATION_MESSAGE);
    }

    public void atualizaTotalConsumo() {
        float totalVendido = 0;
        DefaultTableModel modelo = (DefaultTableModel) tabela1.getModel();

        // Itera sobre as linhas remanescentes da tabela
        for (int i = 0; i < modelo.getRowCount(); i++) {
            // Assume que a coluna 3 (índice 3) contém o valor TOTAL da linha
            // Ajuste o índice se o TOTAL estiver em outra coluna (0=QNT, 1=DESC, 2=VALOR,
            // 3=TOTAL)
            float totalLinha = Float.parseFloat(modelo.getValueAt(i, 3).toString());
            totalVendido += totalLinha;
        }

        lblValorConsumo.setText("R$ " + totalVendido);
        lblValorConsumo.repaint();
    }

    private void botaoTrocaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_botaoTrocaActionPerformed
        // Obtém a instância da cache de dados
        CacheDados cache = CacheDados.getInstancia();
        int idLocacao = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();
        if (idLocacao == 0) {
            DadosOcupados quartoOcupado = cache.getCacheOcupado().get(quartoEmFoco);
            int novoID = new fquartos().getIdLocacao(quartoEmFoco);
            quartoOcupado.setIdLoca(novoID);
            cache.getCacheOcupado().put(quartoEmFoco, quartoOcupado);
        }
        // Cria o modelo da tabela
        DefaultTableModel model = new DefaultTableModel();
        model.addColumn("Número do Quarto");
        model.addColumn("Tipo do Quarto");

        // Itera sobre os quartos livres e adiciona ao modelo da tabela
        for (Map.Entry<Integer, CarregaQuarto> entry : cache.getCacheQuarto().entrySet()) {
            CarregaQuarto quarto = entry.getValue();
            if (quarto.getStatusQuarto().equals("livre")) {
                model.addRow(new Object[] { quarto.getNumeroQuarto(), quarto.getTipoQuarto() });

            }
        }

        // Cria a tabela
        JTable table = new JTable(model);

        // Configura a fonte da tabela
        table.setFont(new Font("Arial", Font.PLAIN, 14));
        table.setRowHeight(20);

        // Configura o cabeçalho da tabela
        JTableHeader header = table.getTableHeader();
        header.setFont(new Font("Arial", Font.BOLD, 14));

        // Configura o renderizador para o cabeçalho
        DefaultTableCellRenderer headerRenderer = (DefaultTableCellRenderer) table.getTableHeader()
                .getDefaultRenderer();
        headerRenderer.setHorizontalAlignment(JLabel.CENTER);

        // Selecionar linha inteira ao clicar
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSelectionAllowed(true);
        table.setColumnSelectionAllowed(false);

        // Adiciona o listener de clique na tabela para selecionar a linha inteira
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.getSelectedRow(); // Obtém a linha selecionada
                // Apenas seleciona a linha, sem ação adicional ao clicar
            }
        });

        JScrollPane scrollPane = new JScrollPane(table);

        // Cria os botões "Voltar" e "Trocar"
        JButton botaoVoltar = new JButton("Voltar");
        JButton botaoTrocar = new JButton("Trocar");

        // Cria um painel para os botões
        JPanel buttonPanel = new JPanel();
        buttonPanel.setLayout(new FlowLayout(FlowLayout.RIGHT));
        buttonPanel.add(botaoVoltar);
        buttonPanel.add(botaoTrocar);

        // Configura o JDialog
        JDialog dialog = new JDialog((Frame) null, "Quartos Livres", true);
        dialog.getContentPane().add(scrollPane, BorderLayout.CENTER);
        dialog.getContentPane().add(buttonPanel, BorderLayout.SOUTH);
        dialog.setSize(400, 300);
        dialog.setLocationRelativeTo(null); // Centraliza na tela
        // Configura o botão "Voltar" para fechar o JDialog
        botaoVoltar.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose(); // Fecha o JDialog
            }
        });

        // Configura o botão "Trocar" para trocar o quarto selecionado
        botaoTrocar.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow(); // Obtém a linha selecionada
                if (row != -1) {
                    Object value = table.getValueAt(row, 0); // Obtém o valor da célula
                    String numeroQuartoStr = value.toString(); // Converte o valor para String
                    int numeroQuarto = Integer.parseInt(numeroQuartoStr); // Obtém o número do quarto da linha
                                                                          // selecionada

                    // Abre o JOptionPane de confirmação
                    int resposta = JOptionPane.showConfirmDialog(
                            dialog,
                            "Deseja prosseguir a troca de quarto?",
                            "Confirmação",
                            JOptionPane.YES_NO_OPTION);

                    if (resposta == JOptionPane.YES_OPTION) {
                        controller.trocaQuarto(idLocacao, quartoEmFoco, numeroQuarto); // Chama o método de troca de quarto
                        dialog.dispose(); // Fecha o JDialog após a troca
                    }
                } else {
                    JOptionPane.showMessageDialog(dialog, "Por favor, selecione um quarto.", "Aviso",
                            JOptionPane.WARNING_MESSAGE);
                }
            }
        });
        // Exibe o JDialog
        dialog.setVisible(true);
    }// GEN-LAST:event_botaoTrocaActionPerformed

    private void jButton4ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jButton4ActionPerformed
        // abre o portão do quarto
        if (quartoEmFoco > 0 && CacheDados.getInstancia().isPortaoManual(quartoEmFoco)) {
            logger.info("[ARDUINO] Tentativa de abrir portão do quarto {} bloqueada na TelaPrincipal (Portão em modo MANUAL).", quartoEmFoco);
            return;
        }
        if (quartoEmFoco > 0) {
            CarregaQuarto q = CacheDados.getInstancia().getCacheQuarto().get(quartoEmFoco);
            if (q != null) {
                String st = q.getStatusQuarto() != null ? q.getStatusQuarto().toLowerCase() : "";
                if ("livre".equals(st) || "manutencao".equals(st)) {
                    String stLabel = "manutencao".equals(st) ? "MANUTENÇÃO (luzes ligadas)" : "LIVRE";
                    com.motelinteligente.service.AuditoriaService.registrar(
                            "PORTAO_MANUAL_SEM_LOCACAO", "ALTA", quartoEmFoco, null, 0.0,
                            "Portão da Suíte " + quartoEmFoco + " acionado manualmente na recepção enquanto estava em " + stLabel + ".");
                } else if ("limpeza".equals(st)) {
                    com.motelinteligente.service.AuditoriaService.registrar(
                            "PORTAO_MANUAL_LIMPEZA", "MEDIA", quartoEmFoco, null, 0.0,
                            "Portão da Suíte " + quartoEmFoco + " acionado manualmente na recepção enquanto estava em LIMPEZA.");
                }
            }
        }
        SwingUtilities.invokeLater(() -> {
            new ConectaArduino(quartoEmFoco);
        });
    }// GEN-LAST:event_jButton4ActionPerformed

    private void txtPessoasActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_txtPessoasActionPerformed
        try {
            int numeroPessoas = Integer.valueOf(txtPessoas.getText());
            new fquartos().atualizaPessoas(quartoEmFoco, numeroPessoas);
            if (numeroPessoas < 2) {
                numeroPessoas = 2;
            }
            // atualizar na cache também
            CacheDados cache = CacheDados.getInstancia();
            Map<Integer, DadosOcupados> dadosOcupados = cache.getCacheOcupado();
            if (dadosOcupados.containsKey(quartoEmFoco)) {
                DadosOcupados quartoOcupado = dadosOcupados.get(quartoEmFoco);
                quartoOcupado.setNumeroPessoas(numeroPessoas);
                dadosOcupados.put(quartoEmFoco, quartoOcupado);
            } else {
                JOptionPane.showMessageDialog(null, "Quarto não está na Cache Ocupado!");
            }
            setValorQuarto();
        } catch (Exception e) {
            logger.error("Erro ao atualizar número de pessoas do quarto {}", quartoEmFoco, e);
        }
    }// GEN-LAST:event_txtPessoasActionPerformed

    private void botaoIniciarActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_botaoIniciarActionPerformed
        // lidar com problema de duplo clique
        if (isClickable) {
            isClickable = false;
            System.out.println("está clicavel");
            try {
                executaIniciar();
            } catch (Exception e) {
                logger.error("Erro ao executar iniciar", e);
                JOptionPane.showMessageDialog(this, "Erro ao iniciar locação: " + e.getMessage());
            } finally {
                // Iniciar uma thread para desbloquear o botão após um segundo
                new Thread(() -> {
                    try {
                        Thread.sleep(500); // Esperar meio segundo
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        logger.warn("Thread interrompida ao reabilitar botão Iniciar", ex);
                    } finally {
                        isClickable = true; // Desbloquear o botão
                    }
                }).start();
            }
        } else {
            isClickable = true;
        }

    }// GEN-LAST:event_botaoIniciarActionPerformed

    private void botaoEncerrarActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_botaoEncerrarActionPerformed
        if (isClickable) {
            isClickable = false;
            try {
                executarFinalizar();
            } catch (Exception e) {
                logger.error("Erro ao executar finalizar", e);
                JOptionPane.showMessageDialog(this, "Erro ao abrir tela de encerramento: " + e.getMessage());
            } finally {
                // Iniciar uma thread para desbloquear o botão após um segundo
                new Thread(() -> {
                    try {
                        Thread.sleep(1000); // Esperar um segundo
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        logger.warn("Thread interrompida ao reabilitar botão Encerrar", ex);
                    } finally {
                        isClickable = true; // Desbloquear o botão
                        System.out.println("setou is clickable true de novo");
                    }
                }).start();
            }
        }
    }// GEN-LAST:event_botaoEncerrarActionPerformed

    private void botaoStatusActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_botaoStatusActionPerformed
        // TODO add your handling code here:
        if (quartoEmFoco != 0) {
            CacheDados cacheDados = CacheDados.getInstancia();
            atualizarTextoMenusPortaoManual(quartoEmFoco);
            CarregaQuarto q = cacheDados.getCacheQuarto().get(quartoEmFoco);
            String status = q.getStatusQuarto();
            if (status.equals("limpeza") || status.equals("manutencao") || status.equals("reservado")) {
                menuLimpeza.show(botaoStatus, 20, 20);

            } else if (status.contains("ocupado")) {
                menuOcupado.show(botaoStatus, 20, 20);
                String[] partes = status.split("-");
                if (partes[1].equals("pernoite")) {
                    radioPeriodo.setSelected(false);
                    radioPernoite.setSelected(true);
                } else if (partes[1].equals("periodo")) {
                    radioPeriodo.setSelected(true);
                    radioPernoite.setSelected(false);
                }
                radioPeriodo.setFont(new Font("Segoe UI", Font.PLAIN, 14));
                radioPernoite.setFont(new Font("Segoe UI", Font.PLAIN, 14));
            } else {
                menuStatus.show(botaoStatus, 20, 20);
            }
        }
    }// GEN-LAST:event_botaoStatusActionPerformed

    private void btDespertadorMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_btDespertadorMouseClicked
        new AlarmAppModerno().setVisible(true);
    }// GEN-LAST:event_btDespertadorMouseClicked

    private void btConferenciaMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_btConferenciaMouseClicked
        new playSound().playSound("som/mensagem conferencia.wav");
    }// GEN-LAST:event_btConferenciaMouseClicked

    private void resetarBotoes(JButton... botoes) {
        Dimension buttonSize = new Dimension(120, 40);
        for (JButton botao : botoes) {
            botao.setBackground(new Color(200, 200, 200)); // Fundo Light Gray quando não selecionado
            botao.setBorder(BorderFactory.createLineBorder(Color.GRAY, 1)); // Borda padrão fina

            botao.setPreferredSize(buttonSize);
            botao.setMaximumSize(buttonSize); // Define o tamanho máximo
            botao.setMinimumSize(buttonSize); // Define o tamanho mínimo
        }
    }

    private void btNegociarActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_btNegociarActionPerformed
        String[] options = {"Desconto", "Acréscimo"};
        int escolha = JOptionPane.showOptionDialog(null,
                "Deseja aplicar Desconto ou Acréscimo?",
                "Negociar Valor",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0]);

        if (escolha == 0 || escolha == 1) {
            String tipo = (escolha == 0) ? "desconto" : "acrescimo";
            String labelTitulo = (escolha == 0) ? "Desconto" : "Acréscimo";
            String input = JOptionPane.showInputDialog(null,
                    "Digite o valor do " + labelTitulo.toLowerCase() + ":",
                    labelTitulo,
                    JOptionPane.PLAIN_MESSAGE);

            if (input != null && !input.isEmpty()) {
                try {
                    float valor = Float.parseFloat(input.replace(",", "."));
                    CacheDados cache = CacheDados.getInstancia();
                    int idLocacao = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();

                    salvaAntecipado(idLocacao, tipo, valor);
                    JOptionPane.showMessageDialog(null, labelTitulo + " salvo com sucesso.");
                    atualizaAntecipado(idLocacao);
                } catch (NumberFormatException ex) {
                    logger.warn("Valor inválido informado: {}", input, ex);
                    JOptionPane.showMessageDialog(null, "Valor inválido! Insira um número válido.", "Erro",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }
    }// GEN-LAST:event_btNegociarActionPerformed

    private void bt_AntecipadoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_bt_AntecipadoActionPerformed
        System.out.println("toooooooo no antecipadoooooooooooooooo");

        CacheDados cache = CacheDados.getInstancia();
        int idLocacao = cache.getCacheOcupado().get(quartoEmFoco).getIdLoca();
        criarTelaSelecaoPagamento(idLocacao);
        // aqui atualiza o valor do txtAntecipado
        controller.atualizaAntecipado(idLocacao, txtAntecipado, txtDescontoNegociado);

    }// GEN-LAST:event_bt_AntecipadoActionPerformed

    public void atualizaAntecipado(int locacao) {
        controller.atualizaAntecipado(locacao, txtAntecipado, txtDescontoNegociado);
    }

    public void setLabelNegociadoText(String text) {
        jLabel3.setText(text);
    }

    private void criarTelaSelecaoPagamento(int idLocacao) {
        JDialog dialog = new JDialog();
        dialog.setTitle("Selecione o Tipo de Pagamento");
        dialog.setModal(true);
        dialog.setSize(300, 300);
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(null);

        JPanel panel = new JPanel(new GridLayout(4, 1, 10, 10));
        panel.setBackground(Color.DARK_GRAY);

        JButton botaoCredito = criarBotao("Crédito (C)", 'C');
        JButton botaoDebito = criarBotao("Débito (D)", 'D');
        JButton botaoDinheiro = criarBotao("Dinheiro (O)", 'O');
        JButton botaoPix = criarBotao("Pix (P)", 'P');

        panel.add(botaoCredito);
        panel.add(botaoDebito);
        panel.add(botaoDinheiro);
        panel.add(botaoPix);

        ActionListener selecionarMetodo = e -> {
            JButton source = (JButton) e.getSource();
            String tipoPagamentoEscolhido = source.getText().substring(source.getText().indexOf("(") + 1,
                    source.getText().indexOf(")"));
            float valorRecebido = controller.carregarValorRecebido(tipoPagamentoEscolhido, idLocacao);
            criarTelaEntradaValor(valorRecebido, tipoPagamentoEscolhido, idLocacao);
            dialog.dispose(); // Fecha a tela após a seleção
        };

        botaoCredito.addActionListener(selecionarMetodo);
        botaoDebito.addActionListener(selecionarMetodo);
        botaoDinheiro.addActionListener(selecionarMetodo);
        botaoPix.addActionListener(selecionarMetodo);

        // Adicionar atalhos de teclado
        configurarAtalho(panel, "O", botaoDinheiro);
        configurarAtalho(panel, "P", botaoPix);
        configurarAtalho(panel, "C", botaoCredito);
        configurarAtalho(panel, "D", botaoDebito);

        InputMap inputMap = panel.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = panel.getActionMap();

        inputMap.put(KeyStroke.getKeyStroke("ESCAPE"), "fecharTela");
        actionMap.put("fecharTela", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose(); // Fecha a tela quando ESC é pressionado
            }
        });
        dialog.add(panel);
        dialog.setVisible(true);
    }

    private JButton criarBotao(String texto, char mnemonic) {
        JButton botao = new JButton(texto);
        botao.setMnemonic(mnemonic);
        botao.setPreferredSize(new Dimension(80, 40)); // Largura 80, altura 40
        botao.setBackground(Color.BLACK); // Fundo preto
        botao.setForeground(Color.WHITE); // Texto branco
        botao.setFocusPainted(false);
        return botao;
    }

    private void configurarAtalho(JComponent component, String tecla, JButton botao) {
        InputMap inputMap = component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = component.getActionMap();
        inputMap.put(KeyStroke.getKeyStroke(tecla), tecla);
        actionMap.put(tecla, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                botao.doClick(); // Simula o clique no botão
            }
        });
    }

    private void criarTelaEntradaValor(float valorRecebido, String tipoPago, int idLocacao) {
        JDialog dialog = new JDialog();
        dialog.setTitle("Entrada de Valor");
        dialog.setModal(true);
        dialog.setSize(500, 350);
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(null);

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(10, 10, 10, 10);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.gridx = 0;
        gbc.gridy = 0;

        String recebido = switch (tipoPago) {
            case "C" ->
                "credito";
            case "D" ->
                "debito";
            case "O" ->
                "dinheiro";
            default ->
                "pix";
        };

        JLabel label = new JLabel(
                "<html><center><b>Valor Atual Recebido:</b> R$ " + String.format("%.2f", valorRecebido)
                        + " em " + recebido + "<br><br>Digite o valor a ser usado na operação:</center></html>");
        label.setFont(new Font("Arial", Font.PLAIN, 14));

        JTextField valorField = new JTextField(10);
        valorField.setFont(new Font("Arial", Font.BOLD, 16));

        // --- BOTÃO 2 AGORA É O PRIMEIRO (SOMAR) ---
        JButton botaoSomar = new JButton(" Somar ao Recebido ");
        botaoSomar.setPreferredSize(new Dimension(200, 40));
        botaoSomar.setBackground(new Color(30, 144, 255)); // Azul forte
        botaoSomar.setForeground(Color.WHITE);
        botaoSomar.setFocusPainted(false);
        botaoSomar.setFont(new Font("Arial", Font.BOLD, 14));
        botaoSomar.addActionListener(e -> salvarValor(valorField, tipoPago, idLocacao, dialog, "SOMAR", valorRecebido));

        // --- BOTÃO 1 AGORA É O SEGUNDO (SUBSTITUIR/SETAR) ---
        JButton botaoSubstituir = new JButton(" Setar Valor Total ");
        botaoSubstituir.setPreferredSize(new Dimension(200, 40));
        botaoSubstituir.setBackground(new Color(255, 140, 0)); // Laranja
        botaoSubstituir.setForeground(Color.WHITE);
        botaoSubstituir.setFocusPainted(false);
        botaoSubstituir.setFont(new Font("Arial", Font.BOLD, 14));
        botaoSubstituir.addActionListener(
                e -> salvarValor(valorField, tipoPago, idLocacao, dialog, "SUBSTITUIR", valorRecebido));

        // --- Mapeamento do teclado (ENTER e ESC) ---
        InputMap inputMap = valorField.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap actionMap = valorField.getActionMap();

        // Mapeando ESC
        inputMap.put(KeyStroke.getKeyStroke("ESCAPE"), "fechar");
        actionMap.put("fechar", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dialog.dispose();
            }
        });

        // Mapeando ENTER para clicar no botão SOMAR
        inputMap.put(KeyStroke.getKeyStroke("ENTER"), "somarValor");
        actionMap.put("somarValor", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                salvarValor(valorField, tipoPago, idLocacao, dialog, "SOMAR", valorRecebido);
            }
        });

        // Adiciona os componentes ao painel
        panel.add(label, gbc);
        gbc.gridy++;
        panel.add(valorField, gbc);
        gbc.gridy++;

        // Adicionar os botões lado a lado - Ordem alterada aqui!
        JPanel botoesPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        botoesPanel.add(botaoSomar); // ⬅️ Somar primeiro
        botoesPanel.add(botaoSubstituir); // ⬅️ Substituir segundo

        panel.add(botoesPanel, gbc);

        dialog.add(panel);
        dialog.setVisible(true);

        SwingUtilities.invokeLater(valorField::requestFocusInWindow);
        valorField.setText(null);
    }

    private void salvarValor(JTextField valorField, String tipoPagamento, int idLocacao, JDialog dialog,
            String operacao, float valorRecebidoAnterior) {
        String valorInserido = valorField.getText().replace(",", ".");
        try {
            float valor = Float.parseFloat(valorInserido);
            float novoValor = 0;
            String mensagem;

            if ("SUBSTITUIR".equals(operacao)) {
                // O valor digitado é o novo total
                novoValor = valor;
                mensagem = "Valor total substituído com sucesso!";
            } else if ("SOMAR".equals(operacao)) {
                // Soma o valor digitado ao valor anterior
                novoValor = valorRecebidoAnterior + valor;
                mensagem = "Valor somado! Novo total recebido: R$ " + String.format("%.2f", novoValor);
            } else {
                // Caso de erro, embora não deva acontecer com a implementação acima
                JOptionPane.showMessageDialog(dialog, "Operação inválida.", "Erro", JOptionPane.ERROR_MESSAGE);
                return;
            }

            salvaAntecipado(idLocacao, tipoPagamento, novoValor);

            // Exibe o feedback
            JOptionPane.showMessageDialog(dialog, mensagem, "Sucesso", JOptionPane.INFORMATION_MESSAGE);

            dialog.dispose();

            // Opcional: Chama a atualização da tela principal se necessário
            atualizaAntecipado(idLocacao);
        } catch (NumberFormatException ex) {
            logger.warn("Valor inválido informado em salvarValor: {}", valorInserido, ex);
            JOptionPane.showMessageDialog(dialog, "Valor inválido. Insira um número válido.", "Erro",
                    JOptionPane.ERROR_MESSAGE);
        }
    }


    private void jButton1ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jButton1ActionPerformed
        SwingUtilities.invokeLater(() -> {
            new ConectaArduino(888);
        });
    }// GEN-LAST:event_jButton1ActionPerformed

    private void jButton3ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jButton3ActionPerformed
        SwingUtilities.invokeLater(() -> {
            new ConectaArduino(999);
        });
    }// GEN-LAST:event_jButton3ActionPerformed

    private void btFuncionarioMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_btFuncionarioMouseClicked
        // cadastrar funcionario
        System.out.println("clicou func");
        if (cargo != null) {
            if (cargo.equals("admin")) {
                new com.motelinteligente.telas.modernas.TelaCadFuncionarioModerno().setVisible(true);
            } else {
                JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente admin");
            }
        } else {
            JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente admin");

        }

    }// GEN-LAST:event_btFuncionarioMouseClicked

    private void btQuartosMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_btQuartosMouseClicked
        // alterar quartos
        System.out.println("clicou abrir quartos");
        if (cargo != null) {
            if (cargo.equals("admin")) {
                new com.motelinteligente.telas.modernas.CadastraQuartoModerno().setVisible(true);
            } else {
                JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente admin");
            }
        } else {
            JOptionPane.showMessageDialog(null, "Você não tem permissão! Somente admin");

        }
    }// GEN-LAST:event_btQuartosMouseClicked

    private void menuCaixaBtActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuCaixaBtActionPerformed
        abrirCaixaFrame();
        // new CaixaFrame().setVisible(true);

    }// GEN-LAST:event_menuCaixaBtActionPerformed

    private void abrirCaixaFrame() {
        if (caixaFrame == null || !caixaFrame.isVisible()) {
            // Criar nova instância se não houver tela aberta
            caixaFrame = new CaixaFrameModerno();
            caixaFrame.setVisible(true);
        } else {
            caixaFrame.toFront();
            caixaFrame.requestFocus();
        }
    }

    private void menuCaixaBtMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_menuCaixaBtMouseClicked
        abrirCaixaFrame();
    }// GEN-LAST:event_menuCaixaBtMouseClicked


    private void menuSistemaMouseClicked(java.awt.event.MouseEvent evt) {// GEN-FIRST:event_menuSistemaMouseClicked

    }// GEN-LAST:event_menuSistemaMouseClicked

    private void menuSistemaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_menuSistemaActionPerformed
        // Cria a nova janela

    }// GEN-LAST:event_menuSistemaActionPerformed

    private void jButton2ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jButton2ActionPerformed
        SwingUtilities.invokeLater(() -> {
            new ConectaArduino(777);
        });
    }// GEN-LAST:event_jButton2ActionPerformed

    private void limpezaManutencaoActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_limpezaManutencaoActionPerformed
        controller.colocarManutencao(quartoEmFoco);
    }// GEN-LAST:event_limpezaManutencaoActionPerformed

    private void limpezaReservaActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_limpezaReservaActionPerformed
        controller.colocarReserva(quartoEmFoco);
    }// GEN-LAST:event_limpezaReservaActionPerformed

    private void jMenuItem1ActionPerformed(java.awt.event.ActionEvent evt) {// GEN-FIRST:event_jMenuItem1ActionPerformed
        TelaSistemaModerno telaSistema = new TelaSistemaModerno();
        // Torna a janela visível
        telaSistema.setVisible(true);
    }// GEN-LAST:event_jMenuItem1ActionPerformed

    private void trocaQuarto(int idLocacao, int numeroNovoQuarto) {
        controller.trocaQuarto(idLocacao, quartoEmFoco, numeroNovoQuarto);
    }

    public boolean alteraOcupadoCache(int quartoMudar, String statusColocar) {
        return controller.alteraOcupadoCache(quartoMudar, statusColocar);
    }

    private void abrirUrl(String url) {
        try {
            java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Erro ao abrir navegador: " + e.getMessage());
        }
    }

    // Aplica o DefaultListSelectionModel personalizado à tabela
    /**
     * @param args the command line arguments
     */
    public static void main(String args[]) {

        new TelaPrincipal();

    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTabbedPane alteradorPaineis;
    private javax.swing.JButton botaoEncerrar;
    private javax.swing.JButton botaoIniciar;
    private javax.swing.JButton botaoStatus;
    private javax.swing.JButton botaoTroca;
    private javax.swing.JMenu btCadastros;
    private javax.swing.JMenuItem btConfereCaixa;
    private javax.swing.JMenuItem btConfereLocacao;
    private javax.swing.JMenu btConferencia;
    private javax.swing.JMenu btDespertador;
    private javax.swing.JMenu btFerramentas;
    private javax.swing.JMenu btFuncionario;
    private javax.swing.JButton btNegociar;
    private javax.swing.JMenu btQuartos;
    private javax.swing.JButton bt_Antecipado;
    private javax.swing.JButton bt_apagarProduto;
    private javax.swing.JButton bt_inserirProduto;
    private javax.swing.JMenuItem itemManutencao;
    private javax.swing.JMenuItem itemReserva;
    private javax.swing.JButton jButton1;
    private javax.swing.JButton jButton2;
    private javax.swing.JButton jButton3;
    private javax.swing.JButton jButton4;
    private javax.swing.JFrame jFrame1;
    private javax.swing.JFrame jFrame2;
    private javax.swing.JFrame jFrame3;
    private javax.swing.JFrame jFrame4;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JLabel jLabel10;
    private javax.swing.JLabel jLabel11;
    private javax.swing.JLabel jLabel12;
    private javax.swing.JLabel jLabel13;
    private javax.swing.JLabel jLabel2;
    private javax.swing.JLabel jLabel3;
    private javax.swing.JLabel jLabel5;
    private javax.swing.JLabel jLabel7;
    private javax.swing.JLabel jLabel8;
    private javax.swing.JLabel jLabel9;
    private javax.swing.JMenu jMenu16;
    private javax.swing.JMenu jMenu18;
    private javax.swing.JMenu jMenu2;
    private javax.swing.JMenu jMenu5;
    private javax.swing.JMenuBar jMenuBar1;
    private javax.swing.JMenuItem jMenuItem1;
    private javax.swing.JMenuItem jMenuItem2;
    private javax.swing.JPanel jPanel2;
    private javax.swing.JPanel jPanel3;
    private javax.swing.JPanel jPanel5;
    private javax.swing.JPanel jPanel6;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JScrollPane jScrollPane2;
    private javax.swing.JSeparator jSeparator2;
    private javax.swing.JSeparator jSeparator3;
    private javax.swing.JSeparator jSeparator5;
    private javax.swing.JTextField jTextField2;
    private javax.swing.JLabel labelData;
    private javax.swing.JLabel labelHora;
    private javax.swing.JLabel labelReservas;
    private javax.swing.JLabel lblAlarmeAtivo;
    private javax.swing.JLabel lblCargo;
    private javax.swing.JLabel lblEntrada;
    private javax.swing.JLabel lblHoraAdicional;
    private javax.swing.JLabel lblNumero;
    private javax.swing.JLabel lblPermissao;
    private javax.swing.JLabel lblUsuario;
    private javax.swing.JLabel lblValorConsumo;
    private javax.swing.JLabel lblValorQuarto;
    private javax.swing.JMenuItem limpezaDisponivel;
    private javax.swing.JMenuItem limpezaManutencao;
    private javax.swing.JMenuItem limpezaReserva;
    private javax.swing.JMenuItem menuCadastraProduto;
    private javax.swing.JMenu menuCaixaBt;
    private javax.swing.JMenu menuConfigAd;
    private javax.swing.JPopupMenu menuLimpeza;
    private javax.swing.JPopupMenu menuOcupado;
    private javax.swing.JMenuItem menuRelAuto;
    private javax.swing.JMenuItem menuRelaVenProdutos;
    private javax.swing.JMenuItem menuResBackup;
    private javax.swing.JMenu menuReservas;
    private javax.swing.JMenu menuSistema;
    private javax.swing.JMenuItem menuSobSistema;
    private javax.swing.JPopupMenu menuStatus;
    private javax.swing.JMenuItem menuVerProdutos;
    private javax.swing.JPanel painelBotton;
    private javax.swing.JPanel painelQuartos;
    private javax.swing.JPanel painelReservasProximas;
    private javax.swing.JPanel painelSecundario;
    private javax.swing.JDesktopPane painelSecundario2;
    private javax.swing.JRadioButtonMenuItem radioPeriodo;
    private javax.swing.JRadioButtonMenuItem radioPernoite;
    private javax.swing.JDesktopPane srPane;
    private javax.swing.JPanel tabela;
    private javax.swing.JTable tabela1;
    private javax.swing.JMenuItem menuCardapio;
    private javax.swing.JMenuItem menuQrCodeCardapio;
    private javax.swing.JTextField txtAntecipado;
    private javax.swing.JTextField txtDescontoNegociado;
    private javax.swing.JTextField txtPessoas;
    private javax.swing.JButton btBuscarProdutoAntecipado;
    private javax.swing.JMenuItem menuFinanceiroCaixa;
    private javax.swing.JMenuItem menuVendaAvulsa;
    private javax.swing.JMenuItem menuDespesas;
    private javax.swing.JMenuItem menuFluxoCaixa;
    // End of variables declaration//GEN-END:variables
}
