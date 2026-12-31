package com.motelinteligente.telas.modernas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.service.PacoteFixoService;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Frame;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import net.miginfocom.swing.MigLayout;

/**
 * Dialog moderno para definir ou solicitar Pacote Fixo (Booking, estadias prolongadas, pacotes fechados).
 * - Regra antifraude: valor fixo deve ser ESTRITAMENTE MAIOR que o valor do Pernoite da suíte.
 * - Admin / Gerente: aplica imediatamente.
 * - Usuário comum: aprova na hora com senha de Admin/Gerente OU envia para aprovação no celular (site).
 */
public class DialogPacoteFixo extends JDialog {

    private final int numeroQuarto;
    private final int idLocacao;
    private final float valorPernoite;
    private final PacoteFixoService.PacoteInfo pacoteAtual;

    private JTextField txtValorFixo;
    private JComboBox<String> cbMotivo;
    private boolean alterado = false;

    public DialogPacoteFixo(Frame owner, int numeroQuarto, int idLocacao) {
        super(owner, "Pacote Fixo — Suíte " + numeroQuarto, true);
        this.numeroQuarto = numeroQuarto;
        this.idLocacao = idLocacao;
        this.valorPernoite = PacoteFixoService.buscarValorPernoiteQuarto(numeroQuarto);
        this.pacoteAtual = PacoteFixoService.buscarPorLocacao(idLocacao);

        initUI();
        pack();
        setMinimumSize(new java.awt.Dimension(480, 360));
        setLocationRelativeTo(owner);
    }

    public boolean isAlterado() {
        return alterado;
    }

    private void initUI() {
        String cargo = configGlobal.getInstance().getCargoUsuario();
        boolean podeAprovarDireto = cargo != null && (cargo.equalsIgnoreCase("admin") || cargo.equalsIgnoreCase("gerente"));

        JPanel root = new JPanel(new MigLayout("fill, insets 20, gapy 12", "[grow, fill]"));
        root.setBackground(new Color(248, 250, 252));

        // Cabeçalho
        JLabel lblTitulo = new JLabel("Pacote Fixo — Suíte " + String.format("%02d", numeroQuarto));
        lblTitulo.setFont(new Font("Segoe UI", Font.BOLD, 18));
        lblTitulo.setForeground(new Color(15, 23, 42));
        root.add(lblTitulo, "wrap 2");

        String subTexto = valorPernoite > 0f
                ? String.format("<html>Define um valor fechado para estadias especiais (ex: Booking, 2+ noites). O valor deve ser <b>maior que o pernoite desta suíte (R$ %.2f)</b>.</html>", valorPernoite)
                : "<html>Define um valor fechado para estadias especiais (ex: Booking, 2+ noites) sem precisar dar desconto na saída.</html>";
        JLabel lblSub = new JLabel(subTexto);
        lblSub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        lblSub.setForeground(new Color(100, 116, 139));
        root.add(lblSub, "wrap 6");

        // Banner de status atual (se já existir solicitação/pacote)
        if (pacoteAtual != null) {
            JPanel banner = new JPanel(new MigLayout("fillx, insets 10 14 10 14", "[grow, fill]"));
            banner.putClientProperty(FlatClientProperties.STYLE, "arc: 10");
            Color bg, fg, bd;
            String textoStatus;
            if (pacoteAtual.isAprovado()) {
                bg = new Color(236, 253, 245);
                fg = new Color(6, 95, 70);
                bd = new Color(167, 243, 208);
                textoStatus = String.format("APROVADO por %s • R$ %.2f (%s)",
                        pacoteAtual.aprovadoPor != null ? pacoteAtual.aprovadoPor : "admin",
                        pacoteAtual.valorFixo,
                        pacoteAtual.motivo != null ? pacoteAtual.motivo : "Pacote Fixo");
            } else if (pacoteAtual.isPendente()) {
                bg = new Color(255, 251, 235);
                fg = new Color(146, 64, 14);
                bd = new Color(253, 230, 138);
                textoStatus = String.format("PENDENTE DE APROVAÇÃO • R$ %.2f (%s) — solicitado por %s",
                        pacoteAtual.valorFixo,
                        pacoteAtual.motivo != null ? pacoteAtual.motivo : "Pacote Fixo",
                        pacoteAtual.solicitadoPor != null ? pacoteAtual.solicitadoPor : "operador");
            } else {
                bg = new Color(254, 242, 242);
                fg = new Color(153, 27, 27);
                bd = new Color(254, 202, 202);
                textoStatus = String.format("RECUSADO por %s — você pode ajustar e solicitar novamente.",
                        pacoteAtual.aprovadoPor != null ? pacoteAtual.aprovadoPor : "admin");
            }
            banner.setBackground(bg);
            banner.setBorder(BorderFactory.createLineBorder(bd, 1, true));
            JLabel lblSt = new JLabel("<html><b>" + textoStatus + "</b></html>");
            lblSt.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            lblSt.setForeground(fg);
            banner.add(lblSt);
            root.add(banner, "wrap 4");
        }

        // Card de formulário
        JPanel card = new JPanel(new MigLayout("fillx, insets 16, gapx 12, gapy 10", "[130!][grow, fill]"));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createLineBorder(new Color(226, 232, 240), 1, true));
        card.putClientProperty(FlatClientProperties.STYLE, "arc: 12");

