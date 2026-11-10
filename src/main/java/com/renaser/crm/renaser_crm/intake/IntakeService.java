package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.CodigoError;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.CobroDeCampanas;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registro desde la landing.
 *
 * <p>Invariantes:
 * <ul>
 *   <li><b>Sin consentimiento no hay asistente</b>: se comprueba antes y ambas filas se escriben en
 *       la misma transacción, así que un fallo al guardar el consentimiento deja cero asistentes.</li>
 *   <li><b>Idempotente</b> por {@code (telefono_normalizado, evento_id)}: el segundo POST idéntico
 *       devuelve {@code 200} con el mismo id.</li>
 *   <li><b>La supresión gana</b>: un teléfono dado de baja no se puede volver a registrar
 *       ({@code 422 SUPRIMIDO}), en este evento ni en otro.</li>
 *   <li><b>La atribución no tumba un registro</b>: si trae código de campaña
 *       ({@code origen.campana}), se vincula en la misma transacción por {@link AtribucionSink};
 *       un código desconocido se ignora y el registro entra igual.</li>
 * </ul>
 */
@Service
public class IntakeService {

    private static final Logger log = LoggerFactory.getLogger(IntakeService.class);
    private static final String ACTOR = "intake";

    private final EventoRepository eventos;
    private final DiaEventoRepository diasEvento;
    private final AsistenteRepository asistentes;
    private final InscripcionDiaRepository inscripciones;
    private final ConsentimientoRepository consentimientos;
    private final SupresionGlobalRepository supresiones;
    private final TelefonoNormalizador normalizador;
    private final EventConfigSource configuracion;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher publicador;
    private final AtribucionSink atribucion;
    private final CobroDeCampanas cobro;
    private final Cupos cupos;
    private final PoliticaDeCupos politicasCupos;
    private final Clock reloj;

    public IntakeService(EventoRepository eventos, DiaEventoRepository diasEvento,
                         AsistenteRepository asistentes, InscripcionDiaRepository inscripciones,
                         ConsentimientoRepository consentimientos,
                         SupresionGlobalRepository supresiones, TelefonoNormalizador normalizador,
                         EventConfigSource configuracion, AuditoriaService auditoria,
                         ApplicationEventPublisher publicador, AtribucionSink atribucion,
                         CobroDeCampanas cobro, Cupos cupos, PoliticaDeCupos politicasCupos, Clock reloj) {
        this.cupos = cupos;
        this.politicasCupos = politicasCupos;
        this.eventos = eventos;
        this.diasEvento = diasEvento;
        this.asistentes = asistentes;
        this.inscripciones = inscripciones;
        this.consentimientos = consentimientos;
        this.supresiones = supresiones;
        this.normalizador = normalizador;
        this.configuracion = configuracion;
        this.auditoria = auditoria;
        this.publicador = publicador;
        this.atribucion = atribucion;
        this.cobro = cobro;
        this.reloj = reloj;
    }

