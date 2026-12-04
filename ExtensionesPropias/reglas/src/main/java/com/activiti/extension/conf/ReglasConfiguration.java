package com.activiti.extension.conf;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Puente del contexto principal hacia {@code com.capacitacion.reglas} (ver el módulo comun). Sin endpoints: no hay puente de API. */
@Configuration
@ComponentScan("com.capacitacion.reglas")
public class ReglasConfiguration {
}
