
package com.motelinteligente.arduino;

import com.motelinteligente.dados.CacheDados;
import com.motelinteligente.dados.configGlobal;
import com.motelinteligente.dados.fazconexao;
import com.motelinteligente.dados.CarregarVariaveis;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ConectaArduino {

    private static final Logger logger = LoggerFactory.getLogger(ConectaArduino.class);
    private static final int MAX_TENTATIVAS = 2;
    private static final int TEMPO_ESPERA_MS = 700;
    private static final int TIMEOUT_RESPOSTA_MS = 1000;

    // Fila única serializada para comandos UDP: evita colisão no ultimoRemotePort do ESP32 da Recepção
    private static final java.util.concurrent.ExecutorService UDP_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "UDP-Automacao-Worker");
                t.setDaemon(true);
                return t;
            });
    // Fila única serializada para comandos de luz via Serial/Arduino: evita travar a UI esperando ACK
    private static final java.util.concurrent.ExecutorService SERIAL_LUZ_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Serial-Luz-Worker");
                t.setDaemon(true);
                return t;
            });
    private static final int UDP_PORTA = 12345;
    private static final int UDP_MAX_TENTATIVAS = 3;
    // Janela anti-duplicidade dos ESP32 é 1500ms:
    // Envios ocorrem em t=0ms, t~560ms e t~1120ms (sempre < 1500ms, com ~380ms de folga,
    // impedindo pulso duplo no portão caso o ACK da 1ª tentativa se perca).
    private static final int UDP_TIMEOUT_RETRY_MS = 500;
    private static final int UDP_TIMEOUT_FINAL_MS = 700;
    private static final int UDP_PAUSA_ENTRE_TENTATIVAS_MS = 60;
    private static volatile java.net.InetAddress ultimoIpEspRecepcao = null;

    public ConectaArduino(int valorPortao) {
        String chamador = "Desconhecido";
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        if (stack.length > 2) {
            chamador = stack[2].getClassName() + "." + stack[2].getMethodName() + "(Linha " + stack[2].getLineNumber() + ")";
        }
        logger.info("[ARDUINO] ConectaArduino instanciado (Abertura de Portão). Valor: {}. Chamador: {} (Thread: {})", 
            valorPortao, chamador, Thread.currentThread().getName());

        if (CacheDados.getInstancia().isPortaoManual(valorPortao)) {
            logger.info("[ARDUINO] Portão do quarto {} está definido como MANUAL. Sinal de abertura ignorado.", valorPortao);
            return;
        }

        configGlobal config = configGlobal.getInstance();
        String tipoPortao = config.getPortoesRF();

        if ("RF".equalsIgnoreCase(tipoPortao)) {
            if (CacheDados.getArduinoPort() == null) {
                logger.error("Erro ao enviar Codigo Portão ao Arduino. Arduino Não Conectado");
                return;
            }

            String[] dadosPortao = obterDadosPortao(valorPortao);
            if (dadosPortao != null) {
                String codigo = dadosPortao[0];
                String bitLength = dadosPortao[1];

                // Sincronizado para evitar colisão na porta Serial
                if (enviarCodigoPortao(codigo, bitLength)) {
                    logger.debug("Código do portão enviado com sucesso: " + codigo);
                } else {
                    logger.error("Falha ao enviar o código do portão: " + codigo);
                    // Não exibe JOptionPane para não travar a thread
                }
            } else {
                logger.warn("Portão " + valorPortao + " não encontrado no banco de dados.");
            }
        } else if ("REDE_LOCAL".equalsIgnoreCase(tipoPortao)) {
            enviarUDP("" + valorPortao);
        } else {
            enviaBotoeira(valorPortao);
        }
    }

    private String[] obterDadosPortao(int valorPortao) {
        String consultaSQL = "SELECT codigo, bitLength FROM portoes WHERE portao = ?";
        String[] dados = null;

        try (Connection link = new fazconexao().conectar();
                PreparedStatement statement = link.prepareStatement(consultaSQL)) {

            statement.setInt(1, valorPortao);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    String codigo = resultSet.getString("codigo");
                    String bitLength = resultSet.getString("bitLength");
                    dados = new String[] { codigo, bitLength };
                }
            }
        } catch (SQLException e) {
            logger.error("Erro ao obter dados do portão: ", e);
        }
        return dados;
    }

    private boolean enviaBotoeira(int cod) {
        synchronized (ConectaArduino.class) {
            boolean sucesso = false;

            for (int tentativa = 0; tentativa < MAX_TENTATIVAS; tentativa++) {
                limparBufferArduino();

                if (enviarParaArduino("OK")) {
                    sucesso = aguardarResposta();
                    if (sucesso) {
                        sucesso = enviarParaArduino("" + cod);
                        logger.debug("Tentativa " + tentativa + " recebeu ok (Botoeira)");
                        break;
                    }
                } else {
                    logger.warn("Falha ao enviar comando inicial 'OK' para o Arduino.");
                }

                try {
                    Thread.sleep(TEMPO_ESPERA_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return sucesso;
        }
    }

    private boolean enviarCodigoPortao(String codigo, String bitLength) {
        synchronized (ConectaArduino.class) {
            boolean sucesso = false;

            for (int tentativa = 0; tentativa < MAX_TENTATIVAS; tentativa++) {
                limparBufferArduino();

                if (enviarParaArduino("OK")) {
                    sucesso = aguardarResposta();
                    if (sucesso) {
                        sucesso = enviarParaArduino(codigo + "-" + bitLength);
                        logger.debug("Tentativa " + tentativa + " recebeu ok (RF)");
                        break;
                    }
                } else {
                    logger.warn("Falha ao enviar comando inicial 'OK' para o Arduino.");
                }

                try {
                    Thread.sleep(TEMPO_ESPERA_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return sucesso;
        }
    }

    private boolean enviarParaArduino(String mensagem) {
        try {
            mensagem += "\n";
            com.fazecast.jSerialComm.SerialPort port = CacheDados.getArduinoPort();
            if (port != null && port.isOpen()) {
                port.writeBytes(mensagem.getBytes(), mensagem.length());
                // logger.debug("Enviado para Arduino: " + mensagem.trim());
                return true;
            }
            logger.warn("[ARDUINO] Porta serial não está aberta ou é nula.");
            return false;
        } catch (Exception e) {
            logger.error("Erro ao enviar dados para o Arduino: ", e);
            return false;
        }
    }

    private boolean aguardarResposta() {
        try {
            long tempoInicio = System.currentTimeMillis();
            String resposta = "";

            while (System.currentTimeMillis() - tempoInicio < TIMEOUT_RESPOSTA_MS) {
                com.fazecast.jSerialComm.SerialPort port = CacheDados.getArduinoPort();
                if (port != null && port.isOpen() && port.bytesAvailable() > 0) {
                    byte[] dadosRecebidos = new byte[port.bytesAvailable()];
                    port.readBytes(dadosRecebidos, dadosRecebidos.length);
                    resposta += new String(dadosRecebidos);
                    String parcial = resposta.trim();
                    //logger.debug("Resposta parcial do Arduino: {}", parcial);

                    // Aceita tanto "OK" quanto respostas como "Arduino pronto." (case-insensitive)
                    String lower = parcial.toLowerCase();
                    if (parcial.equalsIgnoreCase("OK") || lower.contains("pronto") || lower.contains("ok")) {
                        return true;
                    }
                }
                Thread.sleep(100);
            }

            logger.warn("Timeout aguardando resposta do Arduino. Última resposta: {}", resposta.trim());
            return false;

        } catch (Exception e) {
            logger.error("Erro ao aguardar resposta do Arduino: {}", e.getMessage(), e);
            return false;
        }
    }

    private static void limparBufferArduino() {
        try {
            com.fazecast.jSerialComm.SerialPort port = CacheDados.getArduinoPort();
            while (port != null && port.isOpen() && port.bytesAvailable() > 0) {
                byte[] bufferLimpeza = new byte[port.bytesAvailable()];
                port.readBytes(bufferLimpeza, bufferLimpeza.length);
            }
            // System.out.println("Buffer do Arduino limpo.");
        } catch (Exception e) {
            logger.debug("Erro ao limpar buffer do Arduino: {}", e.getMessage());
        }
    }

    private static boolean aguardarRespostaEspecifica(String expectedText, int timeoutMs) {
        try {
            long tempoInicio = System.currentTimeMillis();
            StringBuilder resposta = new StringBuilder();

            while (System.currentTimeMillis() - tempoInicio < timeoutMs) {
                if (CacheDados.getArduinoPort().bytesAvailable() > 0) {
                    byte[] dadosRecebidos = new byte[CacheDados.getArduinoPort().bytesAvailable()];
                    CacheDados.getArduinoPort().readBytes(dadosRecebidos, dadosRecebidos.length);
                    resposta.append(new String(dadosRecebidos));
                    String parcial = resposta.toString().trim();
                    logger.info("Resposta parcial do Arduino (Luz): {}", parcial);

                    if (parcial.toLowerCase().contains(expectedText.toLowerCase())) {
                        return true;
                    }
                }
                Thread.sleep(50);
            }

            logger.warn("Timeout aguardando resposta específica '{}'. Última resposta: {}", expectedText, resposta.toString().trim());
            return false;

        } catch (Exception e) {
            logger.error("Erro ao aguardar resposta específica: {}", e.getMessage(), e);
            return false;
        }
    }

    public static void enviarComandoLuz(int numeroQuarto, boolean ligar) {
        String chamador = "Desconhecido";
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        if (stack.length > 2) {
            chamador = stack[2].getClassName() + "." + stack[2].getMethodName() + "(Linha " + stack[2].getLineNumber() + ")";
        }

        String filial = CarregarVariaveis.getFilial();
        boolean ocultarLogLuz = filial != null && (
            filial.equalsIgnoreCase("xanxere") || 
            filial.equalsIgnoreCase("toledo") || 
            filial.equalsIgnoreCase("abelardo")
        );

        if (!ocultarLogLuz) {
            logger.info("[ARDUINO] enviarComandoLuz chamado (Luz Quarto). Quarto: {}, Ligar: {}. Chamador: {} (Thread: {})", 
                numeroQuarto, ligar, chamador, Thread.currentThread().getName());
        }

        configGlobal config = configGlobal.getInstance();
        if (config.isLuzAtiva()) {
            String cmd = "LUZ-" + (ligar ? "ON" : "OFF") + "-" + numeroQuarto + "\n";
            String tipoPortao = config.getPortoesRF();
            
            if ("REDE_LOCAL".equalsIgnoreCase(tipoPortao)) {
                enviarUDP(cmd);
            } else if (config.isFlagArduino() && CacheDados.getArduinoPort() != null) {
                final boolean ocultar = ocultarLogLuz;
                SERIAL_LUZ_EXECUTOR.submit(() -> {
                    synchronized (ConectaArduino.class) {
                        try {
                            limparBufferArduino();
                            byte[] msg = cmd.getBytes();
                            CacheDados.getArduinoPort().writeBytes(msg, msg.length);
                            if (!ocultar) {
                                logger.info("Comando de luz enviado para o Arduino: " + cmd.trim());
                            }
                            
                            String expectedAck = cmd.trim() + "-OK";
                            boolean sucesso = aguardarRespostaEspecifica(expectedAck, 1000);
                            if (sucesso) {
                                if (!ocultar) {
                                    logger.info("Confirmação do comando de luz recebida: " + expectedAck);
                                }
                            } else {
                                if (!ocultar) {
                                    logger.warn("Timeout aguardando confirmação do comando de luz: " + expectedAck);
                                }
                            }
                        } catch (Exception e) {
                            logger.error("Erro ao enviar comando de luz para o Arduino: ", e);
                        }
                    }
                });
            }
        }
    }

    public static void enviarUDP(String comando) {
        final String cmdLimpo = comando != null ? comando.trim() : "";
        if (cmdLimpo.isEmpty()) {
            return;
        }

        UDP_EXECUTOR.submit(() -> {
            String expectedAck = cmdLimpo + "-OK";
            boolean sucesso = false;

            String filial = CarregarVariaveis.getFilial();
            boolean ocultarLogLuz = cmdLimpo.startsWith("LUZ-") && filial != null && (
                filial.equalsIgnoreCase("xanxere") ||
                filial.equalsIgnoreCase("toledo") ||
                filial.equalsIgnoreCase("abelardo")
            );

            for (int tentativa = 1; tentativa <= UDP_MAX_TENTATIVAS; tentativa++) {
                // Tentativa 1 usa Unicast direto se já conhecemos o IP do ESP da Recepção (roteador retransmite em 802.11);
                // tentativas seguintes caem para Broadcast caso o IP tenha mudado via DHCP.
                java.net.InetAddress ipCache = ultimoIpEspRecepcao;
                boolean usarUnicast = (tentativa == 1 && ipCache != null);

                try (java.net.DatagramSocket socket = new java.net.DatagramSocket()) {
                    socket.setBroadcast(true);

                    byte[] buffer = (cmdLimpo + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    java.net.InetAddress destino = usarUnicast
                            ? ipCache
                            : java.net.InetAddress.getByName("255.255.255.255");
                    java.net.DatagramPacket packet = new java.net.DatagramPacket(buffer, buffer.length, destino, UDP_PORTA);

                    socket.send(packet);
                    if (!ocultarLogLuz) {
                        logger.info("[UDP] Comando enviado (tentativa {}/{} via {}): {}",
                                tentativa, UDP_MAX_TENTATIVAS, usarUnicast ? "unicast " + destino.getHostAddress() : "broadcast", cmdLimpo);
                    }

                    // Aguarda ACK respeitando a janela anti-duplicidade de 1500ms do ESP32
                    int timeoutAtualMs = (tentativa == UDP_MAX_TENTATIVAS) ? UDP_TIMEOUT_FINAL_MS : UDP_TIMEOUT_RETRY_MS;
                    long deadline = System.currentTimeMillis() + timeoutAtualMs;
                    byte[] receiveBuffer = new byte[256];
                    while (true) {
                        long restante = deadline - System.currentTimeMillis();
                        if (restante <= 0) {
                            if (!ocultarLogLuz) {
                                logger.warn("[UDP] Timeout ({}ms) aguardando confirmacao para o comando: {}", timeoutAtualMs, cmdLimpo);
                            }
                            break;
                        }
                        socket.setSoTimeout((int) restante);
                        java.net.DatagramPacket receivePacket = new java.net.DatagramPacket(receiveBuffer, receiveBuffer.length);
                        try {
                            socket.receive(receivePacket);
                            String resposta = new String(receivePacket.getData(), 0, receivePacket.getLength(), java.nio.charset.StandardCharsets.UTF_8).trim();
                            java.net.InetAddress origemIp = receivePacket.getAddress();
                            if (origemIp != null && !origemIp.isLoopbackAddress()) {
                                ultimoIpEspRecepcao = origemIp;
                            }
                            if (!ocultarLogLuz) {
                                logger.info("[UDP] Resposta recebida da placa ({}): {}",
                                        origemIp != null ? origemIp.getHostAddress() : "?", resposta);
                            }

                            if (expectedAck.equalsIgnoreCase(resposta)) {
                                if (!ocultarLogLuz) {
                                    logger.info("[UDP] Confirmacao de entrega recebida com sucesso: {}", resposta);
                                }
                                sucesso = true;
                                break;
                            }
                        } catch (java.net.SocketTimeoutException e) {
                            if (!ocultarLogLuz) {
                                logger.warn("[UDP] Timeout aguardando confirmacao para o comando: {}", cmdLimpo);
                            }
                            break;
                        }
                    }

                    if (sucesso) {
                        break;
                    }
                    // Se o unicast falhou na tentativa 1, limpa o cache para garantir broadcast nas próximas
                    if (usarUnicast) {
                        ultimoIpEspRecepcao = null;
                    }
                } catch (Exception e) {
                    if (usarUnicast) {
                        ultimoIpEspRecepcao = null;
                    }
                    logger.error("[UDP] Erro ao enviar/receber via rede local: ", e);
                }

                // Pequeno intervalo antes do reenvio (mantendo todas as tentativas dentro de < 1500ms)
                if (tentativa < UDP_MAX_TENTATIVAS) {
                    try {
                        Thread.sleep(UDP_PAUSA_ENTRE_TENTATIVAS_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            // Respiro mínimo antes do próximo comando da fila (evita encavalar no ESP da Recepção)
            try {
                Thread.sleep(60);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            if (!sucesso) {
                if (!ocultarLogLuz) {
                    logger.error("[UDP] FALHA CRITICA: O comando '{}' nao foi confirmado por nenhuma placa apos {} tentativas!",
                            cmdLimpo, UDP_MAX_TENTATIVAS);
                }
                final String msg = formatarComandoAmigavel(cmdLimpo);
                javax.swing.SwingUtilities.invokeLater(() -> {
                    new com.motelinteligente.telas.NotificacaoAutomacao(msg + " não foi<br>confirmado pelas placas do corredor.");
                });
            }
        });
    }

    private static String formatarComandoAmigavel(String cmd) {
        cmd = cmd.trim();
        String upper = cmd.toUpperCase();
        if (upper.startsWith("LUZ-ON-") || upper.startsWith("LUZ-ON_")) {
            String quarto = cmd.substring(7).trim();
            return "Ligar a energia/luz do Quarto " + quarto;
        }
        if (upper.startsWith("LUZ-OFF-") || upper.startsWith("LUZ-OFF_")) {
            String quarto = cmd.substring(8).trim();
            return "Desligar a energia/luz do Quarto " + quarto;
        }
        if (cmd.equals("888")) {
            return "Abrir o Portão de Entrada";
        }
        if (cmd.equals("999")) {
            return "Abrir o Portão de Saída";
        }
        if (cmd.equals("777")) {
            return "Comando Geral dos Portões";
        }
        try {
            int num = Integer.parseInt(cmd);
            return "Abrir o Portão do Quarto " + num;
        } catch (NumberFormatException e) {
            return "O comando \"" + cmd + "\"";
        }
    }
}
