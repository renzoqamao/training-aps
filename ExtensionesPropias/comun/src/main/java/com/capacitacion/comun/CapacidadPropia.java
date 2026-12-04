package com.capacitacion.comun;

/**
 * Una capacidad nueva, que se asigna a un grupo en Identity Management como las de APS. Cada módulo declara las
 * suyas como beans de Spring y {@link RegistroCapacidades} las registra al arrancar:
 *
 * <pre>{@code
 * @Bean
 * CapacidadPropia historicoTodo() { return CapacidadPropia.de("custom-historic-all", true); }
 * }</pre>
 */
public interface CapacidadPropia {

    /** Nombre interno, el que se guarda en el grupo (por ejemplo {@code custom-historic-all}). */
    String nombre();

    /** ¿Quien la tiene ve el histórico de toda la tenencia en las consultas propias (módulo historico)? */
    default boolean veTodoElHistorico() {
        return false;
    }

    static CapacidadPropia de(String nombre, boolean veTodoElHistorico) {
        return new CapacidadPropia() {
            @Override
            public String nombre() {
                return nombre;
            }

            @Override
            public boolean veTodoElHistorico() {
                return veTodoElHistorico;
            }
        };
    }
}
