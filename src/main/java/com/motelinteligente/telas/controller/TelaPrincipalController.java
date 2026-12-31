package com.motelinteligente.telas.controller;

import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.CarregaQuarto;
import com.motelinteligente.dados.DadosOcupados;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.dados.fpedidos;
import com.motelinteligente.dados.fquartos;
import com.motelinteligente.dados.PeriodoQuarto;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.telas.Quadrado;
import com.motelinteligente.telas.TelaPrincipal;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.net.URI;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.motelinteligente.dados.fcaixa;
import com.motelinteligente.dados.ffuncionario;
import com.motelinteligente.dados.fprodutos;
import com.motelinteligente.alarme.FAlarmes;
import com.motelinteligente.dados.PeriodoQuarto;
import com.motelinteligente.dados.fquartos;
import com.motelinteligente.dados.vfuncionario;
import com.motelinteligente.arduino.ConectaArduino;

public class TelaPrincipalController {

    private static final Logger logger = LoggerFactory.getLogger(TelaPrincipalController.class);
    private final TelaPrincipal view;
    private final Map<Integer, Quadrado> mapaQuadrados;
    private long lastUpdate = 0;

    public TelaPrincipalController(TelaPrincipal view, Map<Integer, Quadrado> mapaQuadrados) {
        this.view = view;
        this.mapaQuadrados = mapaQuadrados;
    }

    private final Object lock = new Object();

    public void atualizarQuartos(javax.swing.JComponent srPane) {
        synchronized (lock) {
            CacheDados cacheDados = CacheDados.getInstancia();
            int totalQuartos = cacheDados.getCacheQuarto().size();
            
            // Força rebuild se o container estiver vazio, o número de quartos mudou 
            // ou se detectarmos duplicação (mais componentes que quartos)
            boolean precisaRebuild = mapaQuadrados.isEmpty() 
                    || mapaQuadrados.size() != totalQuartos
                    || srPane.getComponentCount() != totalQuartos;

            if (precisaRebuild) {
                srPane.removeAll();
                
                int colunas = 3;
                if (totalQuartos > 24) {
                    colunas = 5;
                } else if (totalQuartos > 10) {
                    colunas = 4;
                }
                
                srPane.setLayout(new GridLayout(0, colunas, 12, 12));
                srPane.setBackground(new Color(238, 242, 246));
                srPane.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 12, 12, 12));
                mapaQuadrados.clear();
                
                int linhas = (int) Math.ceil((double) totalQuartos / colunas);
                int alturaMaxima = linhas * 180; 
                
                srPane.setPreferredSize(new Dimension(srPane.getPreferredSize().width, alturaMaxima));
                srPane.setMaximumSize(new Dimension(Short.MAX_VALUE, alturaMaxima));
            }

            // Paleta moderna (Tailwind refinada com contraste nítido)
            Color meuVerde = new Color(34, 197, 94);       // Green-500 (Livre)
            Color meuAmarelo = new Color(250, 204, 21);    // Yellow-400 (Limpeza)
            Color meuCinza = new Color(100, 116, 139);     // Slate-500 (Manutenção)
            Color meuVermelho = new Color(239, 68, 68);    // Red-500 (Ocupado Período)
            Color meuRoxo = new Color(147, 51, 234);       // Purple-600 (Ocupado Pernoite)
            Color meuAzul = new Color(59, 130, 246);       // Blue-500 (Reservado)

            Color outroVerde = new Color(21, 128, 61);     // Green-700
            Color outroAmarelo = new Color(202, 138, 4);   // Yellow-600
            Color outroCinza = new Color(51, 65, 85);      // Slate-700
            Color outroVermelho = new Color(185, 28, 28);  // Red-700
            Color outroRoxo = new Color(107, 33, 168);     // Purple-800
            Color outroAzul = new Color(29, 78, 216);      // Blue-700

            int quartoSelecionado = view.getQuartoEmFoco();

            for (Map.Entry<Integer, CarregaQuarto> entry : cacheDados.getCacheQuarto().entrySet()) {
                CarregaQuarto q = entry.getValue();
                int num = q.getNumeroQuarto();
                String status = q.getStatusQuarto();

                Quadrado quadrado = mapaQuadrados.get(num);
                boolean novo = (quadrado == null);

                String labelExtra = null;
                Color corFundo = meuVerde;
                Color corBorda = outroVerde;
                boolean auto = false;
                boolean alertaLimpeza = false;
                String textoAlertaLimpeza = null;

                if (status.equals("livre")) {
                    corFundo = meuVerde;
                    corBorda = outroVerde;
                } else if (status.equals("manutencao")) {
                    labelExtra = "MANUTENÇÃO";
                    corFundo = meuCinza;
                    corBorda = outroCinza;
                } else if (status.equals("limpeza")) {
                    long minLimpeza = calcularMinutosDecorridos(q.getHoraStatus());
                    if (minLimpeza >= 0) {
                        labelExtra = "LIMPEZA • " + formatarMinutosCurto(minLimpeza);
                    } else {
                        labelExtra = "LIMPEZA";
                    }
                    corFundo = meuAmarelo;
                    corBorda = outroAmarelo;
                } else if (status.equals("reservado")) {
                    labelExtra = "RESERVADO";
                    corFundo = meuAzul;
                    corBorda = outroAzul;
                } else if (status.contains("-")) {
                    labelExtra = calculaData(q.getHoraStatus());
                    auto = cacheDados.getCacheOcupado().containsKey(num)
                            && cacheDados.getCacheOcupado().get(num).isAutoAtendimento();
                    if (status.split("-")[1].equals("pernoite")) {
                        corFundo = meuRoxo;
                        corBorda = outroRoxo;
                    } else {
                        corFundo = meuVermelho;
                        corBorda = outroVermelho;
                    }
                }

                boolean portaoManual = cacheDados.isPortaoManual(num);

                if (novo) {
                    quadrado = new Quadrado(num, q.getTipoQuarto(), labelExtra, corBorda, auto, portaoManual);
                    quadrado.setQuartoClickListener(view);
                    mapaQuadrados.put(num, quadrado);
                    srPane.add(quadrado);
                }
                quadrado.atualizar(labelExtra, corBorda, auto, portaoManual, alertaLimpeza, textoAlertaLimpeza);
                quadrado.setBackground(corFundo);
                quadrado.setSelecionado(num == quartoSelecionado);
            }

