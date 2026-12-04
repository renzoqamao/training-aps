# Módulo 5: reglas

Reglas de negocio en un archivo JSON, **sin tocar los BPMN y sin reiniciar**. Se aplican en el motor, así que valen por cualquier camino: la interfaz de APS, la API pública, la API del motor, un mensaje o un temporizador.

| Regla | Qué hace |
|---|---|
| **Validaciones** | Una condición que se evalúa al iniciar un proceso o al completar una tarea; si no se cumple, la operación se rechaza con 400 y el mensaje de la regla |
| **Reasignación restringida** | Sólo puede reasignar una tarea quien la tiene, su jefe de grupo o quien tenga una capacidad; los demás, 403. En APS, cualquiera que participa puede reasignar, incluso a sí mismo |
| **Aprobación restringida** | Sólo puede completar la tarea quien la recibió de forma legítima; asignársela uno mismo y completarla ya no sirve |

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` (módulo 1) | `WEB-INF/lib` | sí |
| `extensiones-reglas.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| `i18n/traducciones.json` | se aplica a `idm/i18n/es.json` y `en.json` | no (Ctrl+F5) |
| `custom-reglas.json` | en el servidor, ver abajo | **no**: se relee al cambiar |

Sin el archivo, el módulo no hace nada y APS se comporta como siempre.

## Dónde va custom-reglas.json

**En una VM:** `<tomcat>/lib/custom-reglas.json`, la misma carpeta de `activiti-app.properties`. Para usar otra ruta, agrega `-Dcustom.reglas.archivo=/ruta/custom-reglas.json` en `CATALINA_OPTS` (por ejemplo en `<tomcat>/bin/setenv.sh`).

**En Docker Compose:** un volumen hacia `/usr/local/tomcat/lib/custom-reglas.json`:

```yaml
services:
  process:
    volumes:
      - ./activiti-app/lib/custom-reglas.json:/usr/local/tomcat/lib/custom-reglas.json
```

- **Crea el archivo antes** de `docker compose up`. Si no existe, Docker crea una carpeta con ese nombre.
- Edítalo **en su sitio** (por ejemplo con `nano`, `vi` o VS Code). Algunas herramientas guardan un archivo nuevo y borran el anterior; entonces el contenedor sigue viendo el viejo. Si un cambio no se aplica, `docker compose up -d --force-recreate process`.

**Cuando cambia el archivo**, APS lo vuelve a leer en la siguiente operación y lo registra en el log:

```
INFO com.capacitacion.reglas.ReglasConfig - Reglas propias cargadas: aprobación [solicitudCompra], reasignación [solicitudCompra], 4 validaciones
```

Si el archivo nuevo tiene un error (JSON mal escrito, zona horaria inválida), **se mantienen las reglas anteriores** y el error queda en el log. Así, un error al editar no desactiva las restricciones.

## El archivo

[`ejemplos/custom-reglas.json`](./ejemplos/custom-reglas.json), para el proceso «Solicitud de compra» (`solicitudCompra`):

```json
{
  "zonaHoraria": "America/Lima",
  "restringirAprobacion": ["solicitudCompra"],
  "restringirReasignacion": ["solicitudCompra"],
  "validaciones": [
    {"nombre": "monto positivo", "proceso": "solicitudCompra", "evento": "inicio",
     "condicion": "var('monto') != null and var('monto') > 0",
     "mensaje": "Indique un monto mayor a cero"},
    {"nombre": "montos altos", "proceso": "solicitudCompra", "evento": "inicio",
     "condicion": "var('monto') <= 5000 or enGrupo('Compradores senior')",
     "mensaje": "Sólo el grupo Compradores senior puede pedir compras de más de 5000"},
    {"nombre": "entrega en día hábil", "proceso": "solicitudCompra", "tarea": "aprobar", "evento": "completar",
     "condicion": "!esFinDeSemana(var('fechaEntrega'))",
     "mensaje": "La fecha de entrega no puede caer en sábado ni domingo"},
    {"nombre": "entrega futura", "proceso": "*", "evento": "inicio",
     "condicion": "var('fechaEntrega') == null or !fecha(var('fechaEntrega')).isBefore(hoy())",
     "mensaje": "La fecha de entrega no puede ser anterior a hoy"}
  ]
}
```

