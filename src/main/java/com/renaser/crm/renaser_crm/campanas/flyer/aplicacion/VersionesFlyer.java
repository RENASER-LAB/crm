package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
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
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Elegir la versión en uso y valorar versiones (specs/003, FR-011, FR-013, FR-014, T037).
 *
 * <p><b>En uso.</b> Una sola por campaña. No entra en uso una versión con hallazgos abiertos
 * (FR-011) ni una marcada «no sirve» (entrevista de T037). Antes de decidir, la versión se revisa
 * con los días de ese momento, como al descargar (entrevista de T033): lo que aparezca queda
 * guardado aunque la respuesta sea 409.
 *
 * <p><b>Valoración.</b> «Sirve» o «no sirve», con un motivo opcional de hasta 300 caracteres; se
 * puede cambiar de opinión. Marcar «no sirve» la versión en uso la saca de uso, y la campaña se
 * queda sin versión en uso hasta elegir otra (entrevista de T037). Las «no sirve» llegan al
 * redactor como ejemplo de lo que no hay que repetir (FR-009, T038).
 *
 * <p>Repetir el mismo cambio no hace nada ni deja otro rastro (FR-033).
 */
@Service
public class VersionesFlyer {

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final DatosDelFlyer datos;
    private final RevisionDeNuevo revisionDeNuevo;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public VersionesFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                          HallazgoFlyerRepository hallazgos, DatosDelFlyer datos, RevisionDeNuevo revisionDeNuevo,
                          AuditoriaService auditoria, Clock reloj, PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.datos = datos;
        this.revisionDeNuevo = revisionDeNuevo;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la versión no es suya
     * @throws OperacionNoPermitidaException 409 si está archivada, la versión es «no sirve» o tiene hallazgos abiertos
     */
    public Flyer ponerEnUso(UUID campanaId, UUID versionId) {
        if (versionId == null) {
            throw new DatoNoProcesableException("Falta la versión que se pone en uso");
        }
        editable(campanaId);
        VersionFlyer version = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        if (version.getVeredicto() == VersionFlyer.Veredicto.NO_SIRVE) {
            throw new OperacionNoPermitidaException("La v" + version.getNumero()
                    + " está marcada «no sirve»: cambia su valoración para ponerla en uso");
        }

        // La revisión se guarda aunque luego se rechace: por eso va en su propia transacción.
        Boolean bloqueada = transaccion.execute(estado -> {
            Instant ahora = reloj.instant();
            Flyer flyer = flyers.findById(campanaId).orElseGet(() -> flyers.save(new Flyer(campanaId, ahora)));
            Datos d = datos.de(campanaId, flyer.getDiasAnunciados());
            revisionDeNuevo.revisar(version, flyer, d, ahora);
            return hallazgos.bloqueada(version.getId());
        });
        if (Boolean.TRUE.equals(bloqueada)) {
            throw new OperacionNoPermitidaException("La v" + version.getNumero()
                    + " tiene hallazgos abiertos: corrígela o descarta los hallazgos con un motivo antes de ponerla en uso");
        }

        return transaccion.execute(estado -> {
            Flyer flyer = flyers.findById(campanaId).orElseThrow();
            UUID antes = flyer.getVersionEnUsoId();
            if (versionId.equals(antes)) {
                return flyer;
            }
            flyer.ponerEnUso(versionId, reloj.instant());
            flyers.save(flyer);
            String anterior = antes == null ? "" : versiones.findById(antes).map(v -> " (antes v" + v.getNumero() + ")").orElse("");
            auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_EN_USO, "FLYER_VERSION", versionId, null,
                    "v" + version.getNumero() + anterior);
            return flyer;
        });
    }

    /**
     * @throws DatoNoProcesableException 422 sin veredicto o con un motivo de más de 300 caracteres
     */
    @Transactional
    public VersionFlyer valorar(UUID campanaId, UUID versionId, VersionFlyer.Veredicto veredicto, String motivo) {
        editable(campanaId);
        VersionFlyer version = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        if (veredicto == null) {
            throw new DatoNoProcesableException("Falta el veredicto: SIRVE o NO_SIRVE");
        }
        String limpio = motivo == null || motivo.isBlank() ? null : motivo.strip();
        if (limpio != null && limpio.length() > VersionFlyer.MOTIVO_VALORACION_MAX) {
            throw new DatoNoProcesableException("El motivo admite hasta " + VersionFlyer.MOTIVO_VALORACION_MAX + " caracteres");
        }
        if (version.getVeredicto() == veredicto && Objects.equals(version.getMotivoValoracion(), limpio)) {
            return version;
        }
        Instant ahora = reloj.instant();
        version.valorar(veredicto, limpio, ahora);
        versiones.save(version);

        boolean saleDeUso = false;
        if (veredicto == VersionFlyer.Veredicto.NO_SIRVE) {
            Flyer flyer = flyers.findById(campanaId).orElse(null);
            if (flyer != null && versionId.equals(flyer.getVersionEnUsoId())) {
                flyer.quitarDeUso(ahora);
                flyers.save(flyer);
                saleDeUso = true;
            }
        }
        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_VALORADO, "FLYER_VERSION", versionId, limpio,
                "v" + version.getNumero() + " · " + veredicto + (saleDeUso ? " · sale de uso" : ""));
        return version;
    }

    private void editable(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
    }
}
