package com.activiti.extension.bean;

import com.activiti.domain.idm.Group;
import com.activiti.service.api.GroupService;
import org.activiti.engine.ActivitiException;
import org.activiti.engine.delegate.DelegateExecution;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Grupos por nombre en las expresiones del BPMN, para no fijar ids que cambian entre ambientes:
 * {@code activiti:candidateGroups="${customGrupos.id(execution, 'Aprobadores')}"}.
 *
 * <p>Está en {@code com.activiti.extension.bean} porque APS registra solo los beans de ese paquete y, con
 * {@code beans.whitelisting.enabled=true}, sólo esos son visibles desde las expresiones.
 */
@Component("customGrupos")
public class CustomGrupos {

    private final GroupService groupService;

    public CustomGrupos(GroupService groupService) {
        this.groupService = groupService;
    }

    /** Id del grupo funcional con ese nombre en la tenencia de la instancia. Si no existe o hay varios, falla (mejor que una tarea sin candidatos). */
    public String id(DelegateExecution execution, String nombre) {
        // shortcut: APS nombra la tenencia del motor "tenant_<id>"; revisar si se usa multitenencia con otro esquema
        Long tenant = Long.valueOf(execution.getTenantId().substring("tenant_".length()));
        List<Group> g = groupService.getFunctionalGroupsByNameAndTenantId(nombre, tenant);
        if (g.size() != 1) throw new ActivitiException("Se esperaba un grupo funcional '" + nombre + "' en la tenencia " + tenant + " y hay " + g.size());
        return String.valueOf(g.get(0).getId());
    }
}
