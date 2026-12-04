package com.capacitacion.historico;

import com.activiti.domain.idm.User;
import com.activiti.model.common.ResultListDataRepresentation;
import com.activiti.model.runtime.HistoricProcessInstanceQueryRepresentation;
import com.activiti.model.runtime.HistoricTaskInstanceQueryRepresentation;
import com.activiti.model.runtime.ProcessInstanceRepresentation;
import com.activiti.model.runtime.TaskRepresentation;
import com.activiti.security.SecurityUtils;
import com.activiti.service.api.UserService;
import com.activiti.service.exception.NotPermittedException;
import com.activiti.service.runtime.AlfrescoProcessInstanceQueryService;
import com.activiti.service.runtime.AlfrescoTaskQueryService;
import com.activiti.service.runtime.HistoricoBridge;
import com.activiti.service.runtime.InvolvementQueryHelper;
import com.activiti.service.runtime.PageInfo;
import com.activiti.service.runtime.PermissionService;
import com.activiti.util.TenantHelper;
import com.capacitacion.comun.FiltroVisibilidad;
import com.capacitacion.comun.RegistroCapacidades;
import org.activiti.engine.HistoryService;
import org.activiti.engine.history.HistoricProcessInstance;
import org.activiti.engine.history.HistoricProcessInstanceQuery;
import org.activiti.engine.history.HistoricTaskInstance;
import org.activiti.engine.history.HistoricTaskInstanceQuery;
import org.activiti.engine.history.HistoricVariableInstance;
import org.activiti.engine.impl.persistence.entity.HistoricProcessInstanceEntity;
import org.activiti.engine.impl.persistence.entity.HistoricTaskInstanceEntity;
import org.activiti.engine.impl.persistence.entity.HistoricVariableInstanceEntity;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Réplica de {@code POST /api/enterprise/historic-process-instances/query} y {@code historic-tasks/query} de la API
 * pública de APS 24.4.0: mismo body, mismos filtros en el mismo orden, mismo orden por defecto y valores de
 * {@code sort}, misma paginación ({@code start} = página) y misma respuesta. Los filtros por variables, la conversión y
 * la paginación se delegan en los propios servicios de APS ({@link HistoricoBridge}).
 *
 * <p>Dos diferencias, a propósito:
 * <ol>
 *   <li><b>Visibilidad:</b> con {@value HistoricoCapacidades#HISTORIC_ALL}, o con otra capacidad propia que declare
 *       {@code veTodoElHistorico}, no se aplica el filtro de participación (como a un administrador de la tenencia).
 *       Sin ella, la misma regla que la API pública.</li>
 *   <li><b>Variables:</b> {@code includeProcessVariables} / {@code includeTaskLocalVariables} NO se pasan al motor (en
 *       APS 24.4 su {@code count()} da 500 con la página llena o {@code start > 0}, y {@code query.historic.task.limit}
 *       trunca las filas). Se cargan con una consulta aparte para la página y se ponen en las entidades
 *       ({@code setQueryVariables}), de donde la conversión de APS las lee igual que si vinieran del motor.</li>
 * </ol>
 */
@Service
public class HistoricoService {

    /** Ids por consulta IN al cargar variables (Oracle no admite más de 1000). */
    private static final int LOTE = 1000;

    @Autowired
    private HistoryService historyService;
    @Autowired
    private UserService userService;
    @Autowired
    private PermissionService permissionService;
    @Autowired
    private AlfrescoProcessInstanceQueryService processInstanceQueryService;
    @Autowired
    private AlfrescoTaskQueryService taskQueryService;
    @Autowired
    private RegistroCapacidades capacidades;

    /** Módulo ambitos, si está instalado: recorta lo que ve una capacidad propia que ve todo. */
    @Autowired
    private ObjectProvider<FiltroVisibilidad> filtro;

    /** Igual que la pública, pero las capacidades propias que ven todo cuentan como "administra la tenencia". */
    private boolean veTodoElTenant(User yo) {
        return SecurityUtils.currentUserCanManageTenant(yo.getTenantId()) || capacidades.usuarioVeTodoElHistorico();
    }

    public ResultListDataRepresentation<ProcessInstanceRepresentation> procesos(HistoricProcessInstanceQueryRepresentation r) {
        HistoricProcessInstanceQuery q = historyService.createHistoricProcessInstanceQuery();
        if (r.getProcessInstanceId() != null) q.processInstanceId(r.getProcessInstanceId());
        if (r.getProcessInstanceIds() != null && !r.getProcessInstanceIds().isEmpty()) q.processInstanceIds(new HashSet<>(r.getProcessInstanceIds()));
        if (r.getProcessDefinitionKey() != null) q.processDefinitionKey(r.getProcessDefinitionKey());
        if (r.getProcessDefinitionId() != null) q.processDefinitionId(r.getProcessDefinitionId());
        if (r.getProcessBusinessKey() != null) q.processInstanceBusinessKey(r.getProcessBusinessKey());
        if (r.getInvolvedUser() != null) InvolvementQueryHelper.applyProcessInvolvement(q, Long.valueOf(r.getInvolvedUser()), userService);
        if (r.getSuperProcessInstanceId() != null) q.superProcessInstanceId(r.getSuperProcessInstanceId());
        if (r.getExcludeSubprocesses() != null) q.excludeSubprocesses(r.getExcludeSubprocesses());
        if (r.getFinishedAfter() != null) q.finishedAfter(r.getFinishedAfter());
        if (r.getFinishedBefore() != null) q.finishedBefore(r.getFinishedBefore());
        if (r.getStartedAfter() != null) q.startedAfter(r.getStartedAfter());
        if (r.getStartedBefore() != null) q.startedBefore(r.getStartedBefore());
        if (r.getStartedBy() != null) q.startedBy(r.getStartedBy());
        if (r.getFinished() != null) {
            if (r.getFinished()) q.finished(); else q.unfinished();
        }
        if (r.getVariables() != null) HistoricoBridge.addVariables(processInstanceQueryService, q, r.getVariables());
        if (r.getTenantId() != null) q.processInstanceTenantId(r.getTenantId());
        if (r.getTenantIdLike() != null) q.processInstanceTenantIdLike(r.getTenantIdLike());
        if (Boolean.TRUE.equals(r.getWithoutTenantId())) q.processInstanceWithoutTenantId();

        if (!SecurityUtils.currentUserIsTenantManager()) {
            User yo = SecurityUtils.getCurrentUserObject();
            if (!veTodoElTenant(yo)) InvolvementQueryHelper.applyProcessInvolvement(q, yo.getId(), userService);
            else filtro.ifAvailable(f -> f.procesos(q, yo));
            q.processInstanceTenantId(TenantHelper.getTenantIdForUser(yo));
        }

        String sort = r.getSort();
        if (StringUtils.isNotEmpty(sort)) {
            switch (sort) {
                case "created-desc" -> q.orderByProcessInstanceStartTime().desc();
                case "created-asc" -> q.orderByProcessInstanceStartTime().asc();
                case "ended-desc" -> q.orderByProcessInstanceEndTime().desc();
                case "ended-asc" -> q.orderByProcessInstanceEndTime().asc();
                case "process-instance-id-asc" -> q.orderByProcessInstanceId().asc();
                case "process-instance-id-desc" -> q.orderByProcessInstanceId().desc();
                case "process-definition-id-asc" -> q.orderByProcessDefinitionId().asc();
                case "process-definition-id-desc" -> q.orderByProcessDefinitionId().desc();
                case "business-key-asc" -> q.orderByProcessInstanceBusinessKey().asc();
                case "business-key-desc" -> q.orderByProcessInstanceBusinessKey().desc();
                default -> { } // como la pública: un sort desconocido no ordena
            }
        } else {
            q.orderByProcessInstanceStartTime().desc();
        }

        PageInfo page = PageInfo.getPageInfo(r.getStart(), null, r.getSize());
        List<HistoricProcessInstance> instancias = HistoricoBridge.processInstancesPage(processInstanceQueryService, q, page);
        if (Boolean.TRUE.equals(r.getIncludeProcessVariables())) {
            Map<String, List<HistoricVariableInstanceEntity>> vars = variablesDeProceso(
                    instancias.stream().map(HistoricProcessInstance::getId).collect(Collectors.toSet()));
            for (HistoricProcessInstance p : instancias) {
                ((HistoricProcessInstanceEntity) p).setQueryVariables(vars.getOrDefault(p.getId(), new ArrayList<>()));
            }
        }
        return HistoricoBridge.processInstancesResult(processInstanceQueryService, instancias, q, page);
    }

    public ResultListDataRepresentation<TaskRepresentation> tareas(HistoricTaskInstanceQueryRepresentation r) {
        HistoricTaskInstanceQuery q = historyService.createHistoricTaskInstanceQuery();
        if (r.getTaskId() != null) q.taskId(r.getTaskId());
        if (r.getProcessBusinessKey() != null) q.processInstanceBusinessKey(r.getProcessBusinessKey());
        if (r.getProcessBusinessKeyLike() != null) q.processInstanceBusinessKeyLike(r.getProcessBusinessKeyLike());
        if (r.getProcessDefinitionKey() != null) q.processDefinitionKey(r.getProcessDefinitionKey());
        if (r.getProcessDefinitionKeyLike() != null) q.processDefinitionKeyLike(r.getProcessDefinitionKeyLike());
        if (r.getProcessDefinitionId() != null) q.processDefinitionId(r.getProcessDefinitionId());
        if (r.getProcessDefinitionName() != null) q.processDefinitionName(r.getProcessDefinitionName());
        if (r.getProcessDefinitionNameLike() != null) q.processDefinitionNameLike(r.getProcessDefinitionNameLike());
        if (r.getExecutionId() != null) q.executionId(r.getExecutionId());
        if (r.getTaskName() != null) q.taskName(r.getTaskName());
        if (r.getTaskNameLike() != null) q.taskNameLike(r.getTaskNameLike());
        if (r.getTaskDescription() != null) q.taskDescription(r.getTaskDescription());
        if (r.getTaskDescriptionLike() != null) q.taskDescriptionLike(r.getTaskDescriptionLike());
        if (r.getTaskDefinitionKey() != null) q.taskDefinitionKey(r.getTaskDefinitionKey());
        if (r.getTaskDefinitionKeyLike() != null) q.taskDefinitionKeyLike(r.getTaskDefinitionKeyLike());
        if (r.getTaskDeleteReason() != null) q.taskDeleteReason(r.getTaskDeleteReason());
        if (r.getTaskDeleteReasonLike() != null) q.taskDeleteReasonLike(r.getTaskDeleteReasonLike());
        if (r.getTaskAssignee() != null) q.taskAssignee(r.getTaskAssignee());
        if (r.getTaskAssigneeLike() != null) q.taskAssigneeLike(r.getTaskAssigneeLike());
        if (r.getTaskOwner() != null) q.taskOwner(r.getTaskOwner());
        if (r.getTaskOwnerLike() != null) q.taskOwnerLike(r.getTaskOwnerLike());
        if (r.getTaskInvolvedUser() != null) q.taskInvolvedUser(r.getTaskInvolvedUser());
        if (r.getTaskPriority() != null) q.taskPriority(r.getTaskPriority());
        if (r.getTaskMinPriority() != null) q.taskMinPriority(r.getTaskMinPriority());
        if (r.getTaskMaxPriority() != null) q.taskMaxPriority(r.getTaskMaxPriority());
        if (r.getTaskPriority() != null) q.taskPriority(r.getTaskPriority()); // la pública lo aplica dos veces; inocuo
        if (r.getFinished() != null) {
            if (r.getFinished()) q.finished(); else q.unfinished();
        }
        if (r.getProcessFinished() != null) {
            if (r.getProcessFinished()) q.processFinished(); else q.processUnfinished();
        }
        if (r.getParentTaskId() != null) q.taskParentTaskId(r.getParentTaskId());
        if (r.getDueDate() != null) q.taskDueDate(r.getDueDate());
        if (r.getDueDateAfter() != null) q.taskDueAfter(r.getDueDateAfter());
        if (r.getDueDateBefore() != null) q.taskDueBefore(r.getDueDateBefore());
        if (Boolean.TRUE.equals(r.getWithoutDueDate())) q.withoutTaskDueDate();
        if (r.getTaskCreatedOn() != null) q.taskCreatedOn(r.getTaskCreatedOn());
        if (r.getTaskCreatedBefore() != null) q.taskCreatedBefore(r.getTaskCreatedBefore());
        if (r.getTaskCreatedAfter() != null) q.taskCreatedAfter(r.getTaskCreatedAfter());
        if (r.getTaskCompletedOn() != null) q.taskCompletedOn(r.getTaskCompletedOn());
        if (r.getTaskCompletedBefore() != null) q.taskCompletedBefore(r.getTaskCompletedBefore());
        if (r.getTaskCompletedAfter() != null) q.taskCompletedAfter(r.getTaskCompletedAfter());
        if (r.getTaskVariables() != null) HistoricoBridge.addTaskVariables(taskQueryService, q, r.getTaskVariables());
        if (r.getProcessVariables() != null) HistoricoBridge.addProcessVariables(taskQueryService, q, r.getProcessVariables());
        if (r.getTenantId() != null) q.taskTenantId(r.getTenantId());
        if (r.getTenantIdLike() != null) q.taskTenantIdLike(r.getTenantIdLike());
        if (Boolean.TRUE.equals(r.getWithoutTenantId())) q.taskWithoutTenantId();
        if (r.getTaskCandidateGroup() != null) q.taskCandidateGroup(r.getTaskCandidateGroup());

        if (!SecurityUtils.currentUserIsTenantManager()) {
            User yo = SecurityUtils.getCurrentUserObject();
            q.taskTenantId(TenantHelper.getTenantIdForUser(yo));
            if (!veTodoElTenant(yo)) {
                if (StringUtils.isNotEmpty(r.getProcessInstanceId())) {
                    if (!permissionService.hasReadPermissionOnProcessInstance(yo, r.getProcessInstanceId())) {
                        throw new NotPermittedException();
                    }
                } else {
                    String miId = String.valueOf(yo.getId());
                    if (!miId.equals(r.getTaskAssignee()) && !miId.equals(r.getTaskOwner()) && !miId.equals(r.getTaskInvolvedUser())) {
                        q.taskInvolvedUser(miId);
                    }
                }
            } else {
                filtro.ifAvailable(f -> f.tareas(q, yo));
            }
        }
        if (StringUtils.isNotEmpty(r.getProcessInstanceId())) q.processInstanceId(r.getProcessInstanceId());

        String sort = r.getSort();
        if (StringUtils.isNotEmpty(sort)) {
            switch (sort) {
                case "created-desc" -> q.orderByTaskCreateTime().desc();
                case "created-asc" -> q.orderByTaskCreateTime().asc();
                case "ended-desc" -> q.orderByHistoricTaskInstanceEndTime().desc();
                case "ended-asc" -> q.orderByHistoricTaskInstanceEndTime().asc();
                case "task-id-asc" -> q.orderByTaskId().asc();
                case "task-id-desc" -> q.orderByTaskId().desc();
                case "process-instance-id-asc" -> q.orderByProcessInstanceId().asc();
                case "process-instance-id-desc" -> q.orderByProcessInstanceId().desc();
                case "process-definition-id-asc" -> q.orderByProcessDefinitionId().asc();
                case "process-definition-id-desc" -> q.orderByProcessDefinitionId().desc();
                default -> { } // como la pública: un sort desconocido no ordena
            }
        } else {
            q.orderByTaskCreateTime().desc();
        }

        PageInfo page = PageInfo.getPageInfo(r.getStart(), null, r.getSize());
        List<HistoricTaskInstance> tareas = q.listPage(page.getPageNumber() * page.getPageSize(), page.getPageSize());
        boolean conProceso = Boolean.TRUE.equals(r.getIncludeProcessVariables());
        boolean conLocales = Boolean.TRUE.equals(r.getIncludeTaskLocalVariables());
        if (conProceso || conLocales) {
            Map<String, List<HistoricVariableInstanceEntity>> deProceso = conProceso ? variablesDeProceso(
                    tareas.stream().map(HistoricTaskInstance::getProcessInstanceId).filter(id -> id != null).collect(Collectors.toSet())) : Map.of();
            Map<String, List<HistoricVariableInstanceEntity>> locales = conLocales ? variablesLocales(
                    tareas.stream().map(HistoricTaskInstance::getId).collect(Collectors.toSet())) : Map.of();
            for (HistoricTaskInstance t : tareas) {
                List<HistoricVariableInstanceEntity> v = new ArrayList<>(locales.getOrDefault(t.getId(), List.of()));
                v.addAll(deProceso.getOrDefault(t.getProcessInstanceId(), List.of()));
                ((HistoricTaskInstanceEntity) t).setQueryVariables(v);
            }
        }
        return HistoricoBridge.tasksResult(taskQueryService, tareas, q, page);
    }

    // shortcut: los casts a *Entity y setQueryVariables son internos del motor; revisar al actualizar APS
    /** Variables de proceso por id de instancia: las de la ejecución raíz (id = instancia) que no son de una tarea. */
    private Map<String, List<HistoricVariableInstanceEntity>> variablesDeProceso(Set<String> idsInstancia) {
        return agrupar(lotes(idsInstancia, ids -> historyService.createHistoricVariableInstanceQuery().executionIds(ids).list())
                .stream().filter(v -> v.getTaskId() == null).toList(),
                HistoricVariableInstance::getProcessInstanceId);
    }

    /** Variables locales por id de tarea. */
    private Map<String, List<HistoricVariableInstanceEntity>> variablesLocales(Set<String> idsTarea) {
        return agrupar(lotes(idsTarea, ids -> historyService.createHistoricVariableInstanceQuery().taskIds(ids).list()),
                HistoricVariableInstance::getTaskId);
    }

    private static List<HistoricVariableInstance> lotes(Set<String> ids, Function<Set<String>, List<HistoricVariableInstance>> consulta) {
        List<String> todos = new ArrayList<>(ids);
        List<HistoricVariableInstance> r = new ArrayList<>();
        for (int i = 0; i < todos.size(); i += LOTE) {
            r.addAll(consulta.apply(new HashSet<>(todos.subList(i, Math.min(i + LOTE, todos.size())))));
        }
        return r;
    }

    private static Map<String, List<HistoricVariableInstanceEntity>> agrupar(List<HistoricVariableInstance> vars,
                                                                             Function<HistoricVariableInstance, String> clave) {
        Map<String, List<HistoricVariableInstanceEntity>> r = new HashMap<>();
        for (HistoricVariableInstance v : vars) {
            r.computeIfAbsent(clave.apply(v), k -> new ArrayList<>()).add((HistoricVariableInstanceEntity) v);
        }
        return r;
    }
}
