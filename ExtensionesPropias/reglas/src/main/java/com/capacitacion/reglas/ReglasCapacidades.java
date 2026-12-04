package com.capacitacion.reglas;

import com.capacitacion.comun.CapacidadPropia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Capacidades de este módulo; el módulo comun las registra en APS al arrancar. */
@Configuration
public class ReglasCapacidades {

    /** Completar tareas de procesos con aprobación restringida aunque no le hayan sido asignadas. */
    public static final String TASK_APPROVER = "custom-task-approver";
    /** Reasignar tareas de procesos con reasignación restringida (si además puede verlas). */
    public static final String TASK_REASSIGN = "custom-task-reassign";
    /** La del módulo supervision: se nombra por texto para no depender de ese jar. */
    static final String TASK_SUPERVISOR = "custom-task-supervisor";

    @Bean
    CapacidadPropia capacidadAprobador() {
        return CapacidadPropia.de(TASK_APPROVER, false);
    }

    @Bean
    CapacidadPropia capacidadReasignador() {
        return CapacidadPropia.de(TASK_REASSIGN, false);
    }
}
