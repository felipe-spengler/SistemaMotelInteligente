package com.motelinteligente.telas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.service.LicencaService;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.net.URI;

/**
 * Modal de Bloqueio de Licença (90+ dias ou falha de integridade) e
 * Modal de Aviso Crítico (últimos 15 dias antes da suspensão automática).
 */
public class DialogLicenca extends JDialog {

    private boolean liberadoAposRevalidacao = false;
    private final boolean modoBloqueio;
    private final boolean sistemaJaAberto;
    private JLabel lblMensagem;
    private JLabel lblStatusRevalidacao;
    private JButton btnRevalidar;

    private DialogLicenca(Window owner, LicencaService.StatusLicenca status, boolean modoBloqueio, boolean sistemaJaAberto) {
        super(owner,
                modoBloqueio ? "Acesso Suspenso - Motel Inteligente" : "Aviso Importante de Mensalidade",
                ModalityType.APPLICATION_MODAL);
        this.modoBloqueio = modoBloqueio;
        this.sistemaJaAberto = sistemaJaAberto;

        setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        setResizable(false);
        construirUI(status);
        pack();
        setSize(520, getHeight() + 8);
        setLocationRelativeTo(owner);
    }

    /**
     * Exibe o modal de bloqueio. Retorna true se o usuário regularizou e clicou em "Revalidar Agora" com sucesso.
     */
    public static boolean mostrarBloqueio(Window owner, LicencaService.StatusLicenca status, boolean sistemaJaAberto) {
        DialogLicenca dlg = new DialogLicenca(owner, status, true, sistemaJaAberto);
        dlg.setVisible(true);
        return dlg.liberadoAposRevalidacao;
    }

    /**
     * Exibe o modal de aviso vermelho (75 a 89 dias de atraso — últimos 15 dias antes do bloqueio).
     */
    public static void mostrarAvisoCritico(Window owner, LicencaService.StatusLicenca status) {
        DialogLicenca dlg = new DialogLicenca(owner, status, false, true);
        dlg.setVisible(true);
    }

    private void construirUI(LicencaService.StatusLicenca status) {
        Color corTopo = modoBloqueio ? new Color(185, 28, 28) : new Color(220, 38, 38);
        Color corBadgeBg = modoBloqueio ? new Color(254, 226, 226) : new Color(254, 242, 242);
        Color corBadgeFg = new Color(153, 27, 27);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Color.WHITE);

        // Cabeçalho vermelho de destaque
        JPanel header = new JPanel(new MigLayout("fillx, insets 18 22 16 22, gapy 4", "[grow]"));
        header.setBackground(corTopo);

        String titulo = modoBloqueio
                ? "Sistema Temporariamente Suspenso"
                : "Atenção: Suspensão em " + status.getDiasRestantesParaBloqueio()
                  + (status.getDiasRestantesParaBloqueio() == 1 ? " dia" : " dias");

