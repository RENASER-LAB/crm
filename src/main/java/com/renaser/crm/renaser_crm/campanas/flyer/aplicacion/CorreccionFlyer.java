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
 * </ul>
 */
@Service
public class CorreccionFlyer {

    public static final int FOTO_IDEAL_MAX = 600;

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final DatosDelFlyer datos;
    private final RevisionFlyer revision;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public CorreccionFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                           HallazgoFlyerRepository hallazgos, DatosDelFlyer datos, RevisionFlyer revision,
                           AuditoriaService auditoria, ObjectMapper json, Clock reloj,
                           PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.datos = datos;
        this.revision = revision;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @param versionBaseId la versión que se corrige, o {@code null} si se escribe desde cero
     * @param texto         el contenido tal como lo escribió la persona, sin comprobar
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la base no es suya
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     * @throws ContenidoFlyer.Invalido       422 con cada campo que falla
     * @throws DatoNoProcesableException     422 si falta algo o la corrección no cambia nada
     */
    public Generada crear(UUID campanaId, UUID idPeticion, UUID versionBaseId, VersionFlyer.Angulo angulo,
                          RedactorFlyer.Borrador texto, String fotoIdeal) {
        if (idPeticion == null || angulo == null || texto == null) {
            throw new DatoNoProcesableException("Hace falta el idPeticion, el ángulo y el contenido");
        }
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

        try {
            return transaccion.execute(estado -> guardar(campanaId, idPeticion, base, angulo, contenido, contenidoJson, foto, sobra));
        } catch (DataIntegrityViolationException e) {
            return versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion)
                    .map(v -> new Generada(v, false))
                    .orElseThrow(() -> new OperacionNoPermitidaException(
                            "Otra versión se guardó a la vez; vuelve a intentarlo"));
        }
    }

    private Generada guardar(UUID campanaId, UUID idPeticion, VersionFlyer base, VersionFlyer.Angulo angulo,
                             ContenidoFlyer contenido, String contenidoJson, String foto, Integer sobra) {
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        Datos d = datos.de(campanaId, flyer == null ? null : flyer.getDiasAnunciados());
        int numero = versiones.siguienteNumero(campanaId);
        // FR-038 (análisis del 07/10, C1): la corrección conserva el diseño de su base; la escrita desde
        // cero toma el de su ángulo, como en una generación.
        VersionFlyer.Diseno diseno = base == null ? VersionFlyer.Diseno.deAngulo(angulo) : base.getDiseno();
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

        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_CORREGIDO, "FLYER_VERSION", version.getId(), null,
                "v" + numero + (base == null ? " · desde cero" : " · a partir de v" + base.getNumero()) + " · " + angulo
                        + " · " + diseno
                        + (encontrados.isEmpty() ? "" : " · " + encontrados.size() + " hallazgos")
                        + (entraEnUso ? " · en uso" : ""));
        return new Generada(version, true);
    }
}
