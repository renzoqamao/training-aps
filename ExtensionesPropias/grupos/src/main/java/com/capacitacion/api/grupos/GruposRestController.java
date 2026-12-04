package com.capacitacion.api.grupos;

import com.capacitacion.grupos.JefeGrupoService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Jefe de grupo ({@code custom-group-manager} o administrador de la tenencia). */
@RestController
@RequestMapping("/enterprise/custom")
public class GruposRestController {

    private final JefeGrupoService jefes;

    public GruposRestController(JefeGrupoService jefes) {
        this.jefes = jefes;
    }

    /** {@code PUT /activiti-app/api/enterprise/custom/groups/{groupId}/manager/{userId}} */
    @PutMapping("/groups/{groupId}/manager/{userId}")
    public void ponerJefe(@PathVariable Long groupId, @PathVariable Long userId) {
        jefes.poner(groupId, userId);
    }

    /** {@code DELETE /activiti-app/api/enterprise/custom/groups/{groupId}/manager/{userId}} */
    @DeleteMapping("/groups/{groupId}/manager/{userId}")
    public void quitarJefe(@PathVariable Long groupId, @PathVariable Long userId) {
        jefes.quitar(groupId, userId);
    }
}
