package com.motelinteligente.dados;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.stream.Stream;

public class LoggingInitializer {

    private static final Path LOG_DIR = Paths.get(System.getProperty("user.home"), "Documents", "logs");
    private static final Path INIT_LOG = LOG_DIR.resolve("login-init.log");
    private static final Path HTML_LOG = LOG_DIR.resolve("app-logs.html");
    private static final int DIAS_RETENCAO_LOGS = 10;

    public static void init() {
        try {
            Files.createDirectories(LOG_DIR);
        } catch (IOException e) {
            System.err.println("Falha ao criar diretório de logs: " + e.getMessage());
        }

        // Deleta o login-init.log caso exista, pois não é mais necessário
        try {
            Files.deleteIfExists(INIT_LOG);
        } catch (IOException e) {
            System.err.println("Falha ao deletar login-init.log legado: " + e.getMessage());
        }

        // Verifica se app-logs.html é um arquivo legado/texto plano e limpa se necessário
        if (Files.exists(HTML_LOG)) {
            try {
                String firstLine = "";
                try (java.io.BufferedReader reader = Files.newBufferedReader(HTML_LOG, java.nio.charset.StandardCharsets.ISO_8859_1)) {
                    firstLine = reader.readLine();
                }
                if (firstLine != null && !firstLine.trim().toLowerCase(Locale.ROOT).startsWith("<html")) {
                    Files.delete(HTML_LOG);
                    System.out.println("Arquivo de log legado app-logs.html removido para recriação limpa.");
                }
            } catch (Exception e) {
                System.err.println("Erro ao verificar/limpar log legado: " + e.getMessage());
            }
        }

        Logger logger = LoggerFactory.getLogger(LoggingInitializer.class);
        logger.info("Inicializando logging antes do login. Diretório: {}", LOG_DIR.toAbsolutePath());

        limparArquivosAntigos();
    }

