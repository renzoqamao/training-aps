package com.activiti.extension.bean;

import com.capacitacion.integraciones.CorreoService;
import org.activiti.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;

/**
 * Correo desde el BPMN sin detener el proceso si el SMTP falla:
 * {@code ${customCorreo.enviar(execution, '{correoSolicitante}', '{correoCompras}', 'Pedido {numero}', '<p>Monto: {monto}</p>')}}.
 * Ver {@link CorreoService}.
 */
@Component("customCorreo")
public class CustomCorreo {

    private final CorreoService correo;

    public CustomCorreo(CorreoService correo) {
        this.correo = correo;
    }

    public String enviar(DelegateExecution execution, String para, String cc, String asunto, String html) {
        return correo.enviar(execution, para, cc, asunto, html);
    }
}
