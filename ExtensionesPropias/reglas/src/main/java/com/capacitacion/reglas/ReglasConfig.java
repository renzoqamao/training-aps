package com.capacitacion.reglas;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.time.ZoneId;
import java.util.List;

/**
 * Lee {@code custom-reglas.json}: por defecto {@code <catalina.base>/lib/custom-reglas.json} (junto al override de
 * activiti-app.properties), o la ruta de la propiedad de sistema {@code custom.reglas.archivo}. Se relee cuando cambia
 * la fecha de modificación, así que no hace falta reiniciar. Sin archivo no se aplica ninguna regla (APS se comporta
 * como siempre); si una nueva versión no se puede leer, se mantienen las reglas anteriores.
 *
 * <pre>{@code
 * {
 *   "zonaHoraria": "America/Lima",
 *   "restringirAprobacion": ["solicitudCompra", "*"],   // keys de proceso; "*" = todos
 *   "restringirReasignacion": ["solicitudCompra"],
 *   "validaciones": [
 *     {"nombre": "montos altos", "proceso": "solicitudCompra", "evento": "inicio",
 *      "condicion": "var('monto') <= 5000 or enGrupo('Compradores senior')",
 *      "mensaje": "Sólo el grupo Compradores senior puede pedir compras de más de 5000"},
 *     {"nombre": "entrega en día hábil", "proceso": "*", "tarea": "aprobar", "evento": "completar",
 *      "condicion": "!esFinDeSemana(var('fechaEntrega'))", "mensaje": "La fecha de entrega no puede caer en fin de semana"}
 *   ]
 * }
 * }</pre>
 */
@Component
public class ReglasConfig {

    private static final Logger log = LoggerFactory.getLogger(ReglasConfig.class);
    static final Reglas VACIAS = new Reglas(null, List.of(), List.of(), List.of());

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Validacion(String nombre, String proceso, String tarea, String evento, String condicion, String mensaje) {
        boolean aplica(String evento, String procesoKey, String tareaKey) {
            return evento.equals(this.evento) && coincide(proceso, procesoKey) && (tarea == null || coincide(tarea, tareaKey));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reglas(String zonaHoraria, List<String> restringirAprobacion, List<String> restringirReasignacion,
                         List<Validacion> validaciones) {
        public Reglas {
            restringirAprobacion = restringirAprobacion == null ? List.of() : restringirAprobacion;
            restringirReasignacion = restringirReasignacion == null ? List.of() : restringirReasignacion;
            validaciones = validaciones == null ? List.of() : validaciones;
        }

        public boolean apruebaRestringida(String procesoKey) {
            return restringirAprobacion.stream().anyMatch(p -> coincide(p, procesoKey));
        }

        public boolean reasignaRestringida(String procesoKey) {
            return restringirReasignacion.stream().anyMatch(p -> coincide(p, procesoKey));
        }

        public ZoneId zona() {
            return zonaHoraria == null ? ZoneId.systemDefault() : ZoneId.of(zonaHoraria);
        }
    }

    static boolean coincide(String patron, String valor) {
        return "*".equals(patron) || (patron != null && patron.equals(valor));
    }

    private final File archivo;
    private final ObjectMapper om = new ObjectMapper();
    private volatile long leido = -1;
    private volatile Reglas reglas = VACIAS;
    private volatile JsonNode crudo = om.createObjectNode();

    public ReglasConfig() {
        String ruta = System.getProperty("custom.reglas.archivo",
                System.getProperty("catalina.base", ".") + File.separator + "lib" + File.separator + "custom-reglas.json");
        this.archivo = new File(ruta);
        log.info("Reglas propias: {}", archivo.getAbsolutePath());
    }

    /** Reglas vigentes; relee el archivo si cambió. */
    public Reglas actuales() {
        long mod = archivo.isFile() ? archivo.lastModified() : 0;
        if (mod != leido) {
            synchronized (this) {
                if (mod != leido) {
                    reglas = leer(mod);
                    leido = mod;
                }
            }
        }
        return reglas;
    }

    /** Otra sección del archivo, para otros módulos (por ejemplo "ambitos"); MissingNode si no está. */
    public JsonNode seccion(String nombre) {
        actuales();
        return crudo.path(nombre);
    }

    private Reglas leer(long mod) {
        if (mod == 0) {
            log.info("Sin {}: no se aplican reglas propias", archivo);
            crudo = om.createObjectNode();
            return VACIAS;
        }
        try {
            JsonNode n = om.readTree(archivo);
            Reglas r = om.treeToValue(n, Reglas.class);
            r.zona(); // valida la zona horaria al cargar
            crudo = n;
            log.info("Reglas propias cargadas: aprobación {}, reasignación {}, {} validaciones",
                    r.restringirAprobacion(), r.restringirReasignacion(), r.validaciones().size());
            return r;
        } catch (Exception e) {
            // un error al editar no debe desactivar en silencio las restricciones vigentes: se mantienen las anteriores
            log.error("No se pudo leer {}; se mantienen las reglas anteriores", archivo, e);
            return reglas;
        }
    }
}
