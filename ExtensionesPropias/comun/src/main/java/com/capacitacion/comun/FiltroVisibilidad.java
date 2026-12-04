package com.capacitacion.comun;

import com.activiti.domain.idm.User;
import org.activiti.engine.history.HistoricProcessInstanceQuery;
import org.activiti.engine.history.HistoricTaskInstanceQuery;

/**
 * Recorta lo que ve quien tiene una capacidad propia que "ve todo" (custom-historic-all, custom-task-supervisor).
 * Los módulos historico y supervision lo usan si hay uno instalado (módulo ambitos); si no, no recortan nada.
 */
public interface FiltroVisibilidad {

    /** Añade a la consulta de instancias las condiciones del usuario. */
    void procesos(HistoricProcessInstanceQuery q, User usuario);

    /** Añade a la consulta de tareas las condiciones del usuario. */
    void tareas(HistoricTaskInstanceQuery q, User usuario);

    /** ¿La instancia activa queda dentro de lo que el usuario puede ver? */
    boolean permite(String processInstanceId, User usuario);
}
