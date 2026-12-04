package com.capacitacion.reglas;

import com.activiti.domain.idm.User;
import com.capacitacion.comun.ErrorPropio;
import org.activiti.bpmn.model.ExtensionElement;
import org.activiti.bpmn.model.FlowElement;
import org.activiti.engine.delegate.VariableScope;
import org.activiti.engine.delegate.event.ActivitiEntityEvent;
import org.activiti.engine.delegate.event.ActivitiEvent;
import org.activiti.engine.delegate.event.ActivitiEventListener;
import org.activiti.engine.impl.persistence.entity.ExecutionEntity;
import org.activiti.engine.impl.persistence.entity.TaskEntity;
import org.activiti.engine.impl.persistence.entity.TaskEntityImpl;
import org.activiti.engine.impl.util.ProcessDefinitionUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aplica {@code custom-reglas.json} en el motor, para cualquier canal (interfaz, API pública, API del motor, mensajes):
 * <ul>
 *   <li><b>Validaciones</b> al iniciar un proceso ({@code PROCESS_STARTED}) y al completar una tarea ({@code TASK_COMPLETED}).</li>
 *   <li><b>Reasignación restringida</b> ({@code TASK_ASSIGNED}): sólo es legítima si la hace el asignado anterior o el
 *       owner, un candidato que la toma de la cola, el jefe de un grupo candidato, o alguien con
 *       {@value ReglasCapacidades#TASK_REASSIGN} / {@value ReglasCapacidades#TASK_SUPERVISOR}. El sistema siempre puede.</li>
 *   <li><b>Aprobación restringida</b>: la tarea guarda en la variable local {@value #VAR_AUTORIZADO} el último asignado
 *       puesto de forma legítima; al completar, sólo él (o quien tenga {@value ReglasCapacidades#TASK_APPROVER}, o el
 *       iniciador si la tarea tiene "el iniciador puede completar") puede hacerlo. Así, asignarse una tarea ajena y
 *       completarla ya no sirve. Las tareas creadas antes de activar la regla no tienen la variable y no se restringen.</li>
 * </ul>
 * Rechaza con {@link ErrorPropio} (módulo comun): 403 para permisos, 400 para validaciones.
 */
public class ReglasListener implements ActivitiEventListener {

    public static final String VAR_AUTORIZADO = "custom_asignadoAutorizado";
    private static final Logger log = LoggerFactory.getLogger(ReglasListener.class);
    private static final Field ANTERIOR = campoAsignadoAnterior();

    private final ReglasConfig config;
    private final Identidad identidad;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final Map<String, Expression> expresiones = new ConcurrentHashMap<>();

    public ReglasListener(ReglasConfig config, Identidad identidad) {
        this.config = config;
        this.identidad = identidad;
    }

    @Override
    public void onEvent(ActivitiEvent ev) {
        ReglasConfig.Reglas r = config.actuales();
        if (r == ReglasConfig.VACIAS) return;
        switch (ev.getType()) {
            case PROCESS_STARTED -> {
                ExecutionEntity ex = (ExecutionEntity) ((ActivitiEntityEvent) ev).getEntity();
                validar(r, "inicio", clave(ev.getProcessDefinitionId()), null, ex);
            }
            case TASK_CREATED -> creada(r, tarea(ev));
            case TASK_ASSIGNED -> asignada(r, tarea(ev));
            case TASK_COMPLETED -> completada(r, tarea(ev));
            default -> { }
        }
    }

    @Override
    public boolean isFailOnException() {
        return true; // si una regla rechaza, la operación entera se deshace
    }

    private void creada(ReglasConfig.Reglas r, TaskEntity t) {
        String key = clave(t.getProcessDefinitionId());
        if (key != null && r.apruebaRestringida(key)) {
            // siempre, aunque nazca en cola (null): sin la variable la tarea se trataría como anterior a la regla
            t.setVariableLocal(VAR_AUTORIZADO, t.getAssignee());
        }
    }

    private void asignada(ReglasConfig.Reglas r, TaskEntity t) {
        String key = clave(t.getProcessDefinitionId());
        if (key == null) return; // tarea suelta: sin reglas
        boolean aprob = r.apruebaRestringida(key), reasig = r.reasignaRestringida(key);
        if (!aprob && !reasig) return;
        String anterior = asignadoAnterior(t), nuevo = t.getAssignee();
        User yo = identidad.actual();
        boolean legitima = legitima(t, yo, anterior, nuevo);
        if (!legitima && reasig) {
            throw new ErrorPropio(ErrorPropio.PROHIBIDO, "No tiene permiso para reasignar la tarea '"
                    + t.getName() + "': sólo el asignado, el jefe del grupo candidato o quien tenga la capacidad "
                    + ReglasCapacidades.TASK_REASSIGN);
        }
        if (legitima && aprob) t.setVariableLocal(VAR_AUTORIZADO, nuevo);
        else if (aprob) log.info("Tarea {}: {} se asignó a {} sin autorización; no podrá completarla", t.getId(), id(yo), nuevo);
    }

    private boolean legitima(TaskEntity t, User yo, String anterior, String nuevo) {
        if (yo == null || t.isInserted()) return true; // el sistema, o asignación al crear la tarea
        if (identidad.tieneCapacidad(ReglasCapacidades.TASK_REASSIGN) || identidad.tieneCapacidad(ReglasCapacidades.TASK_SUPERVISOR)) return true;
        String id = id(yo);
        if (anterior != null && (id.equals(anterior) || id.equals(t.getOwner()))) return true; // la entrega quien la tiene
        if (anterior == null && id.equals(nuevo) && identidad.esCandidato(yo, t.getCandidates())) return true; // la toma de la cola
        return identidad.esJefeDeCandidatos(yo, t.getCandidates());
    }

    private void completada(ReglasConfig.Reglas r, TaskEntity t) {
        String key = clave(t.getProcessDefinitionId());
        if (key == null) return;
        User yo = identidad.actual();
        if (r.apruebaRestringida(key) && yo != null && t.hasVariableLocal(VAR_AUTORIZADO)
                && !identidad.tieneCapacidad(ReglasCapacidades.TASK_APPROVER)) {
            Object autorizado = t.getVariableLocal(VAR_AUTORIZADO);
            if (!id(yo).equals(autorizado) && !iniciadorPuedeCompletar(t, yo)) {
                throw new ErrorPropio(ErrorPropio.PROHIBIDO, "No puede completar la tarea '" + t.getName()
                        + "': no le fue asignada por el proceso, por quien la tenía ni por el jefe del grupo");
            }
        }
        validar(r, "completar", key, t.getTaskDefinitionKey(), t);
    }

    private void validar(ReglasConfig.Reglas r, String evento, String procesoKey, String tareaKey, VariableScope ambito) {
        if (procesoKey == null) return;
        ContextoRegla ctx = null;
        for (ReglasConfig.Validacion v : r.validaciones()) {
            if (!v.aplica(evento, procesoKey, tareaKey)) continue;
            if (ctx == null) ctx = new ContextoRegla(ambito, identidad.actual(), identidad, r.zona());
            boolean ok;
            try {
                Expression e = expresiones.computeIfAbsent(v.condicion(), parser::parseExpression);
                ok = Boolean.TRUE.equals(e.getValue(SimpleEvaluationContext.forReadOnlyDataBinding().withInstanceMethods()
                        .withRootObject(ctx).build(), Boolean.class));
            } catch (RuntimeException e) {
                // una regla que no se puede evaluar rechaza (más seguro que dejar pasar) y lo dice
                log.error("Regla '{}' no se pudo evaluar: {}", v.nombre(), v.condicion(), e);
                throw new ErrorPropio(ErrorPropio.INVALIDO,
                        "La regla '" + v.nombre() + "' no se pudo evaluar: " + e.getMessage());
            }
            if (!ok) throw new ErrorPropio(ErrorPropio.INVALIDO, v.mensaje());
        }
    }

    private boolean iniciadorPuedeCompletar(TaskEntity t, User yo) {
        ExecutionEntity pi = t.getProcessInstance();
        if (pi == null || !id(yo).equals(pi.getStartUserId())) return false;
        FlowElement el = ProcessDefinitionUtil.getBpmnModel(t.getProcessDefinitionId()).getFlowElement(t.getTaskDefinitionKey());
        List<ExtensionElement> flag = el == null ? null : el.getExtensionElements().get("initiator-can-complete");
        return flag != null && !flag.isEmpty() && "true".equalsIgnoreCase(String.valueOf(flag.get(0).getElementText()).trim());
    }

    private static TaskEntity tarea(ActivitiEvent ev) {
        return (TaskEntity) ((ActivitiEntityEvent) ev).getEntity();
    }

    private static String clave(String processDefinitionId) {
        return processDefinitionId == null ? null : ProcessDefinitionUtil.getProcessDefinition(processDefinitionId).getKey();
    }

    private static String id(User u) {
        return u == null ? null : String.valueOf(u.getId());
    }

    /** Asignado antes del cambio en curso (en TASK_ASSIGNED); {@code null} si estaba en cola. */
    public static String asignadoAnterior(TaskEntity t) {
        try {
            // shortcut: campo protegido de TaskEntityImpl (getOriginalAssignee() lo oculta por compatibilidad v5);
            // revisar al subir de versión del motor
            return (String) ANTERIOR.get(t);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Field campoAsignadoAnterior() {
        try {
            Field f = TaskEntityImpl.class.getDeclaredField("originalAssignee");
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("TaskEntityImpl.originalAssignee no existe en esta versión del motor", e);
        }
    }
}
