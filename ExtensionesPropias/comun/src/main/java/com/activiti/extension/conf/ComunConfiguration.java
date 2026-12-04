package com.activiti.extension.conf;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Puente hacia {@code com.capacitacion.comun}. En su contexto principal APS sólo busca clases en
 * {@code com.activiti.extension.conf} y {@code com.activiti.extension.bean}; esta clase le pide que cargue también los
 * servicios de este módulo. Cada módulo tiene la suya, con un nombre distinto (dos clases con el mismo nombre completo
 * en dos jars chocan).
 */
@Configuration
@ComponentScan("com.capacitacion.comun")
public class ComunConfiguration {
}
