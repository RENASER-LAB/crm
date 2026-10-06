package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.attendee.EventoInfo;
import com.renaser.crm.renaser_crm.attendee.EventoInfoRepository;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EventosDeCampanas;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Generar una versión del flyer con IA (specs/003, FR-001, T027).
 *
 * <ol>
 *   <li><b>Idempotente</b> por {@code (campaña, idPeticion)}: repetir la petición —doble clic,
 *   reintento— devuelve la misma versión, sin otra llamada ni otro costo (FR-033).</li>
 *   <li>Una campaña archivada no genera (409, FR-035).</li>
 *   <li><b>Antes de llamar a la IA</b> comprueba FR-004: sin un día con fecha, hora de inicio y sede,
 *   422 con lo que falta y ninguna llamada.</li>
 *   <li>Pide el texto al redactor, fuera de cualquier transacción: puede tardar 45 s. Si la petición
 *   llegó al agente y no hubo texto, el uso se registra igual, con costo desconocido si no lo informó.</li>
 *   <li>Lo comprueba con {@link ContenidoFlyer}. Si no cumple, «no disponible» y el costo queda
 *   registrado, porque la llamada se pagó (entrevista de T027).</li>
 *   <li>En una sola transacción: guarda la versión (origen IA, número siguiente), la revisa con
 *   {@link RevisionFlyer}, registra el costo con {@link CostoIa}, la pone en uso si es la primera
 *   y no tiene hallazgos (entrevista de T027) y audita {@code FLYER_GENERADO}.</li>
 * </ol>
 */
@Service
public class GeneracionFlyer {

    /**
     * Techo de palabras del titular entero (las dos mitades juntas) en el formato cuadrado, el más
     * estrecho: si cabe ahí, cabe en los tres. Es el de la maqueta con foto de UHGO, con 6 como ideal
     * (entrevista de T027).
     */
    public static final int TITULAR_MAX_PALABRAS = 8;

    static final String ACTOR = "consola";

    /** La versión y si se acaba de crear ({@code false}: era una petición repetida). */
    public record Generada(VersionFlyer version, boolean nueva) {
    }

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final EventosDeCampanas eventos;
    private final EventoInfoRepository infoDeEventos;
    private final DatosDelFlyer datos;
    private final RedactorFlyer redactor;
    private final RevisionFlyer revision;
    private final CostoIa costo;
    private final AuditoriaService auditoria;
    private final CampanasProperties propiedades;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public GeneracionFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                           HallazgoFlyerRepository hallazgos, EventosDeCampanas eventos,
                           EventoInfoRepository infoDeEventos, DatosDelFlyer datos, RedactorFlyer redactor,
                           RevisionFlyer revision, CostoIa costo, AuditoriaService auditoria,
                           CampanasProperties propiedades, ObjectMapper json, Clock reloj,
                           PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.eventos = eventos;
        this.infoDeEventos = infoDeEventos;
        this.datos = datos;
        this.redactor = redactor;
        this.revision = revision;
        this.costo = costo;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws RecursoNoEncontradoException  404 si la campaña no existe
     * @throws OperacionNoPermitidaException 409 si está archivada
     * @throws FaltanDatosException          422 si no tiene un día completo; no se llamó a la IA
     * @throws RedactorNoDisponibleException 503 si la IA no escribió un texto válido
     */
    public Generada generar(UUID campanaId, VersionFlyer.Angulo angulo, UUID idPeticion) {
        if (angulo == null || idPeticion == null) {
            throw new IllegalArgumentException("Hace falta el ángulo y el idPeticion");
        }
        Optional<VersionFlyer> repetida = versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion);
        if (repetida.isPresent()) {
            return new Generada(repetida.get(), false);
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException(
                    "La campaña está archivada: su flyer se puede ver y descargar, pero no generar");
        }
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        Datos d = datos.de(campanaId, flyer == null ? null : flyer.getDiasAnunciados());
        if (!d.faltan().isEmpty()) {
            throw new FaltanDatosException(d.faltan());
        }

        RedactorFlyer.Resultado r = redactor.redactar(peticion(campana, flyer, d, angulo));
        if (!r.disponible() || r.borrador() == null) {
            if (r.llegoAlAgente()) {
                // La llamada se hizo y pudo gastar: queda registrada aunque no haya texto, con su costo
                // si lo informó y desconocido si no (FR-031, SC-006; análisis del 06/10).
                costo.registrarTexto(campanaId, null, r.uso());
            }
            throw new RedactorNoDisponibleException(r.motivo() == null ? "sin texto" : r.motivo());
        }
        ContenidoFlyer contenido;
        try {
            contenido = r.borrador().comprobado();
        } catch (ContenidoFlyer.Invalido e) {
            costo.registrarTexto(campanaId, null, r.uso());
            throw new RedactorNoDisponibleException("el texto no cumplió los límites (" + e.getMessage() + ")");
        }

