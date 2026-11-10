package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Comentario;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Fila;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento.Rango;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La bandeja de Seguimiento (spec 031, FR-010, D-08): la lista de una marca (con filtro por evento) del mayor puntaje al
 * menor, de forma determinista (mismos datos, mismo orden), el detalle de un caso y el reporte de acierto por rango.
 */
@Service
public class ConsultarSeguimiento {

    /** Un caso con sus comentarios. */
    public record Detalle(Fila fila, List<Comentario> comentarios) {
    }

    private final RepositorioDeSeguimiento repositorio;

    public ConsultarSeguimiento(RepositorioDeSeguimiento repositorio) {
        this.repositorio = repositorio;
    }

    /** @param estado {@code null} = los que están por atender (sin análisis, con borrador o bloqueados) */
    @Transactional(readOnly = true)
    public List<Detalle> lista(UUID marcaId, UUID eventoId, EstadoCaso estado) {
        return repositorio.listar(marcaId, eventoId, estado).stream()
                .map(f -> new Detalle(f, repositorio.comentarios(f.interesadoId()))).toList();
    }

    @Transactional(readOnly = true)
    public Detalle detalle(UUID interesadoId) {
        Fila f = repositorio.fila(interesadoId).orElseThrow(
                () -> new RechazoConCodigoException(404, "caso_no_existe", "No existe ese caso de seguimiento."));
        return new Detalle(f, repositorio.comentarios(interesadoId));
    }

    @Transactional(readOnly = true)
    public List<Rango> acierto(UUID marcaId) {
        return repositorio.acierto(marcaId);
    }
}
