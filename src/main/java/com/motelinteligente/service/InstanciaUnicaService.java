package com.motelinteligente.service;

import com.motelinteligente.telas.TelaLogin;
import com.motelinteligente.telas.TelaPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Frame;
import java.awt.Window;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Garante que apenas UMA instância do Motel Inteligente execute por vez no computador.
 *
 * Estratégia em duas camadas:
 *  1. Trava exclusiva em nível de Sistema Operacional (FileLock em Documents/logs/motel_instance.lock),
 *     liberada automaticamente pelo Windows mesmo em caso de queda de energia ou encerramento forçado.
 *  2. Canal IPC local (127.0.0.1) que permite a uma segunda tentativa de abertura trazer
 *     automaticamente a janela já aberta (TelaPrincipal ou TelaLogin) para a frente e exibir um aviso.
 *
 * Também suporta o fluxo de atualização automática (--after-update) com janela de tolerância
 * aguardando a instância anterior encerrar antes de assumir a trava.
 */
public final class InstanciaUnicaService {

    private static final String LOCK_FILE_NAME = "motel_instance.lock";
    private static final String PORT_FILE_NAME = "motel_instance.port";
    private static final int DEFAULT_IPC_PORT = 47821;
    private static final String CMD_FOCUS = "MOTEL_INTELIGENTE_FOCUS";
    private static final String RESP_OK = "OK";

    private static FileChannel lockChannel;
    private static FileLock fileLock;
    private static ServerSocket ipcServer;
    private static final AtomicBoolean ativo = new AtomicBoolean(false);
    private static final AtomicBoolean exibindoAviso = new AtomicBoolean(false);

    private InstanciaUnicaService() {
    }

    private static Logger log() {
        return LoggerFactory.getLogger(InstanciaUnicaService.class);
    }

