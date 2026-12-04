package com.capacitacion.integraciones;

import com.activiti.domain.runtime.RelatedContent;
import com.activiti.service.runtime.RelatedContentService;
import com.activiti.service.runtime.RelatedContentStreamProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.activiti.engine.delegate.DelegateExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Publica en Alfresco Content Services (API REST v1) el contenido de una instancia de proceso, con una cuenta de
 * servicio. A diferencia de la tarea "Publicar en Alfresco" de APS, no necesita una cuenta de repositorio por usuario
 * y <b>nunca detiene el proceso</b>: si ACS falla o no está configurado, lo registra en la variable
 * {@value #VARIABLE} y el proceso sigue.
 *
 * <p>Configuración (propiedades de APS o variables de entorno, p. ej. {@code CUSTOM_ACS_URL}):
 * {@code custom.acs.url} (p. ej. {@code http://host.docker.internal:8080/alfresco}; vacío = desactivado),
 * {@code custom.acs.usuario}, {@code custom.acs.clave} y {@code custom.acs.raiz} (carpeta bajo Company Home, por
 * defecto {@code APS}).
 *
 * <p>Uso en el BPMN: {@code ${customAcs.publicar(execution, 'Compras/'.concat(numero))}}.
 */
@Service
public class AcsPublicador {

    public static final String VARIABLE = "acsPublicacion";
    private static final Logger log = LoggerFactory.getLogger(AcsPublicador.class);
    private static final String API = "/api/-default-/public/alfresco/versions/1";

    private final RelatedContentService contenidos;
    private final RelatedContentStreamProvider flujos;
    private final String url, auth, raiz;
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public AcsPublicador(RelatedContentService contenidos, RelatedContentStreamProvider flujos,
                         @Value("${custom.acs.url:}") String url, @Value("${custom.acs.usuario:}") String usuario,
                         @Value("${custom.acs.clave:}") String clave, @Value("${custom.acs.raiz:APS}") String raiz) {
        this.contenidos = contenidos;
        this.flujos = flujos;
        this.url = url.replaceAll("/+$", "");
        this.auth = "Basic " + Base64.getEncoder().encodeToString((usuario + ":" + clave).getBytes(StandardCharsets.UTF_8));
        this.raiz = raiz.replaceAll("^/+|/+$", "");
    }

    /**
     * Sube todo el contenido de la instancia a {@code <raiz>/<carpeta>} (crea las carpetas que falten). Devuelve y
     * deja en {@value #VARIABLE}: {@code OK <n>}, {@code SIN CONTENIDO}, {@code DESACTIVADO} o {@code ERROR <motivo>}.
     */
    public String publicar(DelegateExecution ex, String carpeta) {
        String r;
        try {
            r = subir(ex.getProcessInstanceId(), carpeta);
        } catch (Exception e) {
            log.warn("No se pudo publicar en ACS el contenido de {}: {}", ex.getProcessInstanceId(), e.toString());
            r = "ERROR " + e.getMessage();
        }
        ex.setVariable(VARIABLE, r);
        return r;
    }

    private String subir(String pid, String carpeta) throws Exception {
        if (url.isEmpty()) return "DESACTIVADO";
        List<RelatedContent> docs = contenidos.getAllContentForProcessInstance(pid, 1000, 0).getContent();
        if (docs.isEmpty()) return "SIN CONTENIDO";
        String destino = carpeta(raiz + "/" + carpeta.replaceAll("^/+|/+$", ""));
        for (RelatedContent d : docs) {
            try (InputStream in = flujos.getContentStream(d)) {
                subirArchivo(destino, d.getName(), d.getMimeType(), in.readAllBytes());
            }
        }
        return "OK " + docs.size();
    }

    /** Id de la carpeta (ruta relativa a Company Home); la crea con sus intermedias si no existe. */
    private String carpeta(String ruta) throws Exception {
        HttpResponse<String> r = enviar(HttpRequest.newBuilder(uri("/nodes/-root-?relativePath=" + enc(ruta))).GET());
        if (r.statusCode() == 404) {
            int i = ruta.lastIndexOf('/');
            String cuerpo = om.writeValueAsString(Map.of("name", ruta.substring(i + 1), "nodeType", "cm:folder",
                    "relativePath", i < 0 ? "" : ruta.substring(0, i)));
            r = enviar(HttpRequest.newBuilder(uri("/nodes/-root-/children")).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(cuerpo)));
        }
        return id(r, "carpeta " + ruta);
    }

    private void subirArchivo(String carpetaId, String nombre, String mime, byte[] datos) throws Exception {
        String b = "----aps" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String cab = "--" + b + "\r\nContent-Disposition: form-data; name=\"autoRename\"\r\n\r\ntrue\r\n"
                + "--" + b + "\r\nContent-Disposition: form-data; name=\"filedata\"; filename=\"" + nombre.replace("\"", "") + "\"\r\n"
                + "Content-Type: " + (mime == null ? "application/octet-stream" : mime) + "\r\n\r\n";
        body.write(cab.getBytes(StandardCharsets.UTF_8));
        body.write(datos);
        body.write(("\r\n--" + b + "--\r\n").getBytes(StandardCharsets.UTF_8));
        id(enviar(HttpRequest.newBuilder(uri("/nodes/" + carpetaId + "/children"))
                .header("Content-Type", "multipart/form-data; boundary=" + b)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))), "archivo " + nombre);
    }

    private HttpResponse<String> enviar(HttpRequest.Builder b) throws Exception {
        return http.send(b.header("Authorization", auth).timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String id(HttpResponse<String> r, String que) throws Exception {
        if (r.statusCode() / 100 != 2) throw new IllegalStateException(que + ": HTTP " + r.statusCode());
        JsonNode n = om.readTree(r.body()).path("entry").path("id");
        if (n.isMissingNode()) throw new IllegalStateException(que + ": respuesta sin id");
        return n.asText();
    }

    private URI uri(String ruta) {
        return URI.create(url + API + ruta);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
