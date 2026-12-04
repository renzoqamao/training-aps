package com.activiti.extension.api;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Puente del servlet {@code /api} hacia {@code com.capacitacion.api.supervision} (ver el módulo comun). */
@Configuration
@ComponentScan("com.capacitacion.api.supervision")
public class SupervisionApiConfiguration {
}
