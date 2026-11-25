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

    public record Mensaje(String id, String numero, String direccion, String tipo, String texto, String plantilla, Instant occurredAt) {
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
        JsonNode siguiente = r.cuerpo().path("next_cursor");
        return new Pagina(items, siguiente.isString() ? siguiente.asString() : null);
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