| Campo | Significado |
|---|---|
| `zonaHoraria` | Para `hoy()`, `fecha()` y `esFinDeSemana()`. Sin ella, la del servidor |
| `restringirAprobacion`, `restringirReasignacion` | Claves de proceso (el *id* del proceso en el App Designer), o `"*"` para todos |
| `validaciones[].proceso` | Clave del proceso, o `"*"` |
| `validaciones[].evento` | `inicio` (al iniciar el proceso) o `completar` (al completar una tarea) |
| `validaciones[].tarea` | Sólo con `completar`: el id de la tarea en el BPMN. Sin él, aplica a todas las tareas del proceso |
| `validaciones[].condicion` | Expresión que debe dar `true` (ver abajo) |
| `validaciones[].mensaje` | Lo que recibe el usuario con el 400 |

### Lo que puede usar una condición

La condición es una expresión **SpEL** (*Spring Expression Language*, el lenguaje de expresiones de Spring, el framework sobre el que está hecho APS). Es una línea de texto que se evalúa y devuelve un valor, como una fórmula de Excel o las expresiones `${...}` del BPMN, pero con otra sintaxis. En una regla debe devolver `true` (se permite) o `false` (se rechaza).

Lo básico de la sintaxis:
- textos entre comillas simples: `'Bienes'`;
- comparar con `==`, `!=`, `<`, `<=`, `>`, `>=`;
- combinar con `and`, `or` y `!` (no);
- listas con llaves: `{'Bienes', 'Servicios'}`;
- llamar a métodos del valor: `.trim()`, `.isBefore(...)`.

El módulo la evalúa en modo **sólo lectura**: la condición puede leer variables y comparar, pero no puede crear objetos, llamar a clases de Java ni modificar nada. Así, quien edita el archivo no puede ejecutar código en el servidor.

| Función | Devuelve |
|---|---|
| `var('nombre')` | La variable del proceso (al completar, también las que envía el formulario). `null` si no existe |
| `fecha(valor)` | Un valor de fecha (Date, texto `2026-12-07`…) como fecha sin hora, en `zonaHoraria` |
| `hoy()` | La fecha de hoy en `zonaHoraria` |
| `esFinDeSemana(valor)` | `true` si la fecha cae sábado o domingo; `false` si es `null` |
| `enGrupo('nombre')` | `true` si quien actúa pertenece a un grupo (funcional o de sistema) con ese nombre |
| `tieneCapacidad('nombre')` | `true` si quien actúa tiene esa capacidad |
| `usuarioId()` | El id de quien actúa; `null` si actúa el sistema (temporizador, tarea asíncrona) |

Más ejemplos:

```
var('proveedor') != null and var('proveedor').trim().length() > 0
{'Bienes', 'Servicios'}.contains(var('tipoCompra'))
var('monto') <= 20000 or tieneCapacidad('custom-task-approver')
!fecha(var('fechaEntrega')).isAfter(hoy().plusMonths(6))
```

Una condición que **no se puede evaluar** (un error de escritura, un método que no existe) **rechaza** la operación con 400 «La regla '…' no se pudo evaluar». Es más seguro que dejarla pasar, y el error queda en el log.

## Reasignación y aprobación restringidas

**Reasignación restringida.** Un cambio de asignado es legítimo si lo hace:
- quien la tiene asignada, o su *owner*;
- un candidato que la toma de la cola (`claim`);
- el jefe de un grupo candidato (módulo 3);
- alguien con `custom-task-reassign` (además debe poder ver la tarea) o `custom-task-supervisor` (módulo 4);
- el propio proceso (la asignación al crear la tarea, un temporizador).

Cualquier otro cambio, **incluido el de un administrador de la tenencia**, se rechaza con 403.

**Aprobación restringida.** Al crear la tarea, y en cada cambio legítimo de asignado, el módulo guarda en la variable local de la tarea `custom_asignadoAutorizado` quién la recibió. Al completar sólo puede hacerlo esa persona, o:
- quien tenga `custom-task-approver`;
- el iniciador del proceso, si la tarea tiene marcado «el iniciador puede completar».

Si el proceso tiene aprobación restringida pero no reasignación restringida, cualquiera que participa puede asignarse la tarea (como en APS), pero no completarla: 403.

Las tareas creadas **antes** de añadir el proceso a `restringirAprobacion` no tienen la variable y no se restringen.

Para asignar las capacidades: Identity Management → Capacidades → un grupo de sistema → «+ añadir capacidad» → **Aprobar cualquier tarea** o **Reasignar cualquier tarea**.

## Cómo está hecho

