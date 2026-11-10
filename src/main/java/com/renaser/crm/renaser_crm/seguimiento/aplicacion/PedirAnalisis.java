package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deja en la cola la lectura con IA (spec 031, D-06 y FR-012): el botón «Analizar» (un caso o la lista de una marca) y
 * «Recalcular con comentario». Solo escribe la petición: la lectura la hace el trabajo en segundo plano, una a la vez. El
 * comentario queda en la bitácora aunque se recalcule muchas veces, y pedir de nuevo no duplica filas.
 */
@Service
public class PedirAnalisis {

    static final int MAX_COMENTARIO = 500;

    private final RepositorioDeSeguimiento repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public PedirAnalisis(RepositorioDeSeguimiento repositorio, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** Recalcular un caso, con el comentario de la persona si lo hay. */
    @Transactional
    public void recalcular(UUID interesadoId, String comentario, String actor) {
        var caso = repositorio.caso(interesadoId).orElseThrow(() -> new RechazoConCodigoException(404, "caso_no_existe",
                "No existe ese caso de seguimiento."));
        if (caso.estado() == EstadoCaso.ENVIADO || caso.estado() == EstadoCaso.BLOQUEADO) {
            throw new RechazoConCodigoException(409, "caso_cerrado", "Este caso ya está cerrado: no se vuelve a analizar.");
        }
        Instant ahora = reloj.instant();
        if (comentario != null && !comentario.isBlank()) {
            String limpio = comentario.strip();
            if (limpio.length() > MAX_COMENTARIO) {
                throw new RechazoConCodigoException(400, "comentario_largo", "El comentario pasa de " + MAX_COMENTARIO + " caracteres.");
            }
            repositorio.guardarComentario(interesadoId, actor, limpio, ahora);
            auditoria.registrar(actor, Acciones.SEGUIMIENTO_COMENTARIO, "INTERESADO", interesadoId, "RECALCULAR", "{}");
        }
        repositorio.pedirAnalisis(interesadoId, ahora);
    }

    /** «Analizar» la lista: los de la marca (y evento) que siguen sin decidir; devuelve cuántos quedaron en la cola. */
    @Transactional
    public int analizarLista(UUID marcaId, UUID eventoId, String actor) {
        Instant ahora = reloj.instant();
        List<RepositorioDeSeguimiento.Fila> filas = repositorio.listar(marcaId, eventoId, null);
        int pedidos = 0;
        for (var f : filas) {
            if (f.caso().estado() == EstadoCaso.BLOQUEADO || f.caso().analisisPedidoEn() != null) {
                continue;
            }
            repositorio.pedirAnalisis(f.interesadoId(), ahora);
            pedidos++;
        }
        auditoria.registrar(actor, Acciones.SEGUIMIENTO_COMENTARIO, "MARCA", marcaId, "ANALIZAR", "{\"casos\":" + pedidos + "}");
        return pedidos;
    }

    /** La lectura diaria (5:00): los de mayor puntaje base de cada marca. */
    @Transactional
    public int lecturaDiaria(int topPorMarca) {
        Instant ahora = reloj.instant();
        int pedidos = 0;
        for (UUID id : repositorio.topPorMarca(topPorMarca)) {
            repositorio.pedirAnalisis(id, ahora);
            pedidos++;
        }
        return pedidos;
    }
}