        try {
            return transaccion.execute(estado -> guardar(campanaId, angulo, idPeticion, d, r, contenido));
        } catch (DataIntegrityViolationException e) {
            // Otra petición igual terminó a la vez: la suya es la buena. Si no fue eso, otra
            // generación tomó el mismo número de versión.
            return versiones.findByCampanaIdAndIdPeticion(campanaId, idPeticion)
                    .map(v -> new Generada(v, false))
                    .orElseThrow(() -> new OperacionNoPermitidaException(
                            "Otra versión se generó a la vez; vuelve a intentarlo"));
        }
    }

    private Generada guardar(UUID campanaId, VersionFlyer.Angulo angulo, UUID idPeticion, Datos d,
                             RedactorFlyer.Resultado r, ContenidoFlyer contenido) {
        Instant ahora = reloj.instant();
        int numero = versiones.siguienteNumero(campanaId);
        VersionFlyer version = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campanaId, numero, angulo,
                json.writeValueAsString(contenido), r.fotoIdeal(), r.sinCaso(), r.titularSobra(), idPeticion, ahora));

        List<RevisionFlyer.Encontrado> encontrados = revision.revisar(contenido, d.dias(), d.zona());
        for (RevisionFlyer.Encontrado e : encontrados) {
            hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), version.getId(), e.tipo(), Hallazgo.Severidad.BLOQUEANTE,
                    Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(), e.esperado()));
        }
        costo.registrarTexto(campanaId, version.getId(), r.uso());

        Flyer flyer = flyers.findById(campanaId).orElse(null);
        if (numero == 1 && encontrados.isEmpty() && (flyer == null || flyer.getVersionEnUsoId() == null)) {
            Flyer enUso = flyer == null ? new Flyer(campanaId, ahora) : flyer;
            enUso.ponerEnUso(version.getId(), ahora);
            flyers.save(enUso);
        }

        auditoria.registrar(ACTOR, Acciones.FLYER_GENERADO, "FLYER_VERSION", version.getId(), null,
                "v" + numero + " · " + angulo + (encontrados.isEmpty() ? "" : " · " + encontrados.size() + " hallazgos"));
        return new Generada(version, true);
    }

    private RedactorFlyer.Peticion peticion(Campana campana, Flyer flyer, Datos d, VersionFlyer.Angulo angulo) {
        String nombreEvento = eventos.evento(campana.getEventoId()).getNombre();
        List<String> info = infoDeEventos.findByEventoIdOrderByOrdenAsc(campana.getEventoId()).stream()
                .map(EventoInfo::getTexto)
                .filter(t -> t != null && !t.isBlank())
                .toList();
        List<RedactorFlyer.Dia> dias = d.dias().stream()
                .map(dia -> new RedactorFlyer.Dia(dia.fecha(), dia.inicio(), dia.fin(), dia.sede()))
                .toList();

        // FR-009 (T038): todo lo ya escrito para la campaña, de la más nueva a la más antigua. Las
        // «no sirve» van con su motivo como ejemplo de lo que no hay que repetir; las demás, como
        // titulares que no se repiten ni se parafrasean. Sin tope: cada una son unos 15 tokens.
        List<RedactorFlyer.Titular> anteriores = new ArrayList<>();
        List<RedactorFlyer.NoSirve> noSirve = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        for (VersionFlyer v : versiones.findByCampanaIdOrderByNumeroDesc(campana.getId())) {
            JsonNode c = json.readTree(v.getContenido());
            String titular = c.path("titular").asString("");
            String acento = c.path("titularAcento").asString("");
            if (titular.isBlank() || !vistos.add(titular + "|" + acento)) {
                continue;
            }
            if (v.getVeredicto() == VersionFlyer.Veredicto.NO_SIRVE) {
                noSirve.add(new RedactorFlyer.NoSirve(titular, acento, v.getMotivoValoracion()));
            } else {
                anteriores.add(new RedactorFlyer.Titular(titular, acento));
            }
        }
        return new RedactorFlyer.Peticion(angulo, new RedactorFlyer.Evento(nombreEvento, info), dias,
                new RedactorFlyer.Marca(propiedades.flyers().marca().nombre()),
                flyer == null ? null : flyer.getNombrePonente(), TITULAR_MAX_PALABRAS, anteriores, noSirve);
    }
}
