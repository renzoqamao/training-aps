package com.capacitacion.reglas;

import com.activiti.domain.idm.Group;
import com.activiti.domain.idm.User;
import com.activiti.security.SecurityUtils;
import com.activiti.service.api.GroupService;
import org.activiti.engine.task.IdentityLink;
import org.activiti.engine.task.IdentityLinkType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Preguntas sobre el usuario actual de APS: quién es, sus capacidades y su relación con los grupos de una tarea. */
@Component
public class Identidad {

    private final ObjectProvider<GroupService> grupos; // perezoso: el listener se crea al configurar el motor

    public Identidad(ObjectProvider<GroupService> grupos) {
        this.grupos = grupos;
    }

    /** Usuario de la petición en curso; {@code null} en trabajos asíncronos o temporizadores (actúa el sistema). */
    public User actual() {
        try {
            return SecurityUtils.getCurrentUserObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public boolean tieneCapacidad(String capacidad) {
        return SecurityUtils.currentUserHasCapability(capacidad);
    }

    /** Candidato de la tarea: usuario candidato o miembro de un grupo candidato. */
    public boolean esCandidato(User u, Collection<IdentityLink> candidatos) {
        String id = String.valueOf(u.getId());
        for (IdentityLink l : candidatos) {
            if (!IdentityLinkType.CANDIDATE.equals(l.getType())) continue;
            if (id.equals(l.getUserId())) return true;
            Group g = grupo(l.getGroupId());
            if (g != null && grupos.getObject().isUserInGroup(g, u)) return true;
        }
        return false;
    }

    /** Jefe de alguno de los grupos candidatos (lo mismo que APS expone como {@code managerOfCandidateGroup}). */
    public boolean esJefeDeCandidatos(User u, Collection<IdentityLink> candidatos) {
        List<Long> ids = candidatos.stream().filter(l -> IdentityLinkType.CANDIDATE.equals(l.getType()))
                .map(l -> idGrupo(l.getGroupId())).filter(Objects::nonNull).toList();
        return !ids.isEmpty() && grupos.getObject().isManagerInOneGroup(ids, u);
    }

    /** Miembro de algún grupo (funcional o de sistema) con ese nombre en su tenencia. */
    public boolean enGrupo(User u, String nombre) {
        GroupService gs = grupos.getObject();
        return gs.getGroupByNameAndTenantId(nombre, u.getTenantId()).stream().anyMatch(g -> gs.isUserInGroup(g, u));
    }

    private Group grupo(String groupId) {
        Long id = idGrupo(groupId);
        return id == null ? null : grupos.getObject().getGroup(id);
    }

    private static Long idGrupo(String groupId) {
        try {
            return groupId == null ? null : Long.valueOf(groupId); // en APS los grupos del motor son ids numéricos
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
