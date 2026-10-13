package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registrar una descarga (specs/003, FR-011, FR-028, R11, T033). El PNG lo compone la consola; el
 * servidor decide si se puede y guarda la huella de los datos para avisar si cambian después.
 *
 * <ol>
 *   <li>Idempotente por {@code idPeticion} (uno por clic en «Descargar», análisis del 07/10): si ya
 *   se registró, 204 sin otra revisión ni otra auditoría. La clave va en la auditoría.</li>
 *   <li>Antes, <b>revisa de nuevo la versión con los días de ahora</b> (entrevista de T033): los
 *   días cambian también sin tocar el flyer, porque pasa un día o se editan los de la campaña. Lo
 *   que aparezca queda guardado como hallazgo aunque la descarga se rechace.</li>
 *   <li>409 si la versión tiene hallazgos abiertos (FR-011) o si los días anunciados no caben
 *   (entrevista de T013).</li>
 *   <li>Guarda la huella y la hora en el flyer y audita {@code FLYER_DESCARGADO}.</li>
 *   <li>Marca la maquetación de esa versión y ese formato con la hora y la revisión de la descarga,
 *   y crea la fila sin ajustes si no la había (specs/005, FR-123, research R5): si después se guarda
 *   otra revisión, la vista lo avisa en {@code maquetacionCambiada}.</li>
 * </ol>
 *
 * <p>Se puede descargar cualquier versión sin hallazgos, no solo la que está en uso, que es la que
 * se ofrece por defecto. También una campaña pasada (con su aviso) o archivada: «se puede ver y
 * descargar» (casos borde de la especificación).
 */
@Service
public class DescargasFlyer {

    public enum Formato { VERTICAL, CUADRADO, HISTORIA }

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final MaquetacionFlyerRepository maquetaciones;
    private final DatosDelFlyer datos;
    private final RevisionDeNuevo revisionDeNuevo;
    private final AuditoriaService auditoria;
    private final AuditoriaRepository auditorias;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public DescargasFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                          HallazgoFlyerRepository hallazgos, MaquetacionFlyerRepository maquetaciones,
                          DatosDelFlyer datos, RevisionDeNuevo revisionDeNuevo,
                          AuditoriaService auditoria, AuditoriaRepository auditorias, Clock reloj,
                          PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.maquetaciones = maquetaciones;
        this.datos = datos;
        this.revisionDeNuevo = revisionDeNuevo;
        this.auditoria = auditoria;
        this.auditorias = auditorias;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la versión no es suya
     * @throws OperacionNoPermitidaException 409 si la versión tiene hallazgos abiertos o los días no caben
     */
    public void registrar(UUID campanaId, UUID idPeticion, UUID versionId, Formato formato) {
        if (idPeticion == null || versionId == null || formato == null) {
            throw new IllegalArgumentException("Hace falta el idPeticion, la versión y el formato (VERTICAL, CUADRADO o HISTORIA)");
        }
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        VersionFlyer version = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        if (!auditorias.findByAccionAndClaveOrderByOcurridoEnDesc(Acciones.FLYER_DESCARGADO, idPeticion.toString()).isEmpty()) {
            return;
        }

        // La revisión se guarda aunque luego se rechace la descarga: por eso va en su propia transacción.
        Revisada r = transaccion.execute(estado -> {
            Instant ahora = reloj.instant();
            Flyer flyer = flyers.findById(campanaId).orElseGet(() -> flyers.save(new Flyer(campanaId, ahora)));
            Datos d = datos.de(campanaId, flyer.getDiasAnunciados());
            RevisionDeNuevo.Cambios cambios = revisionDeNuevo.revisar(version, flyer, d, ahora);
            return new Revisada(d, cambios, hallazgos.bloqueada(version.getId()));
        });

        if (r.bloqueada()) {
            throw new OperacionNoPermitidaException("La v" + version.getNumero() + " tiene hallazgos abiertos"
                    + (r.cambios().nuevos() > 0 ? ", " + r.cambios().nuevos() + " de ellos nuevos al revisarla con los días de hoy" : "")
                    + ": corrígela o descarta los hallazgos con un motivo antes de descargarla");
        }
        if (r.datos().diasNoCaben()) {
            throw new OperacionNoPermitidaException(
                    "Los días anunciados no caben en el flyer: limítalos a días con la misma hora de inicio y la misma sede");
        }

        // Un guardado de la maquetación justo a la vez puede chocar con la marca: se reintenta una vez.
        for (int intento = 1; ; intento++) {
            try {
                transaccion.executeWithoutResult(estado -> registrar(campanaId, idPeticion, version, formato, r));
                return;
            } catch (ConcurrencyFailureException | DataIntegrityViolationException e) {
                if (intento == 2) {
                    throw e;
                }
            }
        }
    }

    private void registrar(UUID campanaId, UUID idPeticion, VersionFlyer version, Formato formato, Revisada r) {
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElseThrow();
        flyer.registrarDescarga(DatosDelFlyer.huellaDeLaImagen(r.datos(), flyer), ahora);
        flyers.save(flyer);
        MaquetacionFlyer.Formato f = MaquetacionFlyer.Formato.valueOf(formato.name());
        MaquetacionFlyer maquetacion = maquetaciones.findByVersionIdAndFormato(version.getId(), f)
                .orElseGet(() -> MaquetacionFlyer.delDiseno(Uuid7.nuevo(reloj), campanaId, version.getId(), f,
                        AjustesDeBloque.DEL_DISENO.huella(), GeneracionFlyer.ACTOR, ahora));
        maquetacion.marcarDescarga(ahora);
        maquetaciones.saveAndFlush(maquetacion);
        auditoria.registrarConClave(GeneracionFlyer.ACTOR, Acciones.FLYER_DESCARGADO, "FLYER_VERSION", version.getId(),
                idPeticion.toString(), null,
                "v" + version.getNumero() + " · " + formato + (r.datos().campanaPasada() ? " · campaña pasada" : "")
                        + r.cambios().resumen());
    }

    private record Revisada(Datos datos, RevisionDeNuevo.Cambios cambios, boolean bloqueada) {
    }
}
