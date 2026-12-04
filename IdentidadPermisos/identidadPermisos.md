# Identidad y permisos: tenencia, organización, capacidades, visibilidad y suplantación

Quién es quién en APS y qué puede ver o hacer cada persona: la tenencia, los usuarios, los dos tipos de grupo, las capacidades, la visibilidad de procesos y tareas, y la suplantación (*impersonation*). Lo marcado como **comprobado** se ejecutó en APS 24.4.0 con [`ejemplos/probar.py`](./ejemplos/probar.py) y el proceso [`ejemplos/solicitudIdentidad.bpmn20.xml`](./ejemplos/solicitudIdentidad.bpmn20.xml). Los nombres de los ejemplos son inventados.

```bash
cd IdentidadPermisos/ejemplos
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave para los usuarios de prueba> python probar.py
```

El script crea (o reutiliza) cinco usuarios y tres grupos, publica una app con el proceso, recorre cada caso y al final borra lo que creó y deja inactivos a los usuarios (APS no permite borrarlos):

| Usuario | Grupo | Tipo de grupo | Capacidad |
|---|---|---|---|
| ana | — | — | ninguna: es quien pide |
| bruno, carla | Capacitación Aprobadores | funcional | ninguna |
| elena | Capacitación Auditores | de sistema | `tenant-admin` |
| integracion | Capacitación Integraciones | de sistema | `tenant-admin-api` |

El proceso: ana inicia una solicitud, «Aprobar» va a la cola de Aprobadores y «Confirmar» vuelve a ana.

## Resumen

| Concepto | Qué es | Dónde se administra |
|---|---|---|
| **Tenencia** (*tenant*) | El espacio que contiene usuarios, grupos, apps y procesos. Con la licencia habitual hay una sola. | Identity Management → Tenencias |
| **Usuario** | Una persona o una cuenta técnica. Entra con su email (o con su usuario del directorio si hay LDAP). | Identity Management → Usuarios |
| **Grupo funcional** (organización) | Un equipo que recibe tareas. Desde la interfaz no da permisos (por API sí se le pueden poner). Puede tener un jefe. | Identity Management → Organización |
| **Grupo de sistema** | Da **capacidades** a sus miembros. | Identity Management → Capacidades |
| **Capacidad** (*capability*) | Un permiso: administrar la tenencia, usar la API del motor, abrir el App Designer… | En el grupo de sistema → «+ añadir capacidad» |
| **Vínculo** (*identity link*) | La relación de una persona con una instancia o una tarea: la inició, la tiene asignada, la tiene en su cola, participa. | Lo crea el motor al trabajar |
| **Suplantación** | Una cuenta administradora llama a la API **en nombre de otro usuario**. | Cabeceras HTTP |

## 1. Tenencia

Una tenencia agrupa todo: usuarios, grupos, apps, procesos y datos. Las instalaciones con la licencia habitual tienen **una sola**, y todo pertenece a ella.

