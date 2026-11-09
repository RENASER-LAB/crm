package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Los números de WhatsApp del bot, para Ajustes y para las casillas del evento (spec 025,
 * {@code contracts/crm-numeros.yaml}). La consola habla solo con el CRM y el CRM con el bot ({@code /v1/numeros*}) con la
 * credencial de la consola, como la Bandeja.
 *
 * <p>Los números y sus tokens son del bot. <b>El token nunca pasa por aquí</b>: la respuesta del bot se vuelve a armar
 * campo por campo (lo que no está en el contrato no sale), el {@code code} del registro integrado solo viaja hacia el bot
 * y ni él ni nada parecido llega al log ni a la auditoría.
 *
 * <p>Como el resto de {@code /api/admin*}: detrás de la clave del panel en Caddy y apagado sin
 * {@code RENASER_GESTION_EVENTOS}. Errores del bot: sus 409, 422 y 404 pasan con su {@code code}; si no contesta,
 * {@code 503 bot_no_disponible}; si no acepta la credencial del CRM, {@code 502 bandeja_credencial} (nunca 401: la consola
 * cerraría la sesión del panel).
 */
@RestController
@RequestMapping("/api/admin/numeros-whatsapp")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class NumerosWhatsAppController {

    private static final Logger log = LoggerFactory.getLogger(NumerosWhatsAppController.class);
    private static final String ACTOR = "consola";
    /** Lo único que se puede editar de un número; lo demás lo fija el sistema. */
    private static final List<String> EDITABLES = List.of("nombre", "numeroVisible", "proposito", "bienvenida", "guia", "estado");

    private final NumerosConversacion numeros;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Environment entorno;
    private final String appId;
    private final String configId;
    private final String graphVersion;

    public NumerosWhatsAppController(NumerosConversacion numeros, AuditoriaService auditoria, ObjectMapper json,
                                     Environment entorno,
                                     @Value("${renaser.meta.registro.app-id:}") String appId,
                                     @Value("${renaser.meta.registro.config-id:}") String configId,
                                     @Value("${renaser.meta.graph-version:v23.0}") String graphVersion) {
        this.numeros = numeros;
        this.auditoria = auditoria;
        this.json = json;
        this.entorno = entorno;
        this.appId = appId == null ? "" : appId.strip();
        this.configId = configId == null ? "" : configId.strip();
        this.graphVersion = graphVersion == null || graphVersion.isBlank() ? "v23.0" : graphVersion.strip();
    }

    /** La lista de números, para Ajustes y para las casillas del evento. */
    @GetMapping
    public ResponseEntity<JsonNode> listar() {
        Respuesta r = numeros.listar();
        if (!r.ok()) return error(r);
        ArrayNode salida = json.createArrayNode();
        r.cuerpo().path("items").forEach(n -> salida.add(numero(n)));
        return sinCache(200, salida);
    }

    /**
     * Lo que la consola necesita para abrir la ventana de Meta: sin secretos. {@code habilitado=false} si falta el
     * identificador de la app o el de la configuración del registro integrado; en {@code dev}, {@code falso=true} y la
     * consola no carga el SDK de Facebook.
     */
    @GetMapping("/registro-integrado")
    public ResponseEntity<JsonNode> registroIntegrado() {
        boolean falso = entorno.matchesProfiles("dev");
        ObjectNode r = json.createObjectNode();
        r.put("habilitado", falso || (!appId.isEmpty() && !configId.isEmpty()));
        if (!appId.isEmpty()) r.put("appId", appId);
        if (!configId.isEmpty()) r.put("configId", configId);
        r.put("graphVersion", graphVersion);
        if (falso) r.put("falso", true);
        return sinCache(200, r);
    }

    /** Pasa el {@code code} del registro integrado al bot, que lo cambia por el token y da de alta el número. */
    @PostMapping("/conectar")
    public ResponseEntity<JsonNode> conectar(@RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                             @RequestBody JsonNode cuerpo) {
        if (clave == null || clave.isBlank()) {
            return rechazo(400, "clave_requerida", "Falta la cabecera Idempotency-Key.");
        }
        if (!cuerpo.path("code").isString() || cuerpo.path("code").asString().isBlank()
                || !cuerpo.path("wabaId").isString() || cuerpo.path("wabaId").asString().isBlank()) {
            return rechazo(422, "code_invalido", "Faltan los datos de la ventana de Meta. Vuelve a abrirla.");
        }
        ObjectNode alBot = json.createObjectNode();
        alBot.put("code", cuerpo.path("code").asString());
        alBot.put("waba_id", cuerpo.path("wabaId").asString());
        if (cuerpo.path("phoneNumberId").isString() && !cuerpo.path("phoneNumberId").asString().isBlank()) {
            alBot.put("phone_number_id", cuerpo.path("phoneNumberId").asString());
        }
        Respuesta r = numeros.conectar(alBot, clave);
        if (!r.ok()) return error(r);
        ObjectNode n = numero(r.cuerpo());
        auditoria.registrar(ACTOR, Acciones.NUMERO_WHATSAPP_CONECTADO, "NUMERO_WHATSAPP", idDe(n), null,
                "{\"cuenta_id\":\"" + n.path("id").asString("") + "\",\"numero_visible\":"
                        + (n.path("numeroVisible").isString() ? "\"" + n.path("numeroVisible").asString() + "\"" : "null") + "}");
        return sinCache(201, n);
    }

    /** Edita nombre, número visible, propósito, bienvenida, guía o pausa y reanuda. Lleva la revisión que se estaba viendo. */
    @PatchMapping("/{id}")
    public ResponseEntity<JsonNode> actualizar(@PathVariable UUID id,
                                               @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                               @RequestBody JsonNode cuerpo) {
        long revision;
        try {
            revision = Long.parseLong(ifMatch == null ? "" : ifMatch.strip().replace("\"", ""));
        } catch (NumberFormatException e) {
            return rechazo(400, "if_match_invalido", "Falta la revisión que se estaba viendo (If-Match).");
        }
        ObjectNode cambio = json.createObjectNode();
        List<String> campos = new ArrayList<>();
        for (String campo : EDITABLES) {
            if (cuerpo.has(campo)) {
                cambio.set("numeroVisible".equals(campo) ? "numero_visible" : campo, cuerpo.get(campo));
                campos.add(campo);
            }
        }
        if (campos.isEmpty()) {
            return rechazo(422, "sin_cambios", "No hay nada que cambiar.");
        }
        Respuesta r = numeros.cambiar(id, revision, cambio);
        if (!r.ok()) return error(r);
        ObjectNode n = numero(r.cuerpo());
        auditoria.registrar(ACTOR, Acciones.NUMERO_WHATSAPP_ACTUALIZADO, "NUMERO_WHATSAPP", id, null,
                "{\"cuenta_id\":\"" + id + "\",\"campos\":[\"" + String.join("\",\"", campos) + "\"],\"estado\":\""
                        + n.path("estado").asString("") + "\"}");
        return sinCache(200, n);
    }

    /** Revisa en Meta, solo leyendo, si el número está bien conectado: cada punto en verde o rojo con el paso que falta. */
    @PostMapping("/{id}/comprobar")
    public ResponseEntity<JsonNode> comprobar(@PathVariable UUID id) {
        Respuesta r = numeros.comprobar(id);
        if (!r.ok()) return error(r);
        ObjectNode salida = json.createObjectNode().put("listo", r.cuerpo().path("listo").asBoolean(false));
        ArrayNode puntos = salida.putArray("puntos");
        for (JsonNode p : r.cuerpo().path("puntos")) {
            puntos.addObject().put("clave", p.path("clave").asString("")).put("ok", p.path("ok").asBoolean(false))
                    .put("detalle", p.path("detalle").asString(""));
        }
        return sinCache(200, salida);
    }

    // ------------------------------------------------------------------ errores

    @ExceptionHandler(NoDisponible.class)
    public ResponseEntity<JsonNode> noDisponible(NoDisponible e) {
        log.info("Números de WhatsApp: el bot no está disponible ({})", e.getMessage());
        return rechazo(503, "bot_no_disponible",
                "Sin conexión con el bot. Los números siguen como estaban; vuelve a intentarlo en un momento.");
    }

    @ExceptionHandler(CredencialRechazada.class)
    public ResponseEntity<JsonNode> credencial(CredencialRechazada e) {
        log.warn("Números de WhatsApp: el bot rechazó la credencial del CRM ({} {})", e.status, e.codigo);
        return rechazo(502, "bandeja_credencial",
                "El bot no acepta la credencial de la consola. Avisa a quien administra el servidor.");
    }

    // ------------------------------------------------------------------ apoyo

    /** Un número del bot en la forma del contrato (camelCase). Solo salen los campos del contrato: nunca un token. */
    private ObjectNode numero(JsonNode b) {
        ObjectNode n = json.createObjectNode();
        n.put("id", b.path("id").asString(""));
        for (String[] par : new String[][] {{"nombre", "nombre"}, {"numero_visible", "numeroVisible"},
                {"bienvenida", "bienvenida"}, {"guia", "guia"}, {"ultimo_aviso", "ultimoAviso"}}) {
            if (b.path(par[0]).isString()) n.put(par[1], b.path(par[0]).asString()); else n.putNull(par[1]);
        }
        n.put("proposito", b.path("proposito").asString("EVENTOS"));
        n.put("estado", b.path("estado").asString(""));
        n.put("principal", b.path("principal").asBoolean(false));
        n.put("coexistencia", b.path("coexistencia").asBoolean(false));
        n.put("revision", b.path("revision").asLong(0));
        return n;
    }

    private static UUID idDe(ObjectNode n) {
        try {
            return UUID.fromString(n.path("id").asString(""));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Un error de dominio del bot con su código. Los que no son de dominio (403) salen como credencial rechazada. */
    private ResponseEntity<JsonNode> error(Respuesta r) {
        String codigo = r.codigo() != null ? r.codigo() : "numeros_error";
        String mensaje = r.cuerpo() != null && r.cuerpo().path("message").isString()
                ? r.cuerpo().path("message").asString() : "El bot rechazó la acción.";
        return rechazo(r.status(), codigo, mensaje);
    }

    private ResponseEntity<JsonNode> rechazo(int status, String codigo, String mensaje) {
        return sinCache(status, json.createObjectNode().put("code", codigo).put("message", mensaje));
    }

    private static ResponseEntity<JsonNode> sinCache(int status, JsonNode cuerpo) {
        return ResponseEntity.status(HttpStatus.valueOf(status)).cacheControl(CacheControl.noStore()).body(cuerpo);
    }
}
