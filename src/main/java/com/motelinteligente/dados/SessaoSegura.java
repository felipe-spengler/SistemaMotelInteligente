package com.motelinteligente.dados;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Gerencia a sessão temporária de auto-login pós-atualização com criptografia
 * autenticada AES-256-GCM vinculada à máquina, validade máxima de 2 minutos e
 * exclusão imediata (com sobrescrita) após o consumo.
 */
public final class SessaoSegura {

    private static final Logger logger = LoggerFactory.getLogger(SessaoSegura.class);
    private static final String ALGO_GCM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final long VALIDADE_MS = 2 * 60 * 1000L; // 2 minutos
    private static final String SALT_INTERNO = "MI#2026!AutoUpdate$Session@Key#9f4a";

    private static final Path LOG_DIR = Paths.get(System.getProperty("user.home"), "Documents", "logs");
    private static final Path SESSION_FILE = LOG_DIR.resolve(".mi_session.tmp");

    private SessaoSegura() {
    }

    /**
     * Salva usuário e senha criptografados em Documents/logs/.mi_session.tmp
     * com timestamp de expiração de 2 minutos.
     */
    public static void salvarSessao(String usuario, String senha) {
        if (usuario == null || usuario.isEmpty() || senha == null || senha.isEmpty()) {
            return;
        }
        try {
            Files.createDirectories(LOG_DIR);
            limparArquivoSeguro(SESSION_FILE);

            String payload = System.currentTimeMillis() + "\n" + usuario + "\n" + senha;
            byte[] plainBytes = payload.getBytes(StandardCharsets.UTF_8);

            byte[] iv = new byte[IV_LENGTH];
            new SecureRandom().nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGO_GCM);
            cipher.init(Cipher.ENCRYPT_MODE, derivarChaveMaquina(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plainBytes);

            ByteBuffer buffer = ByteBuffer.allocate(iv.length + cipherBytes.length);
            buffer.put(iv);
            buffer.put(cipherBytes);

            Files.write(SESSION_FILE, buffer.array());

            // Marca como oculto no Windows para não chamar atenção na pasta logs
            try {
                Files.setAttribute(SESSION_FILE, "dos:hidden", true);
            } catch (Exception ignored) {
            }

            Arrays.fill(plainBytes, (byte) 0);
            logger.info("Sessão temporária criptografada (AES-256-GCM) salva para auto-login pós-atualização.");
        } catch (Exception e) {
            logger.error("Erro ao salvar sessão segura: {}", e.getMessage());
        }
    }

    /**
     * Lê e descriptografa a sessão temporária, excluindo o arquivo do disco
     * IMEDIATAMENTE (antes mesmo de retornar as credenciais).
     * Retorna null se o arquivo não existir, estiver corrompido, for de outra máquina
     * ou tiver mais de 2 minutos.
     */
    public static String[] consumirSessao() {
        byte[] raw = null;
        try {
            if (!Files.exists(SESSION_FILE)) {
                return null;
            }
            raw = Files.readAllBytes(SESSION_FILE);
        } catch (Exception e) {
            logger.warn("Falha ao ler sessão temporária: {}", e.getMessage());
            return null;
        } finally {
            // Exclui imediatamente da máquina ANTES de qualquer tentativa de login
            limparQualquerSessaoResidual();
        }

        if (raw == null || raw.length <= IV_LENGTH + 16) {
            return null;
        }

        try {
            byte[] iv = Arrays.copyOfRange(raw, 0, IV_LENGTH);
            byte[] cipherBytes = Arrays.copyOfRange(raw, IV_LENGTH, raw.length);

            Cipher cipher = Cipher.getInstance(ALGO_GCM);
            cipher.init(Cipher.DECRYPT_MODE, derivarChaveMaquina(), new GCMParameterSpec(TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);

            String decoded = new String(plainBytes, StandardCharsets.UTF_8);
            Arrays.fill(plainBytes, (byte) 0);

            String[] parts = decoded.split("\n", 3);
            if (parts.length != 3) {
                return null;
            }

            long createdAt = Long.parseLong(parts[0]);
            long idade = System.currentTimeMillis() - createdAt;
            if (idade < 0 || idade > VALIDADE_MS) {
                logger.info("Sessão temporária expirada ({} ms), ignorada por segurança.", idade);
                return null;
            }

            return new String[]{parts[1], parts[2]};
        } catch (Exception e) {
            logger.warn("Sessão temporária inválida ou incompatível com esta máquina.");
            return null;
        }
    }

    /**
     * Limpa sempre arquivos legados session.tmp (em texto/Base64) e remove
     * .mi_session.tmp somente se já tiver passado do prazo de 2 minutos.
     * Seguro para ser chamado no startup antes de checkAutoLogin().
     */
    public static void limparSessoesExpiradasOuLegadas() {
        limparLegados();
        try {
            if (Files.exists(SESSION_FILE)) {
                long mod = Files.getLastModifiedTime(SESSION_FILE).toMillis();
                if ((System.currentTimeMillis() - mod) > VALIDADE_MS) {
                    limparArquivoSeguro(SESSION_FILE);
                }
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Remove com sobrescrita o arquivo novo (.mi_session.tmp) e também limpa
     * qualquer arquivo legado session.tmp que tenha sobrado na pasta logs,
     * pasta atual ou Área de Trabalho.
     */
    public static void limparQualquerSessaoResidual() {
        limparArquivoSeguro(SESSION_FILE);
        limparLegados();
    }

    private static void limparLegados() {
        limparArquivoSeguro(LOG_DIR.resolve("session.tmp"));
        limparArquivoSeguro(Paths.get("session.tmp"));

        String userHome = System.getProperty("user.home");
        if (userHome != null) {
            limparArquivoSeguro(Paths.get(userHome, "Desktop", "session.tmp"));
            limparArquivoSeguro(Paths.get(userHome, "OneDrive", "Desktop", "session.tmp"));
            limparArquivoSeguro(Paths.get(userHome, "OneDrive", "Área de Trabalho", "session.tmp"));
        }

        String exeDir = System.getProperty("launch4j.exedir");
        if (exeDir != null && !exeDir.isEmpty()) {
            limparArquivoSeguro(Paths.get(exeDir, "session.tmp"));
        }
    }

    private static void limparArquivoSeguro(Path path) {
        if (path == null) {
            return;
        }
        try {
            if (Files.exists(path) && Files.isRegularFile(path)) {
                try {
                    long size = Files.size(path);
                    if (size > 0 && size < 65536) {
                        byte[] zeros = new byte[(int) size];
                        Files.write(path, zeros);
                    }
                } catch (Exception ignored) {
                }
                Files.deleteIfExists(path);
            }
        } catch (Exception e) {
            logger.debug("Não foi possível remover arquivo residual {}: {}", path, e.getMessage());
        }
    }

    private static SecretKeySpec derivarChaveMaquina() throws Exception {
        String computerName = System.getenv("COMPUTERNAME");
        if (computerName == null) {
            computerName = System.getenv("HOSTNAME");
        }
        String fingerprint = SALT_INTERNO
                + "|" + System.getProperty("user.name", "")
                + "|" + System.getProperty("user.home", "")
                + "|" + System.getProperty("os.name", "")
                + "|" + System.getProperty("os.arch", "")
                + "|" + (computerName != null ? computerName : "");

        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = sha256.digest(fingerprint.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }
}
