# Módulo 2: historico

Una copia de `POST /api/enterprise/historic-process-instances/query` y `historic-tasks/query`, con el mismo cuerpo, los mismos filtros, la misma paginación y la misma respuesta, que corrige dos problemas de APS 24.4.0 y agrega una capacidad:

| | API pública | `/api/enterprise/custom/...` |
|---|---|---|
| Usuario normal | sólo donde participa | igual |
| Usuario con `custom-historic-all` | sólo donde participa | **todo el histórico de la tenencia**, sin ser administrador |
| Administrador de la tenencia | todo | igual |
| Tareas con variables y página llena o `start > 0` | **500** | 200 |
| Procesos o tareas con variables y más de 20000 filas (instancia × variable) | **recorta** instancias y variables sin avisar | completo |

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` (módulo 1) | `WEB-INF/lib` | sí |
| `extensiones-historico.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| `i18n/traducciones.json` | se aplica a `idm/i18n/es.json` y `en.json` ([cómo](../README.md#dónde-va-cada-archivo)) | no (Ctrl+F5 en el navegador) |

## Los dos problemas de la API pública

**1. El 500 de `historic-tasks/query` con variables.** Con `includeProcessVariables` o `includeTaskLocalVariables`, si la página sale llena (por ejemplo `size: 1` y hay 4 tareas) o `start > 0`, APS calcula el total con un `count()` del motor que genera un SQL inválido en PostgreSQL. Respuesta: 500.

**2. El recorte de las variables.** Con variables, el motor trae en una sola consulta una fila por cada combinación instancia × variable, y la corta en `query.historic.process.limit` (20000 por defecto; en tareas, `query.historic.task.limit`). Si hay 30 instancias con 700 variables cada una (21000 filas), la respuesta dice `total` 34 pero llegan 29 instancias, y algunas con parte de sus variables. **Sin error.** Subir el límite sólo mueve el problema.

**Cómo lo evita este módulo:** no le pide las variables al motor junto con la consulta. Primero trae la página de instancias o tareas, y después sus variables con una consulta aparte (`HistoricVariableInstanceQuery`, en lotes de 1000 ids). Las pone en los objetos del motor (`setQueryVariables`) y deja que APS arme la respuesta como siempre. Por eso la respuesta es idéntica a la original.

## Cómo está hecho

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.HistoricoConfiguration` / `...api.HistoricoApiConfiguration` | Puentes hacia los paquetes del módulo ([módulo 1](../comun/README.md#1-que-aps-encuentre-las-clases-los-puentes)) |
| `com.capacitacion.historico.HistoricoCapacidades` | Declara `custom-historic-all` (con `veTodoElHistorico = true`) |
| `com.capacitacion.historico.HistoricoService` | Arma la consulta **campo por campo y en el mismo orden** que APS, aplica la visibilidad y carga las variables aparte |
| `com.activiti.service.runtime.HistoricoBridge` | Llama a métodos `protected` de los servicios de APS: filtros por variables, conversión de la respuesta y paginación |
| `com.capacitacion.api.historico.HistoricoRestController` | Los dos `POST .../query` bajo `/enterprise/custom` |
| `capacitacion-swagger/historico.json` | Los documenta en el API Explorer con los mismos esquemas que los originales |

**Reutilizar código de APS sin copiarlo.** Los servicios de APS que atienden `historic-*/query` (`AlfrescoProcessInstanceQueryService`, `AlfrescoTaskQueryService`) tienen métodos `protected` que hacen justo lo que necesitamos. Una clase en el **mismo paquete** (`com.activiti.service.runtime`) puede llamarlos. `HistoricoBridge` está ahí sólo para eso. Funciona porque los dos jars los carga el mismo classloader (`WEB-INF/lib`).

**La visibilidad.** Igual que la API pública, salvo una pregunta:

```java
private boolean veTodoElTenant(User yo) {
    return SecurityUtils.currentUserCanManageTenant(yo.getTenantId())   // administrador, como en APS
        || capacidades.usuarioVeTodoElHistorico();                      // o una capacidad propia que ve todo
}
```

`usuarioVeTodoElHistorico()` (módulo comun) mira todas las capacidades propias declaradas con `veTodoElHistorico = true`. Hoy es sólo `custom-historic-all`; el [módulo 4](../supervision/README.md) agrega otra sin tocar este código. Con el [módulo 6](../ambitos/README.md), quien ve todo por una capacidad propia puede quedar limitado a una parte (por ejemplo, a una región).

## Uso

Igual que la pública, cambiando sólo la ruta:

```bash
curl -u ana@capacitacion.test:<clave> -H "Content-Type: application/json" \
     -d '{"processDefinitionKey": "solicitud", "includeProcessVariables": true, "size": 50}' \
     http://<servidor>/activiti-app/api/enterprise/custom/historic-process-instances/query
```

Para que alguien vea todo sin ser administrador: Identity Management → Capacidades → un grupo de sistema (por ejemplo «Consulta histórico») → «+ añadir capacidad» → **Consultar el histórico de todas las instancias** (`custom-historic-all`), y añadir a la persona al grupo. Por API:

```
POST /api/enterprise/admin/groups/{grupoId}/capabilities   {"capabilities": ["custom-historic-all"]}
POST /api/enterprise/admin/groups/{grupoId}/members/{userId}
```

La capacidad sólo abre estos dos endpoints: la persona sigue sin `/admin/**`, sin suplantar y sin la API del motor.

## Comprobar

[`probar.py`](./probar.py) despliega [`ejemplos/historicoDemo.bpmn20.xml`](./ejemplos/historicoDemo.bpmn20.xml) (una tarea con prioridad, vencimiento y descripción, y un proceso padre con `callActivity`), crea instancias y envía **cada campo del cuerpo** a la pública y a la copia. Las respuestas deben ser idénticas. Al final borra el despliegue y el grupo, y deja inactivo al usuario de prueba.

```bash
cd ExtensionesPropias/historico
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> python probar.py
```

```
1. Administrador: cada campo del body, pública vs custom
  OK    97/97 bodies con respuesta idéntica
2. Usuario SIN la capacidad: misma visibilidad que la pública
  OK    97/97 bodies con respuesta idéntica
  OK    sólo ve H-2 (donde participa), en procesos y tareas
  OK    tareas de una instancia ajena: pública 403 / custom 403
3. Se asigna la capacidad (API oficial de grupos)
  OK    custom-historic-all aparece como disponible
4. Usuario CON la capacidad: la custom da lo mismo que la pública vista por el administrador
  OK    97/97 bodies con respuesta idéntica
  OK    sigue sin ser admin: API del motor -> HTTP 403
5. Variables con página llena o start > 0 (el 500 de la pública es sólo de historic-tasks)
  OK    tareas {'size': 1}: pública HTTP 500 / custom HTTP 200, total 4
  OK    tareas {'size': 2, 'start': 1}: pública HTTP 500 / custom HTTP 200, total 4
6. Truncado: con includeProcessVariables el motor corta las filas instancia x variable en query.historic.process.limit
  OK    pública (21000 filas > 20000): 29 de 34 instancias, variables por instancia [400, 700] -> truncado
  OK    custom: 34 de 34 instancias, variables por instancia [700] -> completo
7. Swagger de APS (/activiti-app/v3/api-docs, el del API Explorer)
  OK    enterprise/custom/historic-process-instances/query: documentado con el mismo body y respuesta que la pública
```

Si tu APS tiene otro `query.historic.process.limit`, indícalo con `APS_HISTORIC_PROCESS_LIMIT=<valor>`.

En el log de APS, al arrancar:

```
INFO com.capacitacion.comun.SwaggerPropio - Swagger de APS: añadidos 2 paths de historico.json
INFO com.capacitacion.comun.RegistroCapacidades - Capacidades propias registradas: [custom-historic-all]
```

## Riesgos

- **Depende de clases internas de APS 24.4.0:** los métodos `protected` que usa `HistoricoBridge` y `setQueryVariables` de las entidades del motor (marcados con `shortcut:`). Al actualizar APS, recompila contra la versión nueva y ejecuta `probar.py`: si la paridad falla, cambió la API pública.
- **Da visibilidad de todo**, variables incluidas. Asigna `custom-historic-all` sólo a grupos que deban verlo.
- La capacidad queda guardada en el grupo aunque se quite el jar (sin el jar no hace nada).
