package com.renaser.crm.renaser_crm.pagos;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.correo.CorreoEntradaService;
import com.renaser.crm.renaser_crm.correo.EntradaPorCorreo;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;

/**
 * Aplica los avisos de compra de Hotmart (specs/009-pagos-hotmart).
 *
 * <ul>
 *   <li><b>Pago aprobado:</b> la compra se asocia al evento (por {@code src}, el slug que pone la
 *       landing, o por el producto) y a quien se registró con ese teléfono o correo. Se le emite la
 *       entrada de cada día inscrito: el QR sale por WhatsApp si dio su consentimiento al registrarse,
 *       y por correo si dejó uno.</li>
 *   <li><b>Pagó sin registrarse:</b> queda como asistente, pero <b>sin consentimiento</b>: comprar no
 *       autoriza mensajes (constitución I), así que el gate no le escribe por WhatsApp. Su entrada le
 *       llega por correo y la puerta lo deja pasar con el QR.</li>
 *   <li><b>Reembolso, contracargo o cancelación</b> de una compra aprobada: se cancela al asistente y
 *       se invalidan sus entradas, salvo que tenga otra compra aprobada.</li>
 * </ul>
 *
 * <p>Idempotente: un aviso repetido (mismo id) no hace nada, otro aviso de la misma transacción
 * actualiza la fila, y uno creado antes del último aplicado no la cambia.
 */
@Service
public class PagoHotmartService {

    private static final Logger log = LoggerFactory.getLogger(PagoHotmartService.class);
    static final String ACTOR = "HOTMART";

    public enum Resultado { PROCESADO, REPETIDO, IGNORADO }

    private final CompraHotmartRepository compras;
    private final AvisoRecibidoRepository avisos;
    private final ProductoHotmartRepository productos;
    private final EventoRepository eventos;
    private final DiaEventoRepository diasEvento;
    private final AsistenteRepository asistentes;
    private final AsistenteService asistenteService;
    private final TicketService tickets;
    private final CorreoEntradaService correo;
    private final TelefonoNormalizador normalizador;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher publicador;
    private final Clock reloj;

