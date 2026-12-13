package com.motelinteligente.telas;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/**
 * Card moderno de representação visual de cada suíte no painel principal.
 *
 * @author MOTEL
 */
public class Quadrado extends javax.swing.JPanel {

    private static final int CARD_ARC = 16;
    private static final int HEADER_HEIGHT = 38;

    private QuartoClickListener listener;
    private Color corHeader = new Color(51, 65, 85);
    private Color corCorpo = new Color(34, 197, 94);
    private boolean hover = false;
    private boolean selecionado = false;
    private boolean alertaLimpeza = false;

    public interface QuartoClickListener {
        void quartoClicado(int nomeDoQuarto);
        void clicDireito(int nomeDoQuarto);
    }

    public Quadrado(int numero, String tipo, String data, Color minhacor, boolean autoAtend) {
        this(numero, tipo, data, minhacor, autoAtend, false);
    }

    public Quadrado(int numero, String tipo, String data, Color minhacor, boolean autoAtend, boolean portaoManual) {
        initComponents();
        setOpaque(false);
        setCursor(new Cursor(Cursor.HAND_CURSOR));

        numeroQuarto.setText(String.format("%02d", numero));
        tipoQuarto.setText(tipo != null ? tipo.toUpperCase() : "");
        manut.setText(data != null ? data : "");
        this.corHeader = minhacor != null ? minhacor : new Color(51, 65, 85);

        lblAuto.setVisible(autoAtend);
        lblPortaoManual.setVisible(portaoManual);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    if (listener != null) {
                        listener.clicDireito(numero);
                    }
                } else {
                    if (listener != null) {
                        listener.quartoClicado(numero);
                    }
                }
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }
        });
    }

    @Override
    public void setBackground(Color bg) {
        super.setBackground(bg);
        if (bg != null) {
            this.corCorpo = bg;
            atualizarContrasteTexto();
            repaint();
        }
    }

    private void atualizarContrasteTexto() {
        if (manut == null || corCorpo == null) {
            return;
        }
        double luminancia = (0.299 * corCorpo.getRed()
                + 0.587 * corCorpo.getGreen()
                + 0.114 * corCorpo.getBlue()) / 255.0;
        if (luminancia > 0.65) {
            manut.setForeground(new Color(15, 23, 42));
        } else {
            manut.setForeground(Color.WHITE);
        }
    }

    public void setSelecionado(boolean selecionado) {
        if (this.selecionado != selecionado) {
            this.selecionado = selecionado;
            repaint();
        }
    }

    public void atualizar(String data, Color minhacor, boolean autoAtend) {
        atualizar(data, minhacor, autoAtend, false);
    }

    public void atualizar(String data, Color minhacor, boolean autoAtend, boolean portaoManual) {
        atualizar(data, minhacor, autoAtend, portaoManual, false, null);
    }

    public void atualizar(String data, Color minhacor, boolean autoAtend, boolean portaoManual, boolean alertaLimpeza, String textoAlertaLimpeza) {
        manut.setText(data != null ? data : "");
        if (minhacor != null) {
            this.corHeader = minhacor;
        }
        this.alertaLimpeza = alertaLimpeza;
        lblAuto.setVisible(autoAtend);
        lblPortaoManual.setVisible(portaoManual);
        if (lblAlertaLimpeza != null) {
            if (alertaLimpeza && textoAlertaLimpeza != null && !textoAlertaLimpeza.isEmpty()) {
                lblAlertaLimpeza.setText(textoAlertaLimpeza);
                lblAlertaLimpeza.setVisible(true);
            } else {
                lblAlertaLimpeza.setVisible(false);
            }
        }
        repaint();
    }

    public void setQuartoClickListener(QuartoClickListener listener) {
        this.listener = listener;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

        int w = getWidth();
        int h = getHeight();
        int pad = 2;
        int cardW = w - (pad * 2);
        int cardH = h - (pad * 2) - 2;

        if (cardW <= 0 || cardH <= 0) {
            g2.dispose();
            return;
        }

        // Sombra suave abaixo do card
        g2.setColor(new Color(15, 23, 42, hover ? 42 : 24));
        g2.fillRoundRect(pad, pad + 3, cardW, cardH, CARD_ARC, CARD_ARC);

        RoundRectangle2D cardClip = new RoundRectangle2D.Float(pad, pad, cardW, cardH, CARD_ARC, CARD_ARC);
        g2.setClip(cardClip);

        // Corpo com leve gradiente vertical para profundidade moderna
        Color corpoBase = corCorpo != null ? corCorpo : new Color(34, 197, 94);
        Color corpoEscuro = new Color(
                Math.max(0, corpoBase.getRed() - 14),
                Math.max(0, corpoBase.getGreen() - 14),
                Math.max(0, corpoBase.getBlue() - 14));
        g2.setPaint(new GradientPaint(0, pad + HEADER_HEIGHT, corpoBase, 0, pad + cardH, corpoEscuro));
        g2.fill(cardClip);

        // Cabeçalho colorido no topo do card
        Color headerBase = corHeader != null ? corHeader : new Color(30, 41, 59);
        g2.setColor(headerBase);
        g2.fillRect(pad, pad, cardW, HEADER_HEIGHT);

        // Linha sutil separando cabeçalho e corpo
        g2.setColor(new Color(255, 255, 255, 45));
        g2.drawLine(pad, pad + HEADER_HEIGHT, pad + cardW, pad + HEADER_HEIGHT);

        // Realce suave no hover
        if (hover) {
            g2.setColor(new Color(255, 255, 255, 26));
            g2.fill(cardClip);
        }

        g2.setClip(null);

        // Borda do card (destaque forte quando selecionado ou limpeza atrasada)
        if (selecionado) {
            g2.setColor(new Color(15, 23, 42));
            g2.setStroke(new BasicStroke(3f));
            g2.draw(new RoundRectangle2D.Float(pad + 1, pad + 1, cardW - 2, cardH - 2, CARD_ARC, CARD_ARC));

            g2.setColor(new Color(255, 255, 255, 210));
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new RoundRectangle2D.Float(pad + 3.5f, pad + 3.5f, cardW - 7f, cardH - 7f, CARD_ARC - 3, CARD_ARC - 3));
        } else if (alertaLimpeza) {
            g2.setColor(new Color(220, 38, 38));
            g2.setStroke(new BasicStroke(3f));
            g2.draw(new RoundRectangle2D.Float(pad + 1, pad + 1, cardW - 2, cardH - 2, CARD_ARC, CARD_ARC));
        } else {
            g2.setColor(new Color(15, 23, 42, hover ? 70 : 35));
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(pad + 0.5f, pad + 0.5f, cardW - 1f, cardH - 1f, CARD_ARC, CARD_ARC));
        }

        g2.dispose();
    }

    private JLabel criarBadge(String texto, Color bg, Color fg) {
        JLabel badge = new JLabel(texto, SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(bg);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setOpaque(false);
        badge.setForeground(fg);
        badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        badge.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        return badge;
    }

    private void initComponents() {
        setPreferredSize(new Dimension(224, 150));
        setLayout(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(2, 2, 4, 2));

        // Cabeçalho transparente (cor pintada no paintComponent)
        painelTituloQuadrado = new JPanel(new BorderLayout(8, 0));
        painelTituloQuadrado.setOpaque(false);
        painelTituloQuadrado.setPreferredSize(new Dimension(220, HEADER_HEIGHT));
        painelTituloQuadrado.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));

        numeroQuarto = new JLabel("00");
        numeroQuarto.setFont(new Font("Segoe UI", Font.BOLD, 22));
        numeroQuarto.setForeground(Color.WHITE);

        tipoQuarto = new JLabel("");
        tipoQuarto.setFont(new Font("Segoe UI", Font.BOLD, 12));
        tipoQuarto.setForeground(new Color(255, 255, 255, 235));
        tipoQuarto.setHorizontalAlignment(SwingConstants.RIGHT);

        painelTituloQuadrado.add(numeroQuarto, BorderLayout.WEST);
        painelTituloQuadrado.add(tipoQuarto, BorderLayout.CENTER);
        add(painelTituloQuadrado, BorderLayout.NORTH);

        // Corpo central do card
        p2 = new JPanel(new GridBagLayout());
        p2.setOpaque(false);
        p2.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 10));

        lblPortaoManual = criarBadge("PORTÃO MANUAL", new Color(15, 23, 42, 220), new Color(250, 204, 21));
        lblAuto = criarBadge("AUTOATENDIMENTO", new Color(15, 23, 42, 165), Color.WHITE);
        lblAlertaLimpeza = criarBadge("LIMPEZA ATRASADA", new Color(220, 38, 38, 240), Color.WHITE);
        lblAlertaLimpeza.setVisible(false);

        manut = new JLabel("", SwingConstants.CENTER);
        manut.setFont(new Font("Segoe UI", Font.BOLD, 22));
        manut.setForeground(Color.WHITE);

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.anchor = GridBagConstraints.CENTER;

        gbc.gridy = 0;
        gbc.insets = new Insets(6, 0, 4, 0);
        p2.add(lblPortaoManual, gbc);

        gbc.gridy = 1;
        gbc.weighty = 1.0;
        gbc.insets = new Insets(2, 0, 2, 0);
        p2.add(manut, gbc);

        gbc.gridy = 2;
        gbc.weighty = 0;
        gbc.insets = new Insets(4, 0, 0, 0);
        p2.add(lblAuto, gbc);

        gbc.gridy = 3;
        gbc.weighty = 0;
        gbc.insets = new Insets(4, 0, 0, 0);
        p2.add(lblAlertaLimpeza, gbc);

        add(p2, BorderLayout.CENTER);
    }

    private javax.swing.JLabel lblAlertaLimpeza;
    private javax.swing.JLabel lblAuto;
    private javax.swing.JLabel lblPortaoManual;
    private javax.swing.JLabel manut;
    private javax.swing.JLabel numeroQuarto;
    private javax.swing.JPanel p2;
    private javax.swing.JPanel painelTituloQuadrado;
    private javax.swing.JLabel tipoQuarto;
}
