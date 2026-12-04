package com.capacitacion.reglas;

import com.activiti.api.engine.ProcessEngineConfigurationConfigurer;
import org.activiti.engine.delegate.event.ActivitiEventListener;
import org.activiti.spring.SpringProcessEngineConfiguration;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Registra {@link ReglasListener} en el motor de APS al arrancar: aplica a todos los procesos sin tocar sus BPMN. */
@Component
public class ReglasEngineConfigurer implements ProcessEngineConfigurationConfigurer {

    private final ReglasConfig config;
    private final Identidad identidad;

    public ReglasEngineConfigurer(ReglasConfig config, Identidad identidad) {
        this.config = config;
        this.identidad = identidad;
    }

    @Override
    public void processEngineConfigurationInitialized(SpringProcessEngineConfiguration cfg) {
        List<ActivitiEventListener> l = cfg.getEventListeners() == null ? new ArrayList<>() : new ArrayList<>(cfg.getEventListeners());
        l.add(new ReglasListener(config, identidad));
        cfg.setEventListeners(l);
    }
}
