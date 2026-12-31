package com.motelinteligente.dados;

import com.motelinteligente.arduino.ConectaArduino;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Date;

// Adaptado para MQTT
public class VerificaComandosRemotos extends Thread implements MqttCallback {

    private static final Logger logger = LoggerFactory.getLogger(VerificaComandosRemotos.class);

    // ===================================================================================
    // CONFIGURAÇÃO MQTT - CARREGADA DE ARQUIVO EXTERNO (application.properties)
    // ===================================================================================
    private static final String BROKER_URL = CarregarVariaveis.getMqttUrl();
    // ===================================================================================

    private MqttClient mqttClient;
    private final String filial = CarregarVariaveis.getFilial();
    private final String TOPIC_COMANDOS = "motel/" + filial + "/comandos";

    // Cliente HTTP legado apenas para confirmar execução no banco de dados
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final String baseUrl = "https://www.motelinteligente.com";

    private boolean executando = true;

    @Override
    public void run() {
        logger.info("Iniciando serviço MQTT de comandos remotos (Filial " + filial + ")");
        logger.info("Tópico de escuta: " + TOPIC_COMANDOS);

        conectarMqtt();

        int falhasConsecutivas = 0;

        // Loop de verificação de conexão (Watchdog)
        while (executando) {
            try {
                if (mqttClient == null || !mqttClient.isConnected()) {
                    logger.warn("Monitor: MQTT desconectado. Tentando reconectar... (Tentativa "
                            + (falhasConsecutivas + 1) + ")");
                    conectarMqtt();

                    if (mqttClient == null || !mqttClient.isConnected()) {
                        falhasConsecutivas++;

                        if (falhasConsecutivas >= 3) {
                            boolean temInternet = NetworkUtils.checkInternetConnection();
                            if (temInternet) {
                                logger.error(
                                        "ALERTA CRÍTICO: Internet disponível mas falha ao conectar no MQTT (tcp://145.223.30.211:1883). Verifique firewall ou se o broker está offline.");
                            } else {
                                logger.warn("Sem conexão com a internet. Aguardando restabelecimento...");
                            }
                            // Backoff: espera mais tempo se estiver falhando muito
                            Thread.sleep(15000);
                        }
                    } else {
                        falhasConsecutivas = 0;
                        logger.info("MQTT Reconectado com sucesso!");
                    }
                } else {
                    falhasConsecutivas = 0;
                }
                Thread.sleep(5000); // Verifica a cada 5 segundos
            } catch (InterruptedException e) {
                executando = false;
            } catch (Exception e) {
                logger.error("Erro no loop de monitoramento MQTT", e);
            }
        }
    }

    // Gera um ID único na inicialização da classe para manter consistência nas
    // reconexões
    private final String clientId = "MotelClient_" + filial + "_" + System.currentTimeMillis();

