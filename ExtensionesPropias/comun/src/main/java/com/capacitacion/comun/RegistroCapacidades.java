package com.capacitacion.comun;

import com.activiti.domain.idm.Capabilities;
import com.activiti.security.SecurityUtils;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Registra en APS las {@link CapacidadPropia} de todos los módulos instalados.
 *
 * <p>APS sólo deja asignar a un grupo las capacidades de sus listas {@link Capabilities#ALL_CAPABILITIES} y
 * {@link Capabilities#TENANT_ADMIN_CAPABILITIES}: cualquier otro nombre da 403. Al arrancar añadimos las nuestras a esas
 * listas. Desde ese momento aparecen en «+ añadir capacidad», se asignan como cualquier otra y llegan a la sesión del
 * usuario como una más, que es lo que comprueba {@link SecurityUtils#currentUserHasCapability(String)}.
 */
@Component
public class RegistroCapacidades {

    private static final Logger log = LoggerFactory.getLogger(RegistroCapacidades.class);

    private final List<CapacidadPropia> capacidades;

    /** ObjectProvider: con sólo este módulo instalado no hay ninguna capacidad y la lista queda vacía. */
    public RegistroCapacidades(ObjectProvider<CapacidadPropia> capacidades) {
        this.capacidades = capacidades.orderedStream().toList();
    }

    @PostConstruct
    void registrar() {
        List<String> nombres = nombres();
        // shortcut: depende de que estas listas sigan siendo conjuntos públicos modificables; revisar al subir de versión de APS
        Capabilities.ALL_CAPABILITIES.addAll(nombres);
        Capabilities.TENANT_ADMIN_CAPABILITIES.addAll(nombres);
        log.info("Capacidades propias registradas: {}", nombres);
    }

    public List<String> nombres() {
        return capacidades.stream().map(CapacidadPropia::nombre).toList();
    }

    /** El usuario de la petición tiene alguna capacidad propia que ve todo el histórico de la tenencia. */
    public boolean usuarioVeTodoElHistorico() {
        return capacidades.stream().filter(CapacidadPropia::veTodoElHistorico)
                .anyMatch(c -> SecurityUtils.currentUserHasCapability(c.nombre()));
    }

    /** Lanza 403 si el usuario de la petición no tiene la capacidad. */
    public static void exigir(String capacidad) {
        if (!SecurityUtils.currentUserHasCapability(capacidad)) {
            throw new ErrorPropio(ErrorPropio.PROHIBIDO, "Requiere la capacidad " + capacidad);
        }
    }
}
