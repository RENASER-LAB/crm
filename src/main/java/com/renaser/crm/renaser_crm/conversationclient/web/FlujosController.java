package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Probar y revisar los flujos de un recorrido desde el panel (spec 039, R4): simular, ver las ejecuciones y ejecutar con
 * una persona del recorrido. El CRM solo hace de puente: lo calcula y lo ejecuta el bot ({@code /v1/recorridos/.../flujos}),
 * con la credencial de la consola, que nunca sale de aquí. La respuesta del bot se vuelve a armar campo por campo en
 * {@code camelCase}: lo que no está en el contrato no pasa, y el teléfono llega enmascarado.
 *
 * <p>Errores del bot: sus 404, 409 ({@code flujo_apagado}) y 422 pasan con su {@code code}; si no contesta, {@code 503
 * bot_no_disponible}; si no acepta la credencial, {@code 502 bandeja_credencial} (nunca 401: la consola cerraría la sesión).
 */
@RestController
@RequestMapping("/api/admin/campanas/{campanaId}/recorrido")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class FlujosController {

    private static final Logger log = LoggerFactory.getLogger(FlujosController.class);
    private static final String ACTOR = "consola";

    private final BandejaConversacion bot;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;

    public FlujosController(BandejaConversacion bot, AuditoriaService auditoria, ObjectMapper json) {
        this.bot = bot;
        this.auditoria = auditoria;
        this.json = json;
    }

    /** {@code POST} sin cuerpo: simula el flujo guardado y publicado, con las dos ramas de cada condición. No envía ni escribe. */
    @PostMapping("/flujos/{flujoId}/simulacion")
    public ResponseEntity<JsonNode> simular(@PathVariable UUID campanaId, @PathVariable String flujoId) {
        Respuesta r = bot.simularFlujo(campanaId, flujoId);
        if (!r.ok()) return deDominio(r);
        ObjectNode salida = json.createObjectNode();
        salida.put("flujo", r.cuerpo().path("flujo").asString(""));
        salida.put("nombre", r.cuerpo().path("nombre").asString(""));
        salida.put("activo", r.cuerpo().path("activo").asBoolean(false));
        ArrayNode pasos = salida.putArray("pasos");
        for (JsonNode p : r.cuerpo().path("pasos")) {
            ObjectNode o = pasos.addObject();
            o.put("paso", p.path("paso").asInt());
            o.put("tipo", p.path("tipo").asString(""));
            texto(o, "rama", p.path("rama"));
            o.put("enMinutos", p.path("en_minutos").asInt());
            o.put("descripcion", p.path("descripcion").asString(""));
            texto(o, "resumen", p.path("resumen"));
            o.put("estado", p.path("estado").asString(""));
            texto(o, "motivo", p.path("motivo"));
        }
        return sinCache(200, salida);
    }

    /** Los pasos del flujo por persona, con su estado y su motivo; el teléfono va enmascarado. */
    @GetMapping("/flujos/{flujoId}/ejecuciones")
    public ResponseEntity<JsonNode> ejecuciones(@PathVariable UUID campanaId, @PathVariable String flujoId,
                                                @RequestParam(defaultValue = "1") int pagina) {
        Respuesta r = bot.ejecucionesDeFlujo(campanaId, flujoId, Math.max(1, pagina));
        if (!r.ok()) return deDominio(r);
        ObjectNode salida = json.createObjectNode();
        ArrayNode items = salida.putArray("items");
        for (JsonNode e : r.cuerpo().path("items")) {
            ObjectNode o = items.addObject();
            o.put("recorridoId", e.path("recorrido_id").asString(""));
            o.put("persona", e.path("persona").asString(""));
            o.put("paso", e.path("paso").asInt());
            o.put("descripcion", e.path("descripcion").asString(""));
            o.put("estado", e.path("estado").asString(""));
            texto(o, "motivo", e.path("motivo"));
            o.put("hora", e.path("hora").asString(""));
            o.put("prueba", e.path("prueba").asBoolean(false));
        }
        if (r.cuerpo().path("siguiente").isNumber()) salida.put("siguiente", r.cuerpo().path("siguiente").asInt());
        else salida.putNull("siguiente");
        return sinCache(200, salida);
    }

    public record EjecutarPedido(UUID recorridoId) {
    }

    /** «Ejecutar con una persona»: 409 {@code flujo_apagado} si no está activo en la versión vigente. Deja auditoría. */
    @PostMapping("/flujos/{flujoId}/ejecuciones")
    public ResponseEntity<JsonNode> ejecutar(@PathVariable UUID campanaId, @PathVariable String flujoId,
                                             @RequestHeader("Idempotency-Key") String clave,
                                             @RequestBody EjecutarPedido cuerpo) {
        if (cuerpo == null || cuerpo.recorridoId() == null) {
            return rechazo(422, "falta_persona", "Elige a qué persona del recorrido se le ejecuta.");
        }
        Respuesta r = bot.ejecutarFlujo(campanaId, flujoId, cuerpo.recorridoId(), clave);
        if (!r.ok()) return deDominio(r);
        int filas = r.cuerpo().path("filas").asInt(0);
        // Se audita lo que el panel pidió (qué flujo y a qué recorrido), nunca el teléfono.
        auditoria.registrarConClave(ACTOR, Acciones.FLUJO_EJECUTADO, "CAMPANA", campanaId, clave, null,
                json.createObjectNode().put("flujo", flujoId).put("recorrido", cuerpo.recorridoId().toString())
                        .put("filas", filas).toString());
        return sinCache(202, json.createObjectNode().put("filas", filas));
    }

    /** A quién se le puede ejecutar un flujo de prueba: las personas con recorrido abierto, con el teléfono enmascarado. */
    @GetMapping("/personas")
    public ResponseEntity<JsonNode> personas(@PathVariable UUID campanaId) {
        Respuesta r = bot.personasDelRecorrido(campanaId);
        if (!r.ok()) return deDominio(r);
        ArrayNode salida = json.createArrayNode();
        for (JsonNode p : r.cuerpo().path("items")) {
            ObjectNode o = salida.addObject();
            o.put("recorridoId", p.path("recorrido_id").asString(""));
            texto(o, "nombre", p.path("nombre"));
            o.put("telefono", p.path("telefono_enmascarado").asString(""));
        }
        return sinCache(200, salida);
    }

    // ------------------------------------------------------------------ errores

    @ExceptionHandler(NoDisponible.class)
    public ResponseEntity<JsonNode> noDisponible(NoDisponible e) {
        log.info("Flujos del recorrido: el bot no está disponible ({})", e.getMessage());
        return rechazo(503, "bot_no_disponible", "Sin conexión con el bot. Vuelve a intentarlo en un momento.");
    }

    @ExceptionHandler(CredencialRechazada.class)
    public ResponseEntity<JsonNode> credencial(CredencialRechazada e) {
        log.warn("Flujos del recorrido: el bot rechazó la credencial del CRM ({} {})", e.status, e.codigo);
        return rechazo(502, "bandeja_credencial",
                "El bot no acepta la credencial de la consola. Avisa a quien administra el servidor.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<JsonNode> invalido(IllegalArgumentException e) {
        return rechazo(422, "flujo_invalido", e.getMessage());
    }

    /** Un error de dominio del bot con su {@code code}; el mensaje del bot solo pasa si es texto. */
    private ResponseEntity<JsonNode> deDominio(Respuesta r) {
        String codigo = r.codigo() == null ? "bot_rechazo" : r.codigo();
        JsonNode cuerpo = r.cuerpo();
        String detalle = cuerpo != null && cuerpo.path("detail").isString() ? cuerpo.path("detail").asString()
                : cuerpo != null && cuerpo.path("message").isString() ? cuerpo.path("message").asString() : "El bot no pudo hacerlo.";
        int status = r.status() >= 400 && r.status() < 500 ? r.status() : 502;
        return rechazo(status, codigo, detalle);
    }

    private static void texto(ObjectNode o, String campo, JsonNode valor) {
        if (valor.isString()) o.put(campo, valor.asString()); else o.putNull(campo);
    }

    private ResponseEntity<JsonNode> rechazo(int status, String codigo, String mensaje) {
        return sinCache(status, json.createObjectNode().put("code", codigo).put("message", mensaje));
    }

    private static ResponseEntity<JsonNode> sinCache(int status, JsonNode cuerpo) {
        return ResponseEntity.status(HttpStatus.valueOf(status)).cacheControl(CacheControl.noStore()).body(cuerpo);
    }
}