    private void conectarMqtt() {
        try {
            if (mqttClient != null && mqttClient.isConnected())
                return;

            // Se o objeto existe mas não está conectado, tente fechar para limpar recursos
            if (mqttClient != null) {
                try {
                    mqttClient.close();
                } catch (Exception e) {
                    // Ignora erro ao fechar
                }
            }

            // Persistencia em memória (não salva mensagens em disco se crashar, ok para
            // esse uso)
            mqttClient = new MqttClient(BROKER_URL, clientId, new MemoryPersistence());
            mqttClient.setCallback(this);

            MqttConnectOptions connOpts = new MqttConnectOptions();
            connOpts.setCleanSession(false); // Retém a sessão se cair brevemente
            connOpts.setAutomaticReconnect(false); // Desativa reconexão automática da lib para não conflitar com nosso
                                                   // loop manual
            connOpts.setConnectionTimeout(10);
            connOpts.setKeepAliveInterval(60);
            // connOpts.setUserName("admin"); // TODO: Descomente e ajuste se configurar
            // usuario/senha no Mosquitto
            // connOpts.setPassword("senha".toCharArray());

            logger.info("Conectando ao broker MQTT: " + BROKER_URL + " ...");
            mqttClient.connect(connOpts);
            logger.info("Conectado! Inscrevendo no tópico: " + TOPIC_COMANDOS);

            // QoS 1: Garante que a mensagem chegue pelo menos uma vez
            mqttClient.subscribe(TOPIC_COMANDOS, 1);

        } catch (MqttException me) {
            logger.warn("Falha na conexão MQTT (tentando novamente em breve): " + me.getMessage() + " (código "
                    + me.getReasonCode() + ")");
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        logger.warn("Conexão MQTT perdida! Causa: " + (cause != null ? cause.getMessage() : "Desconhecida"));
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) throws Exception {
        String payload = new String(message.getPayload());
        logger.info(">>> MENSAGEM MQTT RECEBIDA: " + payload);

        try {
            // Espera JSON no formato: { "id": 123, "comando": "abrir entrada" }
            // Se enviar só a string "abrir entrada", vai dar erro no JSON, então tratamos
            // os dois casos
            String comando;
            int idComando = -1;

            if (payload.trim().startsWith("{")) {
                JSONObject json = new JSONObject(payload);
                idComando = json.optInt("id", -1);
                comando = json.getString("comando");
            } else {
                // Suporte para envio simples de texto (ex: teste manual via terminal)
                comando = payload;
            }

            processarComando(comando);

            // Se veio com ID, confirmamos no servidor PHP que foi feito
            if (idComando != -1) {
                confirmarExecucaoHttp(idComando);
            }

        } catch (Exception e) {
            logger.error("Erro ao processar mensagem MQTT: " + payload, e);
        }
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        // Não utilizamos envio por aqui, apenas recebimento
    }

    private void confirmarExecucaoHttp(int idComando) {
        try {
            String confirmaUrl = baseUrl + "/confirma_comando.php?filial=" + filial + "&id=" + idComando;
            HttpRequest confirma = HttpRequest.newBuilder()
                    .uri(URI.create(confirmaUrl))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .build();
            httpClient.send(confirma, HttpResponse.BodyHandlers.discarding());
            logger.info("Comando " + idComando + " confirmado via HTTP com sucesso.");
        } catch (Exception e) {
            logger.error("Erro ao confirmar comando " + idComando + " via HTTP", e);
        }
    }

    private void processarComando(String comando) {
        try {
            comando = comando.trim();
            if (comando.equalsIgnoreCase("atualizar_sistema")) {
                logger.info("[MQTT] Comando remoto recebido: atualizar_sistema");
                TelaSistemaModerno.executarAtualizacaoRemotaSilenciosa();
                return;
            } else if (comando.equalsIgnoreCase("sincronizar_backup")) {
                logger.info("[MQTT] Comando remoto recebido: sincronizar_backup");
                CheckSincronia sync = CheckSincronia.getInstance();
                if (sync != null) {
                    sync.solicitarSincroniaImediata();
                }
                com.motelinteligente.service.TelemetriaService.getInstance().enviarHeartbeatAgora();
                return;
            } else if (comando.equalsIgnoreCase("revalidar_licenca")) {
                logger.info("[MQTT] Comando remoto recebido: revalidar_licenca");
                new Thread(() -> {
                    com.motelinteligente.service.LicencaService.getInstance().verificarLicenca(true);
                    com.motelinteligente.service.TelemetriaService.getInstance().enviarHeartbeatAgora();
                }, "RevalidaLicencaMqtt").start();
                return;
            } else if (comando.startsWith("lancar_despesa ")) {
                String jsonStr = comando.substring("lancar_despesa ".length());
                org.json.JSONObject json = new org.json.JSONObject(jsonStr);
                int idCaixa = json.optInt("idcaixa", 0);
                String descricao = json.getString("descricao");
                String categoria = json.getString("categoria");
                float valor = (float) json.getDouble("valor");
                String formapagamento = json.getString("formapagamento");
                String status = json.optString("status", "pago");
                String horario = json.optString("horario", null);
                if ("null".equals(horario)) horario = null;
                
                new fcaixa().salvarDespesa(idCaixa, descricao, categoria, valor, formapagamento, status, horario);
                logger.info("Despesa lancada via MQTT: " + descricao + " | R$ " + valor + " | Data: " + horario);
                return;
            } else if (comando.startsWith("editar_despesa ")) {
                String jsonStr = comando.substring("editar_despesa ".length());
                org.json.JSONObject json = new org.json.JSONObject(jsonStr);
                int id = json.getInt("id");
                int idCaixa = json.optInt("idcaixa", 0);
                if (idCaixa == 0) {
                    try (java.sql.Connection link = new fazconexao().conectar();
                         java.sql.PreparedStatement ps = link.prepareStatement("SELECT idcaixa FROM despesas WHERE id = ?")) {
                        ps.setInt(1, id);
                        try (java.sql.ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                int val = rs.getInt("idcaixa");
                                if (!rs.wasNull()) {
                                    idCaixa = val;
                                }
                            }
                        }
                    } catch (Exception ex) {
                        logger.error("Erro ao buscar idcaixa existente da despesa " + id, ex);
                    }
                }
                String descricao = json.getString("descricao");
                String categoria = json.getString("categoria");
                float valor = (float) json.getDouble("valor");
                String formapagamento = json.getString("formapagamento");
                String status = json.optString("status", "pago");
                String horario = json.optString("horario", null);
                if ("null".equals(horario)) horario = null;
                
                new fcaixa().editarDespesa(id, idCaixa, descricao, categoria, valor, formapagamento, status, horario);
                logger.info("Despesa editada via MQTT, ID: " + id + " | Data: " + horario);
                return;
            } else if (comando.startsWith("excluir_despesa ")) {
                String jsonStr = comando.substring("excluir_despesa ".length());
                org.json.JSONObject json = new org.json.JSONObject(jsonStr);
                int id = json.getInt("id");
                
                new fcaixa().excluirDespesa(id);
                logger.info("Despesa excluida via MQTT, ID: " + id);
                return;
            } else if (comando.startsWith("aprovar_pacote ")) {
                String jsonStr = comando.substring("aprovar_pacote ".length());
                org.json.JSONObject json = new org.json.JSONObject(jsonStr);
                int idLoc = json.getInt("idlocacao");
                Float valor = json.has("valor") && !json.isNull("valor") ? (float) json.getDouble("valor") : null;
                Integer diarias = json.has("diarias") && !json.isNull("diarias") ? json.getInt("diarias") : null;
                String aprovador = json.optString("aprovador", "admin");
                com.motelinteligente.service.PacoteFixoService.aprovarRemotamente(idLoc, valor, diarias, aprovador);
                return;
            } else if (comando.startsWith("recusar_pacote ")) {
                String jsonStr = comando.substring("recusar_pacote ".length());
                org.json.JSONObject json = new org.json.JSONObject(jsonStr);
                int idLoc = json.getInt("idlocacao");
                String aprovador = json.optString("aprovador", "admin");
                com.motelinteligente.service.PacoteFixoService.recusarRemotamente(idLoc, aprovador);
                return;
            }

            String[] partes = comando.split(" ");
            if (partes.length < 2) {
                logger.warn("Formato invalido do comando: " + comando);
                return;
            }

            String acao = partes[0];
            String numero = partes[1];

            if (acao.equals("abrir")) {
                switch (numero) {
                    case "entrada" ->
                        new ConectaArduino(888);
                    case "saida" ->
                        new ConectaArduino(999);
                    default -> {
                        int numQ = Integer.parseInt(numero);
                        CarregaQuarto qCache = CacheDados.getInstancia().getCacheQuarto().get(numQ);
                        if (qCache != null) {
                            String st = qCache.getStatusQuarto() != null ? qCache.getStatusQuarto().toLowerCase() : "";
                            if ("livre".equals(st) || "manutencao".equals(st)) {
                                String stLabel = "manutencao".equals(st) ? "MANUTENÇÃO" : "LIVRE";
                                com.motelinteligente.service.AuditoriaService.registrar(
                                        "PORTAO_MANUAL_SEM_LOCACAO", "ALTA", numQ, null, 0.0,
                                        "Portão da Suíte " + numQ + " acionado remotamente (Site/MQTT) enquanto estava em " + stLabel + ".");
                            } else if ("limpeza".equals(st)) {
                                com.motelinteligente.service.AuditoriaService.registrar(
                                        "PORTAO_MANUAL_LIMPEZA", "MEDIA", numQ, null, 0.0,
                                        "Portão da Suíte " + numQ + " acionado remotamente (Site/MQTT) enquanto estava em LIMPEZA.");
                            }
                        }
                        new ConectaArduino(numQ);
                    }
                }
            } else {
                int quartoEmFoco = Integer.parseInt(numero);
                if (acao.equals("locar")) {
                    CacheDados cache = CacheDados.getInstancia();
                    // Proteção null check
                    if (cache.getCacheQuarto().get(quartoEmFoco) == null) {
                        logger.error("Quarto " + quartoEmFoco + " não encontrado no cache!");
                        return;
                    }
                    String statusAtual = cache.getCacheQuarto().get(quartoEmFoco).getStatusQuarto();

                    if (statusAtual.equals("livre")) {
                        String periodo = (partes.length > 2) ? partes[2].replace("-", " ") : null;
                        float desconto = (partes.length > 3) ? Float.parseFloat(partes[3]) : 0;
                        
                        // Define se o status final será periodo ou pernoite
                        String statusALocar = (periodo != null && periodo.toLowerCase().contains("pernoite")) 
                                              ? "ocupado-pernoite" : "ocupado-periodo";

                        fquartos dao = new fquartos();
                        
                        if (dao.registraLocacao(quartoEmFoco, periodo)) {
                            mudaStatusNaCache(quartoEmFoco, statusALocar);
                            if (!dao.setStatus(quartoEmFoco, statusALocar)) {
                                JOptionPane.showMessageDialog(null, "Falha ao iniciar locação no banco!");
                            } else {
                                if (desconto > 0) {
                                    int idLocacao = dao.getIdLocacao(quartoEmFoco);
                                    int idCaixa = configGlobal.getInstance().getCaixa();
                                    dao.salvaAntecipado(idLocacao, "desconto", desconto, idCaixa);
                                }

                                configGlobal config = configGlobal.getInstance();
                                config.setMudanca(true);
                                new Thread(() -> {
                                    try {
                                        Thread.sleep(500);
                                        if (!CacheDados.getInstancia().isPortaoManual(quartoEmFoco)) { new ConectaArduino(quartoEmFoco); Thread.sleep(800); }
                                        Thread.sleep(800);
                                    } catch (InterruptedException ex) {
                                        ex.printStackTrace();
                                    }
                                    try {
                                        Thread.sleep(500);
                                        new ConectaArduino(888);
                                        Thread.sleep(800);
                                    } catch (InterruptedException ex) {
                                        ex.printStackTrace();
                                    }
                                    
                                }).start();
                            }
                        } else {
                            logger.error("Erro ao tentar locar - comando remoto - return false ");
                            JOptionPane.showMessageDialog(null, "Falha ao iniciar locação remota no Quarto " + quartoEmFoco + "! Verifique se existe locação aberta pendente.");
                        }
                    } else if (statusAtual != null && statusAtual.startsWith("ocupado")) {
                        logger.info("Comando de locação duplicado ou quarto já ocupado: {} (Status: {}). Ignorando.", quartoEmFoco, statusAtual);
                    } else {
                        //JOptionPane.showMessageDialog(null, "Tentando alugar quarto não disponível");
                        logger.error("Tentando alugar quarto não disponível. Quarto: {}, Status atual: {}", quartoEmFoco, statusAtual);
                    }
                } else if (acao.equals("reservar")) {
                    if (new fquartos().getIdLocacao(quartoEmFoco) > 0) {
                        logger.warn("[MQTT] Bloqueado 'reservar' no Quarto {}: existe locação ativa.", quartoEmFoco);
                        return;
                    }
                    mudaStatusNaCache(quartoEmFoco, "reservado");
                    configGlobal config = configGlobal.getInstance();
                    config.setMudanca(true);

                    SwingWorker<Void, Void> worker = new SwingWorker<>() {
                        @Override
                        protected Void doInBackground() throws Exception {
                            fquartos quarto = new fquartos();
                            String statusAntes = quarto.getStatus(quartoEmFoco);
                            quarto.setStatus(quartoEmFoco, "reservado");
                            if (!(statusAntes.equals("livre"))) {
                                quarto.alteraRegistro(quartoEmFoco, statusAntes);
                            }
                            quarto.adicionaRegistro(quartoEmFoco, "reservado");
                            return null;
                        }
                    };
                    worker.execute();
                } else if (acao.equals("manutencao")) {
                    if (quartoEmFoco != 0) {
                        if (new fquartos().getIdLocacao(quartoEmFoco) > 0) {
                            logger.warn("[MQTT] Bloqueado 'manutencao' no Quarto {}: existe locação ativa.", quartoEmFoco);
                            return;
                        }
                        mudaStatusNaCache(quartoEmFoco, "manutencao");
                        configGlobal config = configGlobal.getInstance();
                        config.setMudanca(true);
                        com.motelinteligente.service.AuditoriaService.registrar(
                                "QUARTO_MANUTENCAO", "MEDIA", quartoEmFoco, null, 0.0,
                                "Suíte " + quartoEmFoco + " colocada em MANUTENÇÃO remotamente (Site/MQTT).");

                        SwingWorker<Void, Void> worker = new SwingWorker<Void, Void>() {
                            @Override
                            protected Void doInBackground() throws Exception {
                                fquartos quarto = new fquartos();
                                String statusAntes = quarto.getStatus(quartoEmFoco);
                                quarto.setStatus(quartoEmFoco, "manutencao");
                                if (!(statusAntes.equals("livre"))) {
                                    quarto.alteraRegistro(quartoEmFoco, statusAntes);
                                }
                                quarto.adicionaRegistro(quartoEmFoco, "manutencao");
                                return null;
                            }
                        };
                        worker.execute();
                    }
                } else if (acao.equals("disponibilizar")) {
                    if (quartoEmFoco != 0) {
                        if (new fquartos().getIdLocacao(quartoEmFoco) > 0) {
                            logger.warn("[MQTT] Bloqueado 'disponibilizar' no Quarto {}: existe locação ativa.", quartoEmFoco);
                            return;
                        }
                        mudaStatusNaCache(quartoEmFoco, "livre");
                        configGlobal config = configGlobal.getInstance();
                        config.setMudanca(true);

                        SwingWorker<Void, Void> worker = new SwingWorker<Void, Void>() {
                            @Override
                            protected Void doInBackground() throws Exception {
                                fquartos quarto = new fquartos();
                                String statusAntes = quarto.getStatus(quartoEmFoco);
                                quarto.setStatus(quartoEmFoco, "livre");
                                if (!(statusAntes.equals("livre"))) {
                                    quarto.alteraRegistro(quartoEmFoco, statusAntes);
                                }
                                return null;
                            }
                        };
                        worker.execute();
                    }
                } else if (acao.equals("encerrar") || acao.equals("checkout")) {
                    int idLoc = Integer.parseInt(numero);
                    int quarto = -1;
                    try (Connection conn = new fazconexao().conectar()) {
                        try (PreparedStatement st = conn.prepareStatement("SELECT numquarto FROM registralocado WHERE idlocacao = ?")) {
                            st.setInt(1, idLoc);
                            try (ResultSet rs = st.executeQuery()) {
                                if (rs.next()) {
                                    quarto = rs.getInt("numquarto");
                                }
                            }
                        }
                    } catch (Exception e) {
                        logger.error("Erro ao buscar quarto para encerramento remoto", e);
                    }

                    if (quarto == -1) {
                        for (java.util.Map.Entry<Integer, com.motelinteligente.dados.DadosOcupados> entry : CacheDados.getInstancia().getCacheOcupado().entrySet()) {
                            if (entry.getValue().getIdLoca() == idLoc) {
                                quarto = entry.getKey();
                                break;
                            }
                        }
                    }

                    if (quarto != -1) {
                        mudaStatusNaCache(quarto, "limpeza");
                        CacheDados.getInstancia().getCacheOcupado().remove(quarto);
                        configGlobal.getInstance().setMudanca(true);
                        
                        // Executar ações de hardware e som
                        new playSound().playSound("som/agradecemosPreferencia.wav");
                        new ConectaArduino(999);

                        // Fecha/despeja a tela local se estiver aberta para esta locacao
                        for (java.awt.Frame frame : java.awt.Frame.getFrames()) {
                            if (frame instanceof com.motelinteligente.telas.EncerraQuarto && frame.isVisible()) {
                                com.motelinteligente.telas.EncerraQuarto eq = (com.motelinteligente.telas.EncerraQuarto) frame;
                                if (eq.getIdLocacao() == idLoc) {
                                    eq.setSalvouLocacao(true);
                                    SwingUtilities.invokeLater(() -> eq.dispose());
                                    break;
                                }
                            }
                        }
                        
                        // Trata impressao opcional
                        boolean imprimir = (partes.length > 2 && partes[2].equalsIgnoreCase("imprimir"));
                        if (imprimir) {
                            ImpressoraService.imprimirExtratoLocacaoPorId(idLoc);
                        }
                    }
                } else if (acao.equals("imprimir_previa") || acao.equals("previa")) {
                    int idLoc = Integer.parseInt(numero);
                    // Procura a tela de encerramento aberta para esse idLocacao e chama o método
                    // idêntico ao botão "Extrato" — assim tudo (horaSaida, produtos, etc.) sai correto
                    boolean impressoPelaTela = false;
                    for (java.awt.Frame frame : java.awt.Frame.getFrames()) {
                        if (frame instanceof com.motelinteligente.telas.EncerraQuarto && frame.isVisible()) {
                            com.motelinteligente.telas.EncerraQuarto eq =
                                (com.motelinteligente.telas.EncerraQuarto) frame;
                            if (eq.getIdLocacao() == idLoc) {
                                SwingUtilities.invokeLater(() -> {
                                    eq.recarregarDadosDaLocacao();
                                    eq.imprimirExtratoPelaTela();
                                });
                                impressoPelaTela = true;
                                break;
                            }
                        }
                    }
                    // Fallback: se a tela não estiver aberta, lê do banco
                    if (!impressoPelaTela) {
                        ImpressoraService.imprimirExtratoLocacaoPorId(idLoc);
                    }
                } else if (acao.equals("abrir_checkout")) {
                    try {
                        int numQuarto = Integer.parseInt(numero);
                        com.motelinteligente.telas.TelaPrincipal principal = null;
                        for (java.awt.Frame frame : java.awt.Frame.getFrames()) {
                            if (frame instanceof com.motelinteligente.telas.TelaPrincipal && frame.isVisible()) {
                                principal = (com.motelinteligente.telas.TelaPrincipal) frame;
                                break;
                            }
                        }
                        if (principal != null) {
                            final com.motelinteligente.telas.TelaPrincipal fPrincipal = principal;
                            SwingUtilities.invokeLater(() -> {
                                fPrincipal.abrirEncerraQuarto(numQuarto, true);
                            });
                        }
                    } catch (Exception ex) {
                        logger.error("Erro ao abrir checkout remoto: ", ex);
                    }
                } else if (acao.equals("atualizar_produtos")) {
                    try {
                        int idLoc = Integer.parseInt(numero);
                        for (java.awt.Frame frame : java.awt.Frame.getFrames()) {
                            if (frame instanceof com.motelinteligente.telas.EncerraQuarto && frame.isVisible()) {
                                com.motelinteligente.telas.EncerraQuarto eq = (com.motelinteligente.telas.EncerraQuarto) frame;
                                if (eq.getIdLocacao() == idLoc) {
                                    eq.sincronizarProdutosRemotamente();
                                }
                            }
                        }
                    } catch (Exception ex) {
                        logger.error("Erro ao atualizar produtos remotamente: ", ex);
                    }
                } else if (acao.equals("ping_checkout")) {
                    try {
                        int numQuarto = Integer.parseInt(numero);
                        try (Connection conn = new fazconexao().conectar()) {
                            try (PreparedStatement ps = conn.prepareStatement("INSERT INTO checkout_session_ping (numeroquarto, ultima_atividade) VALUES (?, NOW()) ON DUPLICATE KEY UPDATE ultima_atividade = NOW()")) {
                                ps.setInt(1, numQuarto);
                                ps.executeUpdate();
                            }
                        }
                        logger.info("Ping remoto recebido via MQTT para o quarto {}. Tabela local atualizada.", numQuarto);
                    } catch (Exception ex) {
                        logger.error("Erro ao atualizar ping do checkout remoto no banco local: ", ex);
                    }
                } else if (acao.equals("reproduzir")) {
                    new playSound().playSound("som/mensagem conferencia.wav");
                }
            }
        } catch (Exception e) {
            logger.error("Erro ao processar comando remoto: " + comando, e);
        }
    }

