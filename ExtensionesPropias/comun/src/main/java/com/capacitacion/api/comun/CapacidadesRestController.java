package com.capacitacion.api.comun;

import com.activiti.security.SecurityUtils;
import com.capacitacion.comun.RegistroCapacidades;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code GET /activiti-app/api/enterprise/custom/capacidades}: las capacidades propias instaladas y si el usuario que
 * llama tiene cada una. Sirve para comprobar qué módulos están desplegados y qué permisos propios tiene alguien.
 *
 * <p>Los endpoints propios van bajo {@code /enterprise}: APS reserva el resto de {@code /api} para la API del motor y
 * ahí rechaza con 403 a quien no tiene {@code tenant-admin} o {@code tenant-admin-api}, antes de llegar al controlador.
 */
@RestController
@RequestMapping("/enterprise/custom")
public class CapacidadesRestController {

    private final RegistroCapacidades registro;

    public CapacidadesRestController(RegistroCapacidades registro) {
        this.registro = registro;
    }

    @GetMapping("/capacidades")
    public Map<String, Boolean> capacidades() {
        Map<String, Boolean> r = new LinkedHashMap<>();
        registro.nombres().forEach(c -> r.put(c, SecurityUtils.currentUserHasCapability(c)));
        return r;
    }
}
