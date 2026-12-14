package com.motelinteligente.dados;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.AppenderBase;
import com.motelinteligente.service.ErroRemotoService;

/**
 * Appender Logback leve que encaminha automaticamente eventos de nível ERROR
 * para a tabela `sistema_erros` no banco remoto (via ErroRemotoService),
 * permitindo acompanhar erros de todas as unidades direto no Sistema Gerente.
 */
public class RemotoErrorAppender extends AppenderBase<ILoggingEvent> {

    @Override
    protected void append(ILoggingEvent event) {
        if (event == null || event.getLevel() == null || !event.getLevel().isGreaterOrEqual(Level.ERROR)) {
            return;
        }
        try {
            String loggerName = event.getLoggerName();
            String msg = event.getFormattedMessage();
            String stack = formatarStack(event.getThrowableProxy());
            ErroRemotoService.registrar(event.getLevel().toString(), loggerName, msg, stack);
        } catch (Throwable ignored) {
            // Nunca propaga exceção para não interferir no logging principal
        }
    }

    private String formatarStack(IThrowableProxy tp) {
        if (tp == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        IThrowableProxy atual = tp;
        int depth = 0;
        while (atual != null && depth < 3) {
            if (depth > 0) {
                sb.append("\nCaused by: ");
            }
            sb.append(atual.getClassName());
            if (atual.getMessage() != null) {
                sb.append(": ").append(atual.getMessage());
            }
            StackTraceElementProxy[] frames = atual.getStackTraceElementProxyArray();
            if (frames != null) {
                int limite = Math.min(frames.length, 15);
                for (int i = 0; i < limite; i++) {
                    sb.append("\n  ").append(frames[i].toString());
                }
                if (frames.length > limite) {
                    sb.append("\n  ... +").append(frames.length - limite).append(" linhas");
                }
            }
            atual = atual.getCause();
            depth++;
        }
        return sb.toString();
    }
}
