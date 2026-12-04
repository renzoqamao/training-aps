package com.activiti.extension.api;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Puente hacia {@code com.capacitacion.api.comun}. Los controladores REST viven en el contexto del servlet
 * {@code /api}, que sólo busca clases en {@code com.activiti.extension.api}. Ese contexto es hijo del principal: los
 * controladores pueden usar los servicios del puente {@code conf}.
 */
@Configuration
@ComponentScan("com.capacitacion.api.comun")
public class ComunApiConfiguration {
}
