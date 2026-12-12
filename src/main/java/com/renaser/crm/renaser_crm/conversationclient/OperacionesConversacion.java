package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.attendee.*;
import com.renaser.crm.renaser_crm.consent.AceptacionDeMensajes;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.Cobros;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.DiasDeAsistenteCambiados;
import com.renaser.crm.renaser_crm.shared.ports.ConsentimientoVigente;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.ModalidadDeInscripcion;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckinRepository;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Deduplicación, validación, cambios y resultado recuperable en una única transacción CRM. */
@Service
public class OperacionesConversacion {
    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final ConsultasConversacion consultas;
    private final AsistenteRepository asistentes;
    private final AsistenteService estados;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final IntakeService intake;
    private final TicketService tickets;
    private final TicketCheckinRepository ticketsRepo;
    private final SupresionGlobalRepository supresiones;
    private final EventConfigSource configuracion;
    private final AuditoriaService auditoria;
    private final EntityManager entidades;
    private final Clock reloj;
    private final AtribucionesConversacion atribuciones;
    private final PoliticaEntrada politica;
    private final Cobros cobros;
    private final AceptacionDeMensajes aceptacion;
    private final ConsentimientoVigente consentimiento;
    private final ModalidadDeInscripcion modalidad;
    private final ApplicationEventPublisher eventosDominio;
    private final Cupos cupos;
    private final PoliticaDeCupos politicasCupos;
    private final AtribucionSink atribucionesCrm;

