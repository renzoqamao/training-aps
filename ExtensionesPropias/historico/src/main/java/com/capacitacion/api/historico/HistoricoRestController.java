package com.capacitacion.api.historico;

import com.activiti.model.common.ResultListDataRepresentation;
import com.activiti.model.runtime.HistoricProcessInstanceQueryRepresentation;
import com.activiti.model.runtime.HistoricTaskInstanceQueryRepresentation;
import com.activiti.model.runtime.ProcessInstanceRepresentation;
import com.activiti.model.runtime.TaskRepresentation;
import com.capacitacion.historico.HistoricoCapacidades;
import com.capacitacion.historico.HistoricoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Réplica de {@code POST /api/enterprise/historic-process-instances/query} y {@code historic-tasks/query} de la API
 * pública (mismo body y misma respuesta, con las clases de APS), con dos diferencias: la capacidad
 * {@value HistoricoCapacidades#HISTORIC_ALL} da visibilidad de todo el tenant sin ser administrador, y las variables no
 * fallan (ver {@link HistoricoService}).
 *
 * <p>Va bajo {@code /enterprise}: APS reserva el resto de {@code /api} para la API del motor (sólo administradores) y
 * rechaza ahí a los demás usuarios antes de llegar al controlador.
 */
@RestController
@RequestMapping("/enterprise/custom")
public class HistoricoRestController {

    @Autowired
    private HistoricoService historicoService;

    /** {@code POST /activiti-app/api/enterprise/custom/historic-process-instances/query} */
    @PostMapping("/historic-process-instances/query")
    public ResultListDataRepresentation<ProcessInstanceRepresentation> procesos(@RequestBody HistoricProcessInstanceQueryRepresentation body) {
        return historicoService.procesos(body);
    }

    /** {@code POST /activiti-app/api/enterprise/custom/historic-tasks/query} */
    @PostMapping("/historic-tasks/query")
    public ResultListDataRepresentation<TaskRepresentation> tareas(@RequestBody HistoricTaskInstanceQueryRepresentation body) {
        return historicoService.tareas(body);
    }
}
