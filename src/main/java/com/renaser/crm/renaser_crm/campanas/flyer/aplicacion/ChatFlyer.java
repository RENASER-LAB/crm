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
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyerRepository;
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
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * El chat del flyer con el agente (specs/003, historia 7, FR-040 a FR-042, R17, T065).
 *
 * <ol>
 *   <li><b>Idempotente</b> por {@code (campaña, idPeticion)}: si ya hay un mensaje con esa petición,
 *   devuelve lo guardado sin llamar a nadie (FR-033).</li>
 *   <li>Comprueba el mensaje (de 1 a 500 caracteres) y quién lo firma; una campaña archivada no
 *   chatea (409) y la versión que se ve tiene que ser suya (404).</li>
 *   <li>Llama a {@link CorrectorFlyer} con esa versión, <b>fuera de cualquier transacción</b>: puede
 *   tardar hasta 45 s.</li>
 *   <li>Sin respuesta del agente, 503 y <b>no se guarda ningún mensaje</b>, para que la persona
 *   reintente o corrija a mano (FR-042). Si la llamada llegó al agente, su uso se registra igual,
 *   porque pudo gastar (FR-031). Un {@code CAMBIO} que no cumple FR-002 cuenta como sin respuesta.</li>
 *   <li>En <b>una sola transacción</b> guarda el mensaje de la persona; la versión, si hubo cambio,
 *   con origen IA, {@code desde_chat}, el ángulo y el diseño de la base, el {@code idPeticion} del
 *   mensaje y sin versión base (V21 la reserva a las de persona: la base queda en el mensaje); su
 *   revisión con {@link RevisionFlyer}; la respuesta del agente con la versión creada; el uso y la
 *   auditoría {@code FLYER_CHAT}.</li>
 *   <li>Si la base estaba en uso y la versión nueva sale sin hallazgos, la reemplaza en uso (FR-040,
 *   como la corrección a mano).</li>
 *   <li>La versión nueva lleva la maquetación de su base, copiada en esa misma transacción (specs/005,
 *   FR-118, R4).</li>
 * </ol>
 */
@Service
public class ChatFlyer {

    /**
     * Lo que dejó un mensaje: el de la persona, la respuesta del agente, la versión que creó (o
     * {@code null}), si quedó en uso y si se acaba de crear ({@code false}: era una petición repetida).
     */
    public record Pareja(MensajeFlyer persona, MensajeFlyer agente, VersionFlyer version, boolean enUso,
                         boolean nueva) {
    }

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final MensajeFlyerRepository mensajes;
    private final EventosDeCampanas eventos;
    private final EventoInfoRepository infoDeEventos;
    private final DatosDelFlyer datos;
    private final CorrectorFlyer corrector;
    private final RevisionFlyer revision;
    private final CostoIa costo;
    private final MaquetacionesFlyer maquetaciones;
    private final AuditoriaService auditoria;
    private final CampanasProperties propiedades;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public ChatFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                     HallazgoFlyerRepository hallazgos, MensajeFlyerRepository mensajes, EventosDeCampanas eventos,
                     EventoInfoRepository infoDeEventos, DatosDelFlyer datos, CorrectorFlyer corrector,
                     RevisionFlyer revision, CostoIa costo, MaquetacionesFlyer maquetaciones,
                     AuditoriaService auditoria, CampanasProperties propiedades,
                     ObjectMapper json, Clock reloj, PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.mensajes = mensajes;
        this.eventos = eventos;
        this.infoDeEventos = infoDeEventos;
        this.datos = datos;
        this.corrector = corrector;
        this.revision = revision;
        this.costo = costo;
        this.maquetaciones = maquetaciones;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.json = json;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** La conversación de la campaña, la más antigua primero, cada mensaje seguido de su respuesta. */
    public List<MensajeFlyer> conversacion(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        return mensajes.conversacion(campanaId);
    }

    /**
     * @param versionId la versión que se ve, sobre la que se pide el cambio
     * @param actor     el nombre de Ajustes; en blanco, «consola»
     * @throws DatoNoProcesableException     422 sin petición o versión, o con un mensaje vacío o de más de 500
     * @throws RecursoNoEncontradoException  404 si la campaña no existe o la versión no es suya
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     * @throws RedactorNoDisponibleException 503 si el agente no respondió: no se guarda ningún mensaje
     */
    public Pareja enviar(UUID campanaId, UUID idPeticion, UUID versionId, String mensaje, String actor) {
        if (idPeticion == null || versionId == null) {
            throw new DatoNoProcesableException("Hace falta el idPeticion y la versión que se ve");
        }
        var repetido = mensajes.findByCampanaIdAndIdPeticion(campanaId, idPeticion);
        if (repetido.isPresent()) {
            return guardada(campanaId, repetido.get());
        }
        String firma = actor == null || actor.isBlank() ? GeneracionFlyer.ACTOR : actor.strip();
        MensajeFlyer persona;
        try {
            persona = MensajeFlyer.dePersona(Uuid7.nuevo(reloj), campanaId, mensaje, versionId, idPeticion, firma,
                    reloj.instant());
        } catch (IllegalArgumentException e) {
            throw new DatoNoProcesableException(e.getMessage());
        }
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
        VersionFlyer base = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("La versión no es de esta campaña"));
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        Datos d = datos.de(campanaId, flyer == null ? null : flyer.getDiasAnunciados());

