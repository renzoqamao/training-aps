# Módulo 1: comun

La base de las demás extensiones. Por sí solo agrega un endpoint de consulta, pero sobre todo resuelve cuatro problemas que aparecen en cuanto se escribe una extensión para APS:

1. APS no encuentra las clases de un jar propio si no están en sus paquetes.
2. APS no deja asignar capacidades que no conoce (403).
3. Los errores de una extensión llegan al cliente como un 500 sin mensaje.
4. Los endpoints propios no aparecen en el API Explorer.

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |

## 1. Que APS encuentre las clases: los puentes

APS sólo busca componentes de Spring en estos paquetes:

| Paquete | Contexto | Para qué |
|---|---|---|
| `com.activiti.extension.conf` | principal | configuraciones (`@Configuration`) |
| `com.activiti.extension.bean` | principal | beans; además son los únicos visibles desde las expresiones del BPMN cuando `beans.whitelisting.enabled=true` |
| `com.activiti.extension.api` | servlet `/api` | controladores REST de la API (Basic auth) |

En vez de poner todo el código en esos paquetes, cada módulo deja ahí **una clase puente** que le pide a Spring que busque en el paquete propio:

```java
package com.activiti.extension.conf;

@Configuration
@ComponentScan("com.capacitacion.comun")          // servicios del módulo
public class ComunConfiguration { }
```

```java
package com.activiti.extension.api;

@Configuration
@ComponentScan("com.capacitacion.api.comun")      // controladores REST del módulo
public class ComunApiConfiguration { }
```

- Los servicios y los controladores van en paquetes distintos (`com.capacitacion.<módulo>` y `com.capacitacion.api.<módulo>`). Si el puente principal escaneara también los controladores, quedarían registrados en el contexto equivocado.
- El contexto de `/api` es hijo del principal: un controlador puede inyectar los servicios del módulo.
- **Cada módulo tiene sus puentes con un nombre distinto** (`ComunConfiguration`, `HistoricoConfiguration`…). Dos clases con el mismo nombre completo en dos jars chocan y sólo se carga una.

## 2. Capacidades propias

APS sólo deja asignar a un grupo las capacidades de dos listas internas (`Capabilities.ALL_CAPABILITIES` y `TENANT_ADMIN_CAPABILITIES`); cualquier otro nombre da 403. `RegistroCapacidades` añade al arrancar las capacidades que declaran los módulos instalados. Desde ese momento:
- aparecen en Identity Management → Capacidades → «+ añadir capacidad»;
- se asignan a un grupo como cualquier otra (por la interfaz o con `POST /api/enterprise/admin/groups/{id}/capabilities`);
- llegan a la sesión del usuario, y el código pregunta por ellas con `SecurityUtils.currentUserHasCapability("custom-...")`.

Un módulo declara su capacidad con un bean:

```java
@Bean
CapacidadPropia historicoTodo() {
    return CapacidadPropia.de("custom-historic-all", true);   // true: quien la tiene ve todo el histórico (módulo 2)
}
```

Y la exige donde haga falta:

```java
RegistroCapacidades.exigir("custom-group-manager");   // 403 con el mensaje "Requiere la capacidad custom-group-manager"
```

