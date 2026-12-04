package com.capacitacion.grupos;

import com.activiti.domain.idm.Group;
import com.activiti.domain.idm.User;
import com.activiti.security.SecurityUtils;
import com.activiti.service.api.GroupService;
import com.activiti.service.api.UserService;
import com.capacitacion.comun.ErrorPropio;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Jefe (manager) de un grupo funcional. La API pública no lo permite: sólo la API interna de la interfaz, con sesión
 * de navegador. Aquí lo puede hacer quien administra la tenencia o tiene {@value GruposCapacidades#GROUP_MANAGER}, sin
 * ser administrador. Usa el mismo servicio de APS que la pantalla de Identity Management.
 */
@Service
public class JefeGrupoService {

    private static final int FUNCIONAL = 1;

    private final GroupService groupService;
    private final UserService userService;

    public JefeGrupoService(GroupService groupService, UserService userService) {
        this.groupService = groupService;
        this.userService = userService;
    }

    @Transactional
    public void poner(Long groupId, Long userId) {
        Par p = validar(groupId, userId);
        groupService.addGroupManager(p.grupo(), p.usuario());
    }

    @Transactional
    public void quitar(Long groupId, Long userId) {
        Par p = validar(groupId, userId);
        groupService.removeGroupManager(p.grupo(), p.usuario());
    }

    private record Par(Group grupo, User usuario) { }

    private Par validar(Long groupId, Long userId) {
        User yo = SecurityUtils.getCurrentUserObject();
        if (!SecurityUtils.currentUserCanManageTenant(yo.getTenantId())
                && !SecurityUtils.currentUserHasCapability(GruposCapacidades.GROUP_MANAGER)) {
            throw new ErrorPropio(ErrorPropio.PROHIBIDO, "Requiere la capacidad " + GruposCapacidades.GROUP_MANAGER);
        }
        Group g = groupService.getGroup(groupId);
        if (g == null || !yo.getTenantId().equals(g.getTenantId())) throw new ErrorPropio(ErrorPropio.NO_ENCONTRADO, "Grupo no encontrado: " + groupId);
        // sólo funcionales: los de sistema dan capacidades y su gestión queda para los administradores
        if (g.getType() == null || g.getType() != FUNCIONAL) throw new ErrorPropio(ErrorPropio.INVALIDO, "Sólo grupos funcionales: " + groupId);
        User u = userService.getUser(userId);
        if (u == null || !yo.getTenantId().equals(u.getTenantId())) throw new ErrorPropio(ErrorPropio.INVALIDO, "Usuario inexistente en la tenencia: " + userId);
        return new Par(g, u);
    }
}
