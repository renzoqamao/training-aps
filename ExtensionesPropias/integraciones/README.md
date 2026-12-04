# Módulo 7: integraciones (correo y ACS)

Dos beans para llamar a sistemas externos desde el BPMN **sin que un fallo detenga el proceso**:

| Bean | Hace | Resultado en la variable |
|---|---|---|
| `customCorreo` | Envía un correo HTML con el servidor SMTP de APS | `correoResultado`: `ENVIADO`, `SIN DESTINATARIO` o `ERROR <motivo>` |
| `customAcs` | Publica en Alfresco Content Services los documentos de la instancia, con una cuenta de servicio | `acsPublicacion`: `OK <n>`, `SIN CONTENIDO`, `DESACTIVADO` o `ERROR <motivo>` |

**¿Por qué no usar las tareas de APS?**
- **Correo:** si el SMTP falla, la tarea de correo de APS **deshace la operación** del usuario: no puede iniciar el proceso ni completar la tarea. El editor descarta `ignoreException` al importar el BPMN.
- **ACS:** la tarea «Publicar en Alfresco» necesita que **cada usuario** tenga configurada su cuenta de repositorio, y también detiene el proceso si ACS no responde.

Con estos beans, el proceso sigue y la variable dice qué pasó. Se puede consultar en el histórico, o decidir con una compuerta si hay que reintentar o avisar.

