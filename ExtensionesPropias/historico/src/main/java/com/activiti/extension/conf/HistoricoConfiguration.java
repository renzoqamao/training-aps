package com.activiti.extension.conf;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Puente del contexto principal hacia {@code com.capacitacion.historico} (ver el módulo comun). */
@Configuration
@ComponentScan("com.capacitacion.historico")
public class HistoricoConfiguration {
}
