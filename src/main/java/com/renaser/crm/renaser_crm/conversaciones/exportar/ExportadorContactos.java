package com.renaser.crm.renaser_crm.conversaciones.exportar;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Arma la lista de quienes le escribieron al bot (spec 024): pide al bot todas las páginas de {@code /v1/contactos},
 * si hay evento se queda con los teléfonos que el CRM relaciona con él y elige el mejor nombre. El bot manda la lista
 * (autoridad de quién escribió); el CRM, la relación con el evento y las inscripciones. No envía nada a nadie.
 */
@Service
public class ExportadorContactos {

    /** Tope de páginas (1000 filas c/u): corta un cursor que no avanza. */
    private static final int MAX_PAGINAS = 500;

    private final BandejaConversacion bot;
    private final ContactosDelEvento relacion;
    private final AuditoriaService auditoria;

    public ExportadorContactos(BandejaConversacion bot, ContactosDelEvento relacion, AuditoriaService auditoria) {
        this.bot = bot;
        this.relacion = relacion;
        this.auditoria = auditoria;
    }

    /**
     * @param eventoId evento a filtrar, o null para todos los chats
     * @return filas en el orden del bot (la más reciente primero); vacío si nadie escribió
     * @throws NoDisponible si el bot no responde o contesta algo fuera de contrato
     */
    public List<ExcelContactos.Fila> filas(UUID eventoId) {
        return filas(eventoId, null);
    }

    /**
     * @param cuentaId un número de WhatsApp (spec 025): solo quienes le escribieron a ese número; null, a todos los números
     */
    public List<ExcelContactos.Fila> filas(UUID eventoId, UUID cuentaId) {
        ContactosDelEvento.Relacion delEvento = eventoId != null ? relacion.deEvento(eventoId) : null;
        Map<String, String> inscripciones = eventoId != null ? delEvento.nombres() : relacion.nombresRecientes();
        List<ExcelContactos.Fila> filas = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        String cursor = null;
        for (int pagina = 0; pagina < MAX_PAGINAS; pagina++) {
            Respuesta r = cuentaId == null ? bot.contactos(cursor) : bot.contactos(cursor, cuentaId);
            if (!r.ok() || !r.cuerpo().path("items").isArray()) {
                throw new NoDisponible("el bot no pudo listar los contactos (" + r.status() + ")");
            }
            for (JsonNode c : r.cuerpo().path("items")) {
                String tel = ContactosDelEvento.normalizar(c.path("telefono").asString(""));
                if (tel == null || !vistos.add(tel)) continue;
                if (delEvento != null && !delEvento.telefonos().contains(tel)) continue;
                filas.add(new ExcelContactos.Fila(tel, elegirNombre(inscripciones.get(tel),
                        texto(c.path("nombre_chat")), texto(c.path("nombre_perfil")))));
            }
            JsonNode siguiente = r.cuerpo().path("next_cursor");
            if (!siguiente.isString() || siguiente.asString().isBlank()) return filas;
            cursor = siguiente.asString();
        }
        throw new NoDisponible("el bot devolvió demasiadas páginas de contactos");
    }

    /** Inscripción, luego lo que dio en el chat, luego su nombre de perfil; si no hay ninguno, vacío. */
    static String elegirNombre(String inscripcion, String nombreChat, String nombrePerfil) {
        for (String n : new String[] {inscripcion, nombreChat, nombrePerfil}) {
            if (n != null && !n.isBlank()) return n.strip();
        }
        return "";
    }

    /** Una fila en {@code auditoria}: alcance y cantidad, nunca teléfonos ni nombres. */
    public void auditar(UUID eventoId, int filas) {
        auditar(eventoId, null, filas);
    }

    /** Con un número elegido (spec 025), el detalle dice también cuál: {@code cuenta_id}. */
    public void auditar(UUID eventoId, UUID cuentaId, int filas) {
        String alcance = eventoId != null ? "evento" : "todos";
        auditoria.registrarSiempre("CONSOLA", "EXPORTAR_CONTACTOS_BOT", eventoId != null ? "evento" : null, eventoId, null,
                "{\"alcance\":\"" + alcance + "\",\"filas\":" + filas
                        + (cuentaId == null ? "" : ",\"cuenta_id\":\"" + cuentaId + "\"") + "}");
    }

    private static String texto(JsonNode n) {
        return n.isString() ? n.asString() : null;
    }
}
