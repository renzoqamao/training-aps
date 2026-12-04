package com.capacitacion.grupos;

import com.capacitacion.comun.CapacidadPropia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Capacidad de este módulo; el módulo comun la registra en APS al arrancar. */
@Configuration
public class GruposCapacidades {

    /** Poner o quitar el jefe de los grupos funcionales de la tenencia sin ser administrador. */
    public static final String GROUP_MANAGER = "custom-group-manager";

    @Bean
    CapacidadPropia capacidadJefesDeGrupo() {
        return CapacidadPropia.de(GROUP_MANAGER, false);
    }
}
