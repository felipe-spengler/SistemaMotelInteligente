package com.motelinteligente.service;

import com.motelinteligente.telas.DialogLicenca;
import com.motelinteligente.telas.NotificacaoMensalidade;
import java.io.File;
import java.io.FileInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MensalidadeService {

    private static final Logger logger = LoggerFactory.getLogger(MensalidadeService.class);
    private static final MensalidadeService INSTANCE = new MensalidadeService();

    public static MensalidadeService getInstance() {
        return INSTANCE;
    }

    /**
     * Obtém a propriedade SISTEMA configurada no application.properties do usuário
     */
    public String getSistemaProperty() {
        Properties props = new Properties();
        String userHome = System.getProperty("user.home");
        String path = userHome + File.separator + "Documents"
                + File.separator + "logs" + File.separator + "application.properties";

        try (FileInputStream fis = new FileInputStream(path)) {
            props.load(fis);
            String sistema = props.getProperty("SISTEMA", "SistemaDesconhecido");
            String sistemaLower = sistema.toLowerCase();
            return URLEncoder.encode(sistemaLower, StandardCharsets.UTF_8.toString());
        } catch (Exception e) {
            logger.error("Erro ao ler application.properties em {}", path, e);
            return "SistemaDesconhecido";
        }
    }

    /**
     * Verifica periodicamente (a cada 3h) a licença/mensalidade (online + espelho local assinado):
     * - Em dia: apenas atualiza o espelho local silenciosamente.
     * - Próximo vencimento (dia 8..10) ou atraso leve (< 75 dias): exibe notificação discreta no canto.
     * - Aviso crítico (75..89 dias de atraso — últimos 15 dias): exibe alerta vermelho destacado.
     * - Bloqueado (>= 90 dias ou falha de integridade): ativa bloqueio de novas locações e exibe aviso.
     */
    public void verificarMensalidade() {
        try {
            LicencaService licencaService = LicencaService.getInstance();
            LicencaService.StatusLicenca status = licencaService.verificarLicenca(true);
            final String redirectUrl = licencaService.getUrlPagamento();

            switch (status.getEstado()) {
                case EM_DIA:
                    return;

                case PROXIMO_VENCIMENTO:
                    SwingUtilities.invokeLater(() -> new NotificacaoMensalidade(
                            "O vencimento da Mensalidade está próximo (dia 10).\nDeseja pagar agora?",
                            redirectUrl));
                    break;

                case ATRASO_LEVE:
                    SwingUtilities.invokeLater(() -> new NotificacaoMensalidade(
                            "Sua mensalidade está em atraso.\nPor favor, regularize o pagamento para evitar interrupções.\nDeseja pagar agora?",
                            redirectUrl));
                    break;

                case AVISO_CRITICO:
                    SwingUtilities.invokeLater(() -> DialogLicenca.mostrarAvisoCritico(null, status));
                    break;

                case BLOQUEADO_ATRASO:
                case BLOQUEADO_ADULTERADA:
                case BLOQUEADO_RELOGIO:
                case BLOQUEADO_SEM_VALIDACAO:
                    if (licencaService.podeExibirPopupBloqueioAgora()) {
                        SwingUtilities.invokeLater(() -> DialogLicenca.mostrarBloqueio(null, status, true));
                    }
                    break;
            }
        } catch (Exception e) {
            logger.error("Erro ao verificar mensalidade/licença: {}", e.getMessage(), e);
        }
    }
}
