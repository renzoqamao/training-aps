package com.capacitacion.supervision;

import com.capacitacion.comun.CapacidadPropia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Capacidad de este módulo; el módulo comun la registra en APS al arrancar. */
@Configuration
public class SupervisionCapacidades {

    /** Reasignar o liberar cualquier tarea activa de la tenencia, sin poder completarla. */
    public static final String TASK_SUPERVISOR = "custom-task-supervisor";

    /** true: con el módulo historico, el supervisor ve todas las tareas para encontrar las que debe mover. */
    @Bean
    CapacidadPropia capacidadSupervisor() {
        return CapacidadPropia.de(TASK_SUPERVISOR, true);
    }
}
