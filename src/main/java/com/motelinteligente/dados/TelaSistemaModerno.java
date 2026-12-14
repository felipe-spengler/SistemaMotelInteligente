package com.motelinteligente.dados;

import com.formdev.flatlaf.FlatClientProperties;

import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class TelaSistemaModerno extends JFrame {

    private static final Logger logger = LoggerFactory.getLogger(TelaSistemaModerno.class);
    private static final String TARGET_FILE_PREFIX = "MotelInteligente";
    private static final java.util.concurrent.atomic.AtomicBoolean ATUALIZACAO_EM_ANDAMENTO =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile TelaSistemaModerno instanciaAtualizacaoAtiva;

    private JTextArea logTextArea;
    private JProgressBar progressBar;
    private JButton startButton;
    private JButton backupButton;

    public TelaSistemaModerno() {
        initComponents();
    }

    private void initComponents() {
        setTitle("Atualizador de Sistema");
        setSize(700, 600);
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new MigLayout("fill, insets 15", "[grow]", "[]5[]10[grow]5[]"));

        // Header
        JLabel lblHeader = new JLabel("Verificação do Sistema");
        lblHeader.putClientProperty(FlatClientProperties.STYLE, "font: bold +8");
        add(lblHeader, "center, wrap");

        // Action Buttons
        JPanel pnlActions = new JPanel(new MigLayout("fillx, insets 0", "[grow]10[grow]", "[]"));
        startButton = new JButton("Iniciar Verificação");
        startButton.putClientProperty(FlatClientProperties.STYLE, "font: bold;");
        startButton.addActionListener(e -> iniciarVerificacao());

        backupButton = new JButton("Sincronizar Backup");
        backupButton.putClientProperty(FlatClientProperties.STYLE, "font: bold;");
        backupButton.addActionListener(e -> iniciarBackup());

        pnlActions.add(startButton, "growx, h 35!");
        pnlActions.add(backupButton, "growx, h 35!");
        add(pnlActions, "growx, wrap");

        // Log Area
        logTextArea = new JTextArea();
        logTextArea.setEditable(false);
        logTextArea.setLineWrap(true);
        logTextArea.setWrapStyleWord(true);
        logTextArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        logTextArea.putClientProperty(FlatClientProperties.STYLE, "font: 12 monospaced");

        JScrollPane scrollPane = new JScrollPane(logTextArea);
        scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        scrollPane.setBorder(BorderFactory.createTitledBorder("Log de Processamento"));
        add(scrollPane, "grow, wrap");

        // Progress Bar
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setVisible(false);
        progressBar.setPreferredSize(new Dimension(0, 25));
        add(progressBar, "growx");

        // Estilização extra para os botões
        startButton.setBackground(new Color(37, 99, 235));
        startButton.setForeground(Color.WHITE);
        backupButton.setBackground(new Color(71, 85, 105));
        backupButton.setForeground(Color.WHITE);
    }

    private boolean pastaContemApp(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        try {
            return !findAllAppFiles(dir, TARGET_FILE_PREFIX).isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private Path getRootDir() {
        java.util.List<Path> candidatas = new java.util.ArrayList<>();

        // 1. Propriedade do Launch4j (quando presente)
        String exeDir = System.getProperty("launch4j.exedir");
        if (exeDir != null && !exeDir.trim().isEmpty()) {
            try { candidatas.add(Paths.get(exeDir.trim()).toAbsolutePath().normalize()); } catch (Exception ignored) {}
        }

        // 2. Spring Boot ApplicationHome (funciona inclusive com jar:nested:/.../MotelInteligente-X.Y.Z.exe!/BOOT-INF/classes!/)
        try {
            org.springframework.boot.system.ApplicationHome home =
                    new org.springframework.boot.system.ApplicationHome(TelaSistemaModerno.class);
            if (home.getSource() != null && home.getSource().getParentFile() != null) {
                candidatas.add(home.getSource().getParentFile().toPath().toAbsolutePath().normalize());
            }
            if (home.getDir() != null) {
                candidatas.add(home.getDir().toPath().toAbsolutePath().normalize());
            }
        } catch (Exception ignored) {}

        // 3. Diretório de trabalho atual (user.dir)
        try {
            candidatas.add(Paths.get(".").toAbsolutePath().normalize());
        } catch (Exception ignored) {}

        // 4. Fallback inteligente: Área de Trabalho do usuário (Desktop / Área de Trabalho / OneDrive)
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.isEmpty()) {
            candidatas.add(Paths.get(userHome, "Desktop").toAbsolutePath().normalize());
            candidatas.add(Paths.get(userHome, "Área de Trabalho").toAbsolutePath().normalize());
            candidatas.add(Paths.get(userHome, "OneDrive", "Desktop").toAbsolutePath().normalize());
            candidatas.add(Paths.get(userHome, "OneDrive", "Área de Trabalho").toAbsolutePath().normalize());
        }

        // Prioriza a primeira pasta que realmente contém o executável MotelInteligente*.exe/.jar
        // (evita cair em Documents/logs quando o processo herdou o working dir do updater.bat)
        Path logsDir = userHome != null
                ? Paths.get(userHome, "Documents", "logs").toAbsolutePath().normalize()
                : null;

        for (Path dir : candidatas) {
            if (logsDir != null && dir.equals(logsDir)) {
                continue; // Ignora pasta logs se existir o executável real na Desktop/pasta do app
            }
            if (pastaContemApp(dir)) {
                return dir;
            }
        }
        // Se só existir dentro de logs (caso raro de instalação lá), aceita
        for (Path dir : candidatas) {
            if (pastaContemApp(dir)) {
                return dir;
            }
        }

        return candidatas.isEmpty() ? Paths.get(".").toAbsolutePath().normalize() : candidatas.get(0);
    }

    private String getRunningFileName(List<Path> localApps) {
        String launch4jFile = System.getProperty("launch4j.exefile");
        if (launch4jFile != null && !launch4jFile.trim().isEmpty()) {
            return new File(launch4jFile.trim()).getName();
        }
        try {
            org.springframework.boot.system.ApplicationHome home =
                    new org.springframework.boot.system.ApplicationHome(TelaSistemaModerno.class);
            if (home.getSource() != null && home.getSource().isFile()) {
                String srcName = home.getSource().getName();
                if (srcName.startsWith(TARGET_FILE_PREFIX) && (srcName.endsWith(".exe") || srcName.endsWith(".jar"))) {
                    return srcName;
                }
            }
        } catch (Exception ignored) {}
        String versaoAtual = com.motelinteligente.service.TelemetriaService.getInstance().getVersaoAtual();
        if (versaoAtual != null && !versaoAtual.trim().isEmpty()) {
            String ext = localApps.stream()
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".exe") || n.endsWith(".jar"))
                    .map(n -> n.endsWith(".jar") ? ".jar" : ".exe")
                    .findFirst()
                    .orElse(".exe");
            return TARGET_FILE_PREFIX + "-" + versaoAtual.trim() + ext;
        }
        return localApps.isEmpty() ? null : localApps.get(0).getFileName().toString();
    }

    public boolean temNovaVersaoDisponivel() {
        try {
            List<Path> localExes = findAllAppFiles(getRootDir(), TARGET_FILE_PREFIX);
            if (localExes.isEmpty()) {
                return false;
            }

            String remoteUrl = getRemoteAppDownloadUrl();
            String remoteFileName = getFileNameFromUrl(remoteUrl);
            String localName = getRunningFileName(localExes);
            return remoteFileName != null && !remoteFileName.isEmpty() && !remoteFileName.equals(localName);
        } catch (Exception e) {
            logger.warn("Erro ao verificar se há nova versão disponível: {}", e.getMessage());
        }
        return false;
    }

    // Baixa com segurança em Documents/logs (*.downloading -> arquivo final) sem travar a Área de Trabalho
    private boolean updateAppIfNecessary(Consumer<String> logCallback, boolean reportarTelemetria) throws Exception {
        com.motelinteligente.service.TelemetriaService telemetria =
                com.motelinteligente.service.TelemetriaService.getInstance();

        logCallback.accept("Buscando arquivos EXE/JAR locais...");
        Path rootDir = getRootDir();
        logCallback.accept("Pasta do aplicativo detectada: " + rootDir.toAbsolutePath());
        List<Path> localApps = findAllAppFiles(rootDir, TARGET_FILE_PREFIX);

        if (localApps.isEmpty()) {
            String msg = "Nenhum arquivo executável 'MotelInteligente' foi encontrado em: " + rootDir.toAbsolutePath();
            logCallback.accept(msg);
            if (reportarTelemetria) telemetria.registrarStatusAtualizacao(msg);
            return false;
        }

        logCallback.accept("Arquivos locais encontrados:");
        for (Path path : localApps) {
            logCallback.accept(" - " + path.toAbsolutePath());
        }

        logCallback.accept("Buscando URL de download remoto (EXE/JAR)...");
        String remoteDownloadUrl = getRemoteAppDownloadUrl();
        String remoteFileName = getFileNameFromUrl(remoteDownloadUrl);
        String runningFileName = getRunningFileName(localApps);

        logCallback.accept("Versão em execução: " + runningFileName);
        logCallback.accept("Arquivo Remoto na Nuvem: " + remoteFileName);

        if (!remoteFileName.equals(runningFileName)) {
            logCallback.accept("Nova versão encontrada! Baixando atualização (a tela principal continua livre)...");
            if (reportarTelemetria) {
                telemetria.registrarStatusAtualizacao("Baixando " + remoteFileName + "...");
            }

            Path logsDirectory = Paths.get(System.getProperty("user.home"), "Documents", "logs");
            if (!Files.exists(logsDirectory)) {
                Files.createDirectories(logsDirectory);
            }

            Path partFile = logsDirectory.resolve(remoteFileName + ".downloading");
            Path readyFile = logsDirectory.resolve(remoteFileName);

            Files.deleteIfExists(partFile);
            downloadFile(new URL(remoteDownloadUrl), partFile, logCallback, reportarTelemetria);

            Files.move(partFile, readyFile, StandardCopyOption.REPLACE_EXISTING);
            logCallback.accept("Download concluído com sucesso! Preparando reinício...");
            if (reportarTelemetria) {
                telemetria.registrarStatusAtualizacao("Download concluído. Reiniciando...");
            }

            startUpdaterScript(localApps, readyFile);
            Thread.sleep(1000);
            System.exit(0);
            return true;
        } else {
            logCallback.accept("Já está na versão mais recente (" + runningFileName + ").");
            if (reportarTelemetria) {
                telemetria.registrarStatusAtualizacao("OK");
            }
            return false;
        }
    }

    /**
     * Abre a tela visual do Atualizador de Sistema na EDT (sem travar a Tela Principal)
     * e inicia automaticamente o download/instalação quando acionado pelo Sistema Gerente via MQTT.
     */
    public static void executarAtualizacaoRemotaSilenciosa() {
        SwingUtilities.invokeLater(() -> {
            if (ATUALIZACAO_EM_ANDAMENTO.get() && instanciaAtualizacaoAtiva != null) {
                logger.info("[ATT-REMOTA] Atualização já está em andamento; trazendo janela para frente.");
                instanciaAtualizacaoAtiva.setState(Frame.NORMAL);
                instanciaAtualizacaoAtiva.setVisible(true);
                instanciaAtualizacaoAtiva.toFront();
                instanciaAtualizacaoAtiva.requestFocus();
                return;
            }
            TelaSistemaModerno updater = new TelaSistemaModerno();
            updater.setTitle("Atualizador de Sistema (Remoto)");
            updater.setVisible(true);
            updater.toFront();
            updater.iniciarVerificacao(true);
        });
    }

    public void iniciarVerificacao() {
        iniciarVerificacao(false);
    }

    public void iniciarVerificacao(boolean remoto) {
        if (!ATUALIZACAO_EM_ANDAMENTO.compareAndSet(false, true)) {
            logMessage("Já existe uma atualização em andamento. Aguarde a conclusão...");
            return;
        }
        instanciaAtualizacaoAtiva = this;
        startButton.setEnabled(false);
        progressBar.setValue(0);
        progressBar.setIndeterminate(true);
        progressBar.setVisible(true);
        logMessage(remoto
                ? "Atualização remota iniciada pelo Sistema Gerente..."
                : "Iniciando verificação de atualização...");

        com.motelinteligente.service.TelemetriaService telemetria =
                com.motelinteligente.service.TelemetriaService.getInstance();
        if (remoto) {
            telemetria.registrarStatusAtualizacao("Atualização remota iniciada...");
        }

        new SwingWorker<Boolean, String>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                return updateAppIfNecessary(msg -> {
                    logger.info("[ATT] {}", msg);
                    publish(msg);
                }, remoto);
            }

            @Override
            protected void process(List<String> chunks) {
                for (String message : chunks) {
                    logMessage(message);
                }
            }

            @Override
            protected void done() {
                try {
                    Boolean iniciouAtualizacao = get();
                    logMessage("Processo de verificação concluído.");
                    if (remoto && !Boolean.TRUE.equals(iniciouAtualizacao)) {
                        javax.swing.Timer fecharTimer = new javax.swing.Timer(3000, ev -> dispose());
                        fecharTimer.setRepeats(false);
                        fecharTimer.start();
                    }
                } catch (Exception e) {
                    Throwable causa = (e instanceof java.util.concurrent.ExecutionException && e.getCause() != null)
                            ? e.getCause() : e;
                    logError(e);
                    if (remoto) {
                        telemetria.registrarStatusAtualizacao("Erro na att remota: " + causa.getMessage());
                    } else {
                        com.motelinteligente.telas.modernas.EstiloModerno.mensagemErro(TelaSistemaModerno.this,
                                "Erro na Atualização", "Ocorreu um erro durante o processo de verificação/atualização: " + causa.getMessage());
                    }
                } finally {
                    ATUALIZACAO_EM_ANDAMENTO.set(false);
                    if (instanciaAtualizacaoAtiva == TelaSistemaModerno.this) {
                        instanciaAtualizacaoAtiva = null;
                    }
                    startButton.setEnabled(true);
                    progressBar.setIndeterminate(false);
                    progressBar.setVisible(false);
                }
            }
        }.execute();
    }

    private void iniciarBackup() {
        backupButton.setEnabled(false);
        progressBar.setVisible(true);
        logMessage("Iniciando sincronização de bancos de dados...");

        new SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() throws Exception {
                new DatabaseSynchronizer().sincronizarBanco(logTextArea);
                return null;
            }

            @Override
            protected void done() {
                progressBar.setVisible(false);
                backupButton.setEnabled(true);
                logMessage("Sincronização concluída.");
            }
        }.execute();
    }

    private void logMessage(String message) {
        SwingUtilities.invokeLater(() -> {
            logTextArea.append(message + "\n");
            logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
        });
    }

    private void logError(Exception e) {
        logMessage("ERRO: " + e);
        e.printStackTrace();
    }

    private List<Path> findAllAppFiles(Path rootDir, String fileNamePrefix) throws IOException {
        try (Stream<Path> walk = Files.walk(rootDir, 1)) { // Limita a profundidade 1 (apenas pasta onde está rodando)
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName() != null)
                    .filter(path -> path.getFileName().toString().startsWith(fileNamePrefix))
                    .filter(path -> path.getFileName().toString().endsWith(".exe") || path.getFileName().toString().endsWith(".jar"))
                    .collect(Collectors.toList());
        }
    }

    private String getRemoteAppDownloadUrl() throws IOException {
        // 1. Estratégia principal SEM rate limit da API do GitHub:
        //    consulta o redirect HTTP 302 de /releases/latest -> /releases/tag/vX.Y.Z
        try {
            String latestUrl = "https://github.com/felipe-spengler/SistemaMotelInteligente/releases/latest";
            HttpURLConnection conn = (HttpURLConnection) new URL(latestUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "MotelInteligente-Updater");

            int status = conn.getResponseCode();
            String location = conn.getHeaderField("Location");
            conn.disconnect();

            if ((status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == 307 || status == 308)
                    && location != null && location.contains("/tag/")) {
                String tag = location.substring(location.lastIndexOf("/tag/") + 5).trim();
                int qIdx = tag.indexOf('?');
                if (qIdx >= 0) {
                    tag = tag.substring(0, qIdx);
                }
                String versao = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                String candidateExe = "https://github.com/felipe-spengler/SistemaMotelInteligente/releases/download/"
                        + tag + "/" + TARGET_FILE_PREFIX + "-" + versao + ".exe";

                if (urlAssetExiste(candidateExe)) {
                    return candidateExe;
                }
                String candidateJar = "https://github.com/felipe-spengler/SistemaMotelInteligente/releases/download/"
                        + tag + "/" + TARGET_FILE_PREFIX + "-" + versao + ".jar";
                if (urlAssetExiste(candidateJar)) {
                    return candidateJar;
                }
            }
        } catch (Exception ex) {
            logger.warn("Fallback para API do GitHub após falha no redirect direto: {}", ex.getMessage());
        }

        // 2. Fallback: API oficial do GitHub (caso o nome do asset mude no futuro)
        String apiUrl = "https://api.github.com/repos/felipe-spengler/SistemaMotelInteligente/releases/latest";
        HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("Accept", "application/vnd.github.v3+json");
        connection.setRequestProperty("User-Agent", "MotelInteligente-Updater");

        try (InputStream inputStream = connection.getInputStream()) {
            String jsonText = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(jsonText).getAsJsonObject();
            JsonArray assets = json.getAsJsonArray("assets");

            String exeUrl = null;
            String jarUrl = null;

            for (int i = 0; i < assets.size(); i++) {
                JsonObject asset = assets.get(i).getAsJsonObject();
                String name = asset.get("name").getAsString();
                String downloadUrl = asset.get("browser_download_url").getAsString();

                if (name.endsWith(".exe")) {
                    exeUrl = downloadUrl;
                } else if (name.endsWith(".jar")) {
                    jarUrl = downloadUrl;
                }
            }
            if (exeUrl != null) return exeUrl;
            if (jarUrl != null) return jarUrl;
        }
        throw new IOException("Nenhum arquivo EXE ou JAR encontrado na release do GitHub.");
    }

    private boolean urlAssetExiste(String assetUrl) {
        try {
            HttpURLConnection check = (HttpURLConnection) new URL(assetUrl).openConnection();
            check.setInstanceFollowRedirects(false);
            check.setRequestMethod("HEAD");
            check.setConnectTimeout(10000);
            check.setReadTimeout(10000);
            check.setRequestProperty("User-Agent", "MotelInteligente-Updater");
            int code = check.getResponseCode();
            check.disconnect();
            return code == HttpURLConnection.HTTP_OK
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == 307 || code == 308;
        } catch (Exception e) {
            return false;
        }
    }

    private String getFileNameFromUrl(String urlString) {
        try {
            URL url = new URL(urlString);
            String path = url.getPath();
            return new File(path).getName();
        } catch (Exception e) {
            e.printStackTrace();
            return "Erro ao obter o nome do arquivo remoto.";
        }
    }

    private void downloadFile(URL url, Path dest, Consumer<String> logCallback, boolean reportarTelemetria) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setRequestProperty("User-Agent", "MotelInteligente-Updater");
        long fileSize = connection.getContentLengthLong();
        long totalBytesRead = 0;

        if (fileSize <= 0) {
            SwingUtilities.invokeLater(() -> progressBar.setIndeterminate(true));
        } else {
            SwingUtilities.invokeLater(() -> {
                progressBar.setIndeterminate(false);
                progressBar.setValue(0);
            });
            logCallback.accept(String.format("Tamanho do pacote: %.1f MB", fileSize / (1024.0 * 1024.0)));
        }

        int ultimoMarcoLog = 0;
        int ultimoMarcoTel = 0;
        long ultimoLogTs = System.currentTimeMillis();

        try (InputStream in = connection.getInputStream();
                FileOutputStream fileOutputStream = new FileOutputStream(dest.toFile())) {
            byte[] dataBuffer = new byte[32768];
            int bytesRead;
            while ((bytesRead = in.read(dataBuffer)) != -1) {
                fileOutputStream.write(dataBuffer, 0, bytesRead);
                totalBytesRead += bytesRead;
                if (fileSize > 0) {
                    final int progress = (int) Math.min(100, (totalBytesRead * 100L) / fileSize);
                    SwingUtilities.invokeLater(() -> progressBar.setValue(progress));

                    long agora = System.currentTimeMillis();
                    if (progress >= ultimoMarcoLog + 20 || (agora - ultimoLogTs >= 8000 && progress > ultimoMarcoLog)) {
                        ultimoMarcoLog = progress;
                        ultimoLogTs = agora;
                        logCallback.accept(String.format("Baixando... %d%% (%.1f / %.1f MB)",
                                progress, totalBytesRead / (1024.0 * 1024.0), fileSize / (1024.0 * 1024.0)));
                    }
                    if (reportarTelemetria && progress >= ultimoMarcoTel + 25 && progress < 100) {
                        ultimoMarcoTel = (progress / 25) * 25;
                        com.motelinteligente.service.TelemetriaService.getInstance()
                                .registrarStatusAtualizacao(String.format("Baixando atualização: %d%% (%.1f/%.1f MB)",
                                        progress, totalBytesRead / (1024.0 * 1024.0), fileSize / (1024.0 * 1024.0)));
                    }
                }
            }
        } finally {
            SwingUtilities.invokeLater(() -> progressBar.setIndeterminate(false));
        }
    }

    private static String psQuote(String valor) {
        if (valor == null) return "''";
        return "'" + valor.replace("'", "''") + "'";
    }

    private void startUpdaterScript(List<Path> oldApps, Path newApp) throws IOException {
        // SALVA A SESSÃO ATUAL ANTES DE FECHAR PARA O AUTO-LOGIN FUNCIONAR
        salvarSessaoAtual();

        Path logsDirectory = Paths.get(System.getProperty("user.home"), "Documents", "logs");
        if (!Files.exists(logsDirectory)) {
            Files.createDirectories(logsDirectory);
        }

        Path updaterScriptPath = logsDirectory.resolve("updater.ps1");
        Path newAppInLogs = logsDirectory.resolve(newApp.getFileName()).toAbsolutePath().normalize();
        Path newAppNorm = newApp.toAbsolutePath().normalize();

        if (!newAppNorm.equals(newAppInLogs)) {
            Files.copy(newAppNorm, newAppInLogs, StandardCopyOption.REPLACE_EXISTING);
        }

        long pid = ProcessHandle.current().pid();
        long expectedSize = Files.size(newAppInLogs);
        Path targetDir = oldApps.get(0).toAbsolutePath().normalize().getParent();
        Path targetPath = targetDir.resolve(newAppInLogs.getFileName()).toAbsolutePath().normalize();
        Path logFilePath = logsDirectory.resolve("update_log.txt").toAbsolutePath().normalize();

        StringBuilder ps = new StringBuilder();
        ps.append("$ErrorActionPreference = 'Continue'\n");
        ps.append("$logFile = ").append(psQuote(logFilePath.toString())).append("\n");
        ps.append("$oldPid = ").append(pid).append("\n");
        ps.append("$sourcePath = ").append(psQuote(newAppInLogs.toString())).append("\n");
        ps.append("$targetDir = ").append(psQuote(targetDir.toString())).append("\n");
        ps.append("$targetPath = ").append(psQuote(targetPath.toString())).append("\n");
        ps.append("$expectedSize = ").append(expectedSize).append("\n");
        ps.append("$oldApps = @(\n");
        for (int idx = 0; idx < oldApps.size(); idx++) {
            String p = oldApps.get(idx).toAbsolutePath().normalize().toString();
            ps.append("    ").append(psQuote(p));
            if (idx < oldApps.size() - 1) ps.append(",");
            ps.append("\n");
        }
        ps.append(")\n\n");

        ps.append("function Write-Log([string]$msg) {\n");
        ps.append("    $ts = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'\n");
        ps.append("    \"[$ts] $msg\" | Out-File -FilePath $logFile -Append -Encoding UTF8\n");
        ps.append("}\n\n");

        ps.append("\"========================================\" | Out-File -FilePath $logFile -Encoding UTF8\n");
        ps.append("Write-Log \"Iniciando atualizacao (PID antigo=$oldPid, origem=$sourcePath, destino=$targetPath)\"\n\n");

        // 1. Aguarda encerramento natural do Java e encerra apenas o PID antigo e wrappers MotelInteligente* (NUNCA /T!)
        ps.append("Start-Sleep -Seconds 2\n");
        ps.append("try {\n");
        ps.append("    $pOld = Get-Process -Id $oldPid -ErrorAction SilentlyContinue\n");
        ps.append("    if ($pOld) {\n");
        ps.append("        Write-Log \"Encerrando PID antigo $oldPid...\"\n");
        ps.append("        Stop-Process -Id $oldPid -Force -ErrorAction SilentlyContinue\n");
        ps.append("    }\n");
        ps.append("} catch {}\n");
        ps.append("try {\n");
        ps.append("    Get-Process -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -like 'MotelInteligente*' -and $_.Id -ne $PID } | ForEach-Object {\n");
        ps.append("        Write-Log \"Encerrando processo wrapper $($_.ProcessName) (PID=$($_.Id))...\"\n");
        ps.append("        Stop-Process -Id $_.Id -Force -ErrorAction SilentlyContinue\n");
        ps.append("    }\n");
        ps.append("} catch {}\n");
        ps.append("for ($w = 0; $w -lt 10; $w++) {\n");
        ps.append("    $vivo = Get-Process -Id $oldPid -ErrorAction SilentlyContinue\n");
        ps.append("    $wrappers = Get-Process -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -like 'MotelInteligente*' -and $_.Id -ne $PID }\n");
        ps.append("    if (-not $vivo -and -not $wrappers) { break }\n");
        ps.append("    Start-Sleep -Seconds 1\n");
        ps.append("}\n");
        ps.append("Start-Sleep -Milliseconds 700\n\n");

        // 2. Copia primeiro a nova versão para o destino e valida integridade (nunca deixa a unidade sem executável!)
        ps.append("$copiaOk = $false\n");
        ps.append("if ($sourcePath.ToLowerInvariant() -eq $targetPath.ToLowerInvariant()) {\n");
        ps.append("    $copiaOk = Test-Path -LiteralPath $targetPath\n");
        ps.append("    Write-Log \"Origem e destino sao o mesmo arquivo: $targetPath (existe=$copiaOk)\"\n");
        ps.append("} else {\n");
        ps.append("    for ($i = 1; $i -le 12; $i++) {\n");
        ps.append("        try {\n");
        ps.append("            Copy-Item -LiteralPath $sourcePath -Destination $targetPath -Force -ErrorAction Stop\n");
        ps.append("            $info = Get-Item -LiteralPath $targetPath -ErrorAction Stop\n");
        ps.append("            if ($info.Length -eq $expectedSize) {\n");
        ps.append("                $copiaOk = $true\n");
        ps.append("                Write-Log \"Nova versao copiada com sucesso na tentativa $i ($($info.Length) bytes).\"\n");
        ps.append("                break\n");
        ps.append("            }\n");
        ps.append("            Write-Log \"Tamanho divergente na tentativa $i ($($info.Length) != $expectedSize).\"\n");
        ps.append("        } catch {\n");
        ps.append("            Write-Log \"Falha na copia (tentativa $i): $($_.Exception.Message)\"\n");
        ps.append("        }\n");
        ps.append("        Start-Sleep -Seconds 1\n");
        ps.append("    }\n");
        ps.append("}\n\n");

        // 3. Somente após confirmar a nova versão íntegra no destino, remove as versões antigas
        ps.append("if ($copiaOk) {\n");
        ps.append("    foreach ($old in $oldApps) {\n");
        ps.append("        if ([string]::IsNullOrWhiteSpace($old)) { continue }\n");
        ps.append("        if ($old.ToLowerInvariant() -eq $targetPath.ToLowerInvariant()) { continue }\n");
        ps.append("        for ($i = 1; $i -le 10; $i++) {\n");
        ps.append("            if (-not (Test-Path -LiteralPath $old)) { break }\n");
        ps.append("            try {\n");
        ps.append("                Remove-Item -LiteralPath $old -Force -ErrorAction Stop\n");
        ps.append("                Write-Log \"Versao antiga removida: $old\"\n");
        ps.append("                break\n");
        ps.append("            } catch {\n");
        ps.append("                Write-Log \"Aguardando liberacao de $old (tentativa $i): $($_.Exception.Message)\"\n");
        ps.append("                Start-Sleep -Seconds 1\n");
        ps.append("            }\n");
        ps.append("        }\n");
        ps.append("    }\n");
        ps.append("}\n\n");

        // 4. Inicia a nova versão (com fallback para $sourcePath caso a cópia na pasta destino falhe)
        ps.append("$launchPath = if ($copiaOk) { $targetPath } else { $sourcePath }\n");
        ps.append("$launchDir = Split-Path -Parent $launchPath\n");
        ps.append("Write-Log \"Iniciando nova versao: $launchPath (workdir=$launchDir)\"\n");
        ps.append("try {\n");
        ps.append("    if ($launchPath.ToLowerInvariant().EndsWith('.jar')) {\n");
        ps.append("        Start-Process -FilePath 'javaw.exe' -ArgumentList @('-jar', $launchPath, '--after-update') -WorkingDirectory $launchDir\n");
        ps.append("    } else {\n");
        ps.append("        Start-Process -FilePath $launchPath -ArgumentList '--after-update' -WorkingDirectory $launchDir\n");
        ps.append("    }\n");
        ps.append("    Write-Log \"Nova versao iniciada com sucesso!\"\n");
        ps.append("} catch {\n");
        ps.append("    Write-Log \"ERRO ao iniciar nova versao: $($_.Exception.Message)\"\n");
        ps.append("}\n\n");

        // 5. Remove arquivo temporário em Documents/logs (se foi copiado para outra pasta) e o próprio script
        ps.append("if ($copiaOk -and ($sourcePath.ToLowerInvariant() -ne $targetPath.ToLowerInvariant())) {\n");
        ps.append("    try { Remove-Item -LiteralPath $sourcePath -Force -ErrorAction SilentlyContinue } catch {}\n");
        ps.append("}\n");
        ps.append("Write-Log \"Processo de atualizacao finalizado.\"\n");
        ps.append("try { Remove-Item -LiteralPath $MyInvocation.MyCommand.Path -Force -ErrorAction SilentlyContinue } catch {}\n");

        // UTF-8 com BOM para Windows PowerShell 5.1 interpretar perfeitamente acentos (Área de Trabalho, Usuário, etc.)
        byte[] bom = new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
        byte[] contentBytes = ps.toString().getBytes(StandardCharsets.UTF_8);
        byte[] fullBytes = new byte[bom.length + contentBytes.length];
        System.arraycopy(bom, 0, fullBytes, 0, bom.length);
        System.arraycopy(contentBytes, 0, fullBytes, bom.length, contentBytes.length);
        Files.write(updaterScriptPath, fullBytes);

        // Libera a trava de instância única antes de disparar o atualizador e encerrar este processo
        com.motelinteligente.service.InstanciaUnicaService.liberar();

        new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-WindowStyle", "Hidden",
                "-File", updaterScriptPath.toAbsolutePath().toString()
        ).directory(logsDirectory.toFile()).start();

        System.exit(0);
    }

    private void salvarSessaoAtual() {
        try {
            com.motelinteligente.dados.configGlobal config = com.motelinteligente.dados.configGlobal.getInstance();
            String user = config.getUsuario();
            String pass = config.getSenhaTemporaria();

            if (user != null && pass != null) {
                SessaoSegura.salvarSessao(user, pass);
            }
        } catch (Exception e) {
            logger.error("Erro ao preparar sessão segura: " + e.getMessage());
        }
    }
}
