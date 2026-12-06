package com.motelinteligente.dados;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Autowired;

import javax.swing.JOptionPane;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.swing.SwingUtilities;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@SpringBootApplication(exclude = { DataSourceAutoConfiguration.class })
@EnableScheduling // Habilita o agendamento de tarefas
public class MotelInteligenteApplication {

    private static final Logger logger = LoggerFactory.getLogger(MotelInteligenteApplication.class);

    @Autowired
    private DatabaseSynchronizer databaseSynchronizer;

    public static void main(String[] args) {
        SSLUtil.disableSSLCertificateChecking();

        // Substituindo SpringApplication.run(...) para configurar a porta externa
        SpringApplication app = new SpringApplication(MotelInteligenteApplication.class);
        // app.setDefaultProperties(
        // Collections.singletonMap("server.port", portaExterna)
        // );
        app.run(args);
        new VerificaComandosRemotos().start();

        try {
            URL url = URI.create("http://checkip.amazonaws.com/").toURL();
            URLConnection con = url.openConnection();
            BufferedReader reader = new BufferedReader(new InputStreamReader(con.getInputStream()));
            String externalIP = reader.readLine();
            System.out.println("IP externo é: " + externalIP);
            reader.close();

            try (Connection link = new fazconexao().conectar();
                    PreparedStatement statement = link.prepareStatement("SELECT meuip FROM configuracoes");
                    ResultSet resultado = statement.executeQuery()) {

                if (resultado.next()) {
                    String meuip = resultado.getString("meuip");
                    if ((meuip == null) || (!meuip.equals(externalIP))) {
                        String sql = "UPDATE configuracoes SET meuip = ?";
                        try (PreparedStatement statementUpdate = link.prepareStatement(sql)) {
                            statementUpdate.setString(1, externalIP);
                            statementUpdate.executeUpdate();
                        }
                    }
                }
            } catch (SQLException e) {
                JOptionPane.showMessageDialog(null, "Erro de SQL: " + e.getMessage());
            }
        } catch (IOException e) {
            JOptionPane.showMessageDialog(null, "Erro de E/S: " + e.getMessage());
        }
    }
}

@Component
class Agendamentos {

    private static final Logger logger = LoggerFactory.getLogger(Agendamentos.class);

    @Autowired
    private DatabaseSynchronizer databaseSynchronizer;
    @Autowired
    private TelaSistemaModerno telaSistema;

    @Scheduled(cron = "0 0 14 * * ?")
    public void agendarDuranteDia() {
        logger.info("Executando tarefas agendadas das 14:00.");
        try {
            LoggingInitializer.limparArquivosAntigos();
            databaseSynchronizer.sincronizarBanco(null);
            if (telaSistema.temNovaVersaoDisponivel()) {
                SwingUtilities.invokeLater(() -> {
                    exibirPromptAtualizacao();
                });
            }
        } catch (Exception e) {
            logger.error("Erro nas tarefas agendadas: " + e.getMessage());
        }
    }

    private void exibirPromptAtualizacao() {
        Object[] options = {"Atualizar Agora", "Atualizar em 5 Minutos"};
        
        int escolha = JOptionPane.showOptionDialog(
            null,
            "Uma nova atualização do sistema está disponível.\nDeseja atualizar agora ou aguardar 5 minutos?",
            "Atualização do Sistema",
            JOptionPane.YES_NO_CANCEL_OPTION,
            JOptionPane.QUESTION_MESSAGE,
            null,
            options,
            options[0]
        );

        if (escolha == JOptionPane.YES_OPTION) {
            iniciarAtualizacao();
        } else {
            // Qualquer outra escolha (5 Minutos, Cancelar ou Fechar o diálogo no "X")
            // agenda o timer de 5 minutos
            javax.swing.Timer timer = new javax.swing.Timer(300000, e -> iniciarAtualizacao());
            timer.setRepeats(false);
            timer.start();
            JOptionPane.showMessageDialog(
                null,
                "A atualização foi adiada em 5 minutos. O sistema atualizará automaticamente após esse período.",
                "Atualização Agendada",
                JOptionPane.INFORMATION_MESSAGE
            );
        }
    }

    private void iniciarAtualizacao() {
        telaSistema.setVisible(true);
        telaSistema.iniciarVerificacao();
    }

}