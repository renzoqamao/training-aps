# Módulo 3: grupos

Dos cosas sobre grupos funcionales que APS no resuelve:

1. **Poner el jefe de un grupo sin ser administrador.** El jefe (*manager*) de un grupo funcional ve el trabajo de todo su grupo ([Identidad y permisos](../../IdentidadPermisos/identidadPermisos.md#qué-ve-cada-uno)). La API pública no permite ponerlo: sólo la pantalla de Identity Management, con un administrador. Este módulo agrega el endpoint y la capacidad `custom-group-manager`.
2. **Grupos por nombre en el BPMN.** `candidateGroups` lleva el **id numérico** del grupo, que cambia entre ambientes (desarrollo, pruebas, producción). El bean `customGrupos` lo busca por nombre al crear la tarea.

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` (módulo 1) | `WEB-INF/lib` | sí |
| `extensiones-grupos.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| `i18n/traducciones.json` | se aplica a `idm/i18n/es.json` y `en.json` | no (Ctrl+F5) |

No necesita el módulo 2.

## 1. Jefe de grupo

| Endpoint | Quién |
|---|---|
| `PUT /activiti-app/api/enterprise/custom/groups/{groupId}/manager/{userId}` | quien tiene `custom-group-manager` o administra la tenencia |
| `DELETE /activiti-app/api/enterprise/custom/groups/{groupId}/manager/{userId}` | ídem |

| Caso | Respuesta |
|---|---|
| Sin la capacidad | 403 «Requiere la capacidad custom-group-manager» |
| Grupo de sistema | 400 «Sólo grupos funcionales»: los de sistema dan capacidades y quedan para los administradores |
| Grupo que no existe o de otra tenencia | 404 |
| Usuario de otra tenencia | 400 |

```bash
# gestor tiene custom-group-manager: pone a carla (id 2010) como jefa de Aprobadores (id 1057)
curl -u gestor@capacitacion.test:<clave> -X PUT \
     http://<servidor>/activiti-app/api/enterprise/custom/groups/1057/manager/2010
```

Para asignar la capacidad: Identity Management → Capacidades → un grupo de sistema → «+ añadir capacidad» → **Gestionar jefes de grupo**. La capacidad **no** hace administrador a quien la tiene: sigue sin `/admin/**`.

**Cómo está hecho:** `JefeGrupoService` valida los permisos y llama a `GroupService.addGroupManager` / `removeGroupManager`, el mismo servicio de APS que usa la pantalla de Identity Management. Los errores salen con `ErrorPropio` (módulo 1), por eso llegan con su código y su mensaje.

## 2. customGrupos: el grupo candidato por nombre

En el BPMN, en lugar del id:

```xml
<userTask id="revisar" name="Revisar"
          activiti:candidateGroups="${customGrupos.id(execution, 'Aprobadores')}"/>
```

En el App Designer: tarea de usuario → **Asignación** → pestaña de expresión (o «Fijo» con la expresión como valor) → `${customGrupos.id(execution, 'Aprobadores')}`.

- Busca el **grupo funcional** con ese nombre en la tenencia del proceso, al crear la tarea.
- Si no hay exactamente uno, **falla**: la operación que creaba la tarea (iniciar el proceso, completar la anterior) se deshace y responde 500. Es mejor que una tarea sin candidatos que nadie ve.
- Sirve igual en `candidateGroups` de varias tareas, o en una expresión de una tarea de servicio para guardar el id en una variable.

**Por qué está en `com.activiti.extension.bean`:** APS registra los beans de ese paquete sin necesidad de puente, y con `beans.whitelisting.enabled=true` en `activiti-app.properties` sólo esos son visibles desde las expresiones del BPMN ([Service Task](../../ServiceTask/serviceTask.md)).

## Comprobar

[`probar.py`](./probar.py) crea los usuarios gestor y miembro, los grupos «Capacitación …» y despliega [`ejemplos/gruposDemo.bpmn20.xml`](./ejemplos/gruposDemo.bpmn20.xml). Al final borra todo y deja inactivos a los usuarios.

```bash
cd ExtensionesPropias/grupos
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> python probar.py
```

```
1. Jefe de grupo con la capacidad custom-group-manager
  OK    gestor sin la capacidad -> 403
  OK    gestor con custom-group-manager pone a miembro como jefe de Revisores -> 200
  OK    en un grupo de sistema -> 400 (sólo funcionales)
  OK    grupo inexistente -> 404
  OK    la capacidad no hace administrador al gestor: /admin/users -> 403
  OK    gestor quita el jefe -> 200
  OK    el administrador de la tenencia también puede (sin la capacidad)
2. customGrupos: el grupo candidato se busca por nombre al crear la tarea
  OK    «Revisar» queda en la cola de Revisores (id 1151), sin escribir el id en el BPMN
  OK    miembro (de Revisores) la ve en su cola
  OK    sin el grupo, iniciar falla (HTTP 500) y no queda ninguna instancia a medias
```

## Clases

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.GruposConfiguration` / `...api.GruposApiConfiguration` | Puentes hacia los paquetes del módulo |
| `com.capacitacion.grupos.GruposCapacidades` | Declara `custom-group-manager` |
| `com.capacitacion.grupos.JefeGrupoService` | Valida y pone o quita el jefe |
| `com.capacitacion.api.grupos.GruposRestController` | `PUT` y `DELETE .../groups/{groupId}/manager/{userId}` |
| `com.activiti.extension.bean.CustomGrupos` | Bean `customGrupos` para las expresiones del BPMN |

**Riesgo:** `customGrupos` supone que el motor nombra la tenencia `tenant_<id>`, como hace APS con una sola tenencia (marcado con `shortcut:`).
