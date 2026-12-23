package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
 * La bandeja de la consola (spec 011, research R2): proxy hacia el servicio de conversación con una
 * <b>lista cerrada</b> de rutas ({@code specs/011-consola-unica-facil/contracts/bandeja-crm.yaml}); cualquier
 * otra bajo {@code /api/bandeja} es 404.
 *
 * <p>Desde la spec 012 también el calendario de contacto ({@code /calendario*}), con las mismas reglas.
 *
 * <p>El navegador nunca elige {@code account_id}, {@code operador_id} ni el responsable de un seguimiento: los
 * pone el CRM (la cuenta y el operador «consola» de {@link BandejaConversacion}). El bot es la autoridad de
 * mensajes, historial y toma (principio V): aquí no se guarda nada; solo se agrega a cada conversación el
 * contacto del CRM con ese teléfono y quién la atiende («Consola del equipo» u «Otra persona»).
 *
 * <p>Errores: si el bot rechaza la credencial del CRM, {@code 502 bandeja_credencial}; si no responde o tarda,
 * {@code 503 bandeja_no_disponible}. Nunca 401: la consola cerraría la sesión del panel. Los errores de dominio
 * (409, 422, 429, 404) pasan con su {@code code} del bot; los 403 de la conversación ({@code
 * operador_no_responsable}, {@code responsable_ajeno}) salen como 409 y {@code sin_autorizacion} como 422.
 */
@RestController
@RequestMapping("/api/bandeja")
public class BandejaController {

    private static final Logger log = LoggerFactory.getLogger(BandejaController.class);
    private static final Duration ESTADO_VIGENTE = Duration.ofSeconds(30);
    /** Lo que muestra el contador como «100+». */
    private static final int TOPE_PENDIENTES = 100;
    private static final String CONSOLA = "CONSOLA";

