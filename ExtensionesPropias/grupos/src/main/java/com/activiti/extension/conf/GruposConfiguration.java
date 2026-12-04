package com.activiti.extension.conf;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Puente del contexto principal hacia {@code com.capacitacion.grupos} (ver el módulo comun). */
@Configuration
@ComponentScan("com.capacitacion.grupos")
public class GruposConfiguration {
}