    public PagoHotmartService(CompraHotmartRepository compras, AvisoRecibidoRepository avisos,
                              ProductoHotmartRepository productos, EventoRepository eventos,
                              DiaEventoRepository diasEvento, AsistenteRepository asistentes,
                              AsistenteService asistenteService, TicketService tickets,
                              CorreoEntradaService correo, TelefonoNormalizador normalizador,
                              AuditoriaService auditoria, ApplicationEventPublisher publicador, Clock reloj) {
        this.compras = compras;
        this.avisos = avisos;
        this.productos = productos;
        this.eventos = eventos;
        this.diasEvento = diasEvento;
        this.asistentes = asistentes;
        this.asistenteService = asistenteService;
        this.tickets = tickets;
        this.correo = correo;
        this.normalizador = normalizador;
        this.auditoria = auditoria;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    @Transactional
    public Resultado procesar(AvisoHotmart aviso) {
        if (aviso.id() != null && avisos.existsById(aviso.id())) {
            return Resultado.REPETIDO;
        }
        Instant ahora = reloj.instant();
        if (aviso.id() != null) {
            avisos.save(new AvisoRecibido(aviso.id(), aviso.transaccion(),
                    aviso.aviso() == null ? "?" : aviso.aviso(), ahora));
        }
        Optional<EstadoCompra> estado = EstadoCompra.deAviso(aviso.aviso());
        if (estado.isEmpty() || aviso.transaccion() == null) {
            auditoria.registrar(ACTOR, Acciones.AVISO_HOTMART_IGNORADO, "COMPRA_HOTMART", null,
                    aviso.aviso(), detalle(aviso, null));
            return Resultado.IGNORADO;
        }

        Instant avisoEn = aviso.creadoEn() != null ? aviso.creadoEn() : ahora;
        CompraHotmart compra = compras.findByTransaccion(aviso.transaccion())
                .orElseGet(() -> CompraHotmart.nueva(aviso.transaccion(), ahora));
        EstadoCompra anterior = compra.getEstado();
        if (anterior != null && compra.esMasViejo(avisoEn)) {
            auditoria.registrar(ACTOR, Acciones.AVISO_HOTMART_IGNORADO, "COMPRA_HOTMART", compra.getId(),
                    "TARDIO", detalle(aviso, compra.getEstado()));
            return Resultado.IGNORADO;
        }

        String telefono = telefono(aviso);
        compra.aplicar(aviso, estado.get(), avisoEn, telefono, ahora);
        Optional<Evento> evento = evento(compra.getEventoId(), aviso);
        evento.ifPresent(e -> compra.asociar(e.getId(), null));
        compras.save(compra);

        if (estado.get() == EstadoCompra.APROBADA && anterior != EstadoCompra.APROBADA) {
            entregar(compra, evento.orElse(null), aviso, telefono, ahora);
        } else if (estado.get().anulaLaEntrada() && anterior == EstadoCompra.APROBADA) {
            anular(compra);
        }
        auditoria.registrarConClave(ACTOR, Acciones.COMPRA_HOTMART, "COMPRA_HOTMART", compra.getId(),
                aviso.transaccion(), estado.get().name(), detalle(aviso, anterior));
        log.info("Hotmart {} {}: {} → {}", aviso.aviso(), aviso.transaccion(), anterior, estado.get());
        return Resultado.PROCESADO;
    }

    /** Asocia la compra a un asistente y le emite la entrada de cada día inscrito. */
    private void entregar(CompraHotmart compra, Evento evento, AvisoHotmart aviso, String telefono, Instant ahora) {
        if (evento == null) {
            auditoria.registrar(ACTOR, Acciones.COMPRA_HOTMART_SIN_EVENTO, "COMPRA_HOTMART", compra.getId(),
                    "SIN_EVENTO", detalle(aviso, null));
            return;
        }
        Optional<Asistente> asistente = buscar(evento, telefono, aviso.email());
        if (asistente.isEmpty()) {
            if (telefono == null) {
                // Sin teléfono no hay asistente posible (la ficha se identifica por teléfono).
                auditoria.registrar(ACTOR, Acciones.COMPRA_HOTMART_SIN_ASISTENTE, "COMPRA_HOTMART",
                        compra.getId(), "SIN_TELEFONO", detalle(aviso, null));
                return;
            }
            asistente = Optional.of(alta(evento, aviso, telefono, ahora));
        }
        Asistente persona = asistente.get();
        compra.asociar(evento.getId(), persona.getId());
        // Compró en un evento de pago: si después se reembolsa, la entrada vuelve a depender de un pago (R0).
        persona.exigirPago(ahora);
        // A la base antes de emitir: la política de entrada busca el pago confirmado con una consulta.
        compras.saveAndFlush(compra);

        List<UUID> dias = new ArrayList<>(asistenteService.diasDe(persona.getId()));
        if (dias.isEmpty()) {
            for (DiaEvento dia : diasEvento.findByEventoIdOrderByFechaAsc(evento.getId())) {
                asistenteService.asegurarInscripcion(persona.getId(), dia.getId());
                dias.add(dia.getId());
            }
        }
        String email = persona.getEmail() != null && !persona.getEmail().isBlank() ? persona.getEmail() : aviso.email();
        for (UUID dia : dias) {
            TicketCheckin ticket = tickets.emitirSiFalta(persona.getId(), dia);
            if (email != null) {
                correo.enviar(new EntradaPorCorreo(email, persona.getNombre(), null,
                        diasEvento.findById(dia).map(DiaEvento::getFecha).orElse(null), ticket.getToken()));
            }
        }
        // Pagar es confirmar (specs/017): sin esto no se programan recordatorios, ubicación ni encuesta,
        // que la agenda cuelga de AsistenteConfirmado. Quien ya había confirmado no publica otra vez.
        asistenteService.confirmar(persona.getId(), null, ACTOR, "PAGO_APROBADO");
    }

    /**
     * Pagó sin registrarse en la landing: queda inscrito para poder entrar, pero sin consentimiento.
     * Sin plantilla de confirmación ({@code enElChat}): el gate no le escribiría de todos modos.
     */
    private Asistente alta(Evento evento, AvisoHotmart aviso, String telefono, Instant ahora) {
        String nombre = aviso.nombre() != null ? aviso.nombre() : "Comprador de Hotmart";
        Asistente nuevo = asistentes.save(Asistente.registrar(evento.getId(), nombre, telefono, aviso.email(), ahora));
        List<UUID> dias = new ArrayList<>();
        for (DiaEvento dia : diasEvento.findByEventoIdOrderByFechaAsc(evento.getId())) {
            asistenteService.asegurarInscripcion(nuevo.getId(), dia.getId());
            dias.add(dia.getId());
        }
        auditoria.registrarConClave(ACTOR, Acciones.ASISTENTE_REGISTRADO, "ASISTENTE", nuevo.getId(), telefono,
                null, "{\"origen\":\"HOTMART\",\"consentimiento\":false,\"transaccion\":\""
                        + valor(aviso.transaccion()) + "\"}");
        publicador.publishEvent(new AsistenteRegistrado(nuevo.getId(), evento.getId(), dias, true));
        return nuevo;
    }

    /** Devolvió el dinero o el pago no se concretó: sin entrada, salvo otra compra aprobada. */
    private void anular(CompraHotmart compra) {
        UUID asistenteId = compra.getAsistenteId();
        if (asistenteId == null) {
            return;
        }
        boolean otraAprobada = compras.findByAsistenteId(asistenteId).stream()
                .anyMatch(c -> !c.getId().equals(compra.getId()) && c.getEstado() == EstadoCompra.APROBADA);
        if (otraAprobada) {
            return;
        }
        asistenteService.cancelar(asistenteId, ACTOR, "Hotmart: " + compra.getEstado().name());
        for (UUID dia : asistenteService.diasDe(asistenteId)) {
            tickets.invalidarVigentes(asistenteId, dia);
        }
    }

    /** Por teléfono en ese evento; si no, por correo, solo si es una única persona. */
    private Optional<Asistente> buscar(Evento evento, String telefono, String email) {
        if (telefono != null) {
            Optional<Asistente> porTelefono = asistentes.findByTelefonoNormalizadoAndEventoId(telefono, evento.getId());
            if (porTelefono.isPresent()) {
                return porTelefono;
            }
        }
        if (email != null) {
            List<Asistente> porCorreo = asistentes.findByEventoIdAndEmailIgnoreCase(evento.getId(), email);
            if (porCorreo.size() == 1) {
                return Optional.of(porCorreo.getFirst());
            }
        }
        return Optional.empty();
    }

    /** El que ya tenía la compra; si no, el del src (slug); si no, el del producto. */
    private Optional<Evento> evento(UUID yaAsociado, AvisoHotmart aviso) {
        if (yaAsociado != null) {
            return eventos.findById(yaAsociado);
        }
        if (aviso.src() != null) {
            Optional<Evento> porSlug = eventos.findBySlug(aviso.src());
            if (porSlug.isPresent()) {
                return porSlug;
            }
        }
        if (aviso.productoId() != null) {
            return productos.findById(aviso.productoId()).flatMap(p -> eventos.findById(p.getEventoId()));
        }
        return Optional.empty();
    }

    /** "+51" + "987654321", o lo que venga; null si no es un teléfono que se pueda leer. */
    private String telefono(AvisoHotmart aviso) {
        if (aviso.telefono() == null) {
            return null;
        }
        String crudo = aviso.telefono();
        if (aviso.codigoPais() != null && !crudo.startsWith("+")) {
            String digitos = crudo.replaceAll("\\D", "");
            String codigo = aviso.codigoPais().replaceAll("\\D", "");
            crudo = digitos.startsWith(codigo) && digitos.length() > 9 ? "+" + digitos : "+" + codigo + digitos;
        }
        try {
            return normalizador.normalizar(crudo);
        } catch (TelefonoInvalidoException e) {
            return null;
        }
    }

    private static String detalle(AvisoHotmart aviso, EstadoCompra anterior) {
        return "{\"aviso\":\"" + valor(aviso.aviso()) + "\",\"transaccion\":\"" + valor(aviso.transaccion())
                + "\",\"src\":\"" + valor(aviso.src()) + "\",\"producto\":\"" + valor(aviso.productoId())
                + "\",\"anterior\":\"" + (anterior == null ? "" : anterior.name()) + "\"}";
    }

    private static String valor(String texto) {
        return texto == null ? "" : texto.replace("\\", "").replace("\"", "'");
    }
}