    @Transactional
    public ResultadoIntake registrar(SolicitudIntake solicitud) {
        String telefono = normalizador.normalizar(solicitud.telefono());

        // 1. Sin consentimiento aceptado, no se escribe nada.
        SolicitudIntake.DatosConsentimiento datos = solicitud.consentimiento();
        if (datos == null || (!datos.aceptado() && !datos.sinMensajes())) {
            rechazar(CodigoError.SIN_CONSENTIMIENTO, telefono,
                    "La casilla de consentimiento no está aceptada");
        }

        // 2. La baja es por teléfono y sobrevive a cualquier registro nuevo.
        if (supresiones.existsByTelefonoNormalizado(telefono)) {
            rechazar(CodigoError.SUPRIMIDO, telefono, "El teléfono está en supresión global");
        }

        Evento evento = eventos.findBySlug(solicitud.eventoSlug())
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "No existe el evento con slug " + solicitud.eventoSlug()));

        // Un evento archivado (spec 030) ya no recibe inscripciones: se responde como registro cerrado.
        if (evento.isArchivado()) {
            rechazar(CodigoError.REGISTRO_CERRADO, telefono, "El evento ya no está disponible");
        }

        Optional<Asistente> existente =
                asistentes.findByTelefonoNormalizadoAndEventoId(telefono, evento.getId());
        if (existente.isPresent() && existente.get().getEstado() == Estado.BAJA) {
            rechazar(CodigoError.SUPRIMIDO, telefono, "El asistente está dado de baja");
        }

        // 3. Días abiertos: se cierra cierre_registro_min antes del inicio de cada día.
        List<DiaEvento> abiertos = diasAbiertos(evento, solicitud.dias());
        if (abiertos.isEmpty()) {
            rechazar(CodigoError.REGISTRO_CERRADO, telefono,
                    "El registro ya cerró para los días solicitados");
        }

        Instant ahora = reloj.instant();
        if (existente.isPresent()) {
            return reingreso(existente.get(), solicitud, abiertos, datos, ahora, telefono);
        }
        return alta(evento, telefono, solicitud, datos, abiertos, ahora);
    }

    private ResultadoIntake alta(Evento evento, String telefono, SolicitudIntake solicitud,
                                 SolicitudIntake.DatosConsentimiento datos, List<DiaEvento> dias,
                                 Instant ahora) {
        Asistente asistente = Asistente.registrar(evento.getId(), solicitud.nombre(), telefono,
                solicitud.email(), ahora);
        marcarSiEsDePago(asistente, evento.getId(), solicitud, ahora);
        asistente = asistentes.save(asistente);

        // Misma transacción que el asistente: si esto falla, no queda nadie registrado.
        consentimientos.save(new Consentimiento(asistente.getId(), datos.aceptado(), datos.textoVersion(),
                datos.textoAceptado(), datos.ip(), datos.canalOrigen(), ahora));

        List<UUID> inscritos = new ArrayList<>();
        for (DiaEvento dia : dias) {
            inscripciones.save(new InscripcionDia(asistente.getId(), dia.getId(), ahora));
            inscritos.add(dia.getId());
        }

        auditoria.registrarConClave(ACTOR, Acciones.ASISTENTE_REGISTRADO, "ASISTENTE",
                asistente.getId(), telefono, null,
                "{\"origen\":\"" + datos.canalOrigen() + "\",\"utm\":\""
                        + valor(solicitud.utmSource()) + "\",\"ctwa\":\""
                        + valor(solicitud.ctwaClid()) + "\"}");
        atribuir(asistente.getId(), evento.getId(), solicitud, datos);
        tomarCupoSiEsGratuito(asistente, evento.getId(), ahora);

        // Sin plantilla de confirmación: quien se inscribió en el chat ya leyó ahí su «¡Listo!», y a
        // quien viene de una importación lo atiende otra persona: no le escribimos nosotros.
        boolean sinConfirmacion = datos.canalOrigen() == CanalOrigen.WHATSAPP
                || datos.canalOrigen() == CanalOrigen.IMPORTACION;
        publicador.publishEvent(
                new AsistenteRegistrado(asistente.getId(), evento.getId(), inscritos, sinConfirmacion));
        log.info("Asistente registrado {} en evento {} ({} días)", asistente.getId(),
                evento.getSlug(), inscritos.size());
        return new ResultadoIntake(asistente.getId(), asistente.getEstado(), inscritos, true);
    }

    private ResultadoIntake reingreso(Asistente asistente, SolicitudIntake solicitud, List<DiaEvento> dias,
                                      SolicitudIntake.DatosConsentimiento datos, Instant ahora,
                                      String telefono) {
        marcarSiEsDePago(asistente, asistente.getEventoId(), solicitud, ahora);
        List<UUID> nuevos = new ArrayList<>();
        for (DiaEvento dia : dias) {
            if (!inscripciones.existsByAsistenteIdAndDiaEventoId(asistente.getId(), dia.getId())) {
                inscripciones.save(new InscripcionDia(asistente.getId(), dia.getId(), ahora));
                nuevos.add(dia.getId());
            }
        }
        // El consentimiento es append-only: una aceptación nueva es una fila nueva. Inscribirse otra vez «sin
        // mensajes» no quita lo que ya aceptó: solo quien no ha aceptado nunca queda sin consentimiento.
        if (datos.aceptado() || consentimientos.findByAsistenteIdOrderByOtorgadoEnDesc(asistente.getId()).isEmpty()) {
            consentimientos.save(new Consentimiento(asistente.getId(), datos.aceptado(), datos.textoVersion(),
                    datos.textoAceptado(), datos.ip(), datos.canalOrigen(), ahora));
        }
        auditoria.registrarConClave(ACTOR, Acciones.ASISTENTE_REINGRESO, "ASISTENTE",
                asistente.getId(), telefono, null, "{\"diasNuevos\":" + nuevos.size() + "}");
        // Registrarse otra vez desde otra variante es un toque más: la primera atribución sigue mandando.
        atribuir(asistente.getId(), asistente.getEventoId(), solicitud, datos);
        tomarCupoSiEsGratuito(asistente, asistente.getEventoId(), ahora);

        List<UUID> todos = inscripciones.findByAsistenteId(asistente.getId()).stream()
                .map(InscripcionDia::getDiaEventoId)
                .toList();
        return new ResultadoIntake(asistente.getId(), asistente.getEstado(), todos, false);
    }

    /**
     * Si se inscribió en algo que se paga, su entrada depende del pago (R0). La persona igual queda
     * registrada: es un interesado aunque no pague.
     */
    private void marcarSiEsDePago(Asistente asistente, UUID eventoId, SolicitudIntake solicitud, Instant ahora) {
        if (solicitud.requierePago() || cobro.esDePago(eventoId, solicitud.campana())) {
            asistente.exigirPago(ahora);
        }
    }

    /**
     * Una inscripción gratuita en una campaña con cupos (specs/023) ocupa el cupo al instante; lleno, la persona queda en la
     * lista de espera y, mientras espera, no tiene entrada. Es la misma regla que aplica el chat: la landing y el formulario
     * web no son una puerta lateral. La campaña es la de su atribución o, sin ella, la única con cupos (o la primera con lugar).
     * Las de pago reservan al pedir su instrucción de pago, no aquí.
     */
    private void tomarCupoSiEsGratuito(Asistente asistente, UUID eventoId, Instant ahora) {
        if (asistente.isRequierePago()) {
            return;
        }
        asistentes.flush(); // el cupo se escribe con SQL: la persona tiene que estar ya en la base
        List<PoliticaDeCupos.Politica> conCupos = politicasCupos.delEvento(eventoId).stream()
                .filter(p -> p.cupos() != null).toList();
        if (conCupos.isEmpty()) {
            return;
        }
        Optional<UUID> atribuida = atribucion.ultimaDe(asistente.getId()).map(AtribucionSink.CampanaAtribuida::campanaId);
        Optional<PoliticaDeCupos.Politica> campana = atribuida.isPresent()
                ? conCupos.stream().filter(p -> p.campanaId().equals(atribuida.get())).findFirst()
                : conCupos.stream().filter(p -> cupos.hayLibre(p.campanaId(), ahora)).findFirst()
                        .or(() -> conCupos.stream().findFirst());
        campana.ifPresent(c -> {
            if (!cupos.ocupar(c.campanaId(), asistente.getId(), ahora).hayCupo()) {
                cupos.esperar(c.campanaId(), asistente.getId(), false, ahora);
                log.info("Sin aforo en {}: {} queda en la lista de espera", c.nombre(), asistente.getId());
            }
        });
    }

    /**
     * Campaña y variante de donde vino, si trae código. El canal sale del consentimiento: la
     * inscripción por chat entra como {@code WHATSAPP}; todo lo demás, como {@code LANDING}.
     */
    private void atribuir(UUID asistenteId, UUID eventoId, SolicitudIntake solicitud,
                          SolicitudIntake.DatosConsentimiento datos) {
        if (solicitud.campana() == null || solicitud.campana().isBlank()) {
            return;
        }
        Map<String, String> utm = new LinkedHashMap<>();
        utm.put("utm_source", solicitud.utmSource());
        utm.put("utm_campaign", solicitud.utmCampaign());
        utm.put("utm_content", solicitud.utmContent());
        utm.put("ctwa_clid", solicitud.ctwaClid());
        AtribucionSink.Canal canal = datos.canalOrigen() == CanalOrigen.WHATSAPP
                ? AtribucionSink.Canal.WHATSAPP : AtribucionSink.Canal.LANDING;
        atribucion.atribuir(asistenteId, eventoId, solicitud.campana(), solicitud.campanaVersion(), canal, utm);
    }

    /** Días del evento a los que todavía se puede entrar, respetando {@code cierre_registro_min}. */
    private List<DiaEvento> diasAbiertos(Evento evento, List<LocalDate> pedidos) {
        List<DiaEvento> todos = diasEvento.findByEventoIdOrderByFechaAsc(evento.getId());
        List<DiaEvento> candidatos = pedidos.isEmpty()
                ? todos
                : todos.stream().filter(d -> pedidos.contains(d.getFecha())).toList();

        int cierreMin = cierreRegistroMin(evento);
        ZoneId zona = evento.getZona();
        Instant ahora = reloj.instant();
        return candidatos.stream()
                .filter(d -> ahora.isBefore(d.inicioEn(zona).minusSeconds(60L * cierreMin)))
                .toList();
    }

    /** El vault manda; si la nota no se puede leer, vale lo que quedó en la fila del evento. */
    private int cierreRegistroMin(Evento evento) {
        try {
            return configuracion.load(evento.getSlug()).cierreRegistroMin();
        } catch (RuntimeException e) {
            log.debug("Sin nota de vault para {}: uso el valor de la base ({})", evento.getSlug(),
                    evento.getCierreRegistroMin());
            return evento.getCierreRegistroMin();
        }
    }

    private void rechazar(CodigoError codigo, String telefono, String mensaje) {
        auditoria.registrarSiempreConClave(ACTOR, Acciones.INTAKE_RECHAZADO, "TELEFONO", null,
                telefono, codigo.name(), "{\"mensaje\":\"" + mensaje + "\"}");
        throw new IntakeRechazadoException(codigo, mensaje);
    }

    private String valor(String texto) {
        return texto == null ? "" : texto.replace("\"", "'");
    }
}
