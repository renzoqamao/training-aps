# Módulo 4: supervision

Un supervisor necesita **mover** trabajo: reasignar una tarea cuando alguien se va de vacaciones, o devolverla a la cola de su grupo. En APS sólo puede hacerlo quien participa en la tarea, o un administrador de la tenencia (que además puede hacer todo lo demás). Este módulo agrega la capacidad `custom-task-supervisor`:

| Puede | No puede |
|---|---|
| reasignar cualquier tarea activa de la tenencia | completarla: la API pública lo sigue exigiendo al asignado o a un candidato |
| liberarla (vuelve a la cola de sus candidatos) | entrar a `/admin/**`, suplantar ni usar la API del motor |
| con el módulo 2, **encontrar** todas las tareas en `custom/historic-tasks/query` | |

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` (módulo 1) | `WEB-INF/lib` | sí |
| `extensiones-historico.jar` (módulo 2) | `WEB-INF/lib`. Opcional, pero sin él el supervisor no tiene cómo ver las tareas ajenas | sí |
| `extensiones-supervision.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| `i18n/traducciones.json` | se aplica a `idm/i18n/es.json` y `en.json` | no (Ctrl+F5) |

## Endpoints

| Endpoint | Cuerpo | Respuesta |
|---|---|---|
| `PUT /activiti-app/api/enterprise/custom/tasks/{taskId}/action/assign` | `{"assignee": <userId>}` | `{"id", "name", "assignee"}` |
| `PUT /activiti-app/api/enterprise/custom/tasks/{taskId}/action/unclaim` | — | ídem, con `assignee` `"null"` |

| Caso | Respuesta |
|---|---|
| Sin la capacidad | 403 «Requiere la capacidad custom-task-supervisor» |
| Falta `assignee`, o el usuario es de otra tenencia | 400 |
| Tarea inexistente, ya terminada o de otra tenencia | 404 |

## Uso

Un caso típico: Ana se va de vacaciones y su supervisora, Sofía, reparte sus tareas.

```bash
# 1. Sofía busca las tareas activas de Ana (módulo 2; ana tiene el id 652)
curl -u sofia@capacitacion.test:<clave> -H "Content-Type: application/json" \
     -d '{"taskAssignee": "652", "finished": false}' \
     http://<servidor>/activiti-app/api/enterprise/custom/historic-tasks/query

# 2. Le pasa una a Bea (id 653)...
curl -u sofia@capacitacion.test:<clave> -X PUT -H "Content-Type: application/json" -d '{"assignee": 653}' \
     http://<servidor>/activiti-app/api/enterprise/custom/tasks/980016/action/assign

# 3. ...y devuelve otra a la cola del grupo
curl -u sofia@capacitacion.test:<clave> -X PUT \
     http://<servidor>/activiti-app/api/enterprise/custom/tasks/980020/action/unclaim
```

Para asignar la capacidad: Identity Management → Capacidades → un grupo de sistema (por ejemplo «Supervisores») → «+ añadir capacidad» → **Supervisar tareas**.

**¿Por qué el supervisor no puede completar?** Separar quién mueve el trabajo de quién lo hace: el supervisor no aprueba en nombre de otro. Completar usa la API pública (`PUT /api/enterprise/tasks/{id}/action/complete`), que este módulo no toca.

## Cómo está hecho

- `SupervisionCapacidades` declara `custom-task-supervisor` con `veTodoElHistorico = true`. Eso basta para que el módulo 2 le muestre todo el histórico, sin que historico sepa que este módulo existe ([cómo](../historico/README.md#cómo-está-hecho)).
- `SupervisorTareasService` exige la capacidad (`RegistroCapacidades.exigir`, módulo 1), comprueba que la tarea esté activa y sea de la tenencia del supervisor, y llama a `TaskService.setAssignee` / `unclaim` del motor. Al usar el motor directamente, se salta la comprobación de APS de que quien reasigna participe en la tarea; por eso la comprobación de la capacidad va primero.
- Los cambios quedan en el histórico de la tarea como cualquier reasignación.

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.SupervisionConfiguration` / `...api.SupervisionApiConfiguration` | Puentes hacia los paquetes del módulo |
| `com.capacitacion.supervision.SupervisionCapacidades` | Declara `custom-task-supervisor` |
| `com.capacitacion.supervision.SupervisorTareasService` | Valida y reasigna o libera |
| `com.capacitacion.api.supervision.SupervisionRestController` | Los dos `PUT .../action/...` |

## Comprobar

[`probar.py`](./probar.py) crea los usuarios supervisor, ana y bea, el grupo «Capacitación Atención» y despliega [`ejemplos/supervisionDemo.bpmn20.xml`](./ejemplos/supervisionDemo.bpmn20.xml). Al final borra todo y deja inactivos a los usuarios.

```bash
cd ExtensionesPropias/supervision
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> python probar.py
```

```
1. Sin la capacidad
  OK    supervisor reasigna -> 403
2. Con custom-task-supervisor (sin participar en la tarea)
  OK    reasigna a ana -> 200 {'assignee': '652', 'name': 'Atender', 'id': '980016'}
  OK    la libera: vuelve a la cola de Atención -> 200
  OK    la reasigna a bea
  OK    sin assignee -> 400
  OK    tarea inexistente -> 404
3. Lo que la capacidad NO da
  OK    completarla con la API pública -> 403; sigue activa
  OK    no es administrador: /admin/users -> 403
  OK    bea, la asignada, sí la completa
4. Encontrar las tareas (con el módulo historico)
  OK    custom/historic-tasks/query la encuentra (200, total 1); la pública -> 403
```

**Riesgo:** como `customGrupos` (módulo 3), supone que el motor nombra la tenencia `tenant_<id>`.
