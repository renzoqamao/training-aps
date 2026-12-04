package com.capacitacion.ambitos;

import com.activiti.domain.idm.User;
import com.activiti.security.SecurityUtils;
import com.activiti.util.TenantHelper;
import com.capacitacion.comun.ErrorPropio;
import com.capacitacion.comun.FiltroVisibilidad;
import com.capacitacion.reglas.Identidad;
import com.capacitacion.reglas.ReglasConfig;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.activiti.engine.HistoryService;
import org.activiti.engine.RuntimeService;
import org.activiti.engine.history.HistoricProcessInstance;
import org.activiti.engine.history.HistoricProcessInstanceQuery;
import org.activiti.engine.history.HistoricTaskInstanceQuery;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * La sección {@code ambitos} de {@code custom-reglas.json} (módulo reglas): los miembros de {@code grupo} que ven todo
 * por una capacidad propia sólo ven y supervisan las instancias cuya variable de proceso {@code variable} vale uno de
 * {@code valores}. Varios ámbitos del mismo usuario se suman. No afecta al administrador de la tenencia ni a quien no
 * pertenece a ningún grupo con ámbito.
 */
@Service
public class AmbitoService implements FiltroVisibilidad {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ambito(String grupo, String variable, List<String> valores) { }

    private static final TypeReference<List<Ambito>> LISTA = new TypeReference<>() { };

    private final ReglasConfig config;
    private final Identidad identidad;
    private final RuntimeService runtimeService;
    private final HistoryService historyService;
    private final ObjectMapper om = new ObjectMapper();

    /** Límite de parámetros de una consulta en PostgreSQL (32767), con margen. */
    private static final int MAX_INSTANCIAS = 30000;

    public AmbitoService(ReglasConfig config, Identidad identidad, RuntimeService runtimeService, HistoryService historyService) {
        this.config = config;
        this.identidad = identidad;
        this.runtimeService = runtimeService;
        this.historyService = historyService;
    }

    /** Valores permitidos por variable para el usuario; vacío = sin ámbito (ve todo lo que su capacidad le da). */
    public Map<String, Set<String>> delUsuario(User u) {
        Map<String, Set<String>> r = new LinkedHashMap<>();
        if (u == null || SecurityUtils.currentUserCanManageTenant(u.getTenantId())) return r;
        JsonNode n = config.seccion("ambitos");
        // shortcut: se convierte en cada consulta (la lista es corta); un ámbito mal escrito da error en vez de abrir la visibilidad
        List<Ambito> ambitos = n.isArray() ? om.convertValue(n, LISTA) : List.of();
        for (Ambito a : ambitos) {
            if (a.variable() != null && a.valores() != null && identidad.enGrupo(u, a.grupo())) {
                r.computeIfAbsent(a.variable(), k -> new LinkedHashSet<>()).addAll(a.valores());
            }
        }
        return r;
    }

    @Override
    public void procesos(HistoricProcessInstanceQuery q, User u) {
        Map<String, Set<String>> amb = delUsuario(u);
        if (!amb.isEmpty()) filtrar(q, amb);
    }

    private static void filtrar(HistoricProcessInstanceQuery q, Map<String, Set<String>> amb) {
        q.or();
        amb.forEach((var, valores) -> valores.forEach(v -> q.variableValueEquals(var, v)));
        q.endOr();
    }

    @Override
    public void tareas(HistoricTaskInstanceQuery q, User u) {
        Map<String, Set<String>> amb = delUsuario(u);
        if (amb.isEmpty()) return;
        if (amb.size() == 1 && amb.values().iterator().next().size() == 1) {
            amb.forEach((var, valores) -> q.processVariableValueEquals(var, valores.iterator().next()));
            return;
        }
        // Con varios valores no sirve q.or() + processVariableValueEquals: en PostgreSQL el motor (8.1.2) une con AND
        // las variables de un or() de tareas en una sola fila, y no devuelve nada. Se filtra por las instancias del
        // ámbito, que sí se consultan bien con or().
        // shortcut: lista IN con las instancias; con más de MAX_INSTANCIAS habría que consultar por SQL propio
        HistoricProcessInstanceQuery pq = historyService.createHistoricProcessInstanceQuery()
                .processInstanceTenantId(TenantHelper.getTenantIdForUser(u));
        filtrar(pq, amb);
        if (pq.count() > MAX_INSTANCIAS) {
            throw new ErrorPropio(ErrorPropio.INVALIDO, "Su ámbito tiene más de " + MAX_INSTANCIAS + " instancias: filtre por proceso o por instancia");
        }
        List<String> ids = pq.list().stream().map(HistoricProcessInstance::getId).toList();
        if (ids.isEmpty()) q.processInstanceId("ninguna"); // nada en su ámbito
        else q.processInstanceIdIn(ids);
    }

    @Override
    public boolean permite(String processInstanceId, User u) {
        Map<String, Set<String>> amb = delUsuario(u);
        if (amb.isEmpty()) return true;
        if (processInstanceId == null) return false; // tarea suelta: fuera de cualquier ámbito
        Map<String, Object> vars = runtimeService.getVariables(processInstanceId, amb.keySet());
        return amb.entrySet().stream().anyMatch(e -> e.getValue().contains(Objects.toString(vars.get(e.getKey()), null)));
    }
}