    /**
     * Tenta adquirir a trava de instância única.
     *
     * @param afterUpdate true se iniciado com --after-update (aguarda até 12s a instância anterior sair)
     * @return true se esta instância assumiu a trava e pode continuar; false se já existe outra instância ativa
     */
    public static synchronized boolean adquirirOuFocarExistente(boolean afterUpdate) {
        if (ativo.get()) {
            return true;
        }

        Path logsDir = obterDiretorioLogs();
        Path lockFile = logsDir.resolve(LOCK_FILE_NAME);
        Path portFile = logsDir.resolve(PORT_FILE_NAME);

        int maxTentativas = afterUpdate ? 48 : 2; // 12 segundos após update, ou 2 tentativas rápidas (~200ms)
        long intervaloMs = afterUpdate ? 250L : 150L;

        for (int tentativa = 1; tentativa <= maxTentativas; tentativa++) {
            try {
                FileChannel channel = FileChannel.open(
                        lockFile,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE
                );
                FileLock lock = null;
                try {
                    lock = channel.tryLock();
                } catch (OverlappingFileLockException ignored) {
                    lock = null;
                }

                if (lock != null) {
                    lockChannel = channel;
                    fileLock = lock;
                    ativo.set(true);

                    iniciarServidorIpc(portFile);
                    registrarShutdownHook();
                    return true;
                } else {
                    try {
                        channel.close();
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException e) {
                System.err.println("[INSTANCIA] Erro ao tentar adquirir trava na tentativa " + tentativa + ": " + e.getMessage());
            }

            if (tentativa < maxTentativas) {
                try {
                    Thread.sleep(intervaloMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        // Já existe uma instância rodando: envia comando FOCUS para ela (sem abrir Log4j2 para não disputar arquivo de log)
        boolean focouExistente = notificarInstanciaAtiva(portFile);
        if (!focouExistente) {
            // Instância anterior ainda pode estar carregando ou sem responder no socket: exibe aviso local
            exibirAvisoLocalSemIpc();
        }
        return false;
    }

    /**
     * Libera explicitamente a trava e fecha o servidor IPC (útil imediatamente antes do auto-update).
     */
    public static synchronized void liberar() {
        ativo.set(false);
        if (ipcServer != null) {
            try {
                ipcServer.close();
            } catch (IOException ignored) {
            }
            ipcServer = null;
        }
        if (fileLock != null) {
            try {
                if (fileLock.isValid()) {
                    fileLock.release();
                }
            } catch (IOException ignored) {
            }
            fileLock = null;
        }
        if (lockChannel != null) {
            try {
                lockChannel.close();
            } catch (IOException ignored) {
            }
            lockChannel = null;
        }
    }

    /**
     * Garante que não existam múltiplas janelas principais ou de login abertas dentro da mesma JVM.
     */
    public static Window encontrarJanelaPrincipalOuLoginAtiva() {
        Window principal = null;
        Window login = null;
        Window outraFrame = null;

        for (Window w : Window.getWindows()) {
            if (w == null || !w.isDisplayable()) {
                continue;
            }
            if (w instanceof TelaPrincipal) {
                principal = w;
                break;
            }
            if (w instanceof TelaLogin) {
                login = w;
            } else if (w instanceof JFrame && w.isVisible() && outraFrame == null) {
                outraFrame = w;
            }
        }

        if (principal != null) {
            return principal;
        }
        if (login != null) {
            return login;
        }
        return outraFrame;
    }

    /**
     * Restaura (caso minimizada) e traz a janela especificada para a frente no Windows.
     */
    public static void focarJanela(Window janela) {
        if (janela == null) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            focarJanelaNoEdt(janela);
        } else {
            SwingUtilities.invokeLater(() -> focarJanelaNoEdt(janela));
        }
    }

    private static void focarJanelaNoEdt(Window janela) {
        if (janela == null) {
            return;
        }
        try {
            if (janela instanceof Frame frame) {
                int state = frame.getExtendedState();
                if ((state & Frame.ICONIFIED) != 0) {
                    frame.setExtendedState(state & ~Frame.ICONIFIED);
                }
            }
            if (!janela.isVisible()) {
                janela.setVisible(true);
            }
            boolean eraAlwaysOnTop = janela.isAlwaysOnTop();
            janela.setAlwaysOnTop(true);
            janela.toFront();
            janela.requestFocus();
            janela.setAlwaysOnTop(eraAlwaysOnTop);
        } catch (Exception e) {
            log().warn("[INSTANCIA] Falha ao trazer janela para frente: {}", e.getMessage());
        }
    }

    private static void iniciarServidorIpc(Path portFile) {
        try {
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            ServerSocket ss;
            try {
                ss = new ServerSocket();
                ss.setReuseAddress(false);
                ss.bind(new InetSocketAddress(loopback, DEFAULT_IPC_PORT), 5);
            } catch (IOException busy) {
                // Porta padrão ocupada por outro programa: usa porta efêmera em loopback
                ss = new ServerSocket(0, 5, loopback);
            }
            ipcServer = ss;
            int portaEscolhida = ss.getLocalPort();

            try {
                Files.writeString(portFile, String.valueOf(portaEscolhida), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            } catch (IOException e) {
                System.err.println("[INSTANCIA] Não foi possível gravar porta IPC " + portaEscolhida + ": " + e.getMessage());
            }

            final ServerSocket serverRef = ss;
            Thread listener = new Thread(() -> {
                while (ativo.get() && !serverRef.isClosed()) {
                    try (Socket client = serverRef.accept()) {
                        client.setSoTimeout(1500);
                        BufferedReader in = new BufferedReader(
                                new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                        String linha = in.readLine();
                        if (CMD_FOCUS.equals(linha)) {
                            PrintWriter out = new PrintWriter(client.getOutputStream(), true, StandardCharsets.UTF_8);
                            out.println(RESP_OK);
                            log().warn("[INSTANCIA] Tentativa de abrir segunda instância bloqueada; trazendo janela ativa para frente.");
                            trazerJanelaAtivaParaFrenteComAviso();
                        }
                    } catch (IOException e) {
                        if (ativo.get() && !serverRef.isClosed()) {
                            log().debug("[INSTANCIA] Erro no listener IPC: {}", e.getMessage());
                        }
                    }
                }
            }, "InstanciaUnica-Listener");
            listener.setDaemon(true);
            listener.start();
        } catch (IOException e) {
            System.err.println("[INSTANCIA] Não foi possível iniciar servidor IPC (trava por arquivo continua ativa): " + e.getMessage());
        }
    }

    private static boolean notificarInstanciaAtiva(Path portFile) {
        int porta = DEFAULT_IPC_PORT;
        try {
            if (Files.exists(portFile)) {
                String txt = Files.readString(portFile, StandardCharsets.UTF_8).trim();
                if (!txt.isEmpty()) {
                    porta = Integer.parseInt(txt);
                }
            }
        } catch (Exception ignored) {
            porta = DEFAULT_IPC_PORT;
        }

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", porta), 1200);
            socket.setSoTimeout(1500);
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out.println(CMD_FOCUS);
            String resp = in.readLine();
            return RESP_OK.equals(resp);
        } catch (IOException e) {
            return false;
        }
    }

    private static void trazerJanelaAtivaParaFrenteComAviso() {
        SwingUtilities.invokeLater(() -> {
            Window alvo = encontrarJanelaPrincipalOuLoginAtiva();
            if (alvo != null) {
                focarJanelaNoEdt(alvo);
            }
            if (exibindoAviso.compareAndSet(false, true)) {
                try {
                    JOptionPane pane = new JOptionPane(
                            "O Motel Inteligente já está aberto neste computador.\n"
                                    + "Não é permitido abrir duas janelas do sistema ao mesmo tempo.",
                            JOptionPane.WARNING_MESSAGE
                    );
                    JDialog dialog = pane.createDialog(alvo, "Sistema já em execução");
                    dialog.setAlwaysOnTop(true);
                    dialog.setVisible(true);
                    dialog.dispose();
                } finally {
                    exibindoAviso.set(false);
                }
            }
        });
    }

    private static void exibirAvisoLocalSemIpc() {
        try {
            SwingUtilities.invokeAndWait(() -> {
                JOptionPane pane = new JOptionPane(
                        "O Motel Inteligente já está aberto neste computador.\n"
                                + "Verifique a barra de tarefas — não é permitido abrir duas instâncias ao mesmo tempo.",
                        JOptionPane.WARNING_MESSAGE
                );
                JDialog dialog = pane.createDialog(null, "Sistema já em execução");
                dialog.setAlwaysOnTop(true);
                dialog.setVisible(true);
                dialog.dispose();
            });
        } catch (Exception e) {
            System.err.println("[INSTANCIA] Não foi possível exibir diálogo de aviso: " + e.getMessage());
        }
    }

    private static void registrarShutdownHook() {
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(InstanciaUnicaService::liberar, "InstanciaUnica-Shutdown"));
        } catch (IllegalStateException ignored) {
        }
    }

    private static Path obterDiretorioLogs() {
        Path logsDir = Paths.get(System.getProperty("user.home"), "Documents", "logs");
        try {
            if (!Files.exists(logsDir)) {
                Files.createDirectories(logsDir);
            }
        } catch (IOException e) {
            // Fallback seguro para diretório temporário do usuário caso Documents não esteja acessível
            logsDir = Paths.get(System.getProperty("java.io.tmpdir"));
        }
        return logsDir;
    }
}
