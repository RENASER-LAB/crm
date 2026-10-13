package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesDeBloque.Maquetado;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Guardar la maquetación de una versión en un formato (specs/005, FR-110 a FR-115, FR-124, FR-126,
 * FR-127, research R4, T017). Se guarda sobre la misma versión: no crea otra ni llama a la IA.
 *
 * <ol>
 *   <li>404 si la campaña no existe o la versión no es suya.</li>
 *   <li><b>Idempotente</b> por {@code idPeticion}, como {@link DescargasFlyer}: si ya está en la
 *   auditoría de {@code FLYER_MAQUETACION}, devuelve la vigente sin guardar ni auditar.</li>
 *   <li>409 si la campaña está archivada: se ve y se descarga, pero no se cambia (FR-127).</li>
 *   <li>Valida y normaliza con {@link AjustesDeBloque}: 422 con cada campo que falla.</li>
 *   <li><b>Concurrencia optimista</b>: si la revisión que vio la consola no es la vigente (0 sin
 *   fila), {@link MaquetacionCambiada} con la vigente, que da 409. También si dos guardados chocan a
 *   la vez, por {@code @Version} o por el único de {@code (version_id, formato)} cuando los dos son
 *   el primero.</li>
 *   <li>Si la huella no cambió, devuelve la vigente sin subir la revisión ni dejar rastro (FR-126).</li>
 *   <li>Si cambió, guarda y audita {@code FLYER_MAQUETACION} con lo que cambió en cada bloque.</li>
 * </ol>
 *
 * <p>{@link #copiarDeBase} lleva la maquetación a la versión nueva que nace de un cambio de texto
 * (FR-118), dentro de la transacción que la crea.
 */
@Service
public class MaquetacionesFlyer {

    private final CampanaRepository campanas;
    private final VersionFlyerRepository versiones;
    private final MaquetacionFlyerRepository maquetaciones;
    private final AuditoriaService auditoria;
    private final AuditoriaRepository auditorias;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public MaquetacionesFlyer(CampanaRepository campanas, VersionFlyerRepository versiones,
                              MaquetacionFlyerRepository maquetaciones, AuditoriaService auditoria,
                              AuditoriaRepository auditorias, ObjectMapper json, Clock reloj,
                              PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.versiones = versiones;
        this.maquetaciones = maquetaciones;
        this.auditoria = auditoria;
        this.auditorias = auditorias;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @param revisionVista la revisión que vio la consola; 0 si la fila todavía no existía
     * @param bloques       solo lo cambiado; {@code {}} con {@code fondo} nulo restablece el formato
     * @param actor         el nombre de Ajustes; en blanco, «consola»
     * @return la maquetación tal como queda
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la versión no es suya
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     * @throws MaquetacionCambiada           409 si otra persona guardó desde que se abrió
     * @throws ContenidoFlyer.Invalido       422 con cada campo que falla
     * @throws DatoNoProcesableException     422 si falta algo o el actor pasa de 60 caracteres
     */
    public ConsultaFlyer.MaquetacionVista guardar(UUID campanaId, UUID versionId, MaquetacionFlyer.Formato formato,
                                                 UUID idPeticion, Integer revisionVista, JsonNode bloques,
                                                 String fondo, String actor) {
        if (idPeticion == null || formato == null || revisionVista == null) {
            throw new DatoNoProcesableException("Hace falta el idPeticion, el formato y la revisión que se vio");
        }
        if (revisionVista < 0) {
            throw new DatoNoProcesableException("La revisión empieza en 0");
        }
        String firma = CorreccionFlyer.firma(actor);
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        VersionFlyer version = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        if (repetida(idPeticion)) {
            return actual(versionId, formato);
        }
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException(
                    "La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
        Maquetado nueva = AjustesDeBloque.validar(bloques, fondo);

        try {
            return transaccion.execute(estado -> guardar(version, formato, idPeticion, revisionVista, nueva, firma));
        } catch (ConcurrencyFailureException | DataIntegrityViolationException e) {
            // Dos guardados a la vez: el otro ganó. Si era esta misma petición repetida, es un 200.
            if (repetida(idPeticion)) {
                return actual(versionId, formato);
            }
            throw new MaquetacionCambiada(actual(versionId, formato));
        }
    }

    private ConsultaFlyer.MaquetacionVista guardar(VersionFlyer version, MaquetacionFlyer.Formato formato,
                                                  UUID idPeticion, int revisionVista, Maquetado nueva, String firma) {
        Optional<MaquetacionFlyer> fila = maquetaciones.findByVersionIdAndFormato(version.getId(), formato);
        int vigente = fila.map(MaquetacionFlyer::getRevision).orElse(0);
        if (vigente != revisionVista) {
            throw new MaquetacionCambiada(vista(formato, fila));
        }
        Maquetado antes = fila.map(f -> AjustesDeBloque.leer(f.getBloques(), f.getFondo()))
                .orElse(AjustesDeBloque.DEL_DISENO);
        if (antes.huella().equals(nueva.huella())) {
            return vista(formato, fila);
        }

        Instant ahora = reloj.instant();
        MaquetacionFlyer m;
        if (fila.isPresent()) {
            m = fila.get();
            m.guardar(nueva.json(), nueva.fondo(), nueva.huella(), firma, ahora);
        } else {
            m = MaquetacionFlyer.guardada(Uuid7.nuevo(reloj), version.getCampanaId(), version.getId(), formato,
                    nueva.json(), nueva.fondo(), nueva.huella(), firma, ahora);
        }
        // Con flush aquí, el choque de @Version o del único sale ahora, antes de auditar.
        m = maquetaciones.saveAndFlush(m);
        auditoria.registrarConClave(firma, Acciones.FLYER_MAQUETACION, "FLYER_VERSION", version.getId(),
                idPeticion.toString(), null, "v" + version.getNumero() + " · " + formato + " · "
                        + (nueva.vacio() ? "restablecida" : String.join(", ", AjustesDeBloque.cambiados(antes, nueva))));
        return ConsultaFlyer.maquetacion(m, json);
    }

    /**
     * Copia la maquetación de la base en la versión nueva que nace de un cambio de texto (FR-118,
     * research R4): las filas de los tres formatos, con la revisión 1 y sin las marcas de descarga.
     * Va <b>dentro de la transacción que crea la versión</b> ({@code CorreccionFlyer} y
     * {@code ChatFlyer}): si la copia falla, la versión no nace, y una versión nueva nunca queda sin
     * la maquetación de su base aunque se cierre la pestaña.
     *
     * @return cuántas filas se copiaron, para decirlo en la auditoría
     * @throws IllegalStateException si se llama fuera de una transacción
     */
    public int copiarDeBase(UUID baseId, UUID nuevaId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("La maquetación se copia en la misma transacción que crea la versión (FR-118)");
        }
        Instant ahora = reloj.instant();
        List<MaquetacionFlyer> filas = maquetaciones.findByVersionIdIn(List.of(baseId)).stream()
                .sorted(Comparator.comparing(MaquetacionFlyer::getFormato))
                .toList();
        for (MaquetacionFlyer f : filas) {
            maquetaciones.save(f.copiaPara(Uuid7.nuevo(reloj), nuevaId, ahora));
        }
        return filas.size();
    }

    private boolean repetida(UUID idPeticion) {
        return !auditorias.findByAccionAndClaveOrderByOcurridoEnDesc(Acciones.FLYER_MAQUETACION, idPeticion.toString())
                .isEmpty();
    }

    private ConsultaFlyer.MaquetacionVista actual(UUID versionId, MaquetacionFlyer.Formato formato) {
        return vista(formato, maquetaciones.findByVersionIdAndFormato(versionId, formato));
    }

    /** La de la fila, o la del diseño (revisión 0, sin ajustes) si nadie la guardó ni la descargó. */
    private ConsultaFlyer.MaquetacionVista vista(MaquetacionFlyer.Formato formato, Optional<MaquetacionFlyer> fila) {
        return fila.map(f -> ConsultaFlyer.maquetacion(f, json)).orElseGet(() -> ConsultaFlyer.delDiseno(formato));
    }
}
