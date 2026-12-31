package com.motelinteligente.telas.modernas;

import com.formdev.flatlaf.FlatClientProperties;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.service.PacoteFixoService;
import com.toedter.calendar.JDateChooser;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Frame;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.Date;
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
 * - Data/Hora Limite de Saída obrigatória: se passar do horário limite (+10 min), cobra hora adicional normal.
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
    private JDateChooser dateChooserLimite;
    private JComboBox<String> cbHoraLimite;
    private JComboBox<String> cbMinLimite;
    private boolean alterado = false;

    public DialogPacoteFixo(Frame owner, int numeroQuarto, int idLocacao) {
        super(owner, "Pacote Fixo — Suíte " + numeroQuarto, true);
        this.numeroQuarto = numeroQuarto;
        this.idLocacao = idLocacao;
        this.valorPernoite = PacoteFixoService.buscarValorPernoiteQuarto(numeroQuarto);
        this.pacoteAtual = PacoteFixoService.buscarPorLocacao(idLocacao);

        initUI();
        pack();
        setMinimumSize(new java.awt.Dimension(510, 440));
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
                ? String.format("<html>Valor fechado para estadias especiais (Booking, 2+ noites). Deve ser <b>maior que o pernoite (R$ %.2f)</b>. Após o horário limite (+10 min), cobra hora adicional normal.</html>", valorPernoite)
                : "<html>Valor fechado para estadias especiais (Booking, 2+ noites). Após o horário limite (+10 min), cobra hora adicional normal.</html>";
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
            String limBanner = pacoteAtual.limiteSaida != null ? " • Até " + pacoteAtual.getLimiteFormatado() : "";
            if (pacoteAtual.isAprovado()) {
                bg = new Color(236, 253, 245);
                fg = new Color(6, 95, 70);
                bd = new Color(167, 243, 208);
                textoStatus = String.format("APROVADO por %s • R$ %.2f%s (%s)",
                        pacoteAtual.aprovadoPor != null ? pacoteAtual.aprovadoPor : "admin",
                        pacoteAtual.valorFixo, limBanner,
                        pacoteAtual.motivo != null ? pacoteAtual.motivo : "Pacote Fixo");
            } else if (pacoteAtual.isPendente()) {
                bg = new Color(255, 251, 235);
                fg = new Color(146, 64, 14);
                bd = new Color(253, 230, 138);
                textoStatus = String.format("PENDENTE DE APROVAÇÃO • R$ %.2f%s (%s) — solicitado por %s",
                        pacoteAtual.valorFixo, limBanner,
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

        // Data e Hora Limite de Saída
        JLabel lblLimite = new JLabel("Saída Limite:");
        lblLimite.setFont(new Font("Segoe UI", Font.BOLD, 13));

        dateChooserLimite = new JDateChooser();
        dateChooserLimite.setDateFormatString("dd/MM/yyyy");
        dateChooserLimite.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        if (dateChooserLimite.getDateEditor().getUiComponent() instanceof JTextField ed) {
            ed.putClientProperty(FlatClientProperties.STYLE, "arc: 8; margin: 4,8,4,8");
        }

        String[] horas = new String[24];
        for (int h = 0; h < 24; h++) horas[h] = String.format("%02d", h);
        cbHoraLimite = new JComboBox<>(horas);
        cbHoraLimite.setFont(new Font("Segoe UI", Font.BOLD, 13));
        cbHoraLimite.putClientProperty(FlatClientProperties.STYLE, "arc: 8");

        cbMinLimite = new JComboBox<>(new String[]{"00", "15", "30", "45"});
        cbMinLimite.setFont(new Font("Segoe UI", Font.BOLD, 13));
        cbMinLimite.putClientProperty(FlatClientProperties.STYLE, "arc: 8");

        // Inicializa com limite já salvo ou padrão Amanhã às 12:00
        if (pacoteAtual != null && pacoteAtual.limiteSaida != null) {
            Calendar cal = Calendar.getInstance();
            cal.setTime(pacoteAtual.limiteSaida);
            dateChooserLimite.setDate(cal.getTime());
            cbHoraLimite.setSelectedItem(String.format("%02d", cal.get(Calendar.HOUR_OF_DAY)));
            int min = cal.get(Calendar.MINUTE);
            String minStr = min < 15 ? "00" : (min < 30 ? "15" : (min < 45 ? "30" : "45"));
            cbMinLimite.setSelectedItem(minStr);
        } else {
            aplicarAtalhoLimite(1, 12, 0);
        }

        JPanel pnlLimite = new JPanel(new MigLayout("insets 0, gapx 6", "[grow, fill][66!][12!][66!]"));
        pnlLimite.setOpaque(false);
        pnlLimite.add(dateChooserLimite, "growx, h 34!");
        pnlLimite.add(cbHoraLimite, "h 34!");
        JLabel lblDoisPontos = new JLabel(":");
        lblDoisPontos.setFont(new Font("Segoe UI", Font.BOLD, 14));
        pnlLimite.add(lblDoisPontos, "center");
        pnlLimite.add(cbMinLimite, "h 34!");

        card.add(lblLimite);
        card.add(pnlLimite, "growx, wrap");

        // Atalhos rápidos de limite de saída
        JPanel pnlAtalhos = new JPanel(new MigLayout("insets 0, gapx 6", "[]"));
        pnlAtalhos.setOpaque(false);
        JButton b1 = criarBotaoAtalho("Amanhã 12h", () -> aplicarAtalhoLimite(1, 12, 0));
        JButton b2 = criarBotaoAtalho("Amanhã 16h", () -> aplicarAtalhoLimite(1, 16, 0));
        JButton b3 = criarBotaoAtalho("+2 dias 12h", () -> aplicarAtalhoLimite(2, 12, 0));
        JButton b4 = criarBotaoAtalho("+3 dias 12h", () -> aplicarAtalhoLimite(3, 12, 0));
        pnlAtalhos.add(b1);
        pnlAtalhos.add(b2);
        pnlAtalhos.add(b3);
        pnlAtalhos.add(b4);
        card.add(new JLabel(""));
        card.add(pnlAtalhos, "growx, wrap");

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

    private void aplicarAtalhoLimite(int diasMais, int hora, int minuto) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, diasMais);
        cal.set(Calendar.HOUR_OF_DAY, hora);
        cal.set(Calendar.MINUTE, minuto);
        cal.set(Calendar.SECOND, 0);
        dateChooserLimite.setDate(cal.getTime());
        cbHoraLimite.setSelectedItem(String.format("%02d", hora));
        cbMinLimite.setSelectedItem(String.format("%02d", minuto));
    }

    private JButton criarBotaoAtalho(String texto, Runnable acao) {
        JButton b = new JButton(texto);
        b.setFont(new Font("Segoe UI", Font.BOLD, 11));
        b.setBackground(new Color(241, 245, 249));
        b.setForeground(new Color(30, 41, 59));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.putClientProperty(FlatClientProperties.STYLE, "arc: 8; borderWidth: 1; borderColor: #CBD5E1; focusWidth: 0; margin: 4,8,4,8");
        b.addActionListener(e -> acao.run());
        return b;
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

    private Timestamp lerLimiteValidado() {
        Date dt = dateChooserLimite.getDate();
        if (dt == null) {
            JOptionPane.showMessageDialog(this, "Selecione a data limite de saída do pacote.", "Data obrigatória", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        int hora = Integer.parseInt((String) cbHoraLimite.getSelectedItem());
        int min = Integer.parseInt((String) cbMinLimite.getSelectedItem());
        Calendar cal = Calendar.getInstance();
        cal.setTime(dt);
        cal.set(Calendar.HOUR_OF_DAY, hora);
        cal.set(Calendar.MINUTE, min);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        Timestamp ts = new Timestamp(cal.getTimeInMillis());
        if (ts.getTime() <= System.currentTimeMillis()) {
            JOptionPane.showMessageDialog(this, "A data e hora limite de saída precisam estar no futuro.", "Horário inválido", JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return ts;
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
        Timestamp limite = lerLimiteValidado();
        if (limite == null) return;
        String motivo = lerMotivo();
        String solicitante = configGlobal.getInstance().getUsuario();

        if (PacoteFixoService.solicitarOuAplicar(idLocacao, numeroQuarto, valor, 1, motivo, limite, solicitante, aprovador)) {
            alterado = true;
            String limTxt = new java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm").format(limite);
            JOptionPane.showMessageDialog(this,
                    String.format("Pacote Fixo aplicado na Suíte %02d!\nValor fechado: R$ %.2f (%s)\nLimite de saída: %s\n(Após o limite + 10 min, cobra hora adicional normal)",
                            numeroQuarto, valor, motivo, limTxt),
                    "Pacote Fixo Aprovado", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } else {
            JOptionPane.showMessageDialog(this, "Não foi possível salvar o Pacote Fixo.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void enviarParaAprovacaoCelular() {
        Float valor = lerValorValidado();
        if (valor == null) return;
        Timestamp limite = lerLimiteValidado();
        if (limite == null) return;
        String motivo = lerMotivo();
        String solicitante = configGlobal.getInstance().getUsuario();

        if (PacoteFixoService.solicitarOuAplicar(idLocacao, numeroQuarto, valor, 1, motivo, limite, solicitante, null)) {
            alterado = true;
            String limTxt = new java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm").format(limite);
            JOptionPane.showMessageDialog(this,
                    String.format("Solicitação enviada para aprovação!\n\nSuíte %02d • Valor: R$ %.2f (%s)\nSaída limite: %s\n\n" +
                                  "O Admin ou Gerente já pode aprovar pelo celular (no topo da tela inicial do site).",
                            numeroQuarto, valor, motivo, limTxt),
                    "Solicitação Enviada", JOptionPane.INFORMATION_MESSAGE);
            dispose();
        } else {
            JOptionPane.showMessageDialog(this, "Não foi possível enviar a solicitação.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void aprovarComSenhaLocal() {
        Float valor = lerValorValidado();
        if (valor == null) return;
        Timestamp limite = lerLimiteValidado();
        if (limite == null) return;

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