`ReglasEngineConfigurer` (un `ProcessEngineConfigurationConfigurer`) añade `ReglasListener` a los listeners globales del motor al arrancar. El listener escucha `PROCESS_STARTED`, `TASK_CREATED`, `TASK_ASSIGNED` y `TASK_COMPLETED`, y lanza `ErrorPropio` (módulo 1) para rechazar. Como el listener declara `isFailOnException() = true`, el motor deshace **toda** la operación: no quedan instancias a medias ni tareas completadas a medias. `ErrorPropioResolver` convierte el error en 400 o 403 con su mensaje.

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.ReglasConfiguration` | Puente hacia `com.capacitacion.reglas` (sin endpoints, sin puente de API) |
| `com.capacitacion.reglas.ReglasCapacidades` | Declara `custom-task-approver` y `custom-task-reassign` |
| `com.capacitacion.reglas.ReglasConfig` | Lee `custom-reglas.json` y lo relee cuando cambia |
| `com.capacitacion.reglas.ReglasListener` | Aplica las reglas en los eventos del motor |
| `com.capacitacion.reglas.ContextoRegla` | Las funciones que puede usar una condición |
| `com.capacitacion.reglas.Identidad` | Quién actúa, sus grupos y capacidades, si es candidato o jefe de un grupo candidato |
| `com.capacitacion.reglas.ReglasEngineConfigurer` | Registra el listener en el motor |

## Comprobar

[`probar.py`](./probar.py) despliega [`ejemplos/solicitudCompra.bpmn20.xml`](./ejemplos/solicitudCompra.bpmn20.xml) (el proceso del ejemplo, una variante que nace en cola y otra sin reglas), y crea usuarios para cada papel y los grupos «Capacitación …». **Escribe en el `custom-reglas.json` del servidor** el del ejemplo y al terminar deja lo que había, así que úsalo sólo en un APS de pruebas. `APS_REGLAS` es la ruta de ese archivo en tu máquina (en Docker, el que montas en el contenedor).

```bash
cd ExtensionesPropias/reglas
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> \
APS_REGLAS=<carpeta del compose>/activiti-app/lib/custom-reglas.json python probar.py
```

```
1. Validaciones al iniciar (solicitudCompra)
  OK    monto 0 -> 400 Indique un monto mayor a cero
  OK    sin relación, monto 8000 -> 400 Sólo el grupo Compradores senior puede pedir compras de más de 5000
  OK    comprador senior, monto 8000 -> 201
  OK    "proceso": "*" aplica también a compraLibre: entrega ayer -> 400 La fecha de entrega no puede ser anterior a hoy
2. Validación al completar (entrega en sábado)
  OK    el asignado completa con entrega en sábado -> 400 La fecha de entrega no puede caer en sábado ni domingo
3. Reasignación restringida (solicitudCompra)
  OK    involucrado se la asigna -> 403 No tiene permiso para reasignar la tarea 'Aprobar compra': ...
  OK    tenant-admin se la asigna -> 403 ...
  OK    el asignado se la pasa al involucrado -> 200; el involucrado completa -> 200
  OK    con custom-task-reassign la reasigna -> 200; el nuevo asignado completa -> 200
  OK    el jefe del grupo candidato se la asigna -> 200; completa -> 200            (con el módulo 3)
  OK    el supervisor la reasigna -> 200; el nuevo asignado completa -> 200         (con el módulo 4)
4. Aprobación restringida sin reasignación restringida (compraCola)
  OK    tenant-admin se la asigna (permitido) -> 200; completa -> 403 No puede completar la tarea ...
  OK    con custom-task-approver: se la asigna otro -> 200; completa -> 200
5. Proceso sin reglas (compraLibre): APS como siempre
6. Cambios sin reiniciar
  OK    archivo con error: se mantienen las reglas anteriores (monto 0 -> 400)
  OK    archivo sin reglas: APS como siempre (monto 0 -> 201)
```

## Riesgos

- **Restringe también al administrador**, a propósito. Para operar sin restricciones, quita el proceso de la lista o da la capacidad.
- Para saber el asignado anterior, `ReglasListener` lee el campo protegido `originalAssignee` de `TaskEntityImpl` (marcado con `shortcut:`). Si cambia en otra versión del motor, APS no arranca con el módulo y el log lo dice. Ejecuta `probar.py` al actualizar.
- Las condiciones se evalúan en cada operación del proceso. Mantenlas simples: nada de consultas pesadas.
