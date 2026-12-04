package com.activiti.extension.bean;

import com.capacitacion.integraciones.AcsPublicador;
import org.activiti.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;

/**
 * Publicación en ACS desde el BPMN, sin detener el proceso si ACS falla:
 * {@code activiti:expression="${customAcs.publicar(execution, 'Compras/'.concat(numero))}"}. Ver {@link AcsPublicador}.
 */
@Component("customAcs")
public class CustomAcs {

    private final AcsPublicador publicador;

    public CustomAcs(AcsPublicador publicador) {
        this.publicador = publicador;
    }

    public String publicar(DelegateExecution execution, String carpeta) {
        return publicador.publicar(execution, carpeta);
    }
}