        JLabel lblValor = new JLabel("Valor Fixo (R$):");
        lblValor.setFont(new Font("Segoe UI", Font.BOLD, 13));
        txtValorFixo = new JTextField(pacoteAtual != null && pacoteAtual.valorFixo > 0
                ? String.format("%.2f", pacoteAtual.valorFixo).replace('.', ',')
                : "");
        txtValorFixo.setFont(new Font("Segoe UI", Font.BOLD, 15));
        txtValorFixo.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT,
                valorPernoite > 0f ? String.format("Acima de R$ %.2f", valorPernoite) : "Ex: 320,00");
        txtValorFixo.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 6,10,6,10");
        card.add(lblValor);
        card.add(txtValorFixo, "growx, wrap");

        JLabel lblMotivo = new JLabel("Motivo / Origem:");
        lblMotivo.setFont(new Font("Segoe UI", Font.BOLD, 13));
        cbMotivo = new JComboBox<>(new String[]{
            "Booking",
            "Estadia Prolongada (2+ noites)",
            "Pacote Especial",
            "Convênio / Empresa",
            "Negociação Especial"
        });
        cbMotivo.setEditable(true);
        cbMotivo.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        cbMotivo.putClientProperty(FlatClientProperties.STYLE, "arc: 8");
        if (pacoteAtual != null && pacoteAtual.motivo != null && !pacoteAtual.motivo.isEmpty()) {
            cbMotivo.setSelectedItem(pacoteAtual.motivo);
        }
        card.add(lblMotivo);
        card.add(cbMotivo, "growx, wrap");

        root.add(card, "wrap 8");

        // Botões de ação
        JPanel pnlBotoes = new JPanel(new MigLayout("insets 0, gapx 8", "[grow, fill]"));
        pnlBotoes.setOpaque(false);

        if (podeAprovarDireto) {
            JButton btnAplicar = criarBotao("Aplicar Pacote Fixo Agora", new Color(22, 163, 74), Color.WHITE);
            btnAplicar.addActionListener(e -> aplicarDireto(configGlobal.getInstance().getUsuario()));
            pnlBotoes.add(btnAplicar, "split 2, growx");

            if (pacoteAtual != null) {
                JButton btnRemover = criarBotao("Remover Pacote", new Color(220, 38, 38), Color.WHITE);
                btnRemover.addActionListener(e -> removerPacote());
                pnlBotoes.add(btnRemover, "growx");
            }
            pnlBotoes.add(new JLabel(), "wrap 6");
        } else {
            JButton btnCelular = criarBotao("Enviar p/ Aprovação no Celular (Site)", new Color(37, 99, 235), Color.WHITE);
            btnCelular.addActionListener(e -> enviarParaAprovacaoCelular());
            pnlBotoes.add(btnCelular, "growx, wrap 8");

            JButton btnSenha = criarBotao("Aprovar Agora com Senha (Admin / Gerente)", new Color(22, 163, 74), Color.WHITE);
            btnSenha.addActionListener(e -> aprovarComSenhaLocal());
            pnlBotoes.add(btnSenha, "growx, wrap 6");
        }

        JButton btnFechar = criarBotao("Cancelar / Fechar", new Color(226, 232, 240), new Color(30, 41, 59));
        btnFechar.addActionListener(e -> dispose());
        pnlBotoes.add(btnFechar, "growx");

        root.add(pnlBotoes);
        setContentPane(root);
    }

    private JButton criarBotao(String texto, Color bg, Color fg) {
        JButton btn = new JButton(texto);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE, "arc: 10; borderWidth: 0; focusWidth: 0; margin: 10,14,10,14");
        return btn;
    }

    private Float lerValorValidado() {
        String raw = txtValorFixo.getText() != null ? txtValorFixo.getText().trim().replace("R$", "").replace(" ", "").replace(",", ".") : "";
        try {
            float val = Float.parseFloat(raw);
            if (val <= 0f) {
                JOptionPane.showMessageDialog(this, "Informe um valor fixo maior que zero.", "Valor inválido", JOptionPane.WARNING_MESSAGE);
                return null;
            }
            if (valorPernoite > 0f && val <= valorPernoite) {
                JOptionPane.showMessageDialog(this,
                        String.format("O Pacote Fixo só pode ser aplicado para valores MAIORES que o pernoite desta suíte (R$ %.2f).\n\n" +
                                      "Para valores menores ou iguais ao pernoite, utilize o desconto normal no encerramento.",
                                valorPernoite),
                        "Valor abaixo do Pernoite", JOptionPane.WARNING_MESSAGE);
                return null;
            }
            return val;
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Valor inválido. Exemplo: 320,00", "Valor inválido", JOptionPane.WARNING_MESSAGE);
            return null;
        }
    }

    private String lerMotivo() {
        Object sel = cbMotivo.getEditor().getItem();
        if (sel == null || sel.toString().trim().isEmpty()) {
            sel = cbMotivo.getSelectedItem();
        }
        return sel != null && !sel.toString().trim().isEmpty() ? sel.toString().trim() : "Pacote Fixo";
    }

    private void aplicarDireto(String aprovador) {
        Float valor = lerValorValidado();
        if (valor == null) return;
        String motivo = lerMotivo();
        String solicitante = configGlobal.getInstance().getUsuario();

        if (PacoteFixoService.solicitarOuAplicar(idLocacao, numeroQuarto, valor, 1, motivo, solicitante, aprovador)) {
            alterado = true;
            JOptionPane.showMessageDialog(this,
                    String.format("Pacote Fixo aplicado com sucesso na Suíte %02d!\nValor fechado: R$ %.2f (%s)",
                            numeroQuarto, valor, motivo),
                    "Pacote Fixo Aprovado", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } else {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar o Pacote Fixo.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void enviarParaAprovacaoCelular() {
        Float valor = lerValorValidado();
        if (valor == null) return;
        String motivo = lerMotivo();
        String solicitante = configGlobal.getInstance().getUsuario();

        if (PacoteFixoService.solicitarOuAplicar(idLocacao, numeroQuarto, valor, 1, motivo, solicitante, null)) {
            alterado = true;
            JOptionPane.showMessageDialog(this,
                    String.format("Solicitação enviada para aprovação!\n\nSuíte %02d • Valor: R$ %.2f (%s)\n\n" +
                                  "O Admin ou Gerente já pode aprovar pelo celular (no site). Assim que aprovado, o Pacote Fixo entra automaticamente.",
                            numeroQuarto, valor, motivo),
                    "Solicitação Enviada", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } else {
            JOptionPane.showMessageDialog(this, "Não foi possível enviar a solicitação.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void aprovarComSenhaLocal() {
        Float valor = lerValorValidado();
        if (valor == null) return;

        JPanel pnlAuth = new JPanel(new MigLayout("insets 8, gapy 8", "[80!][200!]"));
        JTextField txtLogin = new JTextField();
        JPasswordField txtSenha = new JPasswordField();
        pnlAuth.add(new JLabel("Login:"));
        pnlAuth.add(txtLogin, "growx, wrap");
        pnlAuth.add(new JLabel("Senha:"));
        pnlAuth.add(txtSenha, "growx");

        int ok = JOptionPane.showConfirmDialog(this, pnlAuth,
                "Autorização de Admin ou Gerente", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        String aprovador = PacoteFixoService.validarCredenciaisAprovador(txtLogin.getText(), new String(txtSenha.getPassword()));
        if (aprovador == null) {
            JOptionPane.showMessageDialog(this,
                    "Credenciais inválidas ou usuário sem permissão (somente Admin ou Gerente).",
                    "Acesso Negado", JOptionPane.ERROR_MESSAGE);
            return;
        }
        aplicarDireto(aprovador);
    }

    private void removerPacote() {
        int resp = JOptionPane.showConfirmDialog(this,
                "Remover o Pacote Fixo e voltar a Suíte " + String.format("%02d", numeroQuarto) + " para a cobrança normal?",
                "Remover Pacote Fixo", JOptionPane.YES_NO_OPTION);
        if (resp != JOptionPane.YES_OPTION) return;
        if (PacoteFixoService.removerPacote(idLocacao, numeroQuarto, configGlobal.getInstance().getUsuario())) {
            alterado = true;
            JOptionPane.showMessageDialog(this, "Pacote Fixo removido. A suíte voltou à cobrança normal.");
            dispose();
        }
    }
}