| Archivo | Dónde va | Reiniciar |
|---|---|---|
| `extensiones-integraciones.jar` | `WEB-INF/lib` ([cómo](../README.md#dónde-va-cada-archivo)) | sí |
| Propiedades del correo (`email.*`) | las que APS ya usa, ver abajo | sí |
| Propiedades de ACS (`custom.acs.*`) | ver abajo | sí |

No necesita los otros módulos.

## Configuración

### Correo: el mismo servidor que APS

`customCorreo` usa el servidor que ya tiene configurado APS para sus avisos, sin configuración propia.

**En una VM**, en `<tomcat>/lib/activiti-app.properties`:

```properties
email.enabled=true
email.host=smtp.ejemplo.com
email.port=587
email.useCredentials=true
email.username=procesos@ejemplo.com
email.password=<clave>
email.tls=true
email.from.default=procesos@ejemplo.com
```

**En Docker Compose**, las mismas propiedades como variables de entorno del servicio. Spring las relaciona solo: mayúsculas, y `_` en lugar de `.`. Así la clave no queda escrita en un archivo del contenedor:

```yaml
services:
  process:
    environment:
      EMAIL_HOST: smtp.ejemplo.com
      EMAIL_PORT: "587"
      EMAIL_USERNAME: procesos@ejemplo.com
      EMAIL_PASSWORD: ${EMAIL_PASSWORD}      # en el archivo .env junto al compose.yaml
      EMAIL_FROM_DEFAULT: procesos@ejemplo.com
```

Una variable de entorno **gana** sobre la misma propiedad de `activiti-app.properties`.

### ACS: propiedades propias

| Propiedad | Variable de entorno | Valor | Por defecto |
|---|---|---|---|
| `custom.acs.url` | `CUSTOM_ACS_URL` | URL de Alfresco, por ejemplo `http://acs.ejemplo.com:8080/alfresco` | vacío: **desactivado** (`acsPublicacion = DESACTIVADO`) |
| `custom.acs.usuario` | `CUSTOM_ACS_USUARIO` | cuenta de servicio de ACS | — |
| `custom.acs.clave` | `CUSTOM_ACS_CLAVE` | su clave | — |
| `custom.acs.raiz` | `CUSTOM_ACS_RAIZ` | carpeta bajo *Company Home* donde se publica | `APS` |

**En una VM**, en `<tomcat>/lib/activiti-app.properties`:

```properties
custom.acs.url=http://acs.ejemplo.com:8080/alfresco
custom.acs.usuario=svc-procesos
custom.acs.clave=<clave>
custom.acs.raiz=Procesos
```

**En Docker Compose:**

```yaml
services:
  process:
    environment:
      CUSTOM_ACS_URL: http://alfresco:8080/alfresco          # nombre del servicio si ACS está en el mismo compose
      # CUSTOM_ACS_URL: http://host.docker.internal:8080/alfresco   # si ACS está publicado en la máquina anfitriona
      CUSTOM_ACS_USUARIO: svc-procesos
      CUSTOM_ACS_CLAVE: ${CUSTOM_ACS_CLAVE}
      CUSTOM_ACS_RAIZ: Procesos
```

**Cuidado con `localhost` en Docker:** dentro del contenedor, `localhost` es el propio contenedor de APS, no tu máquina.

La cuenta de servicio necesita permiso para crear carpetas y documentos en la carpeta raíz.

## Uso en el BPMN

En una **tarea de servicio**, en el App Designer: *Expresión*. En el XML, `activiti:expression`.

```
${customCorreo.enviar(execution, '{correoSolicitante}', '{correoCompras}', 'Pedido {numero}', '<p>Su pedido {numero} por {monto} fue registrado.</p>')}
```

| Parámetro | Ejemplo |
|---|---|
| para | `'{correoSolicitante}'` o `'ana@ejemplo.com, luis@ejemplo.com'` |
| copia | `'{correoCompras}'`, o `''` sin copia |
| asunto | `'Pedido {numero}'` |
| cuerpo HTML | `'<p>Monto: {monto}</p>'` |

`{variable}` se reemplaza por la variable del proceso. Si la variable no existe, queda vacío y la expresión no falla. Si «para» queda vacío, no se envía: `SIN DESTINATARIO`. En el cuerpo, los valores se escapan, así que un `<` en una variable no rompe el HTML. Las fechas salen como `dd/MM/yyyy`.

```
${customAcs.publicar(execution, 'Compras/'.concat(numero))}
```

Sube **todos** los documentos de la instancia (los adjuntos de sus formularios y tareas) a `<raíz>/Compras/<número>`, y crea las carpetas que falten. Si ya existe un documento con el mismo nombre, ACS le añade un sufijo (`pedido-1.txt`).

El ejemplo [`ejemplos/pedidoIntegrado.bpmn20.xml`](./ejemplos/pedidoIntegrado.bpmn20.xml) tiene una tarea «Adjuntar documentos», para quien inició el pedido, y después las dos tareas de servicio.

**Tiempos:** el correo espera como máximo 5 s para conectar y 10 s para enviar. ACS espera 5 s para conectar y 30 s por petición. Mientras tanto, el usuario que completó la tarea espera. Para no hacerlo esperar, marca la tarea de servicio como **asíncrona**: se ejecuta en segundo plano justo después.

## Comprobar

[`probar.py`](./probar.py) despliega el ejemplo y completa dos pedidos.

**No envía correos reales:** el envío con destinatario sólo se prueba con `APS_SMTP_FALSO=1`. Úsalo cuando `email.host` apunte a un servidor que no existe o a uno de pruebas. En Docker basta con `EMAIL_HOST: smtp.invalid` en el servicio mientras pruebas.

Con `ACS_URL`, `ACS_USER` y `ACS_PASS` comprueba el documento en ACS y al final borra la carpeta de prueba.

```bash
cd ExtensionesPropias/integraciones
APS_USER=admin@app.activiti.com APS_PASS=<clave> APS_SMTP_FALSO=1 \
ACS_URL=http://localhost:8080/alfresco ACS_USER=<usuario> ACS_PASS=<clave> python probar.py
```

```
1. Sin destinatario y sin documentos
  OK    el proceso terminó
  OK    correoResultado = SIN DESTINATARIO
  OK    acsPublicacion = SIN CONTENIDO
2. Con destinatario y un documento
  OK    el proceso terminó aunque el SMTP no responde
  OK    correoResultado = ERROR Couldn't connect to host, port: smtp.invalid, 9; timeout 5000
  OK    acsPublicacion = OK 1
  OK    en ACS: APS/Capacitacion-P348922613 -> ['pedido.txt']
```

## Clases

| Clase | Qué hace |
|---|---|
| `com.activiti.extension.conf.IntegracionesConfiguration` | Puente hacia `com.capacitacion.integraciones` |
| `com.activiti.extension.bean.CustomCorreo` | Bean `customCorreo` para el BPMN |
| `com.activiti.extension.bean.CustomAcs` | Bean `customAcs` para el BPMN |
| `com.capacitacion.integraciones.CorreoService` | Reemplaza `{variable}` y envía con JavaMail y la configuración SMTP del motor |
| `com.capacitacion.integraciones.AcsPublicador` | Crea las carpetas y sube los documentos con la API REST v1 de ACS |

## Riesgos

- **Un error no se ve si nadie mira la variable.** Revisa `correoResultado` y `acsPublicacion` en una compuerta o en un informe. El detalle queda en el log de APS como `WARN`.
- La clave de ACS va en las propiedades o en el entorno. Usa una cuenta de servicio con permisos sólo sobre la carpeta raíz.
- Sube todo el documento a memoria antes de enviarlo: para archivos de cientos de MB habría que cambiarlo a envío por partes.
