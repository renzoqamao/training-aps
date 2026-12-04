package com.capacitacion.comun;

import com.activiti.util.SwaggerJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/**
 * Añade los endpoints propios al Swagger de APS ({@code GET /activiti-app/v3/api-docs}, el que muestra el API
 * Explorer en {@code /activiti-app/api-explorer.html}).
 *
 * <p>APS no genera ese Swagger: lo lee una vez de {@code WEB-INF/classes/activiti-swagger.json} y lo guarda en el bean
 * {@link SwaggerJson}. Al crearse ese bean, este post-procesador le mezcla todos los
 * {@code capacitacion-swagger/*.json} de los jars instalados (cada módulo trae el suyo): sus {@code tags}, sus
 * {@code paths} y, si los hay, sus {@code components.schemas}. Pueden usar los esquemas de APS con {@code $ref}.
 */
@Component
public class SwaggerPropio implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(SwaggerPropio.class);
    private static final String PATRON = "classpath*:capacitacion-swagger/*.json";

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof SwaggerJson swagger) {
            try {
                swagger.setJson(mezclar(swagger.getJson()));
            } catch (IOException | RuntimeException e) {
                // el Swagger es documentación: si falla, APS sigue arrancando con el original
                log.error("No se pudieron añadir {} al Swagger de APS", PATRON, e);
            }
        }
        return bean;
    }

    private String mezclar(String original) throws IOException {
        ObjectMapper om = new ObjectMapper();
        ObjectNode base = (ObjectNode) om.readTree(original);
        for (Resource r : new PathMatchingResourcePatternResolver(getClass().getClassLoader()).getResources(PATRON)) {
            ObjectNode extra;
            try (InputStream in = r.getInputStream()) {
                extra = (ObjectNode) om.readTree(in);
            }
            if (extra.has("tags")) base.withArray("tags").addAll((ArrayNode) extra.get("tags"));
            if (extra.has("paths")) base.with("paths").setAll((ObjectNode) extra.get("paths"));
            if (extra.path("components").has("schemas")) {
                ((ObjectNode) base.with("components").with("schemas")).setAll((ObjectNode) extra.get("components").get("schemas"));
            }
            log.info("Swagger de APS: añadidos {} paths de {}", extra.path("paths").size(), r.getFilename());
        }
        return om.writerWithDefaultPrettyPrinter().writeValueAsString(base);
    }
}
