package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer.Generada;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Una versión escrita o corregida a mano (specs/003, FR-012, FR-015, FR-016, T040). Con
 * {@code versionBase} es una corrección; sin ella, se escribió desde cero, por ejemplo con la IA caída.
 *
 * <ul>
 *   <li>Idempotente por {@code (campaña, idPeticion)}, como generar (FR-033).</li>
 *   <li>Los límites de FR-002 se comprueban aquí: 422 con cada campo que falla.</li>
 *   <li>Se revisa igual que un texto de la IA (FR-010): mismos hallazgos, mismo bloqueo.</li>
 *   <li>Una corrección que no cambia nada respecto a su base da 422, para no llenar el historial de copias.</li>
 *   <li>A mano no se acorta el titular, pero si pasa del techo se avisa de cuántas palabras sobran (FR-008).</li>
 *   <li>Sin dirección de foto, se queda la de la base.</li>
 *   <li>En uso: la primera versión entra sola si no tiene hallazgos (FR-013), y la corrección de la
 *   versión en uso la reemplaza si sale sin hallazgos (entrevista de T040).</li>
 *   <li>«El mismo texto en otro diseño» (specs/005, FR-108, R7): {@link #otroDiseno} copia la base en el
 *   diseño pedido, con las mismas reglas de revisión y de versión en uso.</li>
 *   <li>Una corrección lleva la maquetación de su base, copiada en la misma transacción que la crea
 *   (specs/005, FR-118, R4). «Otro diseño» no: usa la de su diseño.</li>
 * </ul>
 */
@Service
public class CorreccionFlyer {

    public static final int FOTO_IDEAL_MAX = 600;
    /** Como la firma del chat ({@code MensajeFlyer}): el nombre de Ajustes de quien lo pidió. */
    public static final int ACTOR_MAX = 60;

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final DatosDelFlyer datos;
    private final RevisionFlyer revision;
    private final MaquetacionesFlyer maquetaciones;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public CorreccionFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                           HallazgoFlyerRepository hallazgos, DatosDelFlyer datos, RevisionFlyer revision,
                           MaquetacionesFlyer maquetaciones, AuditoriaService auditoria, ObjectMapper json, Clock reloj,
                           PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.datos = datos;
        this.revision = revision;
        this.maquetaciones = maquetaciones;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** Sin nombre de quien corrige: firma «consola». */
    public Generada crear(UUID campanaId, UUID idPeticion, UUID versionBaseId, VersionFlyer.Angulo angulo,
                          RedactorFlyer.Borrador texto, String fotoIdeal) {
        return crear(campanaId, idPeticion, versionBaseId, angulo, texto, fotoIdeal, null);
    }

    /**
     * @param versionBaseId la versión que se corrige, o {@code null} si se escribe desde cero
     * @param texto         el contenido tal como lo escribió la persona, sin comprobar
     * @param actor         el nombre de Ajustes de quien corrige; en blanco, «consola» (specs/005, T004)
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la base no es suya
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     * @throws ContenidoFlyer.Invalido       422 con cada campo que falla
     * @throws DatoNoProcesableException     422 si falta algo, el actor es largo o la corrección no cambia nada
     */
    public Generada crear(UUID campanaId, UUID idPeticion, UUID versionBaseId, VersionFlyer.Angulo angulo,
                          RedactorFlyer.Borrador texto, String fotoIdeal, String actor) {
        if (idPeticion == null || angulo == null || texto == null) {
            throw new DatoNoProcesableException("Hace falta el idPeticion, el ángulo y el contenido");
        }
        String firma = firma(actor);
        Optional<VersionFlyer> repetida = versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion);
        if (repetida.isPresent()) {
            return new Generada(repetida.get(), false);
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
        VersionFlyer base = versionBaseId == null ? null : versiones.findByIdAndCampanaId(versionBaseId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión base no es de esta campaña"));

        ContenidoFlyer contenido = texto.comprobado();
        String foto = fotoIdeal == null || fotoIdeal.isBlank() ? (base == null ? null : base.getFotoIdeal()) : fotoIdeal.strip();
        if (foto != null && foto.length() > FOTO_IDEAL_MAX) {
            throw new DatoNoProcesableException("La dirección de foto admite hasta " + FOTO_IDEAL_MAX + " caracteres");
        }
        String contenidoJson = json.writeValueAsString(contenido);
        if (base != null && base.getAngulo() == angulo && Objects.equals(base.getFotoIdeal(), foto)
                && json.readTree(base.getContenido()).equals(json.readTree(contenidoJson))) {
            throw new DatoNoProcesableException("La corrección no cambia nada respecto a la v" + base.getNumero());
        }
        int palabras = ContenidoFlyer.cuantasPalabras(contenido.titular()) + ContenidoFlyer.cuantasPalabras(contenido.titularAcento());
        Integer sobra = palabras > GeneracionFlyer.TITULAR_MAX_PALABRAS ? palabras - GeneracionFlyer.TITULAR_MAX_PALABRAS : null;

        // FR-038 (análisis del 07/10, C1): la corrección conserva el diseño de su base; la escrita desde
        // cero toma el de su ángulo, como en una generación.
        VersionFlyer.Diseno diseno = base == null ? VersionFlyer.Diseno.deAngulo(angulo) : base.getDiseno();
        return enTransaccion(campanaId, idPeticion, () -> {
            Guardada g = guardar(campanaId, idPeticion, base, angulo, diseno, contenido, contenidoJson, foto, sobra);
            // FR-118: la corrección (pestaña Texto o texto en el lienzo) se queda con la maquetación de su base.
            int copiadas = base == null ? 0 : maquetaciones.copiarDeBase(base.getId(), g.version().getId());
            auditoria.registrar(firma, Acciones.FLYER_CORREGIDO, "FLYER_VERSION", g.version().getId(), null,
                    "v" + g.version().getNumero() + (base == null ? " · desde cero" : " · a partir de v" + base.getNumero())
                            + " · " + angulo + " · " + diseno + g.resumen()
                            + (copiadas > 0 ? " · maquetación copiada de v" + base.getNumero() : ""));
            return new Generada(g.version(), true);
        });
    }

    /**
     * El mismo texto en otro diseño (specs/005, FR-108, FR-128, research R7). Copia de la base el
     * contenido, la dirección de foto, el ángulo y {@code titularSobra}, sin llamar a la IA. La versión
     * nueva no lleva maquetación: usa la de su diseño (FR-118).
     *
     * @param actor el nombre de Ajustes de quien lo pidió; en blanco, «consola»
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la versión no es suya
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     * @throws DatoNoProcesableException     422 si falta algo, el actor es largo o el diseño es el de la base
     */
    public Generada otroDiseno(UUID campanaId, UUID versionBaseId, UUID idPeticion, VersionFlyer.Diseno diseno,
                               String actor) {
        if (idPeticion == null || versionBaseId == null || diseno == null) {
            throw new DatoNoProcesableException("Hace falta el idPeticion, la versión y el diseño");
        }
        String firma = firma(actor);
        Optional<VersionFlyer> repetida = versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion);
        if (repetida.isPresent()) {
            return new Generada(repetida.get(), false);
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
        VersionFlyer base = versiones.findByIdAndCampanaId(versionBaseId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        if (base.getDiseno() == diseno) {
            throw new DatoNoProcesableException("La v" + base.getNumero() + " ya está en el diseño " + diseno);
        }
        ContenidoFlyer contenido = json.readValue(base.getContenido(), ContenidoFlyer.class);

        return enTransaccion(campanaId, idPeticion, () -> {
            Guardada g = guardar(campanaId, idPeticion, base, base.getAngulo(), diseno, contenido, base.getContenido(),
                    base.getFotoIdeal(), base.getTitularSobra());
            auditoria.registrar(firma, Acciones.FLYER_DISENO, "FLYER_VERSION", g.version().getId(), null,
                    "v" + g.version().getNumero() + " · a partir de v" + base.getNumero() + " · " + diseno + g.resumen());
            return new Generada(g.version(), true);
        });
    }

    /**
     * Quién firma la auditoría: el nombre de Ajustes, o «consola» si viene en blanco. 422 si pasa de
     * {@link #ACTOR_MAX}. La usa también {@link MaquetacionesFlyer}.
     */
    static String firma(String actor) {
        String firma = actor == null || actor.isBlank() ? GeneracionFlyer.ACTOR : actor.strip();
        if (firma.length() > ACTOR_MAX) {
            throw new DatoNoProcesableException("El nombre de quien lo pide admite hasta " + ACTOR_MAX + " caracteres");
        }
        return firma;
    }

    /** Dos peticiones iguales a la vez: la segunda choca con el único de {@code (campaña, idPeticion)} y devuelve la primera. */
    private Generada enTransaccion(UUID campanaId, UUID idPeticion, java.util.function.Supplier<Generada> trabajo) {
        try {
            return transaccion.execute(estado -> trabajo.get());
        } catch (DataIntegrityViolationException e) {
            return versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion)
                    .map(v -> new Generada(v, false))
                    .orElseThrow(() -> new OperacionNoPermitidaException(
                            "Otra versión se guardó a la vez; vuelve a intentarlo"));
        }
    }

    /** La versión guardada, cuántos hallazgos salieron y si entró en uso: lo que dice la auditoría. */
    private record Guardada(VersionFlyer version, int hallazgos, boolean enUso) {
        String resumen() {
            return (hallazgos == 0 ? "" : " · " + hallazgos + " hallazgos") + (enUso ? " · en uso" : "");
        }
    }

    private Guardada guardar(UUID campanaId, UUID idPeticion, VersionFlyer base, VersionFlyer.Angulo angulo,
                             VersionFlyer.Diseno diseno, ContenidoFlyer contenido, String contenidoJson, String foto,
                             Integer sobra) {
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        Datos d = datos.de(campanaId, flyer == null ? null : flyer.getDiasAnunciados());
        int numero = versiones.siguienteNumero(campanaId);
        VersionFlyer version = versiones.save(VersionFlyer.aMano(Uuid7.nuevo(reloj), campanaId, numero, angulo,
                diseno, contenidoJson, foto, sobra, base == null ? null : base.getId(), idPeticion, ahora));

        List<RevisionFlyer.Encontrado> encontrados = revision.revisar(contenido, d.dias(), d.zona());
        for (RevisionFlyer.Encontrado e : encontrados) {
            hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), version.getId(), e.tipo(), Hallazgo.Severidad.BLOQUEANTE,
                    Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(), e.esperado()));
        }

        UUID enUso = flyer == null ? null : flyer.getVersionEnUsoId();
        boolean primera = numero == 1 && enUso == null;
        boolean reemplaza = base != null && base.getId().equals(enUso);
        boolean entraEnUso = encontrados.isEmpty() && (primera || reemplaza);
        if (entraEnUso) {
            Flyer f = flyer == null ? new Flyer(campanaId, ahora) : flyer;
            f.ponerEnUso(version.getId(), ahora);
            flyers.save(f);
        }
        return new Guardada(version, encontrados.size(), entraEnUso);
    }
}