    private boolean mudaStatusNaCache(int quartoMudar, String statusColocar) {
        CacheDados dados = CacheDados.getInstancia();

        // 🛑 Sincroniza o bloco de código que acessa a cache 🛑
        synchronized (dados.getCacheQuarto()) {
            CarregaQuarto quarto = dados.getCacheQuarto().get(quartoMudar);

            // Mantemos a verificação de nulidade (segurança)
            if (quarto == null) {
                logger.error(
                        "Tentativa de mudar status do Quarto {} para {} falhou: Quarto não encontrado na Cache (Race Condition?).",
                        quartoMudar, statusColocar);
                return false;
            }

            Date dataAtual = new Date();
            Timestamp timestamp = new Timestamp(dataAtual.getTime());
            quarto.setStatusQuarto(statusColocar);
            quarto.setHoraStatus(String.valueOf(timestamp));
            dados.getCacheQuarto().put(quartoMudar, quarto);

            if (statusColocar.equals("limpeza")) {
                dados.getCacheOcupado().remove(quartoMudar);
            }
        }
        return true;
    }

    public void parar() {
        executando = false;
        try {
            if (mqttClient != null && mqttClient.isConnected()) {
                mqttClient.disconnect();
            }
        } catch (MqttException e) {
            logger.error("Erro ao desconectar MQTT", e);
        }
    }
}
