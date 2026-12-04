package com.capacitacion.api.supervision;

import com.capacitacion.supervision.SupervisorTareasService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Supervisión de tareas ({@code custom-task-supervisor}). */
@RestController
@RequestMapping("/enterprise/custom")
public class SupervisionRestController {

    private final SupervisorTareasService supervisor;

    public SupervisionRestController(SupervisorTareasService supervisor) {
        this.supervisor = supervisor;
    }

    /** {@code PUT /activiti-app/api/enterprise/custom/tasks/{taskId}/action/assign} con {@code {"assignee": <userId>}} */
    @PutMapping("/tasks/{taskId}/action/assign")
    public Map<String, Object> asignar(@PathVariable String taskId, @RequestBody Map<String, Long> body) {
        return supervisor.asignar(taskId, body.get("assignee"));
    }

    /** {@code PUT /activiti-app/api/enterprise/custom/tasks/{taskId}/action/unclaim}: vuelve a la cola de los candidatos. */
    @PutMapping("/tasks/{taskId}/action/unclaim")
    public Map<String, Object> liberar(@PathVariable String taskId) {
        return supervisor.liberar(taskId);
    }
}
