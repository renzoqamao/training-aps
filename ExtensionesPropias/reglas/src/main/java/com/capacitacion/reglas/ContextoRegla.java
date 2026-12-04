package com.capacitacion.reglas;

import com.activiti.domain.idm.User;
import org.activiti.engine.delegate.VariableScope;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * Lo que puede usar la {@code condicion} de una validación (expresión SpEL evaluada sobre este objeto, sin acceso a
 * clases ni métodos estáticos). Ejemplos:
 * <ul>
 *   <li>{@code var('monto') <= 5000 or enGrupo('Compradores senior')}</li>
 *   <li>{@code !esFinDeSemana(var('fechaEntrega'))}</li>
 *   <li>{@code var('monto') == null or var('monto') <= 5000 or tieneCapacidad('custom-task-approver')}</li>
 *   <li>{@code !fecha(var('fechaEntrega')).isBefore(hoy())}</li>
 * </ul>
 */
public class ContextoRegla {

    private final VariableScope ambito;
    private final User usuario;
    private final Identidad identidad;
    private final ZoneId zona;

    ContextoRegla(VariableScope ambito, User usuario, Identidad identidad, ZoneId zona) {
        this.ambito = ambito;
        this.usuario = usuario;
        this.identidad = identidad;
        this.zona = zona;
    }

    /** Variable del proceso (o de la tarea al completar); {@code null} si no existe. */
    public Object var(String nombre) {
        return ambito.getVariable(nombre);
    }

    /** Fecha como {@link LocalDate} en la zona horaria de las reglas: acepta Date, LocalDate, LocalDateTime o texto ISO. */
    public LocalDate fecha(Object valor) {
        if (valor == null) return null;
        if (valor instanceof LocalDate d) return d;
        if (valor instanceof LocalDateTime d) return d.toLocalDate();
        if (valor instanceof Date d) return d.toInstant().atZone(zona).toLocalDate();
        String s = valor.toString();
        if (s.length() >= 10) return LocalDate.parse(s.substring(0, 10));
        throw new IllegalArgumentException("No es una fecha: " + valor);
    }

    public LocalDate hoy() {
        return LocalDate.now(zona);
    }

    /** Sábado o domingo; {@code false} si la fecha es null (la obligatoriedad se valida aparte). */
    public boolean esFinDeSemana(Object valor) {
        LocalDate d = fecha(valor);
        return d != null && (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
    }

    public boolean enGrupo(String nombre) {
        return usuario != null && identidad.enGrupo(usuario, nombre);
    }

    public boolean tieneCapacidad(String capacidad) {
        return usuario != null && identidad.tieneCapacidad(capacidad);
    }

    /** Id del usuario que actúa; {@code null} si actúa el sistema (temporizador, trabajo asíncrono). */
    public Long usuarioId() {
        return usuario == null ? null : usuario.getId();
    }
}
