package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aprobar, descartar y revertir un cambio del informe (spec 043, FR-21, FR-25 y FR-37). Aprobar lo aplica por su {@link AplicadorDeCambio} y crea una
 * versión nueva; revertir restaura la previa; ambos con quién y cuándo, y la auditoría <b>sin el texto</b> del cambio. Las transiciones son
 * idempotentes: aprobar dos veces da 409, revertir dos veces no hace nada la segunda. Revertir no usa el modelo y funciona con el coach apagado.
 */
@Service
public class DecidirCambios {

    private final RepositorioDelCoach repositorio;
    private final Map<TipoDeCambio, AplicadorDeCambio> aplicadores = new EnumMap<>(TipoDeCambio.class);
    private final AuditoriaService auditoria;
    private final Clock reloj;

    DecidirCambios(RepositorioDelCoach repositorio, List<AplicadorDeCambio> lista, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        lista.forEach(a -> aplicadores.put(a.tipo(), a));
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Cambio aprobar(UUID cambioId, String actor) {
        Cambio c = cambio(cambioId);
        if (c.estado() == Cambio.Estado.APLICADO) return c; // repetir el mismo clic no aplica dos veces
        if (c.estado() != Cambio.Estado.PENDIENTE) throw new RechazoConCodigoException(409, "cambio_no_pendiente", "Este cambio ya se decidió.");
        if (c.bloqueado()) throw new RechazoConCodigoException(422, "cambio_bloqueado", "Este cambio no pasó la revisión: solo se puede descartar.");
        UUID marca = marcaDe(c);
        var tipo = TipoDeCambio.de(c.tipo()).orElseThrow(() -> new RechazoConCodigoException(422, "cambio_bloqueado", "Tipo de cambio desconocido."));
        var aplicado = aplicadores.get(tipo).aplicar(marca, c, actor);
        if (!repositorio.marcarAplicado(c.id(), aplicado.versionCreada(), aplicado.versionPrevia(), aplicado.objetivo(), actor, reloj.instant())) {
            throw new RechazoConCodigoException(409, "cambio_no_pendiente", "Este cambio ya se decidió.");
        }
        auditoria.registrar(actor, Acciones.COACH_CAMBIO_APLICADO, "coach_cambio", c.id(), null,
                "marca=" + marca + "; tipo=" + c.tipo() + "; versionCreada=" + aplicado.versionCreada() + "; versionPrevia=" + aplicado.versionPrevia());
        return cambio(cambioId);
    }

    @Transactional
    public Cambio descartar(UUID cambioId, String actor) {
        Cambio c = cambio(cambioId);
        if (c.estado() == Cambio.Estado.DESCARTADO) return c;
        if (c.estado() != Cambio.Estado.PENDIENTE) throw new RechazoConCodigoException(409, "cambio_no_pendiente", "Este cambio ya se aplicó: reviértelo en vez de descartarlo.");
        repositorio.marcarDescartado(c.id(), actor, reloj.instant());
        auditoria.registrar(actor, Acciones.COACH_CAMBIO_DESCARTADO, "coach_cambio", c.id(), null, "marca=" + marcaDe(c) + "; tipo=" + c.tipo());
        return cambio(cambioId);
    }

    /** Un clic: vuelve a la versión previa. Revertir otra vez el mismo cambio no hace nada. */
    @Transactional
    public Cambio revertir(UUID cambioId, String actor) {
        Cambio c = cambio(cambioId);
        if (c.estado() == Cambio.Estado.REVERTIDO) return c;
        if (c.estado() != Cambio.Estado.APLICADO) throw new RechazoConCodigoException(409, "cambio_no_aplicado", "Solo se revierte un cambio que ya se aplicó.");
        UUID marca = marcaDe(c);
        var aplicador = aplicadores.get(TipoDeCambio.de(c.tipo()).orElseThrow());
        if (aplicador.versionVigente(marca, c).filter(v -> v.equals(c.versionCreada())).isEmpty()) {
            throw new RechazoConCodigoException(409, "version_desactualizada", "Alguien editó esto después de aprobar el cambio: revertirlo pisaría su edición.");
        }
        aplicador.revertir(marca, c, actor);
        repositorio.marcarRevertido(c.id(), actor, reloj.instant());
        auditoria.registrar(actor, Acciones.COACH_CAMBIO_REVERTIDO, "coach_cambio", c.id(), null,
                "marca=" + marca + "; tipo=" + c.tipo() + "; vuelveA=" + c.versionPrevia());
        return cambio(cambioId);
    }

    private Cambio cambio(UUID id) {
        return repositorio.cambio(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe ese cambio."));
    }

    private UUID marcaDe(Cambio c) {
        return repositorio.informe(c.informeId()).orElseThrow().marcaId();
    }
}
