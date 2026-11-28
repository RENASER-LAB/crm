package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * El historial único de una persona en una marca (spec 040, C8, FR-45): el bot, que es la autoridad de los mensajes, junta los de todas las
 * conversaciones de los números de la marca y los ordena por hora; el CRM solo arma las {@code cuentas} desde {@code cuenta_marca}, lo pide y rotula
 * cada mensaje con su número (nombre del número y los últimos 3 dígitos). Otra marca queda en otro bloque. {@code ContactosService} e
 * {@code IndiceContactos} no se tocan: la lista de conversaciones sigue una por número.
 */
@Component
public class HistorialDePersona {

    public static final int LIMITE = 50;

    /** {@code herramienta}, {@code estado}, {@code motivo} y {@code resumen} solo van en una acción del agente ({@code tipo} ACCION_AGENTE, spec 041). */
    public record Mensaje(String id, String numero, String direccion, String tipo, String texto, String plantilla, Instant occurredAt,
                          String herramienta, String estado, String motivo, String resumen) {
        public Mensaje(String id, String numero, String direccion, String tipo, String texto, String plantilla, Instant occurredAt) {
            this(id, numero, direccion, tipo, texto, plantilla, occurredAt, null, null, null, null);
        }
    }

    public record Pagina(List<Mensaje> items, String siguiente) {
    }

    private final BandejaConversacion bot;
    private final ConsultaDeMarcas marcas;
    private final NumerosConversacion numeros;

    public HistorialDePersona(BandejaConversacion bot, ConsultaDeMarcas marcas, NumerosConversacion numeros) {
        this.bot = bot;
        this.marcas = marcas;
        this.numeros = numeros;
    }

    public Pagina de(String telefono, UUID marcaId, String cursor) {
        marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        List<UUID> cuentas = marcas.cuentasDe(marcaId);
        if (cuentas.isEmpty()) return new Pagina(List.of(), null);
        Respuesta r;
        try {
            r = bot.historial(telefono.replaceAll("\\D", ""), cuentas, cursor, LIMITE);
        } catch (BandejaConversacion.NoDisponible | CredencialRechazada e) {
            throw new RechazoConCodigoException(503, "bot_no_disponible", "El bot no contesta: no se puede leer el historial ahora.");
        }
        if (!r.ok() || !r.cuerpo().path("items").isArray()) {
            throw new RechazoConCodigoException(503, "bot_no_disponible", "El bot no pudo darnos el historial (" + r.status() + ").");
        }
        Map<UUID, NumerosWhatsApp.Numero> porCuenta = numeros.porCuentaSiHay();
        List<Mensaje> items = new ArrayList<>();
        for (JsonNode m : r.cuerpo().path("items")) {
            UUID cuenta = UUID.fromString(m.path("account_id").asString());
            items.add(new Mensaje(m.path("message_id").asString(), rotulo(porCuenta.get(cuenta), cuenta), m.path("direction").asString(),
                    m.path("type").asString(), texto(m.path("text")), texto(m.path("template")), Instant.parse(m.path("occurred_at").asString())));
        }
        items = conAcciones(items, telefono, cuentas, porCuenta);
        JsonNode siguiente = r.cuerpo().path("next_cursor");
        return new Pagina(items, siguiente.isString() ? siguiente.asString() : null);
    }

    /**
     * Spec 041, C-08: las acciones del agente en el rango de horas de esta página, mezcladas por hora y rotuladas con su número. Si el bot no las da
     * (sin agente, caído o una ruta que aún no tiene) el historial queda tal cual: las acciones son un adorno y nunca lo rompen.
     */
    private List<Mensaje> conAcciones(List<Mensaje> items, String telefono, List<UUID> cuentas, Map<UUID, NumerosWhatsApp.Numero> porCuenta) {
        if (items.isEmpty()) return items;
        Instant desde = items.stream().map(Mensaje::occurredAt).min(Instant::compareTo).orElseThrow();
        Instant hasta = items.stream().map(Mensaje::occurredAt).max(Instant::compareTo).orElseThrow();
        Respuesta r;
        try {
            r = bot.accionesDelAgente(telefono.replaceAll("\\D", ""), cuentas, desde.toString(), hasta.toString(), LIMITE);
        } catch (RuntimeException e) {
            return items;
        }
        if (r == null || !r.ok() || !r.cuerpo().path("items").isArray() || r.cuerpo().path("items").isEmpty()) return items;
        List<Mensaje> mezcla = new ArrayList<>(items);
        for (JsonNode a : r.cuerpo().path("items")) {
            try {
                UUID cuenta = UUID.fromString(a.path("account_id").asString());
                mezcla.add(new Mensaje(a.path("accion_id").asString(a.path("id").asString()), rotulo(porCuenta.get(cuenta), cuenta), "INTERNA",
                        "ACCION_AGENTE", null, null, Instant.parse(a.path("occurred_at").asString()), texto(a.path("herramienta")),
                        texto(a.path("estado")), texto(a.path("motivo")), texto(a.path("resumen"))));
            } catch (RuntimeException e) {
                // Una acción mal formada no tumba el historial.
            }
        }
        if (mezcla.size() == items.size()) return items;
        // Mismo orden en que el bot entregó los mensajes (de la más nueva a la más vieja, o al revés): se respeta el de la página.
        boolean descendente = items.size() < 2 || !items.get(0).occurredAt().isBefore(items.get(items.size() - 1).occurredAt());
        mezcla.sort(descendente ? java.util.Comparator.comparing(Mensaje::occurredAt).reversed() : java.util.Comparator.comparing(Mensaje::occurredAt));
        return mezcla;
    }

    /** «Nombre ···123»: el nombre del número y los últimos 3 dígitos; sin número visible, solo el nombre. */
    static String rotulo(NumerosWhatsApp.Numero n, UUID cuenta) {
        if (n == null) return "Número ···" + cuenta.toString().substring(cuenta.toString().length() - 3);
        String digitos = n.numeroVisible() == null ? "" : n.numeroVisible().replaceAll("\\D", "");
        String nombre = n.nombre() == null || n.nombre().isBlank() ? "Número" : n.nombre();
        return digitos.length() < 3 ? nombre : nombre + " ···" + digitos.substring(digitos.length() - 3);
    }

    private static String texto(JsonNode n) {
        return n.isString() && !n.asString().isEmpty() ? n.asString() : null;
    }
}