    private final BandejaConversacion bot;
    private final NumerosConversacion numeros;
    private final IndiceContactos indice;
    private final PlantillasEnElChat plantillasEnElChat;
    private final ArchivosDeChat archivos;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock reloj;
    private volatile Estado estado;
    /** De qué cuenta del bot es cada conversación vista (WhatsApp o una red): para responder en la cuenta correcta. */
    private final Map<UUID, UUID> cuentaDeLaConversacion = java.util.Collections.synchronizedMap(
            new LinkedHashMap<UUID, UUID>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, UUID> e) {
                    return size() > 5000;
                }
            });

    private record Estado(ObjectNode cuerpo, Instant hasta) { }

    public BandejaController(BandejaConversacion bot, NumerosConversacion numeros, IndiceContactos indice,
                             PlantillasEnElChat plantillasEnElChat, ArchivosDeChat archivos, JdbcClient jdbc, ObjectMapper json, Clock reloj) {
        this.bot = bot;
        this.numeros = numeros;
        this.indice = indice;
        this.plantillasEnElChat = plantillasEnElChat;
        this.archivos = archivos;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lecturas

    /** Cuenta, bot pausado y fase, para el lateral. Se recuerda 30 s: no hace falta preguntarlo en cada sondeo. */
    @GetMapping("/estado")
    public ResponseEntity<JsonNode> estado() {
        Estado vigente = estado;
        if (vigente != null && reloj.instant().isBefore(vigente.hasta())) return sinCache(200, vigente.cuerpo());
        Respuesta r = bot.cuentas();
        if (!r.ok()) return error(r);
        for (JsonNode c : r.cuerpo().path("items")) {
            if (bot.cuenta().toString().equals(c.path("account_id").asString())) {
                ObjectNode cuerpo = json.createObjectNode().put("disponible", true)
                        .put("botPausado", c.path("paused").asBoolean(false)).put("fase", c.path("phase").asString(""));
                estado = new Estado(cuerpo, reloj.instant().plus(ESTADO_VIGENTE));
                return sinCache(200, cuerpo);
            }
        }
        // La credencial no alcanza a la cuenta configurada: es un problema de configuración, no de la persona.
        throw new CredencialRechazada(403, "cuenta_fuera_de_la_credencial");
    }

    /** Contador del menú, la campana, el título e Inicio: las que esperan a una persona (como máximo 100). */
    @GetMapping("/pendientes")
    public ResponseEntity<JsonNode> pendientes(@RequestParam(defaultValue = "5") int muestra) {
        var etiquetas = numeros.porCuentaSiHay();
        Respuesta r = bot.conversaciones(bot.cuenta(),
                Map.of("pending", "true", "limit", String.valueOf(TOPE_PENDIENTES), "canal", "todos"));
        if (!r.ok()) return error(r);
        JsonNode items = r.cuerpo().path("items");
        List<JsonNode> primeras = new ArrayList<>();
        items.forEach(i -> { if (primeras.size() < Math.clamp(muestra, 0, 10)) primeras.add(i); });
        ObjectNode cuerpo = json.createObjectNode().put("total", items.size())
                .put("hayMas", r.cuerpo().path("next_cursor").isString());
        cuerpo.set("items", enriquecer(primeras, etiquetas));
        return sinCache(200, cuerpo);
    }

    /**
     * La lista de la pestaña «Bandeja», con «Cargar más» por cursor. {@code cuenta} acota a una sola cuenta del bot: la de
     * Instagram o Facebook elegida (con {@code red=INSTAGRAM|FACEBOOK}) o, desde la spec 025, un número de WhatsApp (sin
     * {@code red} o con {@code red=WHATSAPP}); ausente, todos los números y todas las redes. Cada conversación trae
     * {@code cuentaId} y {@code numeroVisible}: a qué número le escribieron.
     *
     * <p>Spec 052: primero las fijadas y después por último mensaje, con su vista previa y sus no leídos. {@code search}
     * con letras busca también por el nombre que el CRM tiene de la persona: el bot solo conoce el de su perfil.
     */
    @GetMapping("/conversaciones")
    public ResponseEntity<JsonNode> conversaciones(@RequestParam(required = false) String state,
            @RequestParam(required = false) Boolean pending, @RequestParam(required = false) String postulantes,
            @RequestParam(required = false) String search, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String red, @RequestParam(required = false) UUID cuenta,
            @RequestParam(required = false) Boolean noLeidas, @RequestParam(required = false) Boolean archivadas,
            @RequestParam(defaultValue = "30") int limit) {
        String canal = canalDeLaRed(red);
        if (canal == null) return rechazo(422, "red_invalida", "Esa red no existe. Usa Instagram, Facebook o WhatsApp.");
        if (cuenta != null && Set.of("todos", "whatsapp").contains(canal)) {
            // Un número de WhatsApp (spec 025): el bot comprueba que sea de la credencial.
            canal = "whatsapp";
        } else if (cuenta != null && !Set.of("instagram", "messenger").contains(canal)) {
            return rechazo(422, "cuenta_sin_red", "Elige WhatsApp, Instagram o Facebook para filtrar por cuenta.");
        }
        var filtros = new HashMap<String, String>();
        filtros.put("canal", canal);
        // El bot comprueba que la cuenta sea de la credencial y de esa red; aquí no se decide nada.
        filtros.put("cuenta_red", cuenta == null ? null : cuenta.toString());
        filtros.put("state", state);
        filtros.put("pending", pending == null ? null : pending.toString());
        filtros.put("postulantes", postulantes);
        String buscado = telefonoBuscado(search);
        filtros.put("search", buscado);
        filtros.put("telefonos", telefonosPorNombre(buscado));
        filtros.put("no_leidas", noLeidas == null ? null : noLeidas.toString());
        filtros.put("archivadas", archivadas == null ? null : archivadas.toString());
        filtros.put("cursor", cursor);
        filtros.put("limit", String.valueOf(limit));
        var etiquetas = numeros.porCuentaSiHay();
        Respuesta r = bot.conversaciones(bot.cuenta(), filtros);
        if (!r.ok()) return error(r);
        List<JsonNode> items = new ArrayList<>();
        r.cuerpo().path("items").forEach(items::add);
        ObjectNode cuerpo = json.createObjectNode();
        cuerpo.set("items", enriquecer(items, etiquetas));
        cuerpo.set("next_cursor", r.cuerpo().path("next_cursor").isString() ? r.cuerpo().get("next_cursor") : json.nullNode());
        // Cuántas hay en esta vista y cuántas en «Todas»: la consola avisa si el filtro de estado esconde chats.
        for (String total : List.of("total", "total_en_todas", "archivadas_total")) {
            if (r.cuerpo().path(total).isInt()) cuerpo.put(total, r.cuerpo().path(total).asInt());
        }
        ArrayNode globos = cuerpo.putArray("no_leidas_por_cuenta");
        for (JsonNode g : r.cuerpo().path("no_leidas_por_cuenta")) {
            globos.addObject().put("cuentaId", g.path("account_id").asString()).put("no_leidas", g.path("no_leidas").asInt())
                    .put("esperan", g.path("esperan").asInt(0));
        }
        return sinCache(200, cuerpo);
    }

    /**
     * Las cuentas de Instagram y Facebook conectadas, para el selector «Cuenta» de la Bandeja. Salen del bot (que es
     * quien sabe de qué cuenta es cada conversación); WhatsApp no tiene @cuenta y no aparece.
     */
    @GetMapping("/cuentas-de-redes")
    public ResponseEntity<JsonNode> cuentasDeRedes() {
        Respuesta r = bot.cuentas();
        if (!r.ok()) return error(r);
        List<ObjectNode> cuentas = new ArrayList<>();
        for (JsonNode c : r.cuerpo().path("items")) {
            String red = switch (c.path("proveedor").asString("")) {
                case "instagram" -> "INSTAGRAM";
                case "messenger" -> "FACEBOOK";
                default -> null;
            };
            String usuario = c.path("usuario").asString("").replaceFirst("^@", "").trim();
            if (red == null || usuario.isEmpty() || !c.path("account_id").isString()) continue;
            cuentas.add(json.createObjectNode().put("id", c.path("account_id").asString()).put("red", red)
                    .put("usuario", usuario));
        }
        cuentas.sort(java.util.Comparator.comparing((ObjectNode o) -> o.path("red").asString())
                .thenComparing(o -> o.path("usuario").asString().toLowerCase()));
        ObjectNode cuerpo = json.createObjectNode();
        ArrayNode items = cuerpo.putArray("items");
        cuentas.forEach(items::add);
        return sinCache(200, cuerpo);
    }

    /** El filtro «Red» de la Bandeja, en el servidor: sin él, todas; si no se conoce, null. */
    static String canalDeLaRed(String red) {
        if (red == null || red.isBlank()) return "todos";
        return switch (red.trim().toUpperCase()) {
            case "TODAS", "TODOS" -> "todos";
            case "WHATSAPP" -> "whatsapp";
            case "INSTAGRAM" -> "instagram";
            case "FACEBOOK", "MESSENGER" -> "messenger";
            case "TIKTOK" -> "tiktok";
            default -> null;
        };
    }

    /**
     * Historial: los más recientes; «Ver mensajes anteriores» con el cursor. El del bot, con el texto de cada plantilla (spec 049) y los datos de cada
     * archivo mandado desde aquí (spec 053).
     */
    @GetMapping("/conversaciones/{id}/mensajes")
    public ResponseEntity<JsonNode> mensajes(@PathVariable UUID id, @RequestParam(required = false) String cursor,
                                             @RequestParam(defaultValue = "50") int limit) {
        Respuesta r = bot.mensajes(id, cursor, limit);
        if (!r.ok()) return error(r);
        JsonNode pagina = plantillasEnElChat.agregar(r.cuerpo(), cuentaDeLaConversacion.get(id));
        archivos.describir(pagina.path("items"));
        return sinCache(r.status(), pagina);
    }

    /**
     * El archivo que mandó la persona (spec 048, FR-004): el bot lo descarga de Meta y el CRM lo pasa tal cual, en
     * streaming y con la credencial de la consola; copia Content-Type, Content-Length y Content-Disposition. 404, 413 y 503
     * del bot pasan con su cuerpo. Los ids deben ser UUID (400 si no).
     */
    @GetMapping("/conversaciones/{id}/mensajes/{mensajeId}/medio")
    public ResponseEntity<Resource> medio(@PathVariable String id, @PathVariable String mensajeId) {
        UUID conversacion, mensaje;
        try {
            conversacion = UUID.fromString(id);
            mensaje = UUID.fromString(mensajeId);
        } catch (IllegalArgumentException e) {
            byte[] cuerpo = json.writeValueAsBytes(json.createObjectNode().put("code", "id_invalido")
                    .put("message", "El id de la conversación y el del mensaje deben ser UUID."));
            return ResponseEntity.status(400).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                    .header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", CabecerasDeMedio.CSP)
                    .body(new ByteArrayResource(cuerpo));
        }
        BandejaConversacion.Medio m = bot.medio(conversacion, mensaje);
        // El archivo viene de afuera: el tipo del bot no se confía (ver CabecerasDeMedio) y nunca se deja que se olfatee ni ejecute.
        var seguro = CabecerasDeMedio.de(m.status() / 100 == 2, m.tipo(), m.disposicion());
        var respuesta = ResponseEntity.status(m.status()).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", CabecerasDeMedio.CSP)
                .header(HttpHeaders.CONTENT_TYPE, seguro.tipo());
        if (m.longitud() != null) respuesta.header(HttpHeaders.CONTENT_LENGTH, m.longitud());
        if (seguro.disposicion() != null) respuesta.header(HttpHeaders.CONTENT_DISPOSITION, seguro.disposicion());
        return respuesta.body(new InputStreamResource(m.cuerpo()));
    }

    /** El pase a una persona de la conversación (spec 042, R19): tal cual lo da el bot; 404 si no espera a nadie. */
    @GetMapping("/conversaciones/{id}/pase")
    public ResponseEntity<JsonNode> pase(@PathVariable UUID id) {
        return pasar(bot.pase(id));
    }

    /** El puntaje del coach de la conversación (spec 043, R24), en la forma que lee la consola; un 404 del bot (aún sin calificar) pasa tal cual. */
    @GetMapping("/conversaciones/{id}/scorecard")
    public ResponseEntity<JsonNode> scorecard(@PathVariable UUID id) {
        Respuesta r = bot.scorecard(id);
        if (!r.ok() || r.cuerpo() == null) return pasar(r);
        return sinCache(200, PuntajeParaLaConsola.de(r.cuerpo(), json));
    }

    /**
     * Plantillas aprobadas de servicio para responder con la ventana de 24 h cerrada, con el texto que leerá la persona.
     * Cada número tiene las suyas: {@code cuenta} es la del chat (su {@code cuentaId}); sin ella, la del número principal.
     */
    @GetMapping("/plantillas")
    public ResponseEntity<JsonNode> plantillas(@RequestParam(required = false) UUID cuenta) {
        UUID deCual = cuenta == null ? bot.cuenta() : cuenta;
        Respuesta r = bot.plantillas(deCual);
        return r.ok() ? sinCache(r.status(), plantillasEnElChat.conTexto(r.cuerpo(), deCual)) : error(r);
    }

    /**
     * Seguimientos de una conversación, de un contacto (el CRM lo lleva a su conversación por el teléfono) o los
     * abiertos de todo el equipo. Con {@code contacto}, la página trae además {@code conversation_id}: la
     * conversación encontrada (o null), para programar uno nuevo desde la ficha.
     */
    @GetMapping("/seguimientos")
    public ResponseEntity<JsonNode> seguimientos(@RequestParam(required = false) UUID conversacion,
            @RequestParam(required = false) UUID contacto, @RequestParam(defaultValue = "true") boolean abiertos,
            @RequestParam(required = false) String cursor) {
        UUID deLaConversacion = conversacion;
        if (deLaConversacion == null && contacto != null) {
            Optional<UUID> encontrada = conversacionDelContacto(contacto);
            if (encontrada.isEmpty()) {
                ObjectNode vacia = json.createObjectNode().putNull("conversation_id").putNull("next_cursor");
                vacia.putArray("items");
                return sinCache(200, vacia);
            }
            deLaConversacion = encontrada.get();
        }
        Respuesta r = bot.seguimientos(bot.cuenta(), deLaConversacion, abiertos, cursor, null);
        if (!r.ok()) return error(r);
        ObjectNode cuerpo = ((ObjectNode) r.cuerpo()).deepCopy();
        cuerpo.path("items").forEach(t -> ((ObjectNode) t).put("responsable_tipo", quien(t.path("responsable"))));
        if (contacto != null && conversacion == null) cuerpo.put("conversation_id", deLaConversacion.toString());
        return sinCache(200, cuerpo);
    }

    /** Métricas del bot para KPIs → «El bot», tal cual. */
    @GetMapping("/metricas")
    public ResponseEntity<JsonNode> metricas(@RequestParam String desde, @RequestParam String hasta) {
        return pasar(bot.metricas(bot.cuenta(), desde, hasta));
    }

    // ------------------------------------------------------------------ calendario de contacto (spec 012)

    /** Horario y topes de contacto por persona de la cuenta («Calendario de contacto» en Ajustes). Tal cual lo da el bot. */
    @GetMapping("/calendario")
    public ResponseEntity<JsonNode> calendario() {
        return pasar(bot.calendario(bot.cuenta()));
    }

    /**
     * Cambiar horario y topes. El CRM pone la cuenta; del cuerpo solo pasan los campos del calendario y la revisión
     * que se estaba viendo (409 {@code revision_obsoleta} si otra persona cambió antes). La escritura exige el
     * permiso {@code policy:write} de la credencial de servicio.
     */
    @PutMapping("/calendario")
    public ResponseEntity<JsonNode> cambiarCalendario(
            @RequestHeader(value = "Idempotency-Key", required = false) String clave, @RequestBody JsonNode cuerpo) {
        if (!cuerpo.isObject()) return rechazo(422, "peticion_invalida", "Revisa los datos del calendario.");
        ObjectNode cambio = json.createObjectNode();
        for (String campo : List.of("expected_revision", "zona", "hora_inicio", "hora_fin", "tope_comercial_dia",
                "tope_comercial_semana", "tope_transaccional_dia")) {
            if (cuerpo.has(campo)) cambio.set(campo, cuerpo.get(campo));
        }
        return pasar(bot.cambiarCalendario(bot.cuenta(), cambio, clave));
    }

    /**
     * Los envíos de la persona que el calendario reprogramó o no mandó, con su motivo (la ficha, «Mensajes que no se
     * enviaron»). El CRM lleva el contacto a su conversación por el teléfono; sin conversación, la lista va vacía y
     * no se llama al bot.
     */
    @GetMapping("/calendario/decisiones")
    public ResponseEntity<JsonNode> decisiones(@RequestParam UUID contacto, @RequestParam(required = false) String cursor) {
        Optional<UUID> conversacion = conversacionDelContacto(contacto);
        if (conversacion.isEmpty()) {
            ObjectNode vacia = json.createObjectNode().putNull("next_cursor");
            vacia.putArray("items");
            return sinCache(200, vacia);
        }
        return pasar(bot.decisionesCalendario(bot.cuenta(), conversacion.get(), cursor));
    }

    // ------------------------------------------------------------------ escrituras

    /**
     * Responder: el CRM pone la cuenta y el origen MANUAL; el bot registra el envío como de la consola. Un archivo (spec 053) llega por su id: el
     * enlace lo pone el CRM y uno que venga del navegador no se acepta.
     */
    @PostMapping("/conversaciones/{id}/mensajes")
    public ResponseEntity<JsonNode> responder(@PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String clave, @RequestBody JsonNode cuerpo) {
        if (!cuerpo.isObject()) return rechazo(422, "peticion_invalida", "Revisa los datos de la respuesta.");
        ObjectNode solicitud = ((ObjectNode) cuerpo).deepCopy();
        // Una conversación se contesta desde SU cuenta (una red o otro número de WhatsApp, spec 025). Si el CRM no la
        // tiene en memoria (por ejemplo, tras un reinicio), usa la del sujeto que el bot le dio a la consola al tomarla;
        // el bot igual rechaza (403) una cuenta que no sea la de la conversación, así que nunca sale por otro número.
        UUID cuenta = cuentaDeLaConversacion.get(id);
        if (cuenta == null) cuenta = cuentaDelSujeto(cuerpo).orElse(bot.cuenta());
        solicitud.put("account_id", cuenta.toString());
        solicitud.put("origin", "MANUAL");
        JsonNode contenido = solicitud.path("content");
        if (traeEnlace(contenido)) return rechazo(422, "contenido_no_permitido", "Un archivo se sube primero; no se manda con un enlace.");
        if (!"archivo".equals(contenido.path("type").asString(""))) return pasar(bot.enviar(id, solicitud, clave));
        ArchivosDeChat.Envio envio = archivos.preparar(id, contenido, clave);
        solicitud.set("content", envio.contenido());
        Respuesta r = bot.enviar(id, solicitud, clave);
        if (!r.ok()) archivos.rechazado(envio, r);
        return pasar(r);
    }

    /**
     * Dejar de esperar la confirmación de un mensaje del equipo (spec 053): no lo vuelve a mandar, solo deja salir lo que espera detrás. El bot
     * comprueba que sea del equipo, que lleve 2 minutos en duda y que el chat lo tenga la consola, y lo anota.
     */
    @PostMapping("/conversaciones/{id}/mensajes/{mensajeId}/seguir")
    public ResponseEntity<JsonNode> seguirSinEsperar(@PathVariable UUID id, @PathVariable UUID mensajeId) {
        Respuesta r = bot.seguirSinEsperar(id, mensajeId);
        if (!r.ok() && r.codigo() == null) {
            return rechazo(409, "bot_sin_seguir", "El bot se está actualizando y todavía no puede hacer esto. Vuelve a intentarlo en unos minutos.");
        }
        return pasar(r);
    }

    private static boolean traeEnlace(JsonNode contenido) {
        return "media".equals(contenido.path("type").asString("")) || contenido.has("link") || contenido.has("header_media") || contenido.has("header_image");
    }

    private static Optional<UUID> cuentaDelSujeto(JsonNode cuerpo) {
        try {
            String texto = cuerpo.path("subject_ref").path("account_id").asString("");
            return texto.isEmpty() ? Optional.empty() : Optional.of(UUID.fromString(texto));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Tomar, devolver al bot o resolver, siempre en nombre de la consola. */
    @PostMapping("/conversaciones/{id}/atencion")
    public ResponseEntity<JsonNode> atencion(@PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String clave, @RequestBody JsonNode cuerpo) {
        ObjectNode comando = json.createObjectNode();
        comando.set("expected_revision", cuerpo.get("expected_revision"));
        comando.set("action", cuerpo.get("action"));
        comando.put("operador_id", bot.operador().toString());
        return pasar(bot.atencion(id, comando, clave));
    }

    /**
     * Leída, no leída, archivada o fijada (spec 052): común a todo el equipo y no cambia lo que hace el bot. Sin clave de
     * idempotencia: repetirla deja lo mismo.
     */
    @PatchMapping("/conversaciones/{id}/marcas")
    public ResponseEntity<JsonNode> marcas(@PathVariable UUID id, @RequestBody JsonNode cuerpo) {
        ObjectNode cambio = json.createObjectNode();
        for (String campo : List.of("leida", "hasta", "archivada", "fijada")) {
            if (cuerpo.has(campo)) cambio.set(campo, cuerpo.get(campo));
        }
        return pasar(bot.marcar(id, cambio));
    }

    /** Programar un seguimiento: sin responsable, o a cargo de la consola ({@code "CONSOLA"}). */
    @PostMapping("/seguimientos")
    public ResponseEntity<JsonNode> crearSeguimiento(
            @RequestHeader(value = "Idempotency-Key", required = false) String clave, @RequestBody JsonNode cuerpo) {
        ObjectNode nuevo = json.createObjectNode();
        for (String campo : List.of("source_operation_id", "conversation_id", "vencimiento", "evidencia")) {
            if (cuerpo.has(campo)) nuevo.set(campo, cuerpo.get(campo));
        }
        JsonNode responsable = cuerpo.path("responsable");
        if (!responsable.isMissingNode() && !responsable.isNull()) {
            if (!esConsola(responsable)) return responsableNoPermitido();
            nuevo.put("responsable", bot.operador().toString());
        }
        return conTipo(bot.crearSeguimiento(nuevo, clave));
    }

    /**
     * Asignar a la consola, liberar, resolver, cancelar o reprogramar. Asignar siempre es a la consola; liberar
     * deja sin responsable; al resolver o cancelar se repite el responsable que ya tenía (el bot exige que no
     * cambie).
     */
    @PatchMapping("/seguimientos/{id}")
    public ResponseEntity<JsonNode> cambiarSeguimiento(@PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String clave, @RequestBody JsonNode cuerpo) {
        ObjectNode cambio = json.createObjectNode();
        for (String campo : List.of("expected_revision", "estado", "vencimiento")) {
            if (cuerpo.has(campo)) cambio.set(campo, cuerpo.get(campo));
        }
        JsonNode responsable = cuerpo.path("responsable");
        boolean sinResponsable = responsable.isMissingNode() || responsable.isNull();
        switch (cuerpo.path("estado").asString("")) {
            case "ASIGNADA" -> {
                if (!sinResponsable && !esConsola(responsable)) return responsableNoPermitido();
                cambio.put("responsable", bot.operador().toString());
            }
            case "PENDIENTE" -> {
                if (!sinResponsable) return responsableNoPermitido();
            }
            default -> {
                if (!sinResponsable) {
                    if (esConsola(responsable)) cambio.put("responsable", bot.operador().toString());
                    else if (esUuid(responsable)) cambio.set("responsable", responsable);
                    else return responsableNoPermitido();
                }
            }
        }
        return conTipo(bot.cambiarSeguimiento(id, cambio, clave));
    }

    /** Cualquier otra ruta bajo /api/bandeja: no existe (lista cerrada). */
    @RequestMapping("/**")
    public ResponseEntity<JsonNode> fueraDeLista() {
        return rechazo(404, "ruta_no_disponible", "Esa ruta no existe en la bandeja.");
    }

    // ------------------------------------------------------------------ errores

    @ExceptionHandler(NoDisponible.class)
    public ResponseEntity<JsonNode> noDisponible(NoDisponible e) {
        log.info("Bandeja: el bot no está disponible ({})", e.getMessage());
        return rechazo(503, "bandeja_no_disponible",
                "Sin conexión con el bot. Las conversaciones siguen guardadas; vuelve a intentarlo en un momento.");
    }

    @ExceptionHandler(CredencialRechazada.class)
    public ResponseEntity<JsonNode> credencial(CredencialRechazada e) {
        log.warn("Bandeja: el bot rechazó la credencial del CRM ({} {})", e.status, e.codigo);
        return rechazo(502, "bandeja_credencial",
                "El bot no acepta la credencial de la consola. Avisa a quien administra el servidor.");
    }

    // ------------------------------------------------------------------ apoyo

    private ResponseEntity<JsonNode> pasar(Respuesta r) {
        return r.ok() ? sinCache(r.status(), r.cuerpo()) : error(r);
    }

    private ResponseEntity<JsonNode> conTipo(Respuesta r) {
        if (!r.ok()) return error(r);
        ObjectNode t = ((ObjectNode) r.cuerpo()).deepCopy();
        t.put("responsable_tipo", quien(t.path("responsable")));
        return sinCache(r.status(), t);
    }

    /** Un error de dominio del bot, con su código. Los 403 de la conversación no son de credencial. */
    private ResponseEntity<JsonNode> error(Respuesta r) {
        String codigo = r.codigo() != null ? r.codigo() : "bandeja_error";
        int status = r.status() == 403 ? ("sin_autorizacion".equals(codigo) ? 422 : 409) : r.status();
        String mensaje = r.cuerpo() != null && r.cuerpo().path("message").isString()
                ? r.cuerpo().path("message").asString() : "El bot rechazó la acción.";
        return rechazo(status, codigo, mensaje);
    }

    private ResponseEntity<JsonNode> rechazo(int status, String codigo, String mensaje) {
        return sinCache(status, json.createObjectNode().put("code", codigo).put("message", mensaje));
    }

    private static ResponseEntity<JsonNode> sinCache(int status, JsonNode cuerpo) {
        return ResponseEntity.status(HttpStatus.valueOf(status)).cacheControl(CacheControl.noStore()).body(cuerpo);
    }

    private ResponseEntity<JsonNode> responsableNoPermitido() {
        return rechazo(422, "responsable_no_permitido", "Desde la consola, un seguimiento queda sin responsable o a cargo de la consola.");
    }

    private boolean esConsola(JsonNode n) {
        return n.isString() && (CONSOLA.equals(n.asString()) || bot.operador().toString().equals(n.asString()));
    }

    private static boolean esUuid(JsonNode n) {
        if (!n.isString()) return false;
        try {
            UUID.fromString(n.asString());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** «Consola del equipo» u «Otra persona» (la bandeja aparte, o alguien con otro operador). */
    private String quien(JsonNode operador) {
        if (!operador.isString()) return null;
        return bot.operador().toString().equals(operador.asString()) ? CONSOLA : "OTRA_PERSONA";
    }

    /** Un teléfono se busca escrito como sea: «+51 999-000 101» y «51999000101» buscan lo mismo. */
    static String telefonoBuscado(String texto) {
        if (texto == null || texto.isBlank()) return null;
        String limpio = texto.trim();
        return limpio.matches("[+\\d\\s().-]+") ? limpio.replaceAll("\\D", "") : limpio;
    }

    /** Cuántos teléfonos de un mismo nombre se le pasan al bot; el bot admite hasta 100. */
    private static final int TOPE_POR_NOMBRE = 100;

    /**
     * Los teléfonos (solo dígitos, separados por comas) de quienes el CRM conoce con ese nombre, los más recientes
     * primero; null si lo buscado no es un nombre o no hay nadie. Sin distinguir tildes ni mayúsculas.
     */
    private String telefonosPorNombre(String buscado) {
        if (buscado == null || buscado.trim().length() < 2 || buscado.chars().noneMatch(Character::isLetter)) return null;
        String plano = Normalizer.normalize(buscado.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        List<String> telefonos = jdbc.sql("""
                select telefono_normalizado from (
                    select telefono_normalizado, nombre, creado_en as cuando from crm.asistente
                    union all
                    select telefono_normalizado, nombre, ultimo_contacto from crm.interesado) p
                where position(:nombre in translate(lower(nombre), 'áéíóúàèìòùäëïöüâêîôûñç', 'aeiouaeiouaeiouaeiounc')) > 0
                group by telefono_normalizado order by max(cuando) desc nulls last limit :tope""")
                .param("nombre", plano).param("tope", TOPE_POR_NOMBRE).query(String.class).list();
        String lista = telefonos.stream().filter(t -> t.matches("\\+\\d{5,20}")).map(t -> t.substring(1)).collect(Collectors.joining(","));
        return lista.isEmpty() ? null : lista;
    }

    /** Cada conversación del bot con quién la atiende y, si su teléfono está en el CRM, el contacto. */
    private ArrayNode enriquecer(List<JsonNode> conversaciones, Map<UUID, NumerosWhatsApp.Numero> etiquetas) {
        Set<String> telefonos = new LinkedHashSet<>();
        // Una persona de una red se identifica como «instagram:123»: no es un teléfono y no busca contacto.
        conversaciones.forEach(c -> {
            if (c.path("interlocutor").asString().matches("\\d{5,20}")) telefonos.add("+" + c.path("interlocutor").asString());
            if (c.path("conversation_id").isString() && c.path("account_id").isString()) {
                cuentaDeLaConversacion.put(UUID.fromString(c.path("conversation_id").asString()),
                        UUID.fromString(c.path("account_id").asString()));
            }
        });
        Map<String, Contacto> contactos = contactos(telefonos);
        Map<String, OrigenRed> origenes = origenesDeRed(telefonos);
        ArrayNode salida = json.createArrayNode();
        for (JsonNode c : conversaciones) {
            ObjectNode n = ((ObjectNode) c).deepCopy();
            // A qué número le escribieron (spec 025): la cuenta del bot y, si es un número de WhatsApp, el que ve la gente.
            UUID cuentaDelChat = c.path("account_id").isString() ? UUID.fromString(c.path("account_id").asString()) : null;
            if (cuentaDelChat == null) n.putNull("cuentaId"); else n.put("cuentaId", cuentaDelChat.toString());
            NumerosWhatsApp.Numero deEsteNumero = cuentaDelChat == null ? null : etiquetas.get(cuentaDelChat);
            if (deEsteNumero == null || deEsteNumero.numeroVisible() == null) n.putNull("numeroVisible");
            else n.put("numeroVisible", deEsteNumero.numeroVisible());
            ponerRedYOrigen(n, c, origenes.get("+" + c.path("interlocutor").asString()));
            String responsable = quien(c.path("operador_id"));
            if (responsable == null) n.putNull("responsable"); else n.put("responsable", responsable);
            Contacto contacto = contactos.get("+" + c.path("interlocutor").asString());
            if (contacto == null) {
                n.putNull("contacto");
            } else {
                ObjectNode k = n.putObject("contacto").put("id", contacto.id().toString());
                if (contacto.nombre() != null) k.put("nombre", contacto.nombre());
            }
            // La vista previa de una plantilla dice lo que leyó la persona, igual que el chat (spec 049).
            if (n.path("ultimo_mensaje") instanceof ObjectNode ultimo) plantillasEnElChat.ponerTextos(List.of(ultimo), cuentaDelChat);
            salida.add(n);
        }
        List<JsonNode> ultimos = new ArrayList<>();
        salida.forEach(n -> ultimos.add(n.path("ultimo_mensaje")));
        archivos.describir(ultimos);
        return salida;
    }

    private record Contacto(UUID id, String nombre) { }

    /** De qué red vino alguien que ya escribe por WhatsApp (contacto de red vinculado por su código, specs/014). */
    private record OrigenRed(String red, String usuario, String publicacionExterna, UUID reglaId) { }

    /**
     * {@code canal}, {@code red} y {@code origen} son opcionales (specs/014, T043): {@code canal} es el que da el bot
     * (ausente = WhatsApp); {@code red} sale de él o, si la conversación es de WhatsApp, del contacto de red vinculado;
     * {@code origen} («Vino de») solo existe con ese vínculo. Sin red, los tres van como estaban: nulos.
     */
    private void ponerRedYOrigen(ObjectNode n, JsonNode c, OrigenRed origen) {
        String canal = c.path("canal").isString() ? c.path("canal").asString().toLowerCase() : null;
        String red = canal == null ? null : switch (canal) {
            case "instagram" -> "INSTAGRAM";
            case "messenger", "facebook" -> "FACEBOOK";
            case "tiktok" -> "TIKTOK";
            default -> null;
        };
        if (canal == null) n.putNull("canal");
        if (red == null && origen != null) red = origen.red();
        if (red == null) n.putNull("red"); else n.put("red", red);
        if (origen == null) {
            n.putNull("origen");
            return;
        }
        ObjectNode o = n.putObject("origen").put("red", origen.red());
        if (origen.usuario() == null) o.putNull("usuario"); else o.put("usuario", origen.usuario());
        if (origen.publicacionExterna() == null) o.putNull("publicacionExterna"); else o.put("publicacionExterna", origen.publicacionExterna());
        if (origen.reglaId() == null) o.putNull("reglaId"); else o.put("reglaId", origen.reglaId().toString());
    }

    /** Teléfono E.164 → su contacto de red vinculado (si lo hay y no se revocó). Una lectura por página. */
    private Map<String, OrigenRed> origenesDeRed(Set<String> telefonos) {
        if (telefonos.isEmpty()) return Map.of();
        Map<String, OrigenRed> salida = new HashMap<>();
        jdbc.sql("""
                select c.telefono_normalizado, c.red, r.usuario, c.publicacion_externa, c.regla_id
                from crm.contacto_red c join crm.red_cuenta r on r.id = c.cuenta_id
                where c.telefono_normalizado in (:t) and c.revocado_en is null""")
                .param("t", telefonos)
                .query((rs, i) -> Map.entry(rs.getString(1), new OrigenRed(rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, UUID.class))))
                .list().forEach(e -> salida.putIfAbsent(e.getKey(), e.getValue()));
        return salida;
    }

    private record Fila(String telefono, String nombre, Instant cuando) {
        boolean conNombre() {
            return nombre != null && !nombre.isBlank();
        }
    }

    /**
     * Teléfono E.164 → contacto del CRM (el mismo id que la ficha, {@link IndiceContactos#idDe}): el nombre de su
     * inscripción más reciente o, si nunca se inscribió, el que dio al bot. Tres lecturas por página, no una por
     * conversación.
     */
    private Map<String, Contacto> contactos(Set<String> telefonos) {
        if (telefonos.isEmpty()) return Map.of();
        Map<String, Fila> asistentes = filas(
                "select telefono_normalizado, nombre, creado_en from crm.asistente where telefono_normalizado in (:t)",
                telefonos);
        Map<String, Fila> interesados = filas(
                "select telefono_normalizado, nombre, ultimo_contacto from crm.interesado where telefono_normalizado in (:t)",
                telefonos);
        Set<String> conHistorial = new LinkedHashSet<>(jdbc.sql(
                        "select telefono_normalizado from crm.conversacion where telefono_normalizado in (:t)")
                .param("t", telefonos).query(String.class).list());
        Map<String, Contacto> salida = new LinkedHashMap<>();
        for (String tel : telefonos) {
            Fila a = asistentes.get(tel);
            Fila i = interesados.get(tel);
            if (a == null && i == null && !conHistorial.contains(tel)) continue;
            String nombre = a != null && a.conNombre() ? a.nombre() : i != null && i.conNombre() ? i.nombre() : null;
            salida.put(tel, new Contacto(IndiceContactos.idDe(tel), nombre));
        }
        return salida;
    }

    /** Por teléfono, la fila más reciente que tenga nombre (o cualquiera, si ninguna lo tiene). */
    private Map<String, Fila> filas(String sql, Set<String> telefonos) {
        Map<String, Fila> porTelefono = new HashMap<>();
        jdbc.sql(sql).param("t", telefonos)
                .query((rs, n) -> new Fila(rs.getString(1), rs.getString(2), instante(rs.getTimestamp(3)))).list()
                .forEach(f -> porTelefono.merge(f.telefono(), f, BandejaController::preferida));
        return porTelefono;
    }

    private static Fila preferida(Fila a, Fila b) {
        if (a.conNombre() != b.conNombre()) return a.conNombre() ? a : b;
        if (a.cuando() == null) return b;
        if (b.cuando() == null) return a;
        return b.cuando().isAfter(a.cuando()) ? b : a;
    }

    private static Instant instante(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    /** contacto → teléfono (como la ficha) → su conversación en el bot, buscándola por el número exacto. */
    private Optional<UUID> conversacionDelContacto(UUID contacto) {
        Optional<String> telefono = indice.resolver(indice.construir(), contacto);
        if (telefono.isEmpty()) return Optional.empty();
        String digitos = telefono.get().replaceAll("\\D", "");
        for (String postulantes : List.of("excluir", "solo")) {
            Respuesta r = bot.conversaciones(bot.cuenta(), Map.of("search", digitos, "postulantes", postulantes, "limit", "100"));
            if (!r.ok()) throw new NoDisponible("no se pudo buscar la conversación del contacto (" + r.status() + ")");
            for (JsonNode c : r.cuerpo().path("items")) {
                if (digitos.equals(c.path("interlocutor").asString())) {
                    return Optional.of(UUID.fromString(c.path("conversation_id").asString()));
                }
            }
        }
        return Optional.empty();
    }
}
