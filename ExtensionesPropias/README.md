# Extensiones propias de APS

Extensiones Java para APS 24.4.0, **un módulo por funcionalidad**. Cada módulo genera su propio jar y trae su guía y un `probar.py` que comprueba que funciona. Se instalan en orden: cada uno necesita los anteriores que indica la tabla.

| # | Módulo | Qué agrega | Necesita | Guía |
|---|---|---|---|---|
| 1 | `comun` | Base: capacidades propias, errores con mensaje, endpoints en el Swagger de APS | — | [comun](./comun/README.md) |
| 2 | `historico` | `historic-*/query` sin el 500 ni el recorte de variables; capacidad `custom-historic-all` | 1 | [historico](./historico/README.md) |
| 3 | `grupos` | Jefe de un grupo funcional sin ser administrador (`custom-group-manager`); bean `customGrupos` para usar grupos por nombre en el BPMN | 1 | [grupos](./grupos/README.md) |
| 4 | `supervision` | Reasignar o liberar cualquier tarea sin poder completarla (`custom-task-supervisor`) | 1 (y 2 para encontrar las tareas) | [supervision](./supervision/README.md) |
| 5 | `reglas` | Validaciones, aprobación y reasignación restringidas desde `custom-reglas.json`, sin reiniciar; capacidades `custom-task-approver` y `custom-task-reassign` | 1 | [reglas](./reglas/README.md) |
| 6 | `ambitos` | Recorta lo que ven `custom-historic-all` y `custom-task-supervisor` según una variable del proceso (sección `ambitos` de `custom-reglas.json`) | 1, 2, 5 (y 4) | [ambitos](./ambitos/README.md) |
| 7 | `integraciones` | Beans `customCorreo` y `customAcs`: correo y publicación en ACS que nunca detienen el proceso (propiedades `email.*` y `custom.acs.*`) | — | [integraciones](./integraciones/README.md) |

Todo se probó en APS 24.4.0. Las capacidades, endpoints y variables usan el prefijo `custom` para distinguirlos de los de APS.

## Compilar

Requisitos: JDK 17 y Maven 3.8+, con acceso a los artefactos `com.activiti` (Nexus enterprise de Alfresco, ver [Configuración de proyecto Maven](../ConfigurationMavenProject/mavenProject.md)).

```bash
cd ExtensionesPropias
mvn package          # todos los módulos; o mvn -o package si las dependencias ya están en ~/.m2
# un solo módulo y lo que necesita: mvn package -pl historico -am
```

Resultado: `<módulo>/target/extensiones-<módulo>.jar`.

## Dónde va cada archivo

Hay cuatro tipos de archivo. Cada guía de módulo dice cuáles usa.

| Archivo | Para qué | VM (Tomcat) | Docker Compose |
|---|---|---|---|
| `extensiones-<módulo>.jar` | El código | `<tomcat>/webapps/activiti-app/WEB-INF/lib/` | volumen hacia `/usr/local/tomcat/webapps/activiti-app/WEB-INF/lib/` |
| Traducciones de capacidades (`<módulo>/i18n/traducciones.json`) | El nombre legible en Identity Management | se aplican sobre `<tomcat>/webapps/activiti-app/idm/i18n/es.json` y `en.json` | se aplican sobre una copia y se montan como volumen |
| `custom-reglas.json` (módulos 5 y 6) | Reglas que se cambian sin reiniciar | `<tomcat>/lib/custom-reglas.json` | volumen hacia `/usr/local/tomcat/lib/custom-reglas.json` |
| Propiedades (módulo 7) | Servidor de correo, conexión a Alfresco | `<tomcat>/lib/activiti-app.properties` | variables de entorno del servicio, o el `activiti-app.properties` montado |

`<tomcat>` es la carpeta donde está instalado el Tomcat de APS (la que contiene `bin/`, `lib/` y `webapps/`).

### En una VM (Tomcat)

```bash
# 1. Los jars
cp comun/target/extensiones-comun.jar <tomcat>/webapps/activiti-app/WEB-INF/lib/

# 2. Las traducciones (si el módulo trae i18n/traducciones.json)
python comun/i18n/aplicar.py <tomcat>/webapps/activiti-app/idm/i18n historico/i18n/traducciones.json

# 3. Reiniciar APS
<tomcat>/bin/shutdown.sh && <tomcat>/bin/startup.sh
```

### En Docker Compose

Los archivos quedan en una carpeta junto al `compose.yaml` y se montan en el servicio de APS (en el ejemplo, `process`):

```
aps-docker/
├── compose.yaml
└── activiti-app/
    ├── webapps/activiti-app/WEB-INF/lib/extensiones-comun.jar
    ├── webapps/activiti-app/idm/i18n/es.json, en.json     (módulos con capacidades)
    └── lib/custom-reglas.json                               (módulos 5 y 6)
```

```yaml
services:
  process:
    volumes:
      - ./activiti-app/webapps/activiti-app/WEB-INF/lib/extensiones-comun.jar:/usr/local/tomcat/webapps/activiti-app/WEB-INF/lib/extensiones-comun.jar
```

Después de cambiar `compose.yaml` o reemplazar un jar, **recrea** el contenedor (reiniciarlo no basta para ver un archivo montado nuevo):

```bash
docker compose up -d --force-recreate process
docker compose logs -f process        # buscar "com.capacitacion" y errores al arrancar
```

**Traducciones en Docker:** los archivos de idioma están dentro de la imagen. Se copian una vez, se modifican y se montan:

```bash
mkdir -p activiti-app/webapps/activiti-app/idm/i18n
docker compose cp process:/usr/local/tomcat/webapps/activiti-app/idm/i18n/es.json activiti-app/webapps/activiti-app/idm/i18n/
docker compose cp process:/usr/local/tomcat/webapps/activiti-app/idm/i18n/en.json activiti-app/webapps/activiti-app/idm/i18n/
python <ruta>/ExtensionesPropias/comun/i18n/aplicar.py activiti-app/webapps/activiti-app/idm/i18n <ruta>/ExtensionesPropias/historico/i18n/traducciones.json
```

```yaml
      - ./activiti-app/webapps/activiti-app/idm/i18n/es.json:/usr/local/tomcat/webapps/activiti-app/idm/i18n/es.json
      - ./activiti-app/webapps/activiti-app/idm/i18n/en.json:/usr/local/tomcat/webapps/activiti-app/idm/i18n/en.json
```

Al cambiar de versión de APS, vuelve a copiar los originales de la imagen nueva y a aplicar las traducciones.

## Probar

Cada módulo trae `probar.py` (Python 3, sin librerías extra; usa [`herramientas/aps.py`](../herramientas/README.md)). Se ejecuta contra un APS **de pruebas** con los jars ya desplegados:

```bash
export APS_BASE=http://<servidor>:<puerto>/activiti-app APS_USER=admin@app.activiti.com APS_PASS=<clave>
export APS_TEST_PASS=<clave para los usuarios de prueba>   # la mayoría crea usuarios *@capacitacion.test y al final los deja inactivos
cd ExtensionesPropias/comun && python probar.py
```

## Quitar o actualizar

- **Quitar un módulo:** borrar su jar (o su volumen), y recrear o reiniciar. Las capacidades que se asignaron quedan guardadas en los grupos, pero sin el jar no hacen nada.
- **Actualizar APS:** cambiar `suite.version` en `pom.xml`, recompilar y volver a ejecutar los `probar.py`. Algunos módulos usan clases internas de APS (marcadas en el código con `shortcut:`), que pueden cambiar entre versiones.
- **No mezclar** estos jars con otro jar que traiga las mismas clases o registre las mismas capacidades.