Recordatorio ([Identidad y permisos](../../IdentidadPermisos/identidadPermisos.md#una-capacidad-propia-creada-por-una-extensión)): una capacidad propia **no da nada de APS** por sí sola; su efecto es sólo lo que programe la extensión.

### Nombre legible en Identity Management

Sin traducción, la pantalla muestra la clave tal cual: `IDM.SYSTEM-GROUP-MGMT.CAPABILITIES.custom-historic-all`. La traducen los archivos `webapps/activiti-app/idm/i18n/<idioma>.json`, que son de la aplicación web, no del jar. Cada módulo con capacidades trae `i18n/traducciones.json`:

```json
{
  "es": {"custom-historic-all": "Consultar el histórico de todas las instancias",
         "custom-historic-all-DESCRIPTION": "Ver el histórico de procesos y tareas de toda la tenencia sin ser administrador"},
  "en": {"custom-historic-all": "Query the history of all instances",
         "custom-historic-all-DESCRIPTION": "View the process and task history of the whole tenant without being an administrator"}
}
```

y se aplica con [`i18n/aplicar.py`](./i18n/aplicar.py), que inserta las claves sin reformatear el archivo y se puede repetir sin duplicarlas ([dónde están esos archivos en una VM y en Docker](../README.md#dónde-va-cada-archivo)):

```bash
python comun/i18n/aplicar.py <carpeta idm/i18n> historico/i18n/traducciones.json [otro/i18n/traducciones.json ...]
```

El navegador puede tener la versión anterior en caché: recarga con Ctrl+F5.

## 3. Errores con código y mensaje

Una excepción dentro de una extensión llega al cliente como **500** con «For security reasons the stack trace is no longer displayed…». Y si ocurre dentro de un listener del motor, el motor la envuelve en otra excepción. Para responder un código y un mensaje útiles:

```java
throw new ErrorPropio(ErrorPropio.PROHIBIDO, "No puede reasignar esta tarea");   // 403
throw new ErrorPropio(ErrorPropio.INVALIDO, "La fecha no puede caer en sábado"); // 400
```

`ErrorPropioResolver` busca un `ErrorPropio` en la cadena de causas y responde con el mismo formato que APS:

```json
{"message": "No puede reasignar esta tarea", "messageKey": "CUSTOM.ERROR.403"}
```

Aplica a toda la API (`/api/**`). La interfaz web de APS sigue mostrando un error genérico.

## 4. Endpoints en el Swagger de APS

El API Explorer (`/activiti-app/api-explorer.html`) muestra `GET /activiti-app/v3/api-docs`. APS no lo genera: lo lee al arrancar de `WEB-INF/classes/activiti-swagger.json`. `SwaggerPropio` le añade los `capacitacion-swagger/*.json` de todos los jars instalados (cada módulo trae el suyo en `src/main/resources/capacitacion-swagger/`). Pueden usar los esquemas de APS con `$ref`, por ejemplo `#/components/schemas/TaskRepresentation`. Si un archivo está mal escrito, APS arranca igual con el Swagger original y el error queda en el log.

## 5. El endpoint del módulo

| Endpoint | Quién | Respuesta |
|---|---|---|
| `GET /activiti-app/api/enterprise/custom/capacidades` | cualquier usuario activo | las capacidades propias instaladas y si el usuario las tiene: `{"custom-historic-all": true, ...}` |

Sirve para saber qué módulos están desplegados y qué permisos propios tiene alguien. Con sólo `comun` instalado responde `{}`.

Los endpoints propios van **bajo `/api/enterprise/custom/`**: APS reserva el resto de `/api` para la API del motor, y ahí rechaza con 403 a quien no tiene `tenant-admin` o `tenant-admin-api` antes de llegar al controlador.

## Comprobar

```bash
cd ExtensionesPropias/comun
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> python probar.py
```

```
1. Endpoint propio (puente com.activiti.extension.api)
  OK    GET /enterprise/custom/capacidades -> 200 {}
2. Swagger de APS (lo que muestra el API Explorer)
  OK    el Swagger de APS incluye /enterprise/custom/capacidades
3. Un usuario sin capacidades usa /enterprise/custom, pero no la API del motor
  OK    un usuario sin capacidades usa /enterprise/custom/... -> 200
  OK    el mismo usuario en la API del motor -> 403
```

En el log de APS, al arrancar:

```
INFO com.capacitacion.comun.SwaggerPropio - Swagger de APS: añadidos 1 paths de comun.json
INFO com.capacitacion.comun.RegistroCapacidades - Capacidades propias registradas: []
```

## Clases

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.ComunConfiguration` | Puente del contexto principal hacia `com.capacitacion.comun` |
| `com.activiti.extension.api.ComunApiConfiguration` | Puente del servlet `/api` hacia `com.capacitacion.api.comun` |
| `com.capacitacion.comun.CapacidadPropia` | Lo que declara cada módulo: nombre de la capacidad y si ve todo el histórico |
| `com.capacitacion.comun.RegistroCapacidades` | Las registra en APS al arrancar; `exigir()` lanza 403 si falta |
| `com.capacitacion.comun.ErrorPropio` | Excepción con código HTTP y mensaje |
| `com.capacitacion.api.comun.ErrorPropioResolver` | La responde como JSON con su código |
| `com.capacitacion.comun.SwaggerPropio` | Añade `capacitacion-swagger/*.json` al Swagger de APS |
| `com.capacitacion.api.comun.CapacidadesRestController` | `GET /enterprise/custom/capacidades` |

**Riesgo:** `RegistroCapacidades` modifica listas internas de APS. Al actualizar APS, recompila y ejecuta `probar.py`.