        JLabel lblTitulo = new JLabel(titulo);
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 19));
        lblTitulo.setForeground(Color.WHITE);

        String subtitulo = modoBloqueio
                ? (sistemaJaAberto
                    ? "Novas locações bloqueadas até a regularização (quartos já ocupados podem ser encerrados)"
                    : "Regularize a mensalidade para liberar o acesso ao sistema")
                : "Evite a interrupção automática das novas locações e do login";

        JLabel lblSub = new JLabel("<html>" + subtitulo + "</html>");
        lblSub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblSub.setForeground(new Color(254, 226, 226));

        header.add(lblTitulo, "wrap");
        header.add(lblSub);
        root.add(header, BorderLayout.NORTH);

        // Corpo
        JPanel body = new JPanel(new MigLayout("fillx, insets 18 22 14 22, gapy 12", "[grow, fill]"));
        body.setBackground(Color.WHITE);

        JPanel boxInfo = new JPanel(new MigLayout("fillx, insets 12 14 12 14", "[grow, fill]"));
        boxInfo.setBackground(corBadgeBg);
        boxInfo.setBorder(BorderFactory.createLineBorder(new Color(252, 165, 165), 1, true));

        lblMensagem = new JLabel("<html><div style='width:420px;'>"
                + status.getMensagemDetalhada().replace("\n", "<br>") + "</div></html>");
        lblMensagem.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        lblMensagem.setForeground(corBadgeFg);
        boxInfo.add(lblMensagem);
        body.add(boxInfo, "wrap");

        if (modoBloqueio) {
            JLabel lblInstrucao = new JLabel("<html><div style='width:440px; color:#475569;'>"
                    + "Após concluir o pagamento via PIX, basta clicar em <b>\"Já paguei — Revalidar Agora\"</b> "
                    + "com a internet conectada que o sistema libera automaticamente em segundos.</div></html>");
            lblInstrucao.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            body.add(lblInstrucao, "wrap");
        }

        lblStatusRevalidacao = new JLabel(" ");
        lblStatusRevalidacao.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lblStatusRevalidacao.setForeground(new Color(37, 99, 235));
        lblStatusRevalidacao.setHorizontalAlignment(SwingConstants.CENTER);
        body.add(lblStatusRevalidacao, "wrap");

        // Botões principais
        JButton btnPagar = new JButton("Regularizar Pagamento (PIX)");
        btnPagar.setFont(new Font("Segoe UI", Font.BOLD, 14));
        btnPagar.setBackground(new Color(22, 163, 74));
        btnPagar.setForeground(Color.WHITE);
        btnPagar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnPagar.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 10,16,10,16");
        btnPagar.addActionListener(e -> abrirUrlPagamento());
        body.add(btnPagar, "h 42!, wrap");

        if (modoBloqueio) {
            btnRevalidar = new JButton("Já paguei — Revalidar Agora");
            btnRevalidar.setFont(new Font("Segoe UI", Font.BOLD, 13));
            btnRevalidar.setBackground(new Color(15, 23, 42));
            btnRevalidar.setForeground(Color.WHITE);
            btnRevalidar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            btnRevalidar.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 0; margin: 9,16,9,16");
            btnRevalidar.addActionListener(e -> executarRevalidacao());
            body.add(btnRevalidar, "h 40!, wrap");
        }

        JButton btnFechar = new JButton(modoBloqueio ? (sistemaJaAberto ? "Fechar" : "Sair") : "Entendi, continuar");
        btnFechar.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        btnFechar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnFechar.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 8,16,8,16");
        btnFechar.addActionListener(e -> dispose());
        body.add(btnFechar, "h 36!");

        root.add(body, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void abrirUrlPagamento() {
        try {
            String url = LicencaService.getInstance().getUrlPagamento();
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(new URI(url));
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Não foi possível abrir o navegador automaticamente.\nAcesse: " + LicencaService.getInstance().getUrlPagamento(),
                    "Link de Pagamento", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void executarRevalidacao() {
        btnRevalidar.setEnabled(false);
        lblStatusRevalidacao.setForeground(new Color(37, 99, 235));
        lblStatusRevalidacao.setText("Conectando ao servidor para verificar pagamento...");

        SwingWorker<LicencaService.StatusLicenca, Void> worker = new SwingWorker<>() {
            @Override
            protected LicencaService.StatusLicenca doInBackground() {
                return LicencaService.getInstance().verificarLicenca(true);
            }

            @Override
            protected void done() {
                btnRevalidar.setEnabled(true);
                try {
                    LicencaService.StatusLicenca novoStatus = get();
                    if (!novoStatus.isBloqueado()) {
                        liberadoAposRevalidacao = true;
                        lblStatusRevalidacao.setForeground(new Color(5, 150, 105));
                        lblStatusRevalidacao.setText("Licença validada com sucesso! Liberando sistema...");
                        JOptionPane.showMessageDialog(DialogLicenca.this,
                                "Pagamento confirmado! O sistema foi liberado.",
                                "Licença Regularizada", JOptionPane.INFORMATION_MESSAGE);
                        dispose();
                    } else if (!novoStatus.isValidadoOnlineAgora()) {
                        lblStatusRevalidacao.setForeground(new Color(217, 119, 6));
                        lblStatusRevalidacao.setText("Sem conexão com o servidor. Verifique sua internet e tente novamente.");
                    } else {
                        lblMensagem.setText("<html><div style='width:420px;'>"
                                + novoStatus.getMensagemDetalhada().replace("\n", "<br>") + "</div></html>");
                        lblStatusRevalidacao.setForeground(new Color(185, 28, 28));
                        lblStatusRevalidacao.setText("Pagamento ainda não identificado no servidor.");
                    }
                } catch (Exception ex) {
                    lblStatusRevalidacao.setForeground(new Color(185, 28, 28));
                    lblStatusRevalidacao.setText("Erro ao verificar licença: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }
}