        CorrectorFlyer.Resultado r = corrector.corregir(peticion(campana, flyer, d, base, persona.getTexto()));
        ContenidoFlyer cambio = null;
        String motivo = r.disponible() ? null : r.motivo();
        if (r.disponible() && r.tipo() == CorrectorFlyer.Tipo.CAMBIO) {
            try {
                cambio = r.borrador() == null ? null : r.borrador().comprobado();
                if (cambio == null) {
                    motivo = "sin contenido";
                }
            } catch (ContenidoFlyer.Invalido e) {
                motivo = "el texto no cumplió los límites (" + e.getMessage() + ")";
            }
        }
        if (motivo != null || r.tipo() == null || r.respuesta() == null || r.respuesta().isBlank()) {
            if (r.llegoAlAgente()) {
                // Sin respuesta que guardar, pero la llamada pudo gastar: el uso queda (FR-031).
                costo.registrarTexto(campanaId, null, r.uso());
            }
            throw new RedactorNoDisponibleException(motivo == null ? "sin respuesta" : motivo);
        }

        ContenidoFlyer contenido = cambio;
        try {
            return transaccion.execute(estado -> guardar(campanaId, persona, base, flyer, d, r, contenido));
        } catch (DataIntegrityViolationException e) {
            // El mismo envío llegó dos veces a la vez: gana el primero.
            return mensajes.findByCampanaIdAndIdPeticion(campanaId, idPeticion)
                    .map(m -> guardada(campanaId, m))
                    .orElseThrow(() -> new OperacionNoPermitidaException(
                            "Otra versión se guardó a la vez; vuelve a intentarlo"));
        }
    }

    private Pareja guardar(UUID campanaId, MensajeFlyer persona, VersionFlyer base, Flyer flyer, Datos d,
                           CorrectorFlyer.Resultado r, ContenidoFlyer contenido) {
        Instant ahora = reloj.instant();
        mensajes.save(persona);
        VersionFlyer version = null;
        List<RevisionFlyer.Encontrado> encontrados = List.of();
        int copiadas = 0;
        if (contenido != null) {
            int numero = versiones.siguienteNumero(campanaId);
            String foto = r.fotoIdeal() == null || r.fotoIdeal().isBlank() ? base.getFotoIdeal() : r.fotoIdeal().strip();
            if (foto != null && foto.length() > CorreccionFlyer.FOTO_IDEAL_MAX) {
                foto = base.getFotoIdeal();
            }
            version = versiones.save(VersionFlyer.delChat(Uuid7.nuevo(reloj), campanaId, numero, base.getAngulo(),
                    base.getDiseno(), json.writeValueAsString(contenido), foto, r.titularSobra(),
                    persona.getIdPeticion(), ahora));
            encontrados = revision.revisar(contenido, d.dias(), d.zona());
            for (RevisionFlyer.Encontrado e : encontrados) {
                hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), version.getId(), e.tipo(),
                        Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(), e.esperado()));
            }
            copiadas = maquetaciones.copiarDeBase(base.getId(), version.getId());
        }
        MensajeFlyer agente = mensajes.save(MensajeFlyer.delAgente(Uuid7.nuevo(reloj), persona,
                MensajeFlyer.Tipo.valueOf(r.tipo().name()), r.respuesta(), version == null ? null : version.getId(), ahora));
        costo.registrarTexto(campanaId, version == null ? null : version.getId(), r.uso());

        boolean entraEnUso = version != null && encontrados.isEmpty() && flyer != null
                && base.getId().equals(flyer.getVersionEnUsoId());
        if (entraEnUso) {
            flyer.ponerEnUso(version.getId(), ahora);
            flyers.save(flyer);
        }
        auditoria.registrar(persona.getActor(), Acciones.FLYER_CHAT, "CAMPANA", campanaId, null,
                "sobre v" + base.getNumero() + " · " + r.tipo()
                        + (version == null ? "" : " · v" + version.getNumero())
                        + (encontrados.isEmpty() ? "" : " · " + encontrados.size() + " hallazgos")
                        + (entraEnUso ? " · en uso" : "")
                        + (copiadas > 0 ? " · maquetación copiada de v" + base.getNumero() : ""));
        return new Pareja(persona, agente, version, entraEnUso, true);
    }

    /** Lo guardado para una petición repetida, sin llamar a nadie. */
    private Pareja guardada(UUID campanaId, MensajeFlyer persona) {
        MensajeFlyer agente = mensajes.findByEnRespuestaA(persona.getId()).orElse(null);
        VersionFlyer version = agente == null || agente.getVersionCreadaId() == null ? null
                : versiones.findByIdAndCampanaId(agente.getVersionCreadaId(), campanaId).orElse(null);
        boolean enUso = version != null && flyers.findById(campanaId)
                .map(f -> version.getId().equals(f.getVersionEnUsoId())).orElse(false);
        return new Pareja(persona, agente, version, enUso, false);
    }

    private CorrectorFlyer.Peticion peticion(Campana campana, Flyer flyer, Datos d, VersionFlyer base,
                                             String instruccion) {
        List<String> info = infoDeEventos.findByEventoIdOrderByOrdenAsc(campana.getEventoId()).stream()
                .map(EventoInfo::getTexto)
                .filter(t -> t != null && !t.isBlank())
                .toList();
        List<RedactorFlyer.Dia> dias = d.dias().stream()
                .map(dia -> new RedactorFlyer.Dia(dia.fecha(), dia.inicio(), dia.fin(), dia.sede()))
                .toList();
        return new CorrectorFlyer.Peticion(base.getAngulo(), json.readValue(base.getContenido(), ContenidoFlyer.class),
                base.getFotoIdeal(), instruccion,
                new RedactorFlyer.Evento(eventos.evento(campana.getEventoId()).getNombre(), info), dias,
                new RedactorFlyer.Marca(propiedades.flyers().marca().nombre()),
                flyer == null ? null : flyer.getNombrePonente(), GeneracionFlyer.TITULAR_MAX_PALABRAS);
    }
}
