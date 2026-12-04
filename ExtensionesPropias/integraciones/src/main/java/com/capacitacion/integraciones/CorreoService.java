package com.capacitacion.integraciones;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.activiti.engine.delegate.DelegateExecution;
import org.activiti.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.activiti.engine.impl.context.Context;
import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Correo desde el BPMN que <b>nunca detiene el proceso</b>. La tarea de correo de APS sí lo detiene: un fallo de SMTP
 * deshace la operación (iniciar, completar) y el editor de APS descarta {@code ignoreException} al importar el BPMN.
 * Usa el mismo servidor que APS ({@code email.*} de activiti-app.properties). El resultado queda en {@value #VARIABLE}:
 * {@code ENVIADO}, {@code SIN DESTINATARIO} o {@code ERROR <motivo>}.
 *
 * <p>Los textos admiten {@code {variable}}: se reemplaza por la variable del proceso (vacío si no existe; en el html,
 * escapada). Así una variable que falta no rompe la expresión.
 */
@Service
public class CorreoService {

    public static final String VARIABLE = "correoResultado";
    private static final Logger log = LoggerFactory.getLogger(CorreoService.class);
    private static final Pattern MARCA = Pattern.compile("\\{([A-Za-z0-9_]+)}");

    public String enviar(DelegateExecution ex, String para, String cc, String asunto, String html) {
        String r;
        try {
            String to = rellenar(ex, para, false).trim();
            if (to.isEmpty()) {
                r = "SIN DESTINATARIO";
            } else {
                mandar(to, rellenar(ex, cc, false).trim(), rellenar(ex, asunto, false), rellenar(ex, html, true));
                r = "ENVIADO";
            }
        } catch (Exception e) {
            log.warn("No se pudo enviar el correo de la instancia {}: {}", ex.getProcessInstanceId(), e.toString());
            r = "ERROR " + e.getMessage();
        }
        ex.setVariable(VARIABLE, r);
        return r;
    }

    static String rellenar(DelegateExecution ex, String plantilla, boolean escapar) {
        if (plantilla == null) return "";
        Matcher m = MARCA.matcher(plantilla);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            Object v = ex.getVariable(m.group(1));
            // shortcut: fechas en la zona horaria del servidor; pasar a la de las reglas si se necesita otra
            String s = v == null ? "" : v instanceof Date d ? new SimpleDateFormat("dd/MM/yyyy").format(d) : v.toString();
            m.appendReplacement(sb, Matcher.quoteReplacement(escapar ? StringEscapeUtils.escapeHtml4(s) : s));
        }
        return m.appendTail(sb).toString();
    }

    private static void mandar(String para, String cc, String asunto, String html) throws Exception {
        ProcessEngineConfigurationImpl c = Context.getProcessEngineConfiguration();
        Properties p = new Properties();
        p.put("mail.smtp.host", c.getMailServerHost());
        p.put("mail.smtp.port", String.valueOf(c.getMailServerPort()));
        p.put("mail.smtp.connectiontimeout", "5000"); // un SMTP caído no debe colgar la petición del usuario
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
        // con ssl y tls a la vez (p. ej. gmail 587) va STARTTLS; SSL directo sólo sin tls o en el 465
        boolean tls = c.getMailServerUseTLS();
        if (c.getMailServerUseSSL() && (!tls || c.getMailServerPort() == 465)) p.put("mail.smtp.ssl.enable", "true");
        else if (tls) p.put("mail.smtp.starttls.enable", "true");
        String usuario = c.getMailServerUsername();
        Session s;
        if (usuario != null && !usuario.isBlank()) {
            p.put("mail.smtp.auth", "true");
            String clave = c.getMailServerPassword();
            s = Session.getInstance(p, new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(usuario, clave);
                }
            });
        } else {
            s = Session.getInstance(p);
        }
        MimeMessage m = new MimeMessage(s);
        m.setFrom(new InternetAddress(c.getMailServerDefaultFrom()));
        m.setRecipients(Message.RecipientType.TO, InternetAddress.parse(para));
        if (!cc.isEmpty()) m.setRecipients(Message.RecipientType.CC, InternetAddress.parse(cc));
        m.setSubject(asunto, "UTF-8");
        m.setContent(html, "text/html; charset=UTF-8");
        Transport.send(m);
    }
}
