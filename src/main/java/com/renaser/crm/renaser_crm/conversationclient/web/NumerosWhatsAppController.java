package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.conversationclient.ArchivosDelAsistente;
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
import java.io.IOException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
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
    private static final List<String> EDITABLES = List.of("nombre", "numeroVisible", "proposito", "bienvenida", "guia", "estado",
            "asistenteNombre", "asistenteTono", "agenteIa", "agenteEsperaS", "agenteTopeDia", "agenteInstrucciones",
            "primeraEsperaS", "cierre", "palabrasActivacion", "pausaCelularMin", "esperaHumanoS", "esperaSeguimientoS");
    /** Los ajustes del agente (spec 041): cambiarlos pide el permiso {@code agente:encender}, salvo apagarlo. */
    private static final List<String> DEL_AGENTE = List.of("agenteIa", "agenteEsperaS", "agenteTopeDia", "agenteInstrucciones");
    private static final int AGENTE_COMPLEMENTO_MAXIMO = 3000;
    /** Incidente I-008: espera antes de la primera respuesta de un chat (segundos) y largo del mensaje de cierre. */
    private static final int PRIMERA_ESPERA_MAXIMA_S = 600;
    private static final int CIERRE_MAXIMO = 300;
    /** Un número que solo habla de eventos: hasta 50 palabras de activación, de 2 a 60 caracteres cada una. */
    private static final int PALABRAS_MAXIMAS = 50;
    /** Los propósitos de un número (spec 038). {@code MARCA} es el nombre viejo de {@code VENTAS}. */
    private static final List<String> PROPOSITOS = List.of("VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE");
    private static final int ASISTENTE_NOMBRE_MAXIMO = 40;
    private static final int ASISTENTE_TONO_MAXIMO = 60;

    private final NumerosConversacion numeros;
    private final ArchivosDelAsistente archivos;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Environment entorno;
    private final String appId;
    private final String configId;
    private final String graphVersion;

    public NumerosWhatsAppController(NumerosConversacion numeros, ArchivosDelAsistente archivos,
                                     AuditoriaService auditoria, ObjectMapper json, Environment entorno,
                                     @Value("${renaser.meta.registro.app-id:}") String appId,
                                     @Value("${renaser.meta.registro.config-id:}") String configId,
                                     @Value("${renaser.meta.graph-version:v23.0}") String graphVersion) {
        this.numeros = numeros;
        this.archivos = archivos;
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
                cambio.set(snake(campo), cuerpo.get(campo));
                campos.add(campo);
            }
        }
        if (campos.isEmpty()) {
            return rechazo(422, "sin_cambios", "No hay nada que cambiar.");
        }
        ResponseEntity<JsonNode> invalido = normalizar(cambio);
        if (invalido != null) return invalido;
        boolean delAgente = campos.stream().anyMatch(DEL_AGENTE::contains);
        if (delAgente && !puedeEncender(cuerpo)) {
            return rechazo(403, "sin_permiso", "No tienes el permiso para encender el agente ni cambiar sus ajustes.");
        }
        Respuesta r = numeros.cambiar(id, revision, cambio);
        if (!r.ok()) return error(r);
        ObjectNode n = numero(r.cuerpo());
        if (delAgente) {
            // Quién y cuándo lo tocó (la auditoría pone la hora); sin el texto del complemento.
            String accion = !cuerpo.has("agenteIa") ? Acciones.AGENTE_NUMERO_AJUSTADO
                    : cuerpo.path("agenteIa").asBoolean(false) ? Acciones.AGENTE_NUMERO_ENCENDIDO : Acciones.AGENTE_NUMERO_APAGADO;
            auditoria.registrar(ACTOR, accion, "NUMERO_WHATSAPP", id, null, "{\"cuenta_id\":\"" + id + "\",\"campos\":[\""
                    + String.join("\",\"", campos.stream().filter(DEL_AGENTE::contains).toList()) + "\"]}");
        }
        auditoria.registrar(ACTOR, Acciones.NUMERO_WHATSAPP_ACTUALIZADO, "NUMERO_WHATSAPP", id, null,
                "{\"cuenta_id\":\"" + id + "\",\"campos\":[\"" + String.join("\",\"", campos) + "\"],\"estado\":\""
                        + n.path("estado").asString("") + "\"}");
        return sinCache(200, n);
    }

    /**
     * Lo que se puede decidir sin el bot (spec 038): el propósito es uno de los cuatro ({@code MARCA} se manda como
     * {@code VENTAS}), y el nombre y el tono del asistente tienen su largo. Un texto en blanco los quita ({@code null}).
     * La guía obligatoria la decide el bot ({@code proposito_sin_guia}): conoce la guía que ya tiene el número.
     */
    private ResponseEntity<JsonNode> normalizar(ObjectNode cambio) {
        if (cambio.has("proposito")) {
            String p = cambio.path("proposito").asString("").strip().toUpperCase(java.util.Locale.ROOT);
            if ("MARCA".equals(p)) p = "VENTAS";
            if (!PROPOSITOS.contains(p)) {
                return rechazo(422, "proposito_invalido", "El propósito es Ventas, Eventos, Seguimiento o Soporte.");
            }
            cambio.put("proposito", p);
        }
        for (Object[] f : new Object[][] {{"asistente_nombre", ASISTENTE_NOMBRE_MAXIMO, "El nombre del asistente"},
                {"asistente_tono", ASISTENTE_TONO_MAXIMO, "El tono del asistente"}}) {
            String campo = (String) f[0];
            if (!cambio.has(campo)) continue;
            JsonNode v = cambio.get(campo);
            if (v.isNull()) continue;
            String texto = v.isString() ? v.asString().strip() : null;
            if (texto == null) return rechazo(422, "asistente_invalido", f[2] + " debe ser un texto.");
            if (texto.isEmpty()) {
                cambio.putNull(campo);
            } else if (texto.codePointCount(0, texto.length()) > (int) f[1]) {
                return rechazo(422, "asistente_invalido", f[2] + " puede tener hasta " + f[1] + " caracteres.");
            } else {
                cambio.put(campo, texto);
            }
        }
        ResponseEntity<JsonNode> primera = primeraRespuesta(cambio);
        return primera != null ? primera : agente(cambio);
    }

    /** Incidente I-008: la espera de la primera respuesta va de 0 a 600 s; el cierre, hasta 300 caracteres (en blanco lo quita). */
    private ResponseEntity<JsonNode> primeraRespuesta(ObjectNode cambio) {
        if (cambio.has("primera_espera_s")) {
            JsonNode v = cambio.get("primera_espera_s");
            if (!v.isIntegralNumber() || v.asInt() < 0 || v.asInt() > PRIMERA_ESPERA_MAXIMA_S) {
                return rechazo(422, "primera_respuesta_invalida", "La espera de la primera respuesta va de 0 a " + PRIMERA_ESPERA_MAXIMA_S + " segundos.");
            }
        }
        if (cambio.has("cierre") && !cambio.get("cierre").isNull()) {
            JsonNode v = cambio.get("cierre");
            String texto = v.isString() ? v.asString().strip() : null;
            if (texto == null || texto.codePointCount(0, texto.length()) > CIERRE_MAXIMO) {
                return rechazo(422, "primera_respuesta_invalida", "El mensaje de cierre tiene hasta " + CIERRE_MAXIMO + " caracteres.");
            }
            if (texto.isEmpty()) cambio.putNull("cierre"); else cambio.put("cierre", texto);
        }
        for (Object[] f : new Object[][] {{"espera_humano_s", 7200, "La espera para que conteste una persona"},
                {"espera_seguimiento_s", 3600, "La espera cuando el bot ya conversa"}}) {
            String campo = (String) f[0];
            if (!cambio.has(campo)) continue;
            JsonNode v = cambio.get(campo);
            if (!v.isIntegralNumber() || v.asInt() < 0 || v.asInt() > (int) f[1]) {
                return rechazo(422, "respaldo_invalido", f[2] + " va de 0 a " + f[1] + " segundos.");
            }
        }
        if (cambio.has("pausa_celular_min") && !cambio.get("pausa_celular_min").isNull()) {
            JsonNode v = cambio.get("pausa_celular_min");
            if (!v.isIntegralNumber() || v.asInt() < 1 || v.asInt() > 10080) {
                return rechazo(422, "pausa_invalida", "La pausa cuando contestan desde el celular va de 1 a 10080 minutos (o vacía: 12 horas).");
            }
        }
        if (cambio.has("palabras_activacion")) {
            JsonNode v = cambio.get("palabras_activacion");
            if (v.isNull()) {
                cambio.putArray("palabras_activacion");
            } else {
                if (!v.isArray() || v.size() > PALABRAS_MAXIMAS) {
                    return rechazo(422, "palabras_invalidas", "Las palabras de activación son una lista de hasta " + PALABRAS_MAXIMAS + ".");
                }
                ArrayNode limpias = json.createArrayNode();
                for (JsonNode p : v) {
                    String texto = p.isString() ? p.asString().strip() : null;
                    if (texto == null || texto.codePointCount(0, texto.length()) < 2 || texto.codePointCount(0, texto.length()) > 60) {
                        return rechazo(422, "palabras_invalidas", "Cada palabra de activación tiene de 2 a 60 caracteres.");
                    }
                    limpias.add(texto);
                }
                cambio.set("palabras_activacion", limpias);
            }
        }
        return null;
    }

    /** Los ajustes del agente (spec 041): encendido sí o no, espera de 3 a 15 s, tope de 1 a 100 y complemento de hasta 3000 caracteres. */
    private ResponseEntity<JsonNode> agente(ObjectNode cambio) {
        if (cambio.has("agente_ia") && !cambio.path("agente_ia").isBoolean()) {
            return rechazo(422, "agente_invalido", "El interruptor del agente es sí o no.");
        }
        for (Object[] f : new Object[][] {{"agente_espera_s", 3, 15, "La espera"}, {"agente_tope_dia", 1, 100, "El tope de respuestas por día"}}) {
            String campo = (String) f[0];
            if (!cambio.has(campo)) continue;
            JsonNode v = cambio.get(campo);
            if (!v.isIntegralNumber() || v.asInt() < (int) f[1] || v.asInt() > (int) f[2]) {
                return rechazo(422, "agente_invalido", f[3] + " va de " + f[1] + " a " + f[2] + ".");
            }
        }
        if (cambio.has("agente_instrucciones") && !cambio.get("agente_instrucciones").isNull()) {
            JsonNode v = cambio.get("agente_instrucciones");
            String texto = v.isString() ? v.asString().strip() : null;
            if (texto == null || texto.codePointCount(0, texto.length()) > AGENTE_COMPLEMENTO_MAXIMO) {
                return rechazo(422, "agente_invalido", "El complemento de instrucciones tiene hasta " + AGENTE_COMPLEMENTO_MAXIMO + " caracteres.");
            }
            if (texto.isEmpty()) cambio.putNull("agente_instrucciones"); else cambio.put("agente_instrucciones", texto);
        }
        return null;
    }

    /**
     * El permiso {@code agente:encender}. La consola entra con un solo usuario de Caddy, así que el permiso es un interruptor del servidor
     * ({@code renaser.agente.encender-permitido}, apagado por defecto: hay que activarlo a propósito en el servidor con RENASER_AGENTE_ENCENDER_PERMITIDO=true). Apagar el agente nunca lo necesita.
     */
    private boolean puedeEncender(JsonNode cuerpo) {
        boolean soloApaga = cuerpo.has("agenteIa") && !cuerpo.path("agenteIa").asBoolean(true) && DEL_AGENTE.stream()
                .filter(cuerpo::has).allMatch("agenteIa"::equals);
        return soloApaga || entorno.getProperty("renaser.agente.encender-permitido", Boolean.class, false);
    }

    private static String snake(String campo) {
        return switch (campo) {
            case "numeroVisible" -> "numero_visible";
            case "asistenteNombre" -> "asistente_nombre";
            case "asistenteTono" -> "asistente_tono";
            case "agenteIa" -> "agente_ia";
            case "agenteEsperaS" -> "agente_espera_s";
            case "agenteTopeDia" -> "agente_tope_dia";
            case "agenteInstrucciones" -> "agente_instrucciones";
            case "primeraEsperaS" -> "primera_espera_s";
            case "palabrasActivacion" -> "palabras_activacion";
            case "pausaCelularMin" -> "pausa_celular_min";
            case "esperaHumanoS" -> "espera_humano_s";
            case "esperaSeguimientoS" -> "espera_seguimiento_s";
            default -> campo;
        };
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

    // ------------------------------------------------------------------ foto y notas de voz del asistente (spec 038)

    @PostMapping("/{id}/asistente/foto")
    public ResponseEntity<JsonNode> subirFoto(@PathVariable UUID id, @RequestParam("archivo") MultipartFile archivo)
            throws IOException {
        return resultado(id, "asistenteFoto",
                archivos.subirFoto(id, archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes()));
    }

    @GetMapping("/{id}/asistente/foto")
    public ResponseEntity<byte[]> foto(@PathVariable UUID id) {
        return archivo(archivos.foto(id));
    }

    @DeleteMapping("/{id}/asistente/foto")
    public ResponseEntity<JsonNode> quitarFoto(@PathVariable UUID id) {
        return sinContenido(id, "asistenteFoto", archivos.quitarFoto(id));
    }

    @PostMapping("/{id}/asistente/notas-de-voz")
    public ResponseEntity<JsonNode> subirNota(@PathVariable UUID id, @RequestParam("archivo") MultipartFile archivo,
                                              @RequestParam(value = "etiqueta", required = false) String etiqueta)
            throws IOException {
        return resultado(id, "asistenteNotasVoz", archivos.subirNota(id, etiqueta, archivo.getOriginalFilename(),
                archivo.getContentType(), archivo.getBytes()));
    }

    @GetMapping("/{id}/asistente/notas-de-voz/{notaId}")
    public ResponseEntity<byte[]> nota(@PathVariable UUID id, @PathVariable String notaId) {
        return archivo(archivos.nota(id, notaId));
    }

    @DeleteMapping("/{id}/asistente/notas-de-voz/{notaId}")
    public ResponseEntity<JsonNode> quitarNota(@PathVariable UUID id, @PathVariable String notaId) {
        return sinContenido(id, "asistenteNotasVoz", archivos.quitarNota(id, notaId));
    }

    /** El número como quedó, y la auditoría dice qué cambió sin nombres ni contenido de los archivos. */
    private ResponseEntity<JsonNode> resultado(UUID id, String campo, Respuesta r) {
        if (!r.ok()) return error(r);
        auditarArchivo(id, campo, r);
        return sinCache(200, numero(r.cuerpo()));
    }

    private ResponseEntity<JsonNode> sinContenido(UUID id, String campo, Respuesta r) {
        if (!r.ok()) return error(r);
        auditarArchivo(id, campo, r);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private void auditarArchivo(UUID id, String campo, Respuesta r) {
        auditoria.registrar(ACTOR, Acciones.NUMERO_WHATSAPP_ACTUALIZADO, "NUMERO_WHATSAPP", id, null,
                "{\"cuenta_id\":\"" + id + "\",\"campos\":[\"" + campo + "\"],\"estado\":\""
                        + r.cuerpo().path("estado").asString("") + "\"}");
    }

    /** El archivo con su tipo. Solo lo ve quien tiene la clave del panel; {@code nosniff} para que nada se interprete. */
    private static ResponseEntity<byte[]> archivo(ArchivosDelAsistente.Archivo a) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(a.mime())).header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore()).body(a.contenido());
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
        String proposito = b.path("proposito").asString("EVENTOS");
        n.put("proposito", "MARCA".equals(proposito) ? "VENTAS" : proposito);
        asistente(b, n);
        agenteDelNumero(b, n);
        // La consola deshabilita el interruptor si el servidor no permite encender (renaser.agente.encender-permitido).
        n.put("agentePuedeEncender", entorno.getProperty("renaser.agente.encender-permitido", Boolean.class, false));
        n.put("estado", b.path("estado").asString(""));
        n.put("principal", b.path("principal").asBoolean(false));
        n.put("coexistencia", b.path("coexistencia").asBoolean(false));
        n.put("revision", b.path("revision").asLong(0));
        return n;
    }

    /**
     * Lo del asistente (spec 038). Los archivos salen sin su clave del almacén: la consola los pide por las rutas del
     * número, detrás de la clave del panel.
     */
    private void asistente(JsonNode b, ObjectNode n) {
        for (String[] par : new String[][] {{"asistente_nombre", "asistenteNombre"}, {"asistente_tono", "asistenteTono"}}) {
            if (b.path(par[0]).isString()) n.put(par[1], b.path(par[0]).asString()); else n.putNull(par[1]);
        }
        JsonNode foto = b.path("asistente_foto");
        if (foto.isObject()) n.set("asistenteFoto", archivo(foto, false)); else n.putNull("asistenteFoto");
        ArrayNode notas = n.putArray("asistenteNotasVoz");
        for (JsonNode nota : b.path("asistente_notas_voz")) notas.add(archivo(nota, true));
    }

    /** Lo del agente (spec 041), solo si el bot lo trae: un bot sin agente no suma nada a la respuesta. */
    private void agenteDelNumero(JsonNode b, ObjectNode n) {
        if (b.path("agente_ia").isBoolean()) n.put("agenteIa", b.path("agente_ia").asBoolean());
        if (b.path("agente_espera_s").isIntegralNumber()) n.put("agenteEsperaS", b.path("agente_espera_s").asInt());
        if (b.path("agente_tope_dia").isIntegralNumber()) n.put("agenteTopeDia", b.path("agente_tope_dia").asInt());
        if (b.path("primera_espera_s").isIntegralNumber()) n.put("primeraEsperaS", b.path("primera_espera_s").asInt());
        if (b.has("cierre")) {
            if (b.path("cierre").isString()) n.put("cierre", b.path("cierre").asString()); else n.putNull("cierre");
        }
        if (b.path("espera_humano_s").isIntegralNumber()) n.put("esperaHumanoS", b.path("espera_humano_s").asInt());
        if (b.path("espera_seguimiento_s").isIntegralNumber()) n.put("esperaSeguimientoS", b.path("espera_seguimiento_s").asInt());
        if (b.has("pausa_celular_min")) {
            if (b.path("pausa_celular_min").isIntegralNumber()) n.put("pausaCelularMin", b.path("pausa_celular_min").asInt());
            else n.putNull("pausaCelularMin");
        }
        if (b.path("palabras_activacion").isArray()) {
            ArrayNode palabras = n.putArray("palabrasActivacion");
            b.path("palabras_activacion").forEach(p -> { if (p.isString()) palabras.add(p.asString()); });
        }
        if (b.has("agente_instrucciones")) {
            if (b.path("agente_instrucciones").isString()) n.put("agenteInstrucciones", b.path("agente_instrucciones").asString());
            else n.putNull("agenteInstrucciones");
        }
        // APAGADO, ENCENDIDO, SIN_INSTRUCCIONES o RESPALDO; un bot que lo manda como objeto solo deja pasar sus valores simples.
        if (b.path("agente_estado").isString()) n.put("agenteEstado", b.path("agente_estado").asString());
        else if (b.path("agente_estado").isObject()) n.set("agenteEstado", escalares(b.path("agente_estado")));
        if (b.path("agente_motivo_respaldo").isString()) n.put("agenteMotivoRespaldo", b.path("agente_motivo_respaldo").asString());
        if (b.path("agente_ultima_respuesta").isObject()) n.set("agenteUltimaRespuesta", escalares(b.path("agente_ultima_respuesta")));
    }

    /** Solo los valores simples del objeto (texto, número, sí o no): nada anidado ni con pinta de secreto pasa a la consola. */
    private ObjectNode escalares(JsonNode o) {
        ObjectNode r = json.createObjectNode();
        o.properties().forEach(e -> {
            String clave = e.getKey().toLowerCase(java.util.Locale.ROOT);
            if (clave.contains("token") || clave.contains("clave") || clave.contains("secret") || clave.contains("key")) return;
            JsonNode v = e.getValue();
            if (v.isString() || v.isNumber() || v.isBoolean() || v.isNull()) r.set(e.getKey(), v);
        });
        return r;
    }

    private ObjectNode archivo(JsonNode a, boolean conId) {
        ObjectNode r = json.createObjectNode();
        if (conId) {
            r.put("id", a.path("id").asString(""));
            if (a.path("etiqueta").isString()) r.put("etiqueta", a.path("etiqueta").asString()); else r.putNull("etiqueta");
        }
        r.put("nombre", a.path("nombre").asString(""));
        r.put("mime", a.path("mime").asString(""));
        r.put("bytes", a.path("bytes").asLong(0));
        return r;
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
