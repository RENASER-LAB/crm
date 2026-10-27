package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckinRepository;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Entradas QR vigentes de una operación ya aplicada, como bytes PNG autorizados (nunca una URL).
 *
 * <p>Solo para REENVIAR_QR (la entrada reemitida de ese día) y CONFIRMAR_PARTICIPACION (las de
 * todos sus días). Si desde la operación algo cambió —el ticket se invalidó o reemplazó, el
 * registro dejó de estar confirmado o su versión comercial avanzó— responde 409 en lugar de
 * entregar una entrada que el escáner rechazaría.
 */
@Service
public class EntradasConversacion {
    static final int MAX_ITEMS = 31, MAX_PNG = 512 * 1024, MAX_RESPUESTA = 1024 * 1024;

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final AsistenteRepository asistentes;
    private final TicketCheckinRepository tickets;
    private final TicketAssetSource imagenes;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public EntradasConversacion(JdbcClient jdbc, JsonContrato c, AsistenteRepository asistentes, TicketCheckinRepository tickets,
            TicketAssetSource imagenes, AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc; this.c = c; this.asistentes = asistentes; this.tickets = tickets;
        this.imagenes = imagenes; this.auditoria = auditoria; this.reloj = reloj;
    }

    private record Operacion(JsonNode resultado, String tipo, UUID dia) { }

    @Transactional
    public JsonNode entradas(IntegracionCredenciales.Permiso p, UUID operacion, UUID cuenta) {
        p.cuenta(cuenta);
        Operacion op = jdbc.sql("select resultado_json, tipo, dia_id from crm.conversacion_operacion where ambito = ? and id = ? and account_id = ?")
                .params(p.ambito(), operacion, cuenta)
                .query((rs, i) -> new Operacion(c.json.readTree(rs.getString(1)), rs.getString(2), rs.getObject(3, UUID.class)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "operacion_no_visible"));
        JsonNode r = op.resultado();
        if (!"APLICADA".equals(r.path("estado").asString())) throw new ErrorIntegracion(409, "operacion_no_aplicada");
        if (!Set.of("REENVIAR_QR", "CONFIRMAR_PARTICIPACION", "INSCRIBIR").contains(op.tipo())) throw new ErrorIntegracion(409, "operacion_sin_entradas");
        UUID registro = c.id(r.path("crm_ids"), "registro_id", false);
        Asistente a = asistentes.findById(registro).orElseThrow(() -> new ErrorIntegracion(409, "registro_no_vigente"));
        p.evento(a.getEventoId());
        long version = r.path("business_version").asLong();
        // Inscribirse sin recibir mensajes entrega todas las entradas en el momento (specs/021): sigue REGISTRADO.
        boolean alInscribirse = op.tipo().equals("INSCRIBIR") && a.getEstado() == Estado.REGISTRADO;
        if (a.getEstado() != Estado.CONFIRMADO && !alInscribirse) throw new ErrorIntegracion(409, "registro_no_confirmado");
        if (a.getVersionConversacion() != version) throw new ErrorIntegracion(409, "registro_cambio_desde_la_operacion");

        List<TicketCheckin> vigentes = new ArrayList<>();
        if (op.tipo().equals("REENVIAR_QR")) {
            UUID ticket = r.path("crm_ids").hasNonNull("ticket_id") ? c.id(r.path("crm_ids"), "ticket_id", false) : null;
            TicketCheckin t = ticket == null ? null : tickets.findById(ticket).orElse(null);
            if (t == null || !vigente(t) || !t.getDiaEventoId().equals(op.dia())) throw new ErrorIntegracion(409, "ticket_invalidado_o_reemplazado");
            vigentes.add(t);
        } else {
            List<UUID> dias = jdbc.sql("select dia_evento_id from crm.inscripcion_dia where asistente_id = ? order by dia_evento_id")
                    .param(registro).query(UUID.class).list();
            for (UUID dia : dias) {
                List<TicketCheckin> delDia = tickets.findByAsistenteIdAndDiaEventoId(registro, dia).stream().filter(this::vigente).toList();
                // Al inscribirse solo se entregan las vigentes: un día que ya pasó no tiene entrada y no tumba el resto.
                if (delDia.isEmpty() && op.tipo().equals("INSCRIBIR")) continue;
                // Un día sin entrada vigente, o con dos, no se entrega a medias.
                if (delDia.size() != 1) throw new ErrorIntegracion(409, "ticket_invalidado_o_reemplazado");
                vigentes.add(delDia.getFirst());
            }
        }
        if (vigentes.isEmpty() || vigentes.size() > MAX_ITEMS) throw new ErrorIntegracion(409, "entradas_fuera_de_limite");

        ObjectNode respuesta = c.json.createObjectNode().put("operation_id", operacion.toString())
                .put("registro_id", registro.toString()).put("business_version", version);
        ArrayNode items = respuesta.putArray("items");
        long total = 0;
        for (TicketCheckin t : vigentes) {
            MediaAdjunto png = imagenes.pngDeTicket(t.getId())
                    .orElseThrow(() -> new ErrorIntegracion(409, "ticket_invalidado_o_reemplazado"));
            if (png.contenido().length > MAX_PNG) throw new ErrorIntegracion(409, "entrada_fuera_de_limite");
            String base64 = Base64.getEncoder().encodeToString(png.contenido());
            total += base64.length() + 200;
            if (total > MAX_RESPUESTA) throw new ErrorIntegracion(409, "entradas_fuera_de_limite");
            items.addObject().put("ticket_id", t.getId().toString()).put("dia_id", t.getDiaEventoId().toString())
                    .put("media_type", "image/png").put("sha256", sha256(png.contenido())).put("contenido_base64", base64);
        }
        auditoria.registrar(p.actor(), "CONVERSACION_ENTRADAS_ENTREGADAS", "OPERACION", operacion, op.tipo(), "items=" + items.size());
        return respuesta;
    }

    private boolean vigente(TicketCheckin t) {
        return !t.estaInvalidado() && t.getExpiraEn().isAfter(reloj.instant());
    }

    private static String sha256(byte[] datos) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
