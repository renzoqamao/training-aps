package com.activiti.service.runtime;

import com.activiti.model.common.ResultListDataRepresentation;
import com.activiti.model.runtime.ProcessInstanceRepresentation;
import com.activiti.model.runtime.QueryVariable;
import com.activiti.model.runtime.TaskRepresentation;
import org.activiti.engine.history.HistoricProcessInstance;
import org.activiti.engine.history.HistoricProcessInstanceQuery;
import org.activiti.engine.history.HistoricTaskInstance;
import org.activiti.engine.history.HistoricTaskInstanceQuery;

import java.util.List;

/**
 * Puente a los métodos {@code protected} de los servicios de APS que implementan
 * {@code POST /api/enterprise/historic-*}/query. Está en el MISMO paquete que esos servicios (por eso puede llamarlos) y
 * permite que el módulo historico reutilice su lógica exacta (filtros por variables, conversión de la respuesta y
 * paginación) en lugar de copiarla.
 *
 * <p>shortcut: depende de firmas internas de APS 24.4.0; si cambian, falla al compilar contra la nueva versión.
 */
public final class HistoricoBridge {

    private HistoricoBridge() {
    }

    public static void addVariables(AlfrescoProcessInstanceQueryService s, HistoricProcessInstanceQuery q, List<QueryVariable> v) {
        s.addVariables(q, v);
    }

    public static List<HistoricProcessInstance> processInstancesPage(AlfrescoProcessInstanceQueryService s,
                                                                     HistoricProcessInstanceQuery q, PageInfo page) {
        return s.getProcessInstancesPage(q, page);
    }

    public static ResultListDataRepresentation<ProcessInstanceRepresentation> processInstancesResult(
            AlfrescoProcessInstanceQueryService s, List<HistoricProcessInstance> instancias, HistoricProcessInstanceQuery q, PageInfo page) {
        return s.getProcessInstancesPageRepresentation(s.convertInstanceList(instancias), q, page);
    }

    public static void addTaskVariables(AlfrescoTaskQueryService s, HistoricTaskInstanceQuery q, List<QueryVariable> v) {
        s.addTaskVariables(q, v);
    }

    public static void addProcessVariables(AlfrescoTaskQueryService s, HistoricTaskInstanceQuery q, List<QueryVariable> v) {
        s.addProcessVariables(q, v);
    }

    public static ResultListDataRepresentation<TaskRepresentation> tasksResult(
            AlfrescoTaskQueryService s, List<HistoricTaskInstance> tareas, HistoricTaskInstanceQuery q, PageInfo page) {
        return s.getTaskRepresentationsPage(s.convertTasksToTaskRepresentations(tareas, q, false), q, page);
    }
}
