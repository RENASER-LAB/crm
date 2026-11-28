package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;

/**
 * La lista «Pagos por validar» (spec 042, R22, FR-26): cada captura pendiente del bot con quién es (solo el primer nombre), de qué evento y
 * cuánto debe su orden pendiente. Solo lee: validar y rechazar son otros casos de uso.
 */
@Service
public class CapturasPorValidar {

    /** @param nombre primer nombre; @param ordenCodigo, monto, moneda de la orden pendiente (vacíos si no tiene) */
    public record Item(UUID id, UUID marcaId, UUID asistenteId, String nombre, String eventoNombre, UUID campanaId, UUID ordenId,
                       String ordenCodigo, BigDecimal monto, String moneda, Instant creadaEn, boolean conImagen) {
    }

    private final CapturasDelBot capturas;
    private final AsistenteRepository asistentes;
    private final EventoRepository eventos;
    private final OrdenesPago ordenes;

    public CapturasPorValidar(CapturasDelBot capturas, AsistenteRepository asistentes, EventoRepository eventos, OrdenesPago ordenes) {
        this.capturas = capturas;
        this.asistentes = asistentes;
        this.eventos = eventos;
        this.ordenes = ordenes;
    }

    /** @param marcaId si viene, solo las de eventos de esa marca */
    @Transactional(readOnly = true)
    public List<Item> listar(UUID marcaId) {
        return capturas.pendientes().stream().map(this::item).filter(i -> marcaId == null || marcaId.equals(i.marcaId())).toList();
    }

    private Item item(Captura c) {
        String nombre = asistentes.findById(c.asistenteId()).map(a -> primerNombre(a.getNombre())).orElse(null);
        Optional<OrdenPago> orden = c.campanaId() == null ? Optional.empty() : ordenes.pendienteDe(c.asistenteId(), c.campanaId());
        Optional<Evento> evento = orden.flatMap(o -> eventos.findById(o.eventoId()));
        return new Item(c.id(), evento.map(Evento::getMarcaId).orElse(null), c.asistenteId(), nombre, evento.map(Evento::getNombre).orElse(null),
                c.campanaId(), orden.map(OrdenPago::id).orElse(null), orden.map(o -> o.codigo().valor()).orElse(null),
                orden.map(o -> o.importe().monto()).orElse(null), orden.map(o -> o.importe().moneda().getCurrencyCode()).orElse(null),
                c.creadaEn(), c.conImagen());
    }

    private static String primerNombre(String completo) {
        return completo == null || completo.isBlank() ? null : completo.strip().split("\\s+")[0];
    }
}
