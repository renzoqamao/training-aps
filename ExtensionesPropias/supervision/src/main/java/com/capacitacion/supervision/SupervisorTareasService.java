package com.capacitacion.supervision;

import com.activiti.domain.idm.User;
import com.activiti.security.SecurityUtils;
import com.activiti.service.api.UserService;
import com.capacitacion.comun.ErrorPropio;
import com.capacitacion.comun.FiltroVisibilidad;
import com.capacitacion.comun.RegistroCapacidades;
import org.activiti.engine.TaskService;
import org.activiti.engine.task.Task;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Supervisión con {@value SupervisionCapacidades#TASK_SUPERVISOR}: reasignar o liberar cualquier tarea activa de la
 * tenencia sin ser administrador y sin poder completarla (completar sigue siendo de la API pública, que lo exige al
 * asignado o a un candidato).
 */
@Service
public class SupervisorTareasService {

    private final TaskService taskService;
    private final UserService userService;
    private final ObjectProvider<FiltroVisibilidad> filtro; // módulo ambitos, si está instalado

    public SupervisorTareasService(TaskService taskService, UserService userService, ObjectProvider<FiltroVisibilidad> filtro) {
        this.taskService = taskService;
        this.userService = userService;
        this.filtro = filtro;
    }

    public Map<String, Object> asignar(String taskId, Long asignado) {
        User yo = exigir();
        Task t = tarea(taskId, yo);
        if (asignado == null) throw new ErrorPropio(ErrorPropio.INVALIDO, "Falta 'assignee'");
        User u = userService.getUser(asignado);
        if (u == null || !yo.getTenantId().equals(u.getTenantId())) throw new ErrorPropio(ErrorPropio.INVALIDO, "Usuario inexistente en la tenencia: " + asignado);
        taskService.setAssignee(t.getId(), String.valueOf(u.getId()));
        return resumen(t.getId());
    }

    public Map<String, Object> liberar(String taskId) {
        Task t = tarea(taskId, exigir());
        taskService.unclaim(t.getId());
        return resumen(t.getId());
    }

    private static User exigir() {
        RegistroCapacidades.exigir(SupervisionCapacidades.TASK_SUPERVISOR);
        return SecurityUtils.getCurrentUserObject();
    }

    private Task tarea(String taskId, User yo) {
        Task t = taskService.createTaskQuery().taskId(taskId).singleResult();
        // shortcut: APS nombra la tenencia del motor "tenant_<id>"; revisar si se usa multitenencia con otro esquema
        FiltroVisibilidad f = filtro.getIfAvailable();
        if (t == null || !("tenant_" + yo.getTenantId()).equals(t.getTenantId())
                || (f != null && !f.permite(t.getProcessInstanceId(), yo))) { // fuera de su ámbito: como si no existiera
            throw new ErrorPropio(ErrorPropio.NO_ENCONTRADO, "Tarea activa no encontrada: " + taskId);
        }
        return t;
    }

    private Map<String, Object> resumen(String taskId) {
        Task t = taskService.createTaskQuery().taskId(taskId).singleResult();
        return Map.of("id", t.getId(), "name", String.valueOf(t.getName()), "assignee", String.valueOf(t.getAssignee()));
    }
}