    public OperacionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            ConsultasConversacion consultas, AsistenteRepository asistentes, AsistenteService estados,
            EventoRepository eventos, DiaEventoRepository dias, IntakeService intake, TicketService tickets,
            TicketCheckinRepository ticketsRepo, SupresionGlobalRepository supresiones, EventConfigSource configuracion,
            AuditoriaService auditoria, EntityManager entidades, Clock reloj, AtribucionesConversacion atribuciones,
            PoliticaEntrada politica, Cobros cobros, AceptacionDeMensajes aceptacion,
            ConsentimientoVigente consentimiento, ApplicationEventPublisher eventosDominio, Cupos cupos,
            PoliticaDeCupos politicasCupos, AtribucionSink atribucionesCrm, ModalidadDeInscripcion modalidad) {
        this.modalidad = modalidad;
        this.cupos = cupos; this.politicasCupos = politicasCupos; this.atribucionesCrm = atribucionesCrm;
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.consultas = consultas;
        this.asistentes = asistentes; this.estados = estados; this.eventos = eventos; this.dias = dias;
        this.intake = intake; this.tickets = tickets; this.ticketsRepo = ticketsRepo;
        this.supresiones = supresiones; this.configuracion = configuracion;
        this.auditoria = auditoria; this.entidades = entidades; this.reloj = reloj;
        this.atribuciones = atribuciones; this.politica = politica; this.cobros = cobros;
        this.eventosDominio = eventosDominio;
        this.aceptacion = aceptacion;
        this.consentimiento = consentimiento;
    }

    @Transactional
    public JsonNode aplicar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        validar(n);
        UUID id = c.id(n, "operation_id", true);
        if (!id.toString().equals(clave)) throw new ErrorIntegracion(409, "clave_operacion_incoherente");
        JsonNode s = n.path("subject_ref"); UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        coordinacion.bloquear(p.ambito());
        String hash = c.hash(n);
        var guardado = jdbc.sql("select request_hash, resultado_json, account_id from crm.conversacion_operacion where ambito = ? and id = ?")
                .params(p.ambito(), id).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
        if (guardado.isPresent()) { validarResultadoVisible(p, guardado.get()); return guardado.get(); }
        ObjectNode resultado = c.json.createObjectNode().put("operation_id", id.toString()).put("request_hash", hash)
                .put("estado", "PENDIENTE").put("as_of", reloj.instant().toString());
        if (!c.fecha(n, "expires_at").isAfter(reloj.instant())) {
            rechazo(resultado, "EXPIRADA", "peticion_caducada");
        } else {
            ejecutar(p, n, resultado);
        }
        entidades.flush();
        JsonNode op = n.path("operation");
        UUID dia = op.hasNonNull("dia_id") ? c.id(op, "dia_id", false) : null;
        jdbc.sql("""
                insert into crm.conversacion_operacion (id, ambito, account_id, request_hash, resultado_json, creado_en, actualizado_en, tipo, dia_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(id, p.ambito(), cuenta, hash, c.json.writeValueAsString(resultado), JsonContrato.jdbcFecha(reloj.instant()),
                        JsonContrato.jdbcFecha(reloj.instant()), op.path("type").asString(), dia).update();
        auditoria.registrar(p.actor(), "CONVERSACION_OPERACION", "OPERACION", id, resultado.path("estado").asString(),
                "correlation_id=" + n.path("correlation_id").asString());
        return resultado;
    }

    @Transactional(readOnly = true)
    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID id, UUID cuenta) {
        p.cuenta(cuenta);
        JsonNode r = jdbc.sql("select resultado_json from crm.conversacion_operacion where ambito = ? and id = ? and account_id = ?")
                .params(p.ambito(), id, cuenta).query((rs, i) -> c.json.readTree(rs.getString(1)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "operacion_no_visible"));
        validarResultadoVisible(p, r); return r;
    }

    private void validarResultadoVisible(IntegracionCredenciales.Permiso p, JsonNode r) {
        if (r.path("crm_ids").hasNonNull("evento_id")) p.evento(c.id(r.path("crm_ids"), "evento_id", false));
    }

    private void validar(JsonNode n) {
        c.campos(n, Set.of("operation_id", "subject_ref", "operation", "request_evidence", "expires_at", "correlation_id"),
                Set.of("vinculo_id", "expected_version"));
        c.id(n, "operation_id", true); c.id(n, "correlation_id", true); c.sujeto(n.path("subject_ref"));
        c.texto(n, "request_evidence", 4096); c.fecha(n, "expires_at");
        JsonNode op = n.path("operation"); String tipo = c.texto(op, "type", 64);
        switch (tipo) {
            case "INSCRIBIR" -> {
                c.campos(op, Set.of("type", "nombre", "evento_id", "dias", "consentimiento"), Set.of("sin_mensajes"));
                c.texto(op, "nombre", 256); c.id(op, "evento_id", false); c.dias(op);
                JsonNode consentimiento = op.path("consentimiento");
                c.campos(consentimiento, Set.of("texto", "version", "occurred_at", "origen", "message_id"), Set.of());
                c.texto(consentimiento, "texto", 4096); c.texto(consentimiento, "version", 4096);
                Instant f = c.fecha(consentimiento, "occurred_at");
                if (f.isAfter(reloj.instant().plusSeconds(60)) || !Set.of("WHATSAPP", "LANDING").contains(c.texto(consentimiento, "origen", 16))
                        || !c.id(consentimiento, "message_id", true).equals(c.id(n.path("subject_ref"), "message_id", true))) {
                    throw new ErrorIntegracion(422, "consentimiento_incoherente");
                }
            }
            case "ACEPTAR_MENSAJES" -> {
                c.campos(op, Set.of("type", "registro_id", "consentimiento"), Set.of());
                JsonNode consentimiento = op.path("consentimiento");
                c.campos(consentimiento, Set.of("texto", "version", "occurred_at", "origen", "message_id"), Set.of());
                c.texto(consentimiento, "texto", 4096); c.texto(consentimiento, "version", 4096);
                if (!c.id(consentimiento, "message_id", true).equals(c.id(n.path("subject_ref"), "message_id", true))) {
                    throw new ErrorIntegracion(422, "consentimiento_incoherente");
                }
            }
            case "CONFIRMAR_PARTICIPACION", "CANCELAR_PARTICIPACION" -> c.campos(op, Set.of("type", "registro_id"), Set.of());
            case "ELEGIR_DIAS" -> { c.campos(op, Set.of("type", "registro_id", "dias"), Set.of()); c.dias(op); }
            case "REENVIAR_QR", "CONFIRMAR_DIA" -> { c.campos(op, Set.of("type", "registro_id", "dia_id"), Set.of()); c.id(op, "dia_id", false); }
            default -> throw new ErrorIntegracion(422, "operacion_no_permitida");
        }
        if (!tipo.equals("INSCRIBIR")) { c.id(op, "registro_id", false); c.id(n, "vinculo_id", true); c.revision(n, "expected_version"); }
        else {
            if (n.hasNonNull("vinculo_id")) c.id(n, "vinculo_id", true);
            if (n.hasNonNull("expected_version")) c.revision(n, "expected_version");
        }
    }

    private void ejecutar(IntegracionCredenciales.Permiso p, JsonNode n, ObjectNode r) {
        JsonNode op = n.path("operation"), s = n.path("subject_ref");
        String telefono = "+" + c.texto(s, "interlocutor", 20);
        if (supresiones.existsByTelefonoNormalizado(telefono)) { rechazo(r, "RECHAZADA", "sujeto_suprimido"); return; }
        if (op.path("type").asString().equals("INSCRIBIR")) { inscribir(p, op, telefono, c.id(s, "account_id", true), r); return; }
        String vinculado = consultas.exigirVinculo(p, c.id(s, "account_id", true), c.id(s, "conversation_id", true),
                c.id(n, "vinculo_id", true), "OPERACION");
        if (!telefono.equals(vinculado)) throw new ErrorIntegracion(403, "sujeto_no_autorizado");
        UUID id = c.id(op, "registro_id", false);
        // Bloqueo de fila también coordina ediciones del CRM ajenas a este adaptador.
        var visible = jdbc.sql("select id from crm.asistente where id = ? and telefono_normalizado = ? for update")
                .params(id, telefono).query(UUID.class).optional();
        if (visible.isEmpty()) { rechazo(r, "RECHAZADA", "registro_no_visible"); return; }
        Asistente a = asistentes.findById(id).orElseThrow(); p.evento(a.getEventoId());
        if (a.getEstado() == Estado.BAJA) { rechazo(r, "RECHAZADA", "sujeto_suprimido"); return; }
        if (a.getVersionConversacion() != c.revision(n, "expected_version")) { rechazo(r, "CONFLICTO", "version_comercial_cambio"); return; }
        switch (op.path("type").asString()) {
            case "CONFIRMAR_PARTICIPACION" -> {
                // Sin pago no hay entrada (R0): la razón le permite al bot explicar cómo seguir, no «error».
                if (!politica.puedeTenerEntrada(id)) { rechazo(r, "RECHAZADA", EntradaSinPagoException.RAZON); return; }
                if (a.getEstado() != Estado.CONFIRMADO && !estados.confirmar(id, null, p.actor(), "SOLICITUD_VERIFICADA").aplicada()) {
                    rechazo(r, "RECHAZADA", "transicion_no_permitida"); return;
                }
                estados.diasDe(id).forEach(d -> tickets.emitirSiFalta(id, d));
            }
            case "CANCELAR_PARTICIPACION" -> {
                if (a.getEstado() != Estado.CANCELADO && !estados.cancelar(id, p.actor(), "SOLICITUD_VERIFICADA").aplicada()) {
                    rechazo(r, "RECHAZADA", "transicion_no_permitida"); return;
                }
                estados.diasDe(id).forEach(d -> tickets.invalidarVigentes(id, d));
            }
            case "ELEGIR_DIAS" -> {
                List<UUID> elegidos = c.dias(op);
                if (!diasValidos(a.getEventoId(), elegidos, false)) { rechazo(r, "RECHAZADA", "dias_no_autorizados"); return; }
                List<UUID> antes = estados.diasDe(id);
                List<UUID> quitados = antes.stream().filter(d -> !elegidos.contains(d)).toList();
                quitados.forEach(d -> tickets.invalidarVigentes(id, d));
                estados.actualizarDias(id, elegidos, p.actor());
                // La agenda sigue a los días: lo quitado deja de recordarse y lo sumado se programa si ya pagó/confirmó.
                eventosDominio.publishEvent(new DiasDeAsistenteCambiados(id, a.getEstado() == Estado.CONFIRMADO,
                        elegidos.stream().filter(d -> !antes.contains(d)).toList(), quitados));
                // Elegir días no es pagar: los días quedan elegidos y la entrada espera al pago (R0).
                boolean conEntrada = (a.getEstado() == Estado.REGISTRADO || a.getEstado() == Estado.CONFIRMADO)
                        && politica.puedeTenerEntrada(id);
                if (conEntrada) elegidos.forEach(d -> tickets.emitirSiFalta(id, d));
            }
            case "ACEPTAR_MENSAJES" -> {
                // ACEPTO (specs/021): consentimiento nuevo y, ya con permiso, se programa lo que falte de los días que
                // no pasaron (cada ticket vigente se anuncia otra vez); si ya estaba confirmado, también sus recordatorios.
                JsonNode cons = op.path("consentimiento");
                if (aceptacion.aceptar(id, cons.path("version").asString(), cons.path("texto").asString(), p.actor())) {
                    tickets.anunciarVigentes(id);
                    if (a.getEstado() == Estado.CONFIRMADO) {
                        eventosDominio.publishEvent(new AsistenteConfirmado(id, estados.diasDe(id)));
                    }
                }
            }
            case "CONFIRMAR_DIA" -> {
                // «Confirmo» en la entrada de un día (specs/021): solo ese día. Sin pago no hay entrada (R0).
                if (!politica.puedeTenerEntrada(id)) { rechazo(r, "RECHAZADA", EntradaSinPagoException.RAZON); return; }
                if (!estados.confirmarDia(id, c.id(op, "dia_id", false), p.actor())) { rechazo(r, "RECHAZADA", "dia_no_confirmable"); return; }
            }
            case "REENVIAR_QR" -> {
                if (!politica.puedeTenerEntrada(id)) { rechazo(r, "RECHAZADA", EntradaSinPagoException.RAZON); return; }
                UUID d = c.id(op, "dia_id", false);
                boolean vigente = ticketsRepo.findByAsistenteIdAndDiaEventoId(id, d).stream()
                        .anyMatch(t -> !t.estaInvalidado() && t.getExpiraEn().isAfter(reloj.instant()));
                if (!vigente || !estados.diasDe(id).contains(d) || (a.getEstado() != Estado.REGISTRADO && a.getEstado() != Estado.CONFIRMADO)) {
                    rechazo(r, "RECHAZADA", "sin_ticket_vigente"); return;
                }
                if (a.getEstado() == Estado.REGISTRADO) estados.confirmar(id, null, p.actor(), "PIDIO_ENTRADA");
                TicketCheckin ticket = tickets.reemitir(id, d);
                aplicado(r, a); ((ObjectNode) r.path("crm_ids")).put("ticket_id", ticket.getId().toString()); return;
            }
        }
        aplicado(r, a);
    }

    private void inscribir(IntegracionCredenciales.Permiso p, JsonNode op, String telefono, UUID cuentaWhatsapp, ObjectNode r) {
        UUID eventoId = c.id(op, "evento_id", false); p.evento(eventoId);
        Evento e = eventos.findById(eventoId).orElse(null);
        if (e == null || !e.isDisponible() || !e.isInscripcionWhatsapp()) { rechazo(r, "RECHAZADA", "evento_no_habilitado"); return; }
        List<UUID> ids = c.dias(op);
        if (!diasValidos(eventoId, ids, true)) { rechazo(r, "RECHAZADA", "registro_cerrado_o_dias_invalidos"); return; }
        var previo = asistentes.findByTelefonoNormalizadoAndEventoId(telefono, eventoId);
        if (previo.isPresent() && previo.get().getEstado() == Estado.BAJA) { rechazo(r, "RECHAZADA", "sujeto_suprimido"); return; }
        JsonNode cons = op.path("consentimiento");
        // «Inscribirme sin recibir mensajes» (specs/021, D2): se inscribe, pero el consentimiento queda como no aceptado.
        boolean sinMensajes = op.path("sin_mensajes").asBoolean(false);
        var datos = new SolicitudIntake.DatosConsentimiento(!sinMensajes, cons.path("version").asString(),
                cons.path("texto").asString(), null, CanalOrigen.WHATSAPP, sinMensajes);
        // Si llegó por el enlace (c:…) de una campaña de este evento, el intake atribuye el registro (PAR-06).
        String campana = atribuciones.codigoPara(telefono, eventoId).orElse(null);
        var solicitud = new SolicitudIntake(e.getSlug(), op.path("nombre").asString(), telefono, null,
                ids.stream().map(id -> dias.findById(id).orElseThrow().getFecha()).toList(), datos, null, null,
                null, null, campana, null);
        var alta = intake.registrar(solicitud);
        entidades.flush(); // la fila de la persona tiene que estar en la base para escribirle la cuenta con SQL
        // Por qué número de WhatsApp se inscribió (spec 025, R12): de ahí saldrán su pase y sus recordatorios. Una
        // inscripción repetida, o la de quien ya tenía número, no lo cambia.
        jdbc.sql("update crm.asistente set cuenta_whatsapp_id = ? where id = ? and cuenta_whatsapp_id is null")
                .params(cuentaWhatsapp, alta.asistenteId()).update();
        boolean conEntrada = politica.puedeTenerEntrada(alta.asistenteId());
        // Evento gratuito con cupos (specs/023): la inscripción ocupa el cupo al instante; lleno, queda en espera.
        boolean sinAforo = false;
        entidades.flush(); // el cupo se escribe con SQL: la persona tiene que estar ya en la base
        String campanaLlena = null;
        UUID campanaLlenaId = null;
        boolean gratis = !asistentes.findById(alta.asistenteId()).map(Asistente::isRequierePago).orElse(false);
        if (gratis && !conEntrada && cupos.enEspera(alta.asistenteId())) {
            // El intake ya la puso en la lista de espera: no hay aforo (lo mismo que si lo decidiera este camino).
            Optional<PoliticaDeCupos.Politica> deCupos = campanaConCupos(alta.asistenteId(), eventoId);
            sinAforo = true;
            campanaLlena = deCupos.map(PoliticaDeCupos.Politica::nombre).orElse(null);
            campanaLlenaId = deCupos.map(PoliticaDeCupos.Politica::campanaId).orElse(null);
        } else if (conEntrada) {
            Optional<PoliticaDeCupos.Politica> deCupos = campanaConCupos(alta.asistenteId(), eventoId);
            if (deCupos.isPresent() && !cupos.ocupar(deCupos.get().campanaId(), alta.asistenteId(), reloj.instant()).hayCupo()) {
                cupos.esperar(deCupos.get().campanaId(), alta.asistenteId(), false, reloj.instant());
                sinAforo = true;
                conEntrada = false;
                campanaLlena = deCupos.get().nombre();
                campanaLlenaId = deCupos.get().campanaId();
            }
        }
        if (conEntrada) alta.diasInscritos().forEach(d -> tickets.emitirSiFalta(alta.asistenteId(), d));
        aplicado(r, asistentes.findById(alta.asistenteId()).orElseThrow());
        // Lo que pasó de verdad con los mensajes: quien ya había aceptado antes los conserva aunque haya elegido
        // «sin recibir mensajes» (specs/021). El bot arma su texto con este dato.
        r.put("mensajes_aceptados", consentimiento.tiene(alta.asistenteId()));
        // Spec 047, B4: en una campaña VIRTUAL no hay entrada con QR; el bot dice «el enlace lo compartimos en el grupo».
        r.put("campana_virtual", modalidad.esVirtual(alta.asistenteId(), eventoId));
        // Inscrito, pero la entrada espera al pago: el bot se lo dice en vez de ofrecerle un QR que no existe. Si la
        // campaña cobra con el CRM (specs/018), va también cómo pagar: la persona no espera a nadie del equipo.
        if (sinAforo) {
            sinAforo(r, nombreDe(alta.asistenteId()), campanaLlena, alternativasDe(eventoId, alta.asistenteId()),
                    primeraEnLaFila(campanaLlenaId, alta.asistenteId()));
        } else if (!conEntrada) {
            r.put("reason", EntradaSinPagoException.RAZON);
            Cobros.InstruccionDePago i = cobros.instruccionPara(alta.asistenteId());
            if (i.lista()) {
                var instruccion = r.putObject("instruccion_pago").put("codigo", i.codigo()).put("texto", i.texto())
                        .put("vence_en", i.venceEn().toString()).put("monto", i.monto().toPlainString())
                        .put("moneda", i.moneda());
                i.metodos().forEach(m -> instruccion.withArray("metodos").add(m));
            } else if (SolicitarCobroEstadoSinCupo.equals(i.estado())) {
                sinAforo(r, i.nombre(), i.campana(), i.alternativas(), i.primera());
            }
        }
    }

    private static final String SolicitarCobroEstadoSinCupo = "SIN_CUPO";

    /** «No hay aforo» (specs/023): el bot arma el texto con estos datos; el modelo no inventa nada. */
    private void sinAforo(ObjectNode r, String nombre, String campana, List<String> alternativas, boolean primera) {
        r.put("reason", "sin_aforo");
        ObjectNode datos = r.putObject("sin_aforo");
        datos.put("nombre", nombre).put("campana", campana).put("primera", primera);
        var lista = datos.putArray("alternativas");
        alternativas.forEach(lista::add);
    }

    private boolean primeraEnLaFila(UUID campanaId, UUID asistenteId) {
        return cupos.conPrioridad(campanaId, asistenteId);
    }

    private String nombreDe(UUID asistenteId) {
        return asistentes.findById(asistenteId).map(Asistente::getNombre).orElse(null);
    }

    /** Otras campañas del evento que todavía tienen lugar (para ofrecerlas mientras espera). */
    private List<String> alternativasDe(UUID eventoId, UUID asistenteId) {
        UUID propia = atribucionesCrm.ultimaDe(asistenteId).map(AtribucionSink.CampanaAtribuida::campanaId).orElse(null);
        return politicasCupos.delEvento(eventoId).stream()
                .filter(p -> !p.campanaId().equals(propia) && cupos.hayLibre(p.campanaId(), reloj.instant()))
                .map(PoliticaDeCupos.Politica::nombre).toList();
    }

    /** La campaña con cupos de esta inscripción: la de su atribución o, sin ella, la única (o la primera con lugar). */
    private Optional<PoliticaDeCupos.Politica> campanaConCupos(UUID asistenteId, UUID eventoId) {
        List<PoliticaDeCupos.Politica> delEvento = politicasCupos.delEvento(eventoId);
        Optional<UUID> atribuida = atribucionesCrm.ultimaDe(asistenteId).map(AtribucionSink.CampanaAtribuida::campanaId);
        if (atribuida.isPresent()) {
            return delEvento.stream().filter(p -> p.campanaId().equals(atribuida.get()) && p.cupos() != null).findFirst();
        }
        List<PoliticaDeCupos.Politica> conCupos = delEvento.stream().filter(p -> p.cupos() != null).toList();
        return conCupos.stream().filter(p -> cupos.hayLibre(p.campanaId(), reloj.instant())).findFirst()
                .or(() -> conCupos.stream().findFirst());
    }

    private boolean diasValidos(UUID eventoId, List<UUID> pedidos, boolean abiertos) {
        Evento e = eventos.findById(eventoId).orElseThrow();
        int cierre = e.getCierreRegistroMin();
        if (abiertos) {
            try { cierre = configuracion.load(e.getSlug()).cierreRegistroMin(); }
            catch (RuntimeException ignorado) { /* Mismo respaldo de IntakeService. */ }
        }
        int minutos = cierre;
        return pedidos.stream().allMatch(id -> dias.findById(id).filter(d -> d.getEventoId().equals(eventoId)
                && (!abiertos || reloj.instant().isBefore(d.inicioEn(e.getZona()).minusSeconds(minutos * 60L)))).isPresent());
    }

    private void aplicado(ObjectNode r, Asistente a) {
        entidades.flush();
        // También ticket/días/consentimiento cambian el negocio aunque el estado sea el mismo.
        entidades.lock(a, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        r.put("estado", "APLICADA").put("business_version", a.getVersionConversacion());
        r.putObject("crm_ids").put("registro_id", a.getId().toString()).put("evento_id", a.getEventoId().toString());
    }
    private void rechazo(ObjectNode r, String estado, String razon) { r.put("estado", estado).put("reason", razon); }
}