    /**
     * Remove automaticamente da pasta Documents/logs:
     * 1) Arquivos de log com mais de 10 dias;
     * 2) Arquivos de versões anteriores (MotelInteligente-*.exe/.jar, temporários de update e updater.bat antigo).
     * Nunca altera application.properties nem imagens/backups.
     */
    public static void limparArquivosAntigos() {
        if (!Files.isDirectory(LOG_DIR)) {
            return;
        }

        // Remove qualquer session.tmp legado ou sessão criptografada expirada (> 2 min)
        SessaoSegura.limparSessoesExpiradasOuLegadas();

        Logger logger = LoggerFactory.getLogger(LoggingInitializer.class);
        Instant limiteLogs = Instant.now().minus(DIAS_RETENCAO_LOGS, ChronoUnit.DAYS);
        Instant limiteUpdater = Instant.now().minus(10, ChronoUnit.MINUTES);
        Path executavelAtual = obterExecutavelAtual();

        int logsRemovidos = 0;
        int versoesRemovidas = 0;

        try (Stream<Path> stream = Files.list(LOG_DIR)) {
            for (Path arquivo : (Iterable<Path>) stream::iterator) {
                if (!Files.isRegularFile(arquivo)) {
                    continue;
                }

                String nomeLower = arquivo.getFileName().toString().toLowerCase(Locale.ROOT);

                // Proteção explícita: nunca excluir arquivos de configuração, mídia ou trava de instância
                if (nomeLower.equals("application.properties")
                        || nomeLower.endsWith(".properties")
                        || nomeLower.endsWith(".lock")
                        || nomeLower.endsWith(".port")
                        || nomeLower.endsWith(".jpg")
                        || nomeLower.endsWith(".jpeg")
                        || nomeLower.endsWith(".png")
                        || nomeLower.endsWith(".ico")
                        || nomeLower.endsWith(".sql")) {
                    continue;
                }

                // 1) Versões anteriores ou restos de atualização na pasta logs
                if (ehArquivoVersaoAntiga(nomeLower)) {
                    if (ehMesmoArquivo(arquivo, executavelAtual)) {
                        continue;
                    }
                    try {
                        // Para updater.bat / updater.ps1, aguarda 10 min para não interferir em uma atualização em andamento
                        if (nomeLower.equals("updater.bat") || nomeLower.equals("updater.ps1")) {
                            Instant mod = Files.getLastModifiedTime(arquivo).toInstant();
                            if (!mod.isBefore(limiteUpdater)) {
                                continue;
                            }
                        }
                        if (Files.deleteIfExists(arquivo)) {
                            versoesRemovidas++;
                        }
                    } catch (Exception e) {
                        logger.debug("Não foi possível remover arquivo de versão antiga {}: {}", nomeLower, e.getMessage());
                    }
                    continue;
                }

                // 2) Arquivos de log com mais de 10 dias
                if (ehArquivoDeLog(nomeLower)) {
                    try {
                        Instant ultimaModificacao = Files.getLastModifiedTime(arquivo).toInstant();
                        if (ultimaModificacao.isBefore(limiteLogs)) {
                            if (Files.deleteIfExists(arquivo)) {
                                logsRemovidos++;
                            }
                        }
                    } catch (Exception e) {
                        logger.debug("Não foi possível remover log antigo {}: {}", nomeLower, e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("Erro ao percorrer pasta de logs para limpeza automática: {}", e.getMessage());
        }

        if (logsRemovidos > 0 || versoesRemovidas > 0) {
            logger.info("Limpeza automática da pasta logs concluída: {} log(s) (> {} dias) e {} arquivo(s) de versão antiga removidos.",
                    logsRemovidos, DIAS_RETENCAO_LOGS, versoesRemovidas);
        }
    }

    private static boolean ehArquivoVersaoAntiga(String nomeLower) {
        if (nomeLower.equals("updater.bat") || nomeLower.equals("updater.ps1")) {
            return true;
        }
        boolean prefixoApp = nomeLower.startsWith("motelinteligente")
                || nomeLower.startsWith("sistemamotel");
        if (!prefixoApp) {
            return false;
        }
        return nomeLower.endsWith(".exe")
                || nomeLower.endsWith(".jar")
                || nomeLower.endsWith(".tmp")
                || nomeLower.endsWith(".part")
                || nomeLower.endsWith(".download")
                || nomeLower.endsWith(".downloading");
    }

    private static boolean ehArquivoDeLog(String nomeLower) {
        if (nomeLower.endsWith(".log") || nomeLower.endsWith(".html") || nomeLower.endsWith(".out")) {
            return true;
        }
        if (nomeLower.equals("update_log.txt")) {
            return true;
        }
        return nomeLower.contains("log") && (nomeLower.endsWith(".txt") || nomeLower.endsWith(".gz") || nomeLower.endsWith(".zip"));
    }

    private static Path obterExecutavelAtual() {
        try {
            URI uri = LoggingInitializer.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            String uriStr = uri.toString();
            // Em Spring Boot fat-jar/exe, a URI pode vir como jar:nested:/C:/.../MotelInteligente-1.1.42.exe/!BOOT-INF/...
            if (uriStr.startsWith("jar:")) {
                int excl = uriStr.indexOf('!');
                String inner = (excl > 0) ? uriStr.substring(4, excl) : uriStr.substring(4);
                if (inner.startsWith("nested:")) {
                    inner = "file:" + inner.substring("nested:".length());
                }
                return Paths.get(URI.create(inner)).toAbsolutePath().normalize();
            }
            return Paths.get(uri).toAbsolutePath().normalize();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean ehMesmoArquivo(Path a, Path b) {
        if (a == null || b == null) {
            return false;
        }
        try {
            return Files.isSameFile(a, b);
        } catch (Exception e) {
            return a.toAbsolutePath().normalize().equals(b.toAbsolutePath().normalize());
        }
    }
}
