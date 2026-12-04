package com.capacitacion.api.comun;

import com.capacitacion.comun.ErrorPropio;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;
import java.util.Map;

/**
 * Responde las {@link ErrorPropio} con su código (400, 403, 404) y su mensaje, en el mismo formato JSON que APS
 * ({@code message}, {@code messageKey}), aunque lleguen envueltas por el motor. Las demás excepciones siguen el
 * tratamiento normal de APS. Aplica a todo {@code /api/**}; la interfaz web sigue mostrando un error genérico.
 */
@Component
public class ErrorPropioResolver implements HandlerExceptionResolver, Ordered {

    private final ObjectMapper om = new ObjectMapper();

    @Override
    public ModelAndView resolveException(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ErrorPropio e) {
                try {
                    res.setStatus(e.getStatus());
                    res.setContentType("application/json;charset=UTF-8");
                    om.writeValue(res.getOutputStream(), Map.of("message", e.getMessage(), "messageKey", "CUSTOM.ERROR." + e.getStatus()));
                    return new ModelAndView();
                } catch (IOException io) {
                    return null;
                }
            }
        }
        return null;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