**Comprobado:**
- La API pública la numera: `tenantId = 1` (lo devuelve `GET /api/enterprise/profile`). El motor la llama `tenant_1`; por eso la API del motor pide `?tenantId=tenant_1` en la URL ([API ReST](../API-ReST/apiRest.md#reglas-que-conviene-saber)).
- Los endpoints de administración piden la tenencia en la URL: `GET /api/enterprise/admin/users` **sin** `?tenantId=1` responde **403**, también al administrador. Con `?tenantId=1`, 200.
- `GET /api/enterprise/admin/tenants` lista las tenencias (sólo para quien administra la tenencia).
- La licencia dice si admite varias tenencias: `GET /api/enterprise/license` → `"multiTenant": false` en la instalación de prueba.

**Varias tenencias:** sólo con una licencia multitenencia. En ese caso existen las capacidades `tenant-mgmt` («Administrar varias tenencias») y `tenant-mgmt-api`, que administran todas las tenencias. Con una licencia de una sola tenencia **no se pueden asignar**: no aparecen entre las capacidades disponibles (comprobado) y asignarlas por API responde 403.

## 2. Usuarios

- Se crean en Identity Management o con `POST /api/enterprise/admin/users` (`email`, `firstName`, `lastName`, `password`, `tenantId: 1`, `type: "enterprise"`, `status: "active"`).
- **No se borran:** se desactivan (`status: "inactive"`). Un usuario inactivo no puede entrar.
- **Comprobado:** la clave y el estado se cambian con la actualización masiva `PUT /api/enterprise/admin/users` con `{"users": [<ids>], "status": "active", "password": "<clave>"}`. `PUT /admin/users/{id}` no aplica la clave (el usuario recibe 401 al entrar).
- Todo usuario creado por API queda en los grupos de sistema `analytics-users` y `app-designer-users` (acceso a Analytics y al App Designer en la interfaz).

**Usuarios de un directorio (LDAP / Active Directory):** con la sincronización activa, APS crea los usuarios y los grupos del directorio y guarda su identificador en `externalId`:
- En los usuarios, `externalId` es el valor del atributo configurado en `ldap.synchronization.userIdAttributeName` (por ejemplo, `uid`). En los grupos, es el DN completo (`cn=Equipo,ou=groups,dc=ejemplo,dc=test`), no el `cn`.
- Un usuario sincronizado no tiene clave en APS: mientras la autenticación LDAP esté apagada no puede entrar con Basic (401). Con la autenticación LDAP encendida entra con su usuario y su clave del directorio (`fabian`, no su email).
- Con `ldap.allow.database.authenticaion.fallback=true` (así se escribe la propiedad, con la errata) los usuarios que no están en el directorio, como el administrador, siguen entrando con su clave de APS.

## 3. Grupos: de sistema y funcionales

APS tiene dos tipos de grupo y sirven para cosas distintas:

| | Grupo **de sistema** | Grupo **funcional** (organización) |
|---|---|---|
| En la API | `type: 0` | `type: 1` |
| Pestaña de Identity Management | Capacidades | Organización |
| Para qué | Dar **permisos**: cada miembro recibe las capacidades del grupo | Formar **equipos** que reciben tareas: el proceso manda la tarea a la cola del grupo (`candidateGroups`) |
| Da permisos | sí | **no** desde la interfaz. Por API se le pueden poner capacidades y **funcionan** (sección 4) |
| Jefe (*manager*) | no | sí: ve el trabajo de todo el grupo (sección 5) |
| Ejemplo | Auditores (`tenant-admin`), Integraciones (`tenant-admin-api`) | Aprobadores (bruno y carla) |

**Comprobado:**
- En el BPMN, `candidateGroups` lleva el **id numérico** del grupo funcional (por ejemplo `1057`), no su nombre. En el App Designer se elige el grupo en **Asignación → Grupos candidatos** y el editor pone el id. Como el id cambia entre ambientes, al pasar un proceso a otro ambiente hay que revisar los grupos.
- Borrar un grupo funcional que ya tuvo tareas: el primer `DELETE /api/enterprise/admin/groups/{id}` lo dejó en estado `inactive`; el segundo lo borró.

**Grupos de la instalación:**

| Grupo de sistema | Capacidades | Efecto |
|---|---|---|
| Administrators | todas las de la tabla de la sección 4, salvo `tenant-mgmt` y `tenant-mgmt-api` | administra la tenencia |
| analytics-users | `access-reports` | abre Analytics |
| app-designer-users | `access-editor` | abre el App Designer |

### Grupos relacionados: cuidado

En Identity Management, un grupo de sistema tiene la sección **Grupos organizacionales** (en la API, *related groups*: `POST /api/enterprise/admin/groups/{grupoSistema}/related-groups/{grupoFuncional}?type=system-to-functional`). Relacionar un grupo funcional con un grupo de sistema hace que **los miembros del grupo funcional hereden las capacidades del grupo de sistema**, sin figurar como sus miembros.

**Comprobado** (sección 3c del script):
- Aprobadores relacionado con Integraciones (`tenant-admin-api`): bruno entra a la API del motor, pero no administra (`/admin/users` → 403). Al quitar la relación lo pierde al instante.
- Aprobadores relacionado con Auditores (`tenant-admin`): bruno y carla pasan a ver todo el histórico de la tenencia y a usar `/admin/**`. En la práctica son administradores.

Es fácil de pasar por alto, porque:
- la relación sólo se ve desde el grupo de sistema;
- `GET /profile` de bruno no muestra la capacidad heredada (`capabilities: null`);
- bruno no aparece entre los miembros de Auditores.

No hay que confundirlo con la jerarquía de grupos (campos `parentGroupId` y `groups`, grupo padre e hijos), que no hereda capacidades.

## 4. Capacidades

### Qué ventajas da tenant-admin y qué da tenant-admin-api

Son las dos capacidades que más se confunden. Comprobado en APS 24.4.0 con elena (`tenant-admin`) e integracion (`tenant-admin-api`). El script repite las filas de histórico, administración, suplantación, entrada a la API del motor, ver todas las instancias y completar una tarea ajena (sección 8b); el resto se comprobó en las pruebas de la API:

| Qué | Sin capacidades (ana) | `tenant-admin-api` (integracion) | `tenant-admin` (elena) |
|---|---|---|---|
| API pública: lo suyo (procesos, tareas, histórico propio) | ✅ | ✅ (igual que ana) | ✅ |
| API pública: **histórico de toda la tenencia** (`historic-*/query`) | ❌ | ❌ | ✅ |
| API pública: abrir procesos y tareas ajenos por id | ❌ | ❌ | ✅ |
| API pública: **administrar** usuarios, grupos y capacidades (`/api/enterprise/admin/**`) | ❌ 403 | ❌ 403 | ✅ |
| **Suplantar** a otro usuario | ❌ (se ignora) | ❌ (se ignora, sin aviso) | ✅ |
| **API del motor** (`/api/runtime`, `/api/history`, `/api/repository`…) | ❌ 403 | ✅ | ✅ |
| En la API del motor: ver **todas** las instancias y tareas (no hay filtro de visibilidad) | — | ✅ | ✅ |
| En la API del motor: **completar o reasignar cualquier tarea**, sin ser candidato ni asignado | — | ✅ | ✅ |
| En la API del motor: desplegar BPMN, iniciar por clave sin app, ver y reintentar jobs | — | ✅ | ✅ |
| Interfaz: Identity Management completo (usuarios, grupos, capacidades) | ❌ | ❌ | ✅ (no lo comprueba el script) |

En resumen:
- **`tenant-admin-api`** es para **integraciones** que trabajan con el motor directamente (desplegar, iniciar, consultar todo, completar tareas desde otro sistema). No administra usuarios ni suplanta, y en la API pública es un usuario más.
- **`tenant-admin`** es **administrador de la tenencia**: todo lo anterior, más administrar usuarios y grupos, ver todo en la API pública y suplantar.

> ⚠ **No existe una capacidad «sólo ver todo».** `tenant-admin` ve todo, pero también administra. `tenant-admin-api` ve todo, pero sólo por la API del motor, donde además puede completar cualquier tarea. Hay que tratar las dos como cuentas de administrador.

### ¿Importa en qué grupo está la capacidad?

**No: lo que cuenta es la capacidad, no el grupo que la tiene.** Comprobado (secciones 3b, 3c y 3d del script):

> **«Administración de tenencias de este grupo» no quiere decir «administrar este grupo».** Así aparece `tenant-admin` en la interfaz en español, y hay que leerlo como «los miembros de este grupo administran la tenencia». Quien la recibe administra **toda** la tenencia (todos los usuarios, grupos e instancias), no sólo el grupo donde está la capacidad. APS no tiene un «administrador de un grupo». Lo más parecido es el **jefe** de un grupo funcional, que ve el trabajo de su equipo pero no administra nada ([sección 5](#qué-ve-cada-uno)).

| Dónde está la capacidad | ¿Funciona? | Comprobado |
|---|---|---|
| En el grupo **Administrators** que trae APS (o uno propio con las mismas capacidades, como un grupo «Superusuarios») | ✅ Da `tenant-admin`, `tenant-admin-api` **y además** el resto: App Designer, Analytics, modelos de todos, publicar en el panel, licencia | elena, sólo con `tenant-admin` en Auditores, ve el mismo histórico que admin (1060 instancias en la prueba) |
| En un **grupo de sistema propio** (Auditores, Integraciones) | ✅ Exactamente el efecto de esa capacidad, nada más. `tenant-admin` en Auditores da lo mismo que en Administrators; la diferencia de Administrators son sus **otras** capacidades | secciones 3 y 3b |
| En un **grupo funcional**, puesta por API | ✅ **También funciona**, aunque la interfaz no lo ofrece en la pestaña Organización | con `tenant-admin-api` en Aprobadores, bruno entra a la API del motor; con `tenant-admin`, administra usuarios |
| En un grupo de sistema **relacionado** con un grupo funcional | ✅ Los miembros del funcional la heredan sin figurar como miembros | sección 3c |
| Al **quitarla** (del grupo o la relación) | Se pierde al instante, sin volver a entrar | secciones 3b y 3c |

> ⚠ **Capacidades en grupos funcionales:** la API las acepta (`POST /api/enterprise/admin/groups/{grupoFuncional}/capabilities` → 200) y funcionan. Un equipo de trabajo puede acabar con permisos de administración sin que nadie lo vea en la pestaña Capacidades. Al revisar permisos, consulta también los grupos funcionales: `GET /api/enterprise/admin/groups/{id}` muestra sus `capabilities`.

### Una capacidad propia (creada por una extensión)

Una extensión Java puede registrar capacidades nuevas (por ejemplo `custom-historic-all`); aparecen en «+ añadir capacidad» junto a las de APS. **Comprobado** (sección 3d, sólo si hay alguna instalada):
- Por sí sola **no da nada** de APS: carla con sólo la capacidad propia recibe 403 en `/admin/users` y en la API del motor.
- Su efecto es únicamente el que programe la extensión, que comprueba si el usuario la tiene.
- Se combina con las de APS: en el mismo grupo, añadir `tenant-admin-api` le abre la API del motor.

Esto permite dar un permiso concreto («ver el histórico de toda la tenencia») **sin** dar `tenant-admin`. Cómo se programa: módulo de capacidades de las extensiones propias.

### Cómo se asignan

Las capacidades no se dan a una persona: se dan a un grupo, y las reciben todos sus miembros.

1. Entrar a activiti-app con un administrador y abrir **Identity Management**.
2. Pestaña **Capacidades**: crear o elegir un grupo de sistema y añadir sus miembros.
3. En la sección de capacidades del grupo, **«+ añadir capacidad»** y elegirla.

Por API: `POST /api/enterprise/admin/groups/{id}/capabilities` con `{"capabilities": ["tenant-admin"]}`; las que se pueden asignar a un grupo salen en `GET /api/enterprise/admin/groups/{id}/potential-capabilities`.

| Nombre interno | Texto en la interfaz (español) | Qué abre |
|---|---|---|
| `tenant-admin` | Administración de tenencias de este grupo | **Ver todo** el histórico de la tenencia, `/api/enterprise/admin/**` (usuarios, grupos, capacidades), la API del motor y la **suplantación** |
| `tenant-admin-api` | Acceder a la API REST | **Sólo la API del motor** (`/api/runtime`, `/api/history`…). En la API pública no cambia nada |
| `access-all-models-in-tenant` | Acceder a todos los modelos de tenencia | Leer modelos de otros usuarios |
| `access-editor` | Acceder a la aplicación App Designer | El App Designer en la interfaz |
| `access-reports` | Acceder a la aplicación de análisis | Analytics en la interfaz |
| `publish-app-to-dashboard` | Publicar aplicación en el panel de inicio | Publicar apps en el panel |
| `upload-license` | Cargar licencia | Subir la licencia |
| `tenant-mgmt` / `tenant-mgmt-api` | Administrar varias tenencias / Acceder a la API REST (varias tenencias) | Lo mismo para todas las tenencias. Sólo con licencia multitenencia (sección 1) |

**Comprobado** (sección 3 del script):

| Usuario | `GET /api/enterprise/admin/users` | API del motor (`GET /api/management/engine`) |
|---|---|---|
| ana (sin capacidades) | 403 | 403 |
| integracion (`tenant-admin-api`) | 403 | **200** |
| elena (`tenant-admin`) | 200 | 200 |

> ⚠ **El texto de la interfaz confunde.** «Acceder a la API REST» no da acceso a la API pública (cualquier usuario activo ya la usa) ni deja ver lo ajeno: sólo abre la API del motor. Ver todo y suplantar lo da «Administración de tenencias de este grupo».

## 5. Papeles en un proceso y visibilidad

### Quién es quién

Cada persona se relaciona con una instancia o una tarea con un **vínculo** (se ven con `GET /api/enterprise/process-instances/{id}/identitylinks` y `GET /api/enterprise/tasks/{id}/identitylinks`):

| Papel | Vínculo | Cuándo lo tiene | Qué le permite |
|---|---|---|---|
| **Iniciador** | `starter` en la instancia | Inició el proceso | Ver la instancia en su lista y abrir sus tareas por id. Esas tareas **no** salen en sus listas de tareas |
| **Candidato** | `candidate` en la tarea (usuario o grupo) | El BPMN manda la tarea a él o a su grupo | Ver la tarea en su cola mientras nadie la tenga, y reclamarla |
| **Asignado** | `assignee` | La reclamó, se la asignaron o el BPMN fija el asignado | Tenerla en su bandeja y **completarla**: es el único que puede |
| **Dueño** (*owner*) | campo `owner` (sólo en la API del motor) | Delegó la tarea | Recibirla de vuelta cuando el delegado la resuelve |
| **Participante** | `participant` en la tarea y/o la instancia | Lo involucraron, o tuvo la tarea asignada antes | Seguir viendo la tarea o la instancia, también cuando terminan. **No se borra solo** |

### Qué ve cada uno

**Comprobado** (secciones 4 y 5 del script, con la solicitud de ana):
- bruno (Aprobadores) ve «Aprobar» en la **cola** de su grupo (`tasks/query` con `assignment: candidate`).
- Pero bruno **no** ve la instancia en `process-instances/query`: tener la tarea en la cola no basta. Sí puede abrirla por id (`GET /process-instances/{id}`) mientras la tarea está en su cola.
- ana ve su instancia (la inició) y abre la tarea por id, aunque no está en su cola.
- elena (`tenant-admin`) **no** ve la instancia con `process-instances/query`, que sólo trae aquello en que participa, **aunque sea administradora**. La ve con `historic-process-instances/query`.
- integracion (`tenant-admin-api`) no ve nada ajeno en la API pública.
- Cuando bruno reclama la tarea, carla (del mismo grupo) la pierde: `GET /tasks/{id}` le responde 403. bruno, ya asignado, pasa a ver la instancia en su lista.

| Consulta (API pública) | Usuario normal | Jefe de un grupo funcional | `tenant-admin` |
|---|---|---|---|
| `process-instances/query` | Las que inició o en las que participa | Además, las que tienen tareas de su grupo | **Igual que un usuario normal** |
| `historic-process-instances/query` | Igual, en curso y terminadas | Igual | **Todas** las de la tenencia |
| `tasks/query` | Asignadas, en su cola o en las que participa (según `assignment`) | Además, las de su grupo | Igual que un usuario normal |
| `historic-tasks/query` | Las tareas en las que participa | Además, las de su grupo | **Todas** |

**Cuándo deja alguien de ver una tarea o una instancia:** cuando se quita su vínculo (`remove-involved`, `DELETE …/identitylinks/…`), cuando se borra la instancia o, si sólo la veía como candidato de su grupo, cuando otro la reclama. Terminar el proceso **no** quita la visibilidad: lo terminado se ve con `state: completed`. Ser reasignado tampoco: el asignado anterior queda como participante.

### Permisos sobre tareas

| Acción (API pública) | Asignado | Participante | Candidato | Jefe del grupo | Sin relación | `tenant-admin` | `tenant-admin-api` |
|---|---|---|---|---|---|---|---|
| Completar | ✅ | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Reasignar, liberar, delegar, involucrar | ✅ | ✅ | ❌ | ✅ | ❌ | ✅ | ❌ |
| Reclamar (tarea en cola) | — | — | ✅ | ✅ | ❌ | ❌ | ❌ |
| **¿Puede acabar completándola?** | ✅ | ✅ (se la asigna y la completa) | ✅ (la reclama) | ✅ | ❌ | ✅ (se la asigna) | ✅ por la API del motor |

> ⚠ «Sólo el asignado completa» engaña: quien puede reasignar puede asignársela a sí mismo y completarla en dos llamadas. Para restringir de verdad quién aprueba hace falta una extensión.

### Ver lo de otros: dos diseños

| | Grupo que ve todo | Grupo que ve sólo lo suyo |
|---|---|---|
| Permiso | `tenant-admin` por un grupo de sistema (miembro directo o grupo relacionado) | Ninguno |
| Instancias | `historic-process-instances/query` | `process-instances/query` |
| Tareas | `historic-tasks/query` | `tasks/query` |
| Efecto colateral | ⚠ también administra usuarios y grupos (`/admin/**`) | — |

Para dar visibilidad de todo sin poderes de administración hace falta una cuenta técnica detrás de una aplicación propia que filtre lo que ve cada usuario, o una extensión.

## 6. Suplantación (*impersonation*)

Una aplicación propia (por ejemplo, un portal que ya identificó al empleado) llama a APS con **una sola cuenta administradora** y actúa **en nombre de otro usuario** sin conocer su clave. La cuenta se autentica como siempre y añade dos cabeceras:

```bash
curl -u admin@app.activiti.com:<clave> \
     -H "activiti-user: ana@capacitacion.test" \
     -H "activiti-user-value-type: userEmailType" \
     http://<servidor>/activiti-app/api/enterprise/profile
# -> responde con los datos de ana
```

`activiti-user-value-type` indica qué va en `activiti-user`:

| Valor | `activiti-user` lleva | Ejemplo |
|---|---|---|
| `userEmailType` | el email | `ana@capacitacion.test` |
| `userIdType` | el id de APS | `2004` |
| `userExternalIdType` | el `externalId` de un usuario sincronizado desde LDAP, exacto | `fabian` (no `FABIAN`, ni su email, ni su DN) |

### Quién puede suplantar

**Comprobado** (sección 6 del script):

| Caso | Resultado |
|---|---|
| admin con las cabeceras de ana (por email o por id) | ✅ `/profile` responde ana |
| admin con sólo `activiti-user`, sin `activiti-user-value-type` | Se ignoran: sigue siendo admin |
| admin suplanta a un usuario que no existe | 401 |
| elena (`tenant-admin`) suplanta a ana | ✅ funciona |
| integracion (`tenant-admin-api`) suplanta a ana | ❌ **200, pero las cabeceras se ignoran sin aviso**: responde integracion |
| bruno (sin capacidades) intenta hacerse pasar por elena | Se ignoran: sigue siendo bruno. No sirve para ganar permisos |

Sólo suplanta quien tiene **`tenant-admin`** (o `tenant-mgmt`, con licencia multitenencia). `tenant-admin-api` no basta, entre la cuenta con su clave de APS o con la del directorio.

> ⚠ **Si la cuenta no puede suplantar, APS no avisa:** responde 200 como la cuenta real. La aplicación debe comprobarlo, por ejemplo llamando a `GET /api/enterprise/profile` con las cabeceras y verificando que devuelve al usuario suplantado.

### Cambia la identidad, no los permisos

**Comprobado** (sección 7 del script, admin suplantando a ana):

| Consulta | ana con su propia cuenta | admin «como ana» |
|---|---|---|
| `tasks/query`, `process-instances/query` | lo suyo | ✅ lo mismo: lo de ana |
| `historic-process-instances/query`, `historic-tasks/query` | lo suyo (1 instancia) | ❌ **todo lo de la tenencia** (1061 instancias en la prueba) |
| `GET /admin/users?tenantId=1` | 403 | ❌ **200**: la administración sigue abierta |
| API del motor (`/api/runtime`, `/api/history`…) | 403 | Las cabeceras se ignoran: un proceso iniciado «como ana» queda iniciado por admin |

Las consultas que filtran por «en qué participa el usuario» usan a ana. Las que preguntan «¿este usuario administra la tenencia?» siguen mirando la cuenta real. Y la suplantación sólo funciona en `/api/enterprise/**`.

**Lo terminado sin el histórico** (sección 9 del script): `process-instances/query` y `tasks/query` con `"state": "completed"` o `"state": "all"` devuelven, «como ana», exactamente lo mismo que ve ana con su propia cuenta: sus instancias terminadas y sus tareas terminadas. Así un portal puede mostrar «mis solicitudes», también las cerradas, sin usar el histórico.

### Las acciones quedan a nombre del suplantado

**Comprobado** (sección 8 del script): admin «como bruno» reclama y completa «Aprobar», y admin «como ana» completa «Confirmar». En los datos quedan bruno como asignado de «Aprobar», ana como iniciadora y la instancia terminada. **No queda rastro de la cuenta admin**: APS no registra en ningún lado qué cuenta hizo realmente la llamada.

### Recomendaciones para un portal que suplanta

1. La cuenta técnica del portal necesita `tenant-admin`. Protégela como una cuenta de administrador: también puede usar `/admin/**` y ver todo el histórico.
2. Llama sólo a `/api/enterprise/**` y envía **siempre las dos cabeceras**.
3. Comprueba con `GET /profile` que la suplantación funciona (APS no avisa si se ignora).
4. Para «mis solicitudes» usa `process-instances/query` y `tasks/query` (con `state` para lo terminado), **no** `historic-*`, que devolvería todo lo de la tenencia. Si necesitas el histórico, filtra en el portal por el usuario (`startedBy`, `involvedUser`).
5. No ofrezcas ni reenvíes a los usuarios los endpoints `/api/enterprise/admin/**`.
6. Si necesitas saber quién hizo cada acción, regístralo en el portal en cada llamada: la cuenta técnica, el usuario suplantado, el endpoint y la fecha y hora. Por ejemplo: «cuenta-portal actuó como ana en `PUT /api/enterprise/tasks/123/action/complete` el 2026-11-20 10:15».
