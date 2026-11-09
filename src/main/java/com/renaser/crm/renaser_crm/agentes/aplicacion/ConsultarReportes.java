package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lectura de los reportes para la consola: los de un evento por semana y el detalle de uno. */
@Service
public class ConsultarReportes {

    private final RepositorioDeAgentes repositorio;
    private final FuenteDeCifras cifras;

    public ConsultarReportes(RepositorioDeAgentes repositorio, FuenteDeCifras cifras) {
        this.repositorio = repositorio;
        this.cifras = cifras;
    }

    /** De la semana más reciente a la más antigua. */
    @Transactional(readOnly = true)
    public List<ReporteVista> delEvento(UUID eventoId) {
        cifras.nombreDelEvento(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
        return repositorio.reportesDelAlcance(Tarea.EVENTO, eventoId);
    }

    @Transactional(readOnly = true)
    public ReporteVista detalle(UUID tareaId) {
        return repositorio.reporte(tareaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el reporte " + tareaId));
    }
}
