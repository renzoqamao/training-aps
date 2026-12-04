package com.capacitacion.historico;

import com.capacitacion.comun.CapacidadPropia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Capacidad de este módulo; el módulo comun la registra en APS al arrancar. */
@Configuration
public class HistoricoCapacidades {

    /** Consultar el histórico de TODAS las instancias de la tenencia, no sólo aquellas en las que participa el usuario. */
    public static final String HISTORIC_ALL = "custom-historic-all";

    @Bean
    CapacidadPropia capacidadHistoricoTodo() {
        return CapacidadPropia.de(HISTORIC_ALL, true);
    }
}