            if (precisaRebuild) {
                srPane.revalidate();
            }
            srPane.repaint();
        }
    }

    public void destacarQuartoSelecionado(int numeroQuarto) {
        for (Map.Entry<Integer, Quadrado> entry : mapaQuadrados.entrySet()) {
            entry.getValue().setSelecionado(entry.getKey() == numeroQuarto);
        }
    }

    public void verificarAlarmes() {
        configGlobal config = configGlobal.getInstance();
        if (config.getAlarmesAtivos() > 0) {
            try (Connection conn = new fazconexao().conectar();
                    Statement stmt = conn.createStatement();
                    ResultSet rs = stmt
                            .executeQuery("SELECT id, hora_despertar, descricao FROM alarmes WHERE ativo = TRUE")) {

                Calendar agora = Calendar.getInstance();
                while (rs.next()) {
                    Timestamp horaDespertar = rs.getTimestamp("hora_despertar");
                    Calendar alarmeCalendar = Calendar.getInstance();
                    alarmeCalendar.setTime(horaDespertar);

                    if (agora.get(Calendar.YEAR) == alarmeCalendar.get(Calendar.YEAR) &&
                            agora.get(Calendar.MONTH) == alarmeCalendar.get(Calendar.MONTH) &&
                            agora.get(Calendar.DAY_OF_MONTH) == alarmeCalendar.get(Calendar.DAY_OF_MONTH) &&
                            agora.get(Calendar.HOUR_OF_DAY) == alarmeCalendar.get(Calendar.HOUR_OF_DAY) &&
                            agora.get(Calendar.MINUTE) == alarmeCalendar.get(Calendar.MINUTE)) {

                        view.showAlarmAlert(rs.getInt("id"), rs.getString("descricao"));
                    }
                }
            } catch (Exception e) {
                logger.error("Erro ao verificar alarmes", e);
            }
        }
    }

    public void verificarPedidosOnline() {
        fpedidos dao = new fpedidos();
        List<fpedidos.PedidoOnline> novos = dao.buscarNovosPedidos();
        if (!novos.isEmpty()) {
            for (fpedidos.PedidoOnline p : novos) {
                view.mostrarAlertaPedido(p);
            }
        }
    }

    public void mostrarAlertaPedidoExterno(int quarto, String itens, String hora) {
        fpedidos.PedidoOnline p = new fpedidos.PedidoOnline();
        p.id = -1;
        p.numeroQuarto = quarto;
        p.itens = itens;
        p.hora = hora;
        view.mostrarAlertaPedido(p);
    }

    public float calculaAdicionalPessoa(int numeroPessoas) {
        int add = (numeroPessoas - 2) * 30;
        return Math.max(0, add);
    }

    public int subtrairHora(int numeroQuarto, String horarioQuarto, String ondeEncaixa) {
        String diferenca = calculaData(horarioQuarto);
        String[] partes = diferenca.split(":");
        int horas = Integer.parseInt(partes[0]);
        int minutos = Integer.parseInt(partes[1]);
        int totalMinutos = (horas * 60) + minutos;
        int add = 0, minPernoite = 730;

        if (ondeEncaixa.equals("pernoite")) {
            if (totalMinutos <= minPernoite)
                return 0;
            while (totalMinutos > minPernoite) {
                add++;
                minPernoite += 60;
            }
            return add;
        } else {
            CacheDados cache = CacheDados.getInstancia();
            DadosOcupados ocupado = cache.getCacheOcupado().get(numeroQuarto); // Corrigido para usar parâmetro
            if (ocupado == null)
                return 0;

            String periodoQuarto = ocupado.getTempoPeriodo();
            String[] partesPeriodo = periodoQuarto.split(":");
            int totalPeriodo = (Integer.parseInt(partesPeriodo[0]) * 60) + Integer.parseInt(partesPeriodo[1]) + 10;

            if (totalMinutos <= totalPeriodo)
                return 0;
            while (totalMinutos > totalPeriodo) {
                totalPeriodo += 60;
                add++;
            }
            return add;
        }
    }

    public long calcularMinutosDecorridos(String dataBanco) {
        if (dataBanco == null || dataBanco.trim().isEmpty()) return -1;
        try {
            Timestamp horaBanco = Timestamp.valueOf(dataBanco);
            long diff = System.currentTimeMillis() - horaBanco.getTime();
            return Math.max(0, diff / 60000L);
        } catch (Exception e) {
            return -1;
        }
    }

    private String formatarMinutosCurto(long totalMin) {
        if (totalMin < 60) return totalMin + " min";
        long h = totalMin / 60;
        long m = totalMin % 60;
        return String.format("%dh%02d", h, m);
    }

    public String calculaData(String dataBanco) {
        try {
            Timestamp horaBanco = Timestamp.valueOf(dataBanco);
            long diferencaMillis = System.currentTimeMillis() - horaBanco.getTime();
            long segundos = diferencaMillis / 1000;
            long minutos = segundos / 60;
            long horas = minutos / 60;
            return String.format("%02d:%02d", horas, minutos % 60);
        } catch (Exception e) {
            return "00:00";
        }
    }

    public String formatarData(String dataOriginal) {
        if (dataOriginal == null || dataOriginal.isEmpty())
            return "";
        SimpleDateFormat formatoOriginal = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.S");
        try {
            Date data = formatoOriginal.parse(dataOriginal);
            SimpleDateFormat formatoDesejado = new SimpleDateFormat("dd/MM HH:mm");
            return formatoDesejado.format(data);
        } catch (ParseException e) {
            logger.error("Erro na função formatarData", e);
            return dataOriginal;
        }
    }

    public static void abrirURL(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            } else {
                String os = System.getProperty("os.name").toLowerCase();
                ProcessBuilder pb;
                if (os.contains("win")) {
                    pb = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
                } else if (os.contains("mac")) {
                    pb = new ProcessBuilder("open", url);
                } else {
                    pb = new ProcessBuilder("xdg-open", url);
                }
                pb.start();
            }
        } catch (Exception e) {
            logger.error("Erro ao abrir URL: {}", url, e);
        }
    }

    public boolean mudaStatusNaCache(int quartoMudar, String statusColocar, Timestamp hora) {
        CacheDados dados = CacheDados.getInstancia();
        CarregaQuarto quarto = dados.getCacheQuarto().get(quartoMudar);
        if (quarto == null)
            return false;

        Timestamp timestamp = (hora != null) ? hora : new Timestamp(System.currentTimeMillis());
        quarto.setStatusQuarto(statusColocar);
        quarto.setHoraStatus(String.valueOf(timestamp));

        dados.getCacheQuarto().put(quartoMudar, quarto);
        if (statusColocar.contains("ocupado")) {
            dados.carregarOcupado(quartoMudar);
        } else {
            dados.getCacheOcupado().remove(quartoMudar);
        }
        return true;
    }

    public boolean alteraOcupadoCache(int quartoMudar, String statusColocar) {
        CacheDados dados = CacheDados.getInstancia();
        CarregaQuarto quarto = dados.getCacheQuarto().get(quartoMudar);
        if (quarto == null)
            return false;
        quarto.setStatusQuarto(statusColocar);
        dados.getCacheQuarto().put(quartoMudar, quarto);
        return true;
    }

    public void executaIniciar(int quartoEmFoco) {
        if (quartoEmFoco == 0) return;

        fquartos dao = new fquartos();
        int locacaoPresa = dao.getIdLocacao(quartoEmFoco);
        if (locacaoPresa > 0) {
            logger.warn("[LOCACAO] Quarto {} já possui locação aberta ID {} no banco ao tentar iniciar.", quartoEmFoco, locacaoPresa);
            Object[] opcoes = {"Recuperar como Ocupado", "Cancelar"};
            int escolha = JOptionPane.showOptionDialog(
                    null,
                    "O Quarto " + quartoEmFoco + " já possui uma locação em aberto no banco (ID #" + locacaoPresa + ").\n\n"
                    + "Deseja recuperar o quarto como OCUPADO na tela para poder conferir ou encerrar essa locação?",
                    "Locação em aberto encontrada",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                    null,
                    opcoes,
                    opcoes[0]);
            if (escolha == JOptionPane.YES_OPTION) {
                Timestamp horaIni = dao.getHoraInicioLocacao(locacaoPresa);
                if (horaIni == null) horaIni = new Timestamp(System.currentTimeMillis());
                dao.setStatus(quartoEmFoco, "ocupado-periodo", horaIni);
                mudaStatusNaCache(quartoEmFoco, "ocupado-periodo", horaIni);
                com.motelinteligente.service.AuditoriaService.registrar(
                        "RECUPERACAO_LOCACAO", "ALTA", quartoEmFoco, locacaoPresa, 0.0,
                        "Quarto " + quartoEmFoco + " recuperado como ocupado devido a locação aberta ID #" + locacaoPresa);
                view.atualizarTelaInstantaneo();
            }
            return;
        }

        if (dao.registraLocacao(quartoEmFoco)) {
            if (!dao.setStatus(quartoEmFoco, "ocupado-periodo")) {
                JOptionPane.showMessageDialog(null, "Falha ao atualizar status do quarto no banco!");
                return;
            }
            mudaStatusNaCache(quartoEmFoco, "ocupado-periodo", null);
            view.atualizarTelaInstantaneo();
            new Thread(() -> {
                try {
                    Thread.sleep(300);
                    if (!CacheDados.getInstancia().isPortaoManual(quartoEmFoco)) {
                        new ConectaArduino(quartoEmFoco);
                        Thread.sleep(800);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    logger.error("Thread interrompida ao acionar Arduino no início da locação", ex);
                }
                new ConectaArduino(888);
            }).start();
        } else {
            JOptionPane.showMessageDialog(null,
                    "Não foi possível iniciar a locação do Quarto " + quartoEmFoco + ".\nVerifique se há pendência de licença ou erro de conexão.",
                    "Falha ao iniciar locação", JOptionPane.WARNING_MESSAGE);
            view.mostraQuartos();
        }
    }

    public void executarFinalizar(int quartoEmFoco) {
        configGlobal config = configGlobal.getInstance();
        int idCaixa = config.getCaixa();
        if (idCaixa == 0) {
            JOptionPane.showMessageDialog(null, "Precisa abrir o caixa!");
            new com.motelinteligente.telas.modernas.CaixaFrameModerno().setVisible(true);
        } else {
            int confirmacao = JOptionPane.showConfirmDialog(null, "Deseja encerrar o quarto " + quartoEmFoco + "?",
                    "Confirmação", JOptionPane.YES_NO_OPTION);
            if (confirmacao == JOptionPane.YES_OPTION) {
                view.abrirEncerraQuarto(quartoEmFoco);
            }
        }
    }

    public void trocaQuarto(int idLocacao, int quartoEmFoco, int numeroNovoQuarto) {
        if (quartoEmFoco == numeroNovoQuarto) {
            return;
        }
        fquartos quarto = new fquartos();

        // Impede trocar para um quarto de destino que já possui locação aberta no banco
        int locacaoDestino = quarto.getIdLocacao(numeroNovoQuarto);
        if (locacaoDestino > 0) {
            logger.warn("[TROCA] Bloqueada troca do quarto {} para {}: destino já tem locação ativa ID {}", quartoEmFoco, numeroNovoQuarto, locacaoDestino);
            JOptionPane.showMessageDialog(null,
                    "Não é possível trocar para o Quarto " + numeroNovoQuarto + " porque ele já possui uma locação aberta (ID #" + locacaoDestino + ").",
                    "Quarto de destino indisponível", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String statusDestino = quarto.getStatus(numeroNovoQuarto);
        if (statusDestino != null && statusDestino.toLowerCase().contains("ocupado")) {
            JOptionPane.showMessageDialog(null,
                    "O Quarto " + numeroNovoQuarto + " já está ocupado.",
                    "Quarto de destino indisponível", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String horaStatus = quarto.getDataInicio(quartoEmFoco);
        Timestamp hStatus = null;
        try {
            if (horaStatus != null)
                hStatus = Timestamp.valueOf(horaStatus);
        } catch (Exception e) {
            logger.error("Erro ao converter horaStatus para Timestamp. horaStatus={}", horaStatus, e);
        }

        String statusOrigem = quarto.getStatus(quartoEmFoco);
        String novoStatusDestino = (statusOrigem != null && statusOrigem.contains("pernoite"))
                ? "ocupado-pernoite" : "ocupado-periodo";

        try (Connection link = new fazconexao().conectar();
             PreparedStatement statement = link.prepareStatement("UPDATE registralocado SET numquarto = ? WHERE idlocacao = ?")) {
            statement.setInt(1, numeroNovoQuarto);
            statement.setInt(2, idLocacao);
            int linhasAfetadas = statement.executeUpdate();
            if (linhasAfetadas != 1) {
                JOptionPane.showMessageDialog(null, "Não foi possível localizar a locação #" + idLocacao + " para troca.");
                return;
            }
        } catch (SQLException e) {
            logger.error("Erro ao trocar o quarto de {} para {}", quartoEmFoco, numeroNovoQuarto, e);
            JOptionPane.showMessageDialog(null, "Erro ao trocar o quarto: " + e.getMessage());
            return;
        }

        quarto.adicionaRegistro(quartoEmFoco, "limpeza");
        quarto.setStatus(quartoEmFoco, "limpeza");
        quarto.setStatus(numeroNovoQuarto, novoStatusDestino, hStatus != null ? hStatus : new Timestamp(System.currentTimeMillis()));

        mudaStatusNaCache(quartoEmFoco, "limpeza", null);
        mudaStatusNaCache(numeroNovoQuarto, novoStatusDestino, hStatus);

        logger.info("[TROCA] Locação ID {} transferida do Quarto {} para Quarto {} (usuário={})",
                idLocacao, quartoEmFoco, numeroNovoQuarto, configGlobal.getInstance().getUsuario());
        com.motelinteligente.service.AuditoriaService.registrar(
                "TROCA_QUARTO", "MEDIA", numeroNovoQuarto, idLocacao, 0.0,
                "Locação #" + idLocacao + " transferida da Suíte " + quartoEmFoco + " para a Suíte " + numeroNovoQuarto);
        JOptionPane.showMessageDialog(null, "Troca de quarto realizada com sucesso!");
        view.atualizarTelaInstantaneo();
    }

    private void zeraAntecipadoTipo(int idLocacao, String tipo) {
        try (Connection link = new fazconexao().conectar()) {
            String updateSQL = "UPDATE antecipado SET valor = 0 WHERE idlocacao = ? AND tipo = ?";
            try (PreparedStatement updateStatement = link.prepareStatement(updateSQL)) {
                updateStatement.setInt(1, idLocacao);
                updateStatement.setString(2, tipo);
                updateStatement.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Erro ao zerar antecipado do tipo {} para locacao {}", tipo, idLocacao, e);
        }
    }

    public void salvaAntecipado(int idLocacao, String tipo, float valor) {
        tipo = switch (tipo) {
            case "C" -> "credito";
            case "D" -> "debito";
            case "O" -> "dinheiro";
            case "P" -> "pix";
            case "desconto" -> "desconto";
            case "acrescimo" -> "acrescimo";
            default -> "desconto";
        };

        if (tipo.equals("desconto")) {
            zeraAntecipadoTipo(idLocacao, "acrescimo");
        } else if (tipo.equals("acrescimo")) {
            zeraAntecipadoTipo(idLocacao, "desconto");
        }

        configGlobal config = configGlobal.getInstance();
        int idCaixaatual = config.getCaixa();
        String usuario = config.getUsuario();

        try (Connection link = new fazconexao().conectar()) {
            String currentTime = new java.sql.Timestamp(System.currentTimeMillis()).toString();
            String updateSQL = "UPDATE antecipado SET valor = ?, hora = ?, idcaixaatual = ? WHERE idlocacao = ? AND tipo = ?";
            try (PreparedStatement updateStatement = link.prepareStatement(updateSQL)) {
                updateStatement.setFloat(1, valor);
                updateStatement.setString(2, currentTime);
                updateStatement.setInt(3, idCaixaatual);
                updateStatement.setInt(4, idLocacao);
                updateStatement.setString(5, tipo);

                int rowsUpdated = updateStatement.executeUpdate();
                if (rowsUpdated == 0) {
                    String insertSQL = "INSERT INTO antecipado (idlocacao, tipo, valor, hora , idcaixaatual) VALUES (?, ?, ?, ?, ?)";
                    try (PreparedStatement insertStatement = link.prepareStatement(insertSQL)) {
                        insertStatement.setInt(1, idLocacao);
                        insertStatement.setString(2, tipo);
                        insertStatement.setFloat(3, valor);
                        insertStatement.setString(4, currentTime);
                        insertStatement.setInt(5, idCaixaatual);
                        insertStatement.executeUpdate();
                        logger.info("[ANTECIPADO] Novo recebimento antecipado inserido: locacao={}, tipo={}, valor={}, caixa={}, usuario={}", idLocacao, tipo, valor, idCaixaatual, usuario);
                    }
                } else {
                    logger.info("[ANTECIPADO] Recebimento antecipado atualizado: locacao={}, tipo={}, novo_valor={}, caixa={}, usuario={}", idLocacao, tipo, valor, idCaixaatual, usuario);
                }
                if ("desconto".equalsIgnoreCase(tipo) && valor > 0) {
                    com.motelinteligente.service.AuditoriaService.registrar(
                            "DESCONTO_APLICADO", valor >= 20f ? "ALTA" : "MEDIA", null, idLocacao, valor,
                            "Desconto antecipado/negociado na locação #" + idLocacao);
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao inserir/atualizar antecipado. locacao={}, tipo={}", idLocacao, tipo, e);
            JOptionPane.showMessageDialog(null, "Erro ao inserir/atualizar: " + e.getMessage(), "Erro",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    public float[] buscarDadosAntecipado(int locacao) {
        float jaRecebeu = 0;
        float valorDesconto = 0;
        float valorAcrescimo = 0;
        try (Connection link = new fazconexao().conectar()) {
            String selectSQL = "SELECT tipo, valor FROM antecipado WHERE idlocacao = ?";
            try (PreparedStatement preparedStatement = link.prepareStatement(selectSQL)) {
                preparedStatement.setInt(1, locacao);
                try (ResultSet resultSet = preparedStatement.executeQuery()) {
                    while (resultSet.next()) {
                        String tipo = resultSet.getString("tipo");
                        float valor = resultSet.getFloat("valor");
                        if ("desconto".equals(tipo)) {
                            valorDesconto += valor;
                        } else if ("acrescimo".equals(tipo)) {
                            valorAcrescimo += valor;
                        } else {
                            jaRecebeu += valor;
                        }
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao buscar dados antecipados para locacao {}", locacao, e);
        }
        return new float[]{jaRecebeu, valorDesconto, valorAcrescimo};
    }

    public void atualizaAntecipado(int locacao, javax.swing.JTextField txtAntecipado,
            javax.swing.JTextField txtDescontoNegociado) {
        float[] dados = buscarDadosAntecipado(locacao);
        float jaRecebeu = dados[0];
        float valorDesconto = dados[1];
        float valorAcrescimo = dados[2];
        if (valorAcrescimo > 0) {
            view.setLabelNegociadoText("Acréscimo Negociado:");
            txtDescontoNegociado.setText(String.format("R$ %.2f", valorAcrescimo));
        } else {
            view.setLabelNegociadoText("Desconto Negociado:");
            txtDescontoNegociado.setText(String.format("R$ %.2f", valorDesconto));
        }
        txtAntecipado.setText(String.format("R$ %.2f", jaRecebeu));
    }

    public float carregarValorRecebido(String tipoPagamento, int idLocacao) {
        String recebido = switch (tipoPagamento) {
            case "C" -> "credito";
            case "D" -> "debito";
            case "O" -> "dinheiro";
            case "P" -> "pix";
            default -> null;
        };

        if (recebido == null)
            return 0;

        String consultaSQL = "SELECT valor FROM antecipado WHERE idlocacao = ? AND tipo = ?";
        try (Connection link = new fazconexao().conectar()) {
            try (PreparedStatement statement = link.prepareStatement(consultaSQL)) {
                statement.setInt(1, idLocacao);
                statement.setString(2, recebido);
                try (ResultSet resultado = statement.executeQuery()) {
                    if (resultado.next()) {
                        return resultado.getFloat("valor");
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Erro ao carregar valor recebido. tipo={}, idLocacao={}", tipoPagamento, idLocacao, e);
            return 0;
        }
        return 0;
    }

    private boolean validarSemLocacaoAtiva(int quartoEmFoco, String acao) {
        int idAtiva = new fquartos().getIdLocacao(quartoEmFoco);
        if (idAtiva > 0) {
            logger.warn("[STATUS] Bloqueado '{}' no Quarto {}: existe locação aberta ID {}", acao, quartoEmFoco, idAtiva);
            JOptionPane.showMessageDialog(null,
                    "O Quarto " + quartoEmFoco + " possui uma locação em aberto (ID #" + idAtiva + ").\n"
                    + "Encerre a locação antes de alterar o status para " + acao + ".",
                    "Quarto com locação ativa", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }

    private boolean confirmarSeQuartoReservado(int quartoEmFoco, String acao) {
        CarregaQuarto qCache = CacheDados.getInstancia().getCacheQuarto().get(quartoEmFoco);
        boolean estaReservado = qCache != null && "reservado".equalsIgnoreCase(qCache.getStatusQuarto());
        String resumoReserva = new fquartos().getResumoReservaAtiva(quartoEmFoco);

        if (estaReservado || resumoReserva != null) {
            StringBuilder msg = new StringBuilder();
            msg.append("ATENÇÃO: A Suíte ").append(quartoEmFoco).append(" possui uma RESERVA ativa!\n\n");
            if (resumoReserva != null) {
                msg.append(resumoReserva).append("\n\n");
            } else {
                msg.append("O quarto está marcado como RESERVADO no painel.\n\n");
            }
            msg.append("Tem certeza que deseja alterar esta suíte para \"").append(acao).append("\" mesmo assim?");

            int resp = JOptionPane.showConfirmDialog(
                    null,
                    msg.toString(),
                    "Aviso de Reserva Ativa - Suíte " + quartoEmFoco,
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (resp != JOptionPane.YES_OPTION) {
                return false;
            }
            com.motelinteligente.service.AuditoriaService.registrar(
                    "LIBERACAO_QUARTO_RESERVADO", "MEDIA", quartoEmFoco, null, 0.0,
                    "Suíte " + quartoEmFoco + " alterada para '" + acao + "' mesmo com reserva ativa."
                    + (resumoReserva != null ? " (" + resumoReserva.replace("\n", " | ") + ")" : ""));
        }
        return true;
    }

    public void colocarLivre(int quartoEmFoco) {
        if (quartoEmFoco != 0 && validarSemLocacaoAtiva(quartoEmFoco, "livre")
                && confirmarSeQuartoReservado(quartoEmFoco, "livre")) {
            mudaStatusNaCache(quartoEmFoco, "livre", null);
            view.atualizarTelaInstantaneo();
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    fquartos quarto = new fquartos();
                    String status = quarto.getStatus(quartoEmFoco);
                    quarto.setStatus(quartoEmFoco, "livre");
                    quarto.alteraRegistro(quartoEmFoco, status);
                    return null;
                }
            }.execute();
        }
    }

    public void colocarManutencao(int quartoEmFoco) {
        if (quartoEmFoco != 0 && validarSemLocacaoAtiva(quartoEmFoco, "manutenção")
                && confirmarSeQuartoReservado(quartoEmFoco, "manutenção")) {
            mudaStatusNaCache(quartoEmFoco, "manutencao", null);
            view.atualizarTelaInstantaneo();
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    fquartos quarto = new fquartos();
                    String statusAntes = quarto.getStatus(quartoEmFoco);
                    quarto.setStatus(quartoEmFoco, "manutencao");
                    if (!"livre".equals(statusAntes)) {
                        quarto.alteraRegistro(quartoEmFoco, statusAntes);
                    }
                    quarto.adicionaRegistro(quartoEmFoco, "manutencao");
                    com.motelinteligente.service.AuditoriaService.registrar(
                            "QUARTO_MANUTENCAO", "MEDIA", quartoEmFoco, null, 0.0,
                            "Suíte " + quartoEmFoco + " colocada em MANUTENÇÃO (luzes ligadas sem locação).");
                    return null;
                }
            }.execute();
        }
    }

    public void colocarReserva(int quartoEmFoco) {
        if (quartoEmFoco != 0 && validarSemLocacaoAtiva(quartoEmFoco, "reservado")) {
            mudaStatusNaCache(quartoEmFoco, "reservado", null);
            view.atualizarTelaInstantaneo();
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    fquartos quarto = new fquartos();
                    String statusAntes = quarto.getStatus(quartoEmFoco);
                    quarto.setStatus(quartoEmFoco, "reservado");
                    if (!"livre".equals(statusAntes)) {
                        quarto.alteraRegistro(quartoEmFoco, statusAntes);
                    }
                    quarto.adicionaRegistro(quartoEmFoco, "reservado");
                    return null;
                }
            }.execute();
        }
    }

    public void mudarParaPernoite(int quartoEmFoco) {
        if (quartoEmFoco != 0) {
            alteraOcupadoCache(quartoEmFoco, "ocupado-pernoite");
            view.atualizarTelaInstantaneo();
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    new fquartos().alteraOcupado(quartoEmFoco, "ocupado-pernoite");
                    return null;
                }

                @Override
                protected void done() {
                    if (view.getQuartoEmFoco() == quartoEmFoco) {
                        view.focoQuarto();
                    }
                }
            }.execute();
        }
    }

    public void mudarParaPeriodo(int quartoEmFoco) {
        if (quartoEmFoco != 0) {
            alteraOcupadoCache(quartoEmFoco, "ocupado-periodo");
            view.atualizarTelaInstantaneo();
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    new fquartos().alteraOcupado(quartoEmFoco, "ocupado-periodo");
                    return null;
                }

                @Override
                protected void done() {
                    if (view.getQuartoEmFoco() == quartoEmFoco) {
                        view.focoQuarto();
                    }
                }
            }.execute();
        }
    }

    public Map<String, Object> calcularResumoFinanceiro(int quartoEmFoco, String horarioQuarto, int numPessoas) {
        Map<String, Object> resumo = new java.util.HashMap<>();
        CacheDados cache = CacheDados.getInstancia();
        DadosOcupados ocupado = cache.getCacheOcupado().get(quartoEmFoco);
        CarregaQuarto quartoCache = cache.getCacheQuarto().get(quartoEmFoco);

        if (ocupado == null || quartoCache == null)
            return resumo;

        fquartos dao = new fquartos();
        String status = quartoCache.getStatusQuarto();

        // Calcula o tempo total passado desde o início da locação
        String diferenca = calculaData(horarioQuarto);
        String[] partesDif = diferenca.split(":");
        int totalMinutosPassados = (Integer.parseInt(partesDif[0]) * 60) + Integer.parseInt(partesDif[1]);

        float valorAdicionalPessoa = calculaAdicionalPessoa(numPessoas);
        float valorBase = 0;
        float valorExcedente = 0;

        // Verifica se existe Diária / Pacote Fixo aprovado ou pendente para esta locação
        int idLocPacote = ocupado.getIdLoca();
        if (idLocPacote <= 0) {
            idLocPacote = dao.getIdLocacao(quartoEmFoco);
        }
        com.motelinteligente.service.PacoteFixoService.PacoteInfo pacoteInfo =
                com.motelinteligente.service.PacoteFixoService.buscarPorLocacao(idLocPacote);
        if (pacoteInfo != null && pacoteInfo.isAprovado()) {
            float valorTotalPacote = pacoteInfo.valorFixo + valorAdicionalPessoa;
            float excPacote = com.motelinteligente.service.PacoteFixoService.calcularExcedenteAposLimite(
                    pacoteInfo.limiteSaida, ocupado.getValorAdicional());
            String limStr = pacoteInfo.limiteSaida != null
                    ? " • até " + new java.text.SimpleDateFormat("dd/MM HH:mm").format(pacoteInfo.limiteSaida)
                    : " • Pacote";
            resumo.put("valorBase", pacoteInfo.valorFixo);
            resumo.put("valorTotalQuarto", valorTotalPacote);
            resumo.put("valorExcedente", excPacote);
            resumo.put("entradaFormatada", formatarData(horarioQuarto) + limStr);
            return resumo;
        }

        List<PeriodoQuarto> periodos = dao.getPeriodos(quartoEmFoco);

        if (periodos != null && !periodos.isEmpty()) {
            PeriodoQuarto periodoEncontrado = null;

            // 1. Tenta localizar pelo período gravado na locação (Totem)
            int idLocacao = ocupado.getIdLoca();
            String periodoGravado = dao.getPeriodoLocado(idLocacao);
            if (periodoGravado != null && !periodoGravado.isEmpty()) {
                for (PeriodoQuarto p : periodos) {
                    if (p.getDescricao().equalsIgnoreCase(periodoGravado)) {
                        boolean statusEhPernoite = status.contains("pernoite");
                        if (statusEhPernoite != p.isPernoite()) continue;
                        periodoEncontrado = p;
                        break;
                    }
                }
            }

            // 2. Se não achou pelo período gravado, usa upgrade automático por tempo
            if (periodoEncontrado == null) {
                if (status.contains("pernoite")) {
                    for (PeriodoQuarto p : periodos) {
                        if (p.isPernoite()) { periodoEncontrado = p; break; }
                    }
                } else {
                    for (PeriodoQuarto p : periodos) {
                        if (!p.isPernoite() && totalMinutosPassados <= p.getTempoMinutos() + 10) {
                            periodoEncontrado = p;
                            break;
                        }
                    }
                }
            }

            // 3. Fallback: pega o maior período não-pernoite
            if (periodoEncontrado == null) {
                for (int i = periodos.size() - 1; i >= 0; i--) {
                    if (!periodos.get(i).isPernoite()) { periodoEncontrado = periodos.get(i); break; }
                }
            }

            // 4. Ultimo fallback: primeiro da lista
            if (periodoEncontrado == null) periodoEncontrado = periodos.get(0);

            String tipoQ = quartoCache.getTipoQuarto();
            if (tipoQ == null || tipoQ.trim().isEmpty()) {
                tipoQ = dao.getTipo(quartoEmFoco);
            }
            com.motelinteligente.service.TarifaEspecialService.ResultadoTarifa resTar =
                    com.motelinteligente.service.TarifaEspecialService.getInstance().aplicarTarifa(
                            quartoEmFoco, horarioQuarto, tipoQ, periodoEncontrado.getDescricao(), periodoEncontrado.getValor());
            valorBase = resTar.valorFinal;
            if (resTar.aplicada) {
                resumo.put("tarifaEspecial", resTar.nomeTarifa);
            }

            // Calcula horas adicionais se passou do tempo do período
            if (totalMinutosPassados > periodoEncontrado.getTempoMinutos() + 10) {
                int add = 0;
                int totalPeriodo = periodoEncontrado.getTempoMinutos() + 10;
                while (totalMinutosPassados > totalPeriodo) {
                    totalPeriodo += 60;
                    add++;
                }
                valorExcedente = (float) add * ocupado.getValorAdicional();
            }
        } else {
            // Sem períodos configurados, usa o valor do cache
            String tipoQ = quartoCache.getTipoQuarto();
            if (tipoQ == null || tipoQ.trim().isEmpty()) {
                tipoQ = dao.getTipo(quartoEmFoco);
            }
            String perFallback = status.contains("pernoite") ? "Pernoite" : "Período";
            com.motelinteligente.service.TarifaEspecialService.ResultadoTarifa resTar =
                    com.motelinteligente.service.TarifaEspecialService.getInstance().aplicarTarifa(
                            quartoEmFoco, horarioQuarto, tipoQ, perFallback, ocupado.getValorPeriodo());
            valorBase = resTar.valorFinal;
            if (resTar.aplicada) {
                resumo.put("tarifaEspecial", resTar.nomeTarifa);
            }
        }

        float valorTotalQuarto = valorBase + valorAdicionalPessoa;

        resumo.put("valorBase", valorBase);
        resumo.put("valorTotalQuarto", valorTotalQuarto);
        resumo.put("valorExcedente", valorExcedente);
        resumo.put("entradaFormatada", formatarData(horarioQuarto));

        return resumo;
    }

    public List<Map<String, Object>> getProdutosConsumidos(int idLocacao) {
        List<Map<String, Object>> produtos = new ArrayList<>();
        try (Connection link = new fazconexao().conectar()) {
            String sql = "SELECT idproduto, quantidade FROM prevendidos WHERE idlocacao = ?";
            try (PreparedStatement stmt = link.prepareStatement(sql)) {
                stmt.setInt(1, idLocacao);
                try (ResultSet rs = stmt.executeQuery()) {
                    fprodutos produtoDao = new fprodutos();
                    while (rs.next()) {
                        Map<String, Object> item = new java.util.HashMap<>();
                        int id = rs.getInt("idproduto");
                        int qtd = rs.getInt("quantidade");
                        float valor = produtoDao.getValorProduto(id);

                        item.put("quantidade", qtd);
                        item.put("descricao", produtoDao.getDescicao(String.valueOf(id)));
                        item.put("valorUnitario", valor);
                        item.put("valorTotal", valor * qtd);
                        produtos.add(item);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao buscar produtos consumidos para locacao {}", idLocacao, e);
        }
        return produtos;
    }

    public List<vfuncionario> buscarFuncionarios() {
        return new ffuncionario().mostrar();
    }

    public boolean salvarVendaAvulsa(int idProduto, String descricao, int quantidade, float valorUnd,
            float valorTotal, String tipo, String formaPgto) {
        configGlobal config = configGlobal.getInstance();
        int idCaixa = config.getCaixa();
        if (idCaixa == 0) {
            JOptionPane.showMessageDialog(null, "Não há caixa aberto. Abra um caixa antes de lançar a venda avulsa.", "Caixa fechado", JOptionPane.WARNING_MESSAGE);
            return false;
        }

        boolean ok = new fcaixa().salvarVendaAvulsa(idCaixa, idProduto, descricao, quantidade, valorUnd, valorTotal, tipo, formaPgto);
        if (ok && idProduto > 0 && quantidade > 0 && !"adiantamento".equalsIgnoreCase(tipo)) {
            new fprodutos().diminuiEstoque(idProduto, quantidade);
        }
        if (!ok) {
            JOptionPane.showMessageDialog(null, "Erro ao salvar venda avulsa no caixa.", "Erro", JOptionPane.ERROR_MESSAGE);
        }
        return ok;
    }

    public void removerAlarme(int idAlarme) {
        new FAlarmes().removeAlarmFromDatabase(idAlarme);
    }

    public void marcarPedidoVisto(int idPedido) {
        new fpedidos().marcarComoVisto(idPedido);
    }
}
