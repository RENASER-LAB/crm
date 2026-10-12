package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Descartar un hallazgo del flyer con motivo (specs/003, FR-011, T028). Queda firmado: con el
 * nombre que la persona puso en Ajustes, o «consola» si no puso ninguno (entrevista de T028).
 *
 * <p>Si con eso la primera versión deja de estar bloqueada y no hay ninguna en uso, entra en uso
 * sola, como cuando nace sin hallazgos (entrevistas de T027 y T028), salvo que esté marcada «no
 * sirve» (entrevista de T037).
 */
@Service
public class DescarteHallazgoFlyer {

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public DescarteHallazgoFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                                 HallazgoFlyerRepository hallazgos, AuditoriaService auditoria, Clock reloj) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /**
     * @param actor el nombre de Ajustes; en blanco firma «consola»
     * @return la versión del hallazgo, para devolverla tal como queda
     * @throws RecursoNoEncontradoException  404 si el hallazgo no es de esta campaña
     * @throws OperacionNoPermitidaException 409 si ya estaba descartado o la campaña está archivada
     * @throws DatoNoProcesableException     422 si el motivo no mide de 5 a 500 caracteres
     */
    @Transactional
    public UUID descartar(UUID campanaId, UUID hallazgoId, String motivo, String actor) {
        HallazgoFlyer hallazgo = hallazgos.findById(hallazgoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el hallazgo " + hallazgoId));
        VersionFlyer version = versiones.findByIdAndCampanaId(hallazgo.getVersionId(), campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("El hallazgo no es de esta campaña"));
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer no se puede cambiar");
        }
        String limpio = motivo == null ? "" : motivo.strip();
        if (limpio.length() < Hallazgo.MOTIVO_MIN || limpio.length() > Hallazgo.MOTIVO_MAX) {
            throw new DatoNoProcesableException("El motivo tiene que tener entre " + Hallazgo.MOTIVO_MIN + " y "
                    + Hallazgo.MOTIVO_MAX + " caracteres");
        }
        String firma = actor == null || actor.isBlank() ? GeneracionFlyer.ACTOR : actor.strip();
        Instant ahora = reloj.instant();
        hallazgo.descartar(limpio, firma, ahora);
        hallazgos.save(hallazgo);

        if (version.getNumero() == 1 && version.getVeredicto() != VersionFlyer.Veredicto.NO_SIRVE
                && !hallazgos.bloqueada(version.getId())) {
            Flyer flyer = flyers.findById(campanaId).orElse(null);
            if (flyer == null || flyer.getVersionEnUsoId() == null) {
                Flyer enUso = flyer == null ? new Flyer(campanaId, ahora) : flyer;
                enUso.ponerEnUso(version.getId(), ahora);
                flyers.save(enUso);
            }
        }

        auditoria.registrar(firma, Acciones.FLYER_HALLAZGO_DESCARTADO, "FLYER_HALLAZGO", hallazgo.getId(), limpio,
                "v" + version.getNumero() + " · " + hallazgo.getTipo() + " · «" + hallazgo.getFragmento() + "»");
        return version.getId();
    }
}
