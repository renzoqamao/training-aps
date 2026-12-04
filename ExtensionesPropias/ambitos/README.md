# Módulo 6: ambitos

`custom-historic-all` (módulo 2) y `custom-task-supervisor` (módulo 4) ven **toda** la tenencia. Muchas veces no es lo que se quiere: el supervisor de la región Norte sólo debería ver y mover los pedidos del Norte. Este módulo agrega a `custom-reglas.json` (módulo 5) una sección `ambitos` que recorta lo que ve una de esas capacidades según **una variable del proceso**.

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-comun.jar` (módulo 1) | `WEB-INF/lib`. **Actualízalo**: este paso le añade `FiltroVisibilidad` | sí |
| `extensiones-historico.jar` (módulo 2) | `WEB-INF/lib`. **Actualízalo**: ahora aplica el filtro | sí |
| `extensiones-supervision.jar` (módulo 4) | `WEB-INF/lib`. **Actualízalo** si lo usas | sí |
| `extensiones-reglas.jar` (módulo 5) | `WEB-INF/lib`. **Actualízalo**: ahora expone las otras secciones del archivo | sí |
| `extensiones-ambitos.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| sección `ambitos` en `custom-reglas.json` | el mismo archivo del [módulo 5](../reglas/README.md#dónde-va-custom-reglasjson) | **no**: se relee al cambiar |

Sin la sección `ambitos`, o sin este jar, nada cambia: las capacidades ven todo, como en los módulos 2 y 4.

## La sección ambitos

[`ejemplos/custom-reglas.json`](./ejemplos/custom-reglas.json). Va junto a las reglas del módulo 5, en el mismo archivo:

```json
{
  "ambitos": [
    {"grupo": "Supervisores Norte", "variable": "region", "valores": ["NORTE"]},
    {"grupo": "Supervisores Sur",   "variable": "region", "valores": ["SUR"]},
    {"grupo": "Gerencia comercial", "variable": "region", "valores": ["NORTE", "SUR"]}
  ]
}
```

| Campo | Significado |
|---|---|
| `grupo` | Nombre de un grupo (funcional o de sistema) de la tenencia |
| `variable` | Variable del proceso que decide el ámbito. El proceso debe guardarla al iniciar |
| `valores` | Los valores que ven los miembros del grupo. Siempre entre corchetes, aunque sea uno |

Con este ejemplo:

| Usuario | Capacidad | Ve |
|---|---|---|
| Ana, en «Supervisores Norte» | `custom-task-supervisor` | sólo las instancias con `region = NORTE`, y sólo puede mover sus tareas |
| Luis, en «Supervisores Norte» y «Supervisores Sur» | `custom-historic-all` | NORTE y SUR: los ámbitos de un usuario **se suman** |
| Carla, en «Gerencia comercial» | `custom-historic-all` | NORTE y SUR |
| Pedro, en ningún grupo con ámbito | `custom-historic-all` | **todo**, como sin el módulo |
| Un administrador de la tenencia | — | todo: los ámbitos no lo afectan |
| Un usuario sin estas capacidades | — | lo de siempre: donde participa. Los ámbitos no le quitan nada |

**Importante:** quien tiene la capacidad y **no** está en ningún grupo con ámbito sigue viendo todo. Los ámbitos recortan; no son una lista de permitidos.

## Qué recorta

| Dónde | Efecto |
|---|---|
| `POST /api/enterprise/custom/historic-process-instances/query` (módulo 2) | sólo las instancias de su ámbito |
| `POST /api/enterprise/custom/historic-tasks/query` (módulo 2) | sólo las tareas de esas instancias |
| `PUT /api/enterprise/custom/tasks/{id}/action/assign` y `unclaim` (módulo 4) | fuera de su ámbito responde **404**, como si la tarea no existiera |

No recorta la API pública de APS ni la interfaz: ahí estas capacidades no dan nada.

Un ámbito mal escrito (por ejemplo `"valores": "NORTE"` sin corchetes) hace fallar la consulta con un error, **en vez de** abrir la visibilidad. El error queda en el log de APS.

## Cómo está hecho

Los módulos 2 y 4 no saben de ámbitos. El módulo 1 define una interfaz, `FiltroVisibilidad`, y ellos la usan **si hay alguna instalada**:

```java
@Autowired
private ObjectProvider<FiltroVisibilidad> filtro;    // módulo 2
...
else filtro.ifAvailable(f -> f.procesos(q, yo));     // sólo si alguien la implementa
```

Este módulo la implementa con `AmbitoService`, que lee la sección `ambitos` con `ReglasConfig.seccion("ambitos")` (módulo 5). Así, el archivo se relee sin reiniciar y se mantiene la versión anterior si tiene un error de JSON.

- **Procesos:** añade a la consulta `variable = valor1 OR variable = valor2 ...`.
- **Tareas:** con un solo valor, filtra por la variable del proceso. Con varios, primero busca las instancias del ámbito y después filtra las tareas por esas instancias. En APS 24.4 con PostgreSQL, el `or()` de variables en una consulta de tareas genera un SQL que exige todas las condiciones a la vez y puede no devolver nada. Por eso no se usa ahí. Con más de 30000 instancias en el ámbito, la consulta de tareas responde 400 y pide filtrar por proceso o por instancia.
- **Supervisión:** antes de mover una tarea, lee la variable de su instancia y comprueba que esté en el ámbito.

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.AmbitosConfiguration` | Puente hacia `com.capacitacion.ambitos` |
| `com.capacitacion.ambitos.AmbitoService` | Implementa `FiltroVisibilidad` con la sección `ambitos` |
| `com.capacitacion.comun.FiltroVisibilidad` (módulo 1) | La interfaz que usan los módulos 2 y 4 |

## Comprobar

[`probar.py`](./probar.py) despliega [`ejemplos/pedidoRegional.bpmn20.xml`](./ejemplos/pedidoRegional.bpmn20.xml), inicia un pedido NORTE y uno SUR, y crea los usuarios consultor y supervisor y los grupos «Capacitación …». Como la prueba del módulo 5, **escribe en el `custom-reglas.json` del servidor** y al terminar deja lo que había.

```bash
cd ExtensionesPropias/ambitos
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_TEST_PASS=<clave> \
APS_REGLAS=<carpeta del compose>/activiti-app/lib/custom-reglas.json python probar.py
```

```
1. Sin ámbitos: la capacidad ve todo
  OK    consultor (custom-historic-all) ve (['NORTE', 'SUR'], ['NORTE', 'SUR'])
2. Con ámbitos (ejemplos/custom-reglas.json, grupos con el prefijo «Capacitación»)
  OK    consultor en Supervisores Norte: procesos y tareas (['NORTE'], ['NORTE'])
  OK    el administrador no se recorta: (['NORTE', 'SUR'], ['NORTE', 'SUR'])
  OK    también en Supervisores Sur: los ámbitos se suman (['NORTE', 'SUR'], ['NORTE', 'SUR'])
3. Supervisión dentro y fuera del ámbito (módulo supervision)
  OK    reasigna la tarea de NORTE -> 200
  OK    la de SUR -> 404, como si no existiera
4. Ámbito mal escrito: error, no visibilidad abierta
  OK    "valores" sin corchetes -> HTTP 500
```

Después de actualizar los jars, vuelve a ejecutar también los `probar.py` de los módulos 2, 4 y 5.
