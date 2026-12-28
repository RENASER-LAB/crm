package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * El servicio de conversación en memoria, para {@code dev} sin bandeja configurada (principio VI): la consola se
 * puede recorrer entera (esperan a una persona, tomar, responder, plantillas fuera de la ventana, seguimientos y
 * métricas) sin levantar el bot. Imita sus reglas y sus códigos de error, no su persistencia: al reiniciar vuelve
 * a empezar. Nunca envía nada.
 */
public final class BandejaFalsa implements BandejaConversacion {
    static final UUID CUENTA = UUID.fromString("0199f000-0000-7000-8000-00000000c0a1");
    static final UUID OPERADOR = UUID.fromString("0199f000-0000-7000-8000-00000000c0a2");
    /** Alguien que no es la consola: la «otra persona» de la bandeja aparte. */
    static final UUID OTRA_PERSONA = UUID.fromString("0199f000-0000-7000-8000-00000000c0a3");
    /** El número de Kelin Merma del dev (spec 025): el segundo número, conectado por coexistencia. */
    public static final UUID CUENTA_KELIN = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");
    private static final Set<String> ABIERTOS = Set.of("PENDIENTE", "ASIGNADA");

    private final UUID cuenta;
    private final UUID operador;
    private final ObjectMapper json;
    private final Clock reloj;
    private final Map<UUID, Conv> conversaciones = new LinkedHashMap<>();
    private final Map<String, Object[]> comandos = new HashMap<>();
    private final Map<UUID, ObjectNode> seguimientos = new LinkedHashMap<>();
    /** Calendario de contacto de la cuenta (spec 012), con los valores de fábrica del bot. */
    private ObjectNode calendario;
    /** Los números de WhatsApp del dev (spec 025): «Renaser» (principal) y «Kelin Merma». */
    private final Map<UUID, ObjectNode> numeros = new LinkedHashMap<>();

    private static final class Conv {
        UUID id;
        String interlocutor;
        String state;
        int revision = 1;
        UUID operador;
        Instant ultimaEntrada;
        UUID autorizacion;
        Instant autorizacionHasta;
        final List<ObjectNode> mensajes = new ArrayList<>();
        final Map<UUID, Instant> enviados = new HashMap<>();
        int noLeidos;
        boolean marcadaNoLeida;
        boolean archivada;
        boolean fijada;

        boolean sinLeer() {
            return noLeidos > 0 || marcadaNoLeida;
        }

        Instant ultimo() {
            return Instant.parse(mensajes.getLast().path("occurred_at").asString());
        }
    }

    public BandejaFalsa(BandejaPropiedades p, ObjectMapper json, Clock reloj) {
        this.cuenta = p.cuentaId() != null ? p.cuentaId() : CUENTA;
        this.operador = p.operadorId() != null ? p.operadorId() : OPERADOR;
        this.json = json;
        this.reloj = reloj;
        Instant ahora = reloj.instant();
        sembrar("51999000101", "PENDIENTE_HUMANO", null, ahora.minus(Duration.ofMinutes(3)),
                "Hola, quiero hablar con una persona, por favor");
        sembrar("51999000102", "PENDIENTE_HUMANO", null, ahora.minus(Duration.ofHours(30)),
                "¿Me pueden llamar para lo del taller?");
        sembrar("51999000103", "AUTOMATICA", null, ahora.minus(Duration.ofMinutes(40)), "¿A qué hora empieza?");
        sembrar("51999000104", "TOMADA", OTRA_PERSONA, ahora.minus(Duration.ofMinutes(20)), "Gracias, espero");
        numero(cuenta, "Renaser", "51928439930", "EVENTOS", true);
        numero(CUENTA_KELIN, "Kelin Merma", "51969485100", "EVENTOS", false);
        calendario = json.createObjectNode().put("zona", "America/Lima").put("hora_inicio", "08:00").put("hora_fin", "20:00")
                .put("tope_comercial_dia", 1).put("tope_comercial_semana", 3).put("tope_transaccional_dia", 3)
                .put("revision", 1).putNull("actualizado_por").putNull("actualizado_en");
    }

    private void numero(UUID id, String nombre, String visible, String proposito, boolean principal) {
        ObjectNode n = json.createObjectNode().put("id", id.toString()).put("phone_number_id", "fake-" + visible)
                .put("nombre", nombre).put("numero_visible", visible).put("proposito", proposito).putNull("bienvenida")
                .putNull("guia").put("estado", "ACTIVO").put("principal", principal).put("coexistencia", !principal)
                .putNull("ultimo_aviso").put("revision", 1).putNull("asistente_nombre").putNull("asistente_tono")
                .putNull("asistente_foto");
        n.putArray("asistente_notas_voz");
        numeros.put(id, n);
    }

    private void sembrar(String telefono, String estado, UUID responsable, Instant cuando, String texto) {
        Conv c = new Conv();
        c.id = Uuid7.nuevo();
        c.interlocutor = telefono;
        c.state = estado;
        c.operador = responsable;
        c.ultimaEntrada = cuando;
        mensaje(c, "ENTRANTE", texto("text", texto), cuando.minusSeconds(30), "WHATSAPP");
        mensaje(c, "SALIENTE", texto("text", "¡Hola! Soy el asistente de RENASER."), cuando.minusSeconds(20), "RESPUESTA");
        mensaje(c, "ENTRANTE", texto("text", texto), cuando, "WHATSAPP");
        c.noLeidos = "TOMADA".equals(estado) ? 0 : 1;
        conversaciones.put(c.id, c);
    }

    private ObjectNode texto(String tipo, String cuerpo) {
        return json.createObjectNode().put("type", tipo).put("body", cuerpo);
    }

    private ObjectNode mensaje(Conv c, String direccion, JsonNode contenido, Instant cuando, String fuente) {
        ObjectNode m = json.createObjectNode();
        m.put("message_id", Uuid7.nuevo().toString());
        m.put("sequence", c.mensajes.size() + 1);
        m.put("direction", direccion);
        m.set("content", contenido);
        m.put("occurred_at", cuando.toString());
        m.put("source", fuente);
        if ("SALIENTE".equals(direccion)) m.put("execution", "ACEPTADO").put("delivery", "read");
        else m.putNull("execution").putNull("delivery");
        c.mensajes.add(m);
        return m;
    }

    /** Una imagen pequeña de prueba para cualquier mensaje entrante de una conversación; 404 si no hay. */
    @Override
    public synchronized Medio medio(UUID conversacion, UUID mensaje) {
        Conv c = conversaciones.get(conversacion);
        boolean existe = c != null && c.mensajes.stream().anyMatch(m -> mensaje.toString().equals(m.path("message_id").asString())
                && "ENTRANTE".equals(m.path("direction").asString()));
        if (!existe) {
            byte[] cuerpo = "{\"code\":\"medio_no_disponible\"}".getBytes(StandardCharsets.UTF_8);
            return new Medio(404, "application/json", String.valueOf(cuerpo.length), null, null, new java.io.ByteArrayInputStream(cuerpo));
        }
        return new Medio(200, "image/png", String.valueOf(PNG_DE_PRUEBA.length), "inline; filename=\"prueba.png\"", "image",
                new java.io.ByteArrayInputStream(PNG_DE_PRUEBA));
    }

    /** PNG de 1×1 píxel. */
    static final byte[] PNG_DE_PRUEBA = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg==");

    @Override
    public synchronized Respuesta permisoDeArchivos(UUID conversacion) {
        Conv c = conversaciones.get(conversacion);
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        Instant hasta = c.ultimaEntrada.plus(Duration.ofHours(24));
        boolean abierta = hasta.isAfter(reloj.instant());
        ObjectNode r = json.createObjectNode().put("permitido", abierta).put("motivo", abierta ? null : "ventana_cerrada").put("window_until", hasta.toString());
        r.putArray("clases").add("image").add("video").add("audio").add("document").add("sticker");
        return ok(r);
    }

    @Override
    public synchronized Respuesta vigentes(java.util.Collection<UUID> ids) {
        ObjectNode r = json.createObjectNode();
        ArrayNode siguen = r.putArray("vigentes");
        ids.stream().filter(conversaciones::containsKey).forEach(id -> siguen.add(id.toString()));
        return ok(r);
    }

    /** La consola de prueba nunca deja un envío en duda: solo confirma los que ya terminaron. */
    @Override
    public synchronized Respuesta seguirSinEsperar(UUID conversacion, UUID mensaje) {
        Conv c = conversaciones.get(conversacion);
        ObjectNode m = c == null ? null : c.mensajes.stream().filter(x -> mensaje.toString().equals(x.path("message_id").asString())
                && "SALIENTE".equals(x.path("direction").asString())).findFirst().orElse(null);
        if (m == null) return error(404, "envio_no_disponible", "Envío no disponible");
        return ok(json.createObjectNode().put("envio_id", mensaje.toString()).put("execution", m.path("execution").asString()).put("revision", 1));
    }

    @Override public UUID cuenta() { return cuenta; }

    @Override public UUID operador() { return operador; }

    // ------------------------------------------------------------------ lecturas

    @Override
    public synchronized Respuesta cuentas() {
        ObjectNode c = json.createObjectNode().put("account_id", cuenta.toString()).put("ambito", "renaser")
                .put("proveedor", "fake").put("cuenta_externa", "111").put("phase", "NUEVO").put("paused", false)
                .put("revision", 1);
        ObjectNode r = json.createObjectNode();
        r.putArray("items").add(c);
        return ok(r.putNull("next_cursor"));
    }

    /** Una fila por número con mensajes entrantes, de la más reciente a la más antigua; en una sola página. */
    @Override
    public synchronized Respuesta contactos(String cursor) {
        Map<String, Instant> ultima = new HashMap<>();
        conversaciones.values().forEach(c -> ultima.merge("+" + c.interlocutor, c.ultimaEntrada, (a, b) -> a.isAfter(b) ? a : b));
        List<JsonNode> items = new ArrayList<>();
        ultima.entrySet().stream()
                .sorted(Map.Entry.<String, Instant>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> items.add(json.createObjectNode().put("telefono", e.getKey()).putNull("nombre_perfil")
                        .putNull("nombre_chat").put("ultima_vez", e.getValue().toString())));
        return ok(pagina(items, null));
    }

    @Override
    public synchronized Respuesta contactos(String cursor, UUID cuentaId) {
        // Todas las conversaciones del dev son del número principal: otro número no tiene a nadie.
        return cuentaId == null || cuenta.equals(cuentaId) ? contactos(cursor) : ok(pagina(List.of(), null));
    }

    @Override
    public synchronized Respuesta numeros() {
        ObjectNode r = json.createObjectNode();
        ArrayNode items = r.putArray("items");
        numeros.values().forEach(n -> items.add(n.deepCopy()));
        return ok(r);
    }

    // ------------------------------------------------------------------ flujos del recorrido (spec 039)

    private final List<ObjectNode> ejecucionesFalsas = new ArrayList<>();

    /** Un flujo cualquiera se simula con sus dos ramas; «inexistente» no existe. Nada se escribe ni se envía. */
    @Override
    public synchronized Respuesta simularFlujo(UUID campana, String flujo) {
        if ("inexistente".equals(flujo)) return error(404, "flujo_no_encontrado", "Ese flujo no está en la versión vigente.");
        ObjectNode r = json.createObjectNode().put("flujo", flujo).put("nombre", flujo).put("activo", false);
        ArrayNode pasos = r.putArray("pasos");
        pasos.addObject().put("paso", 0).put("tipo", "CONDICION").putNull("rama").put("en_minutos", 15)
                .put("descripcion", "¿Respondió?").putNull("resumen").put("estado", "SALDRIA").putNull("motivo");
        pasos.addObject().put("paso", 1).put("tipo", "ENVIAR_TEXTO").put("rama", "si").put("en_minutos", 15)
                .put("descripcion", "Envía un texto").put("resumen", "Texto de prueba").put("estado", "SALDRIA").putNull("motivo");
        pasos.addObject().put("paso", 2).put("tipo", "ENVIAR_TEXTO").put("rama", "no").put("en_minutos", 15)
                .put("descripcion", "Envía un texto").put("resumen", "Texto de prueba").put("estado", "OMITIDO")
                .put("motivo", "ventana_cerrada");
        return ok(r);
    }

    @Override
    public synchronized Respuesta ejecucionesDeFlujo(UUID campana, String flujo, int pagina) {
        ObjectNode r = json.createObjectNode();
        ArrayNode items = r.putArray("items");
        ejecucionesFalsas.stream().filter(e -> flujo.equals(e.path("flujo").asString())).forEach(items::add);
        r.putNull("siguiente");
        return ok(r);
    }

    @Override
    public synchronized Respuesta ejecutarFlujo(UUID campana, String flujo, UUID recorrido, String clave) {
        if ("apagado".equals(flujo)) return error(409, "flujo_apagado", "El flujo está apagado: enciéndelo para ejecutarlo.");
        boolean repetida = ejecucionesFalsas.stream().anyMatch(e -> Objects.equals(clave, e.path("clave").asString(null)));
        if (!repetida) {
            ejecucionesFalsas.add(json.createObjectNode().put("flujo", flujo).put("clave", clave)
                    .put("recorrido_id", recorrido.toString()).put("persona", "+51 ••• ••• 123").put("paso", 0)
                    .put("descripcion", "Envía un texto").put("estado", "PENDIENTE").putNull("motivo")
                    .put("hora", Instant.now().toString()).put("prueba", true));
        }
        return new Respuesta(202, json.createObjectNode().put("filas", repetida ? 0 : 1));
    }

    @Override
    public synchronized Respuesta personasDelRecorrido(UUID campana) {
        ObjectNode r = json.createObjectNode();
        r.putArray("items").addObject().put("recorrido_id", "00000000-0000-7000-8000-000000000f01")
                .put("nombre", "Persona de prueba").put("telefono_enmascarado", "+51 ••• ••• 123");
        return ok(r);
    }

    /** El registro integrado falso: el code «invalido» se rechaza; cualquier otro conecta (o reconecta) a Kelin. */
    @Override
    public synchronized Respuesta conectarNumero(JsonNode b, String clave) {
        Respuesta repetida = repetida("numero:conectar", b, clave);
        if (repetida != null) return repetida;
        String code = b.path("code").asString("");
        if (code.length() < 8 || code.equals("invalidoinvalido")) {
            return error(422, "code_invalido", "Meta no aceptó el permiso. Vuelve a abrir la ventana de Meta.");
        }
        return guardar("numero:conectar", b, clave, new Respuesta(201, numeros.get(CUENTA_KELIN).deepCopy()));
    }

    @Override
    public synchronized Respuesta cambiarNumero(UUID id, long revision, JsonNode cambio) {
        ObjectNode n = numeros.get(id);
        if (n == null) return error(404, "numero_no_disponible", "Número no disponible");
        if (n.path("revision").asLong() != revision) {
            return error(409, "revision_desactualizada", "El número cambió; actualiza la lista");
        }
        // Como el bot (spec 038): cuatro propósitos, MARCA es el nombre viejo de VENTAS, y todos menos EVENTOS piden guía.
        String proposito = cambio.path("proposito").asString(n.path("proposito").asString("EVENTOS"));
        if ("MARCA".equals(proposito)) proposito = "VENTAS";
        if (!List.of("VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE").contains(proposito)) {
            return error(422, "proposito_invalido", "Ese propósito no existe");
        }
        boolean guiaPropia = cambio.has("guia") ? cambio.path("guia").isString() && !cambio.path("guia").asString().isBlank()
                : n.path("guia").isString() && !n.path("guia").asString().isBlank();
        if (!"EVENTOS".equals(proposito) && !guiaPropia) {
            return error(422, "proposito_sin_guia", "Un número de este propósito necesita su guía");
        }
        if (cambio.path("asistente_nombre").asString("").length() > 40 || cambio.path("asistente_tono").asString("").length() > 60) {
            return error(422, "asistente_invalido", "El nombre del asistente llega a 40 letras y el tono a 60");
        }
        if (cambio.path("asistente_notas_voz").size() > 5) {
            return error(422, "demasiadas_notas", "Hasta 5 notas de voz");
        }
        for (String campo : List.of("nombre", "numero_visible", "bienvenida", "guia", "estado", "asistente_nombre",
                "asistente_tono", "asistente_foto", "asistente_notas_voz")) {
            if (cambio.has(campo)) n.set(campo, cambio.get(campo));
        }
        if (cambio.has("proposito")) n.put("proposito", proposito);
        n.put("revision", revision + 1);
        return ok(n.deepCopy());
    }

    @Override
    public synchronized Respuesta comprobarNumero(UUID id) {
        ObjectNode n = numeros.get(id);
        if (n == null) return error(404, "numero_no_disponible", "Número no disponible");
        ObjectNode r = json.createObjectNode().put("listo", true);
        ArrayNode puntos = r.putArray("puntos");
        for (String clave : List.of("token", "app_suscrita", "conectado", "coexistencia", "calidad", "plantillas", "ultimo_aviso")) {
            puntos.addObject().put("clave", clave).put("ok", true).put("detalle", "Todo bien (falso de desarrollo).");
        }
        return ok(r);
    }

    @Override
    public synchronized Respuesta conversaciones(UUID cuentaPedida, Map<String, String> f) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        if ("solo".equals(f.get("postulantes"))) return ok(pagina(List.of(), null));
        // Filtrar por un número (spec 025): todas las conversaciones del dev son del principal.
        if (f.get("cuenta_red") != null && !cuenta.toString().equals(f.get("cuenta_red"))) return ok(pagina(List.of(), null));
        int limit = entero(f.get("limit"), 50);
        // Como el bot: las fijadas primero y después por último mensaje. El cursor es cuántas van.
        int desde = f.get("cursor") == null ? 0 : Integer.parseInt(new String(Base64.getUrlDecoder().decode(f.get("cursor"))));
        String buscado = f.get("search") == null ? null : f.get("search").toLowerCase();
        List<String> telefonos = f.get("telefonos") == null ? List.of() : List.of(f.get("telefonos").split(","));
        List<Conv> todas = conversaciones.values().stream()
                .filter(c -> f.get("state") == null || f.get("state").equals(c.state))
                .filter(c -> f.get("pending") == null || Boolean.parseBoolean(f.get("pending")) == "PENDIENTE_HUMANO".equals(c.state))
                .filter(c -> buscado == null || c.interlocutor.contains(buscado) || telefonos.contains(c.interlocutor)
                        || buscado.chars().anyMatch(Character::isLetter) && c.mensajes.stream()
                        .anyMatch(m -> m.path("content").path("body").asString("").toLowerCase().contains(buscado)))
                .filter(c -> !"true".equals(f.get("no_leidas")) || c.sinLeer())
                .filter(c -> f.get("archivadas") == null || Boolean.parseBoolean(f.get("archivadas")) == c.archivada)
                .sorted(Comparator.comparing((Conv c) -> c.fijada).thenComparing(Conv::ultimo).thenComparing(c -> c.id).reversed())
                .skip(desde)
                .toList();
        List<JsonNode> items = todas.stream().limit(limit).map(this::resumen).map(JsonNode.class::cast).toList();
        String cursor = todas.size() > limit
                ? Base64.getUrlEncoder().encodeToString(String.valueOf(desde + limit).getBytes()) : null;
        ObjectNode pagina = pagina(items, cursor);
        long sinLeer = conversaciones.values().stream().filter(c -> c.sinLeer() && !c.archivada).count();
        long esperan = conversaciones.values().stream().filter(c -> "PENDIENTE_HUMANO".equals(c.state) && !c.archivada).count();
        ArrayNode globos = pagina.putArray("no_leidas_por_cuenta");
        if (sinLeer + esperan > 0) {
            globos.addObject().put("account_id", cuenta.toString()).put("no_leidas", sinLeer).put("esperan", esperan);
        }
        return ok(pagina.put("archivadas_total", (int) conversaciones.values().stream().filter(c -> c.archivada).count()));
    }

    private ObjectNode resumen(Conv c) {
        ObjectNode n = json.createObjectNode().put("conversation_id", c.id.toString()).put("account_id", cuenta.toString())
                .put("state", c.state).put("revision", c.revision).put("pending", "PENDIENTE_HUMANO".equals(c.state))
                .put("window_until", c.ultimaEntrada.plus(Duration.ofHours(24)).toString())
                .put("interlocutor", c.interlocutor);
        if (c.operador == null) n.putNull("operador_id"); else n.put("operador_id", c.operador.toString());
        n.set("ultimo_mensaje", c.mensajes.getLast().deepCopy());
        n.put("no_leidos", c.noLeidos).put("marcada_no_leida", c.marcadaNoLeida).put("archivada", c.archivada).put("fijada", c.fijada);
        return n.put("last_activity", c.mensajes.getLast().path("occurred_at").asString());
    }

    @Override
    public synchronized Respuesta marcar(UUID conversacion, JsonNode cambio) {
        Conv c = conversaciones.get(conversacion);
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        if (cambio.has("leida")) {
            c.marcadaNoLeida = !cambio.path("leida").asBoolean();
            if (cambio.path("leida").asBoolean()) c.noLeidos = 0;
        }
        if (cambio.has("fijada")) c.fijada = cambio.path("fijada").asBoolean();
        if (cambio.has("archivada")) {
            c.archivada = cambio.path("archivada").asBoolean();
            if (c.archivada) c.fijada = false;
        }
        return ok(json.createObjectNode().put("conversation_id", c.id.toString()).put("no_leidos", c.noLeidos)
                .put("marcada_no_leida", c.marcadaNoLeida).put("archivada", c.archivada).put("fijada", c.fijada));
    }

    @Override
    public synchronized Respuesta mensajes(UUID conversacion, String cursor, Integer limit) {
        Conv c = conversaciones.get(conversacion);
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        avanzarEntregas(c);
        int n = limit == null ? 100 : limit;
        int antesDe = cursor == null ? Integer.MAX_VALUE : Integer.parseInt(cursor);
        List<ObjectNode> previos = c.mensajes.stream().filter(m -> m.path("sequence").asInt() < antesDe).toList();
        List<JsonNode> pagina = new ArrayList<>(previos.subList(Math.max(0, previos.size() - n), previos.size()));
        String siguiente = previos.size() > n ? String.valueOf(pagina.getFirst().path("sequence").asInt()) : null;
        return ok(pagina(pagina, siguiente));
    }

    /** Lo enviado pasa a aceptado, entregado y leído con el tiempo, como en el canal falso del bot. */
    private void avanzarEntregas(Conv c) {
        Instant ahora = reloj.instant();
        for (ObjectNode m : c.mensajes) {
            Instant enviado = c.enviados.get(UUID.fromString(m.path("message_id").asString()));
            if (enviado == null) continue;
            long s = Duration.between(enviado, ahora).toSeconds();
            if (s >= 2) m.put("execution", "ACEPTADO");
            if (s >= 4) m.put("delivery", "delivered");
            if (s >= 8) m.put("delivery", "read");
        }
    }

    @Override
    public synchronized Respuesta plantillas(UUID cuentaPedida) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        ObjectNode r = json.createObjectNode();
        ArrayNode items = r.putArray("items");
        items.addObject().put("name", "retomar_atencion").put("language", "es").putArray("variables").add("1");
        items.addObject().put("name", "seguimos_en_contacto").put("language", "es").putArray("variables");
        return ok(r);
    }

    @Override
    public synchronized Respuesta seguimientos(UUID cuentaPedida, UUID conversacion, Boolean abiertos, String cursor,
                                               Integer limit) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        List<JsonNode> items = seguimientos.values().stream()
                .filter(t -> conversacion == null || conversacion.toString().equals(t.path("conversation_id").asString()))
                .filter(t -> !Boolean.TRUE.equals(abiertos) || ABIERTOS.contains(t.path("estado").asString()))
                .sorted(Comparator.comparing((ObjectNode t) -> Instant.parse(t.path("vencimiento").asString())))
                .map(ObjectNode::deepCopy).map(JsonNode.class::cast).toList();
        return ok(pagina(items, null));
    }

    @Override
    public synchronized Respuesta metricas(UUID cuentaPedida, String desde, String hasta) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        Instant fin = hasta == null ? reloj.instant() : Instant.parse(hasta);
        Instant inicio = desde == null ? fin.minus(Duration.ofDays(30)) : Instant.parse(desde);
        long pendientes = conversaciones.values().stream().filter(c -> "PENDIENTE_HUMANO".equals(c.state)).count();
        ObjectNode m = json.createObjectNode().put("captured", 12).put("confirmed_conversions", 5).put("pending", pendientes)
                .put("known_cost", 0.42).put("unknown_cost_executions", 1).put("as_of", reloj.instant().toString())
                .put("account_id", cuenta.toString()).put("period_from", inicio.toString()).put("period_to", fin.toString())
                .put("conversations", conversaciones.size()).put("derived_to_human", 3).put("failed_sends", 0)
                .put("uncertain_sends", 0).putNull("total_cost");
        m.putObject("confirmed_operations").put("INSCRIBIR", 5);
        m.putObject("pending_detail").put("human", pendientes).put("business_operations", 0).put("capture_sync", 0)
                .put("media", 0);
        m.putObject("latency").put("scope", "entrada_a_respuesta_preparada").put("samples", 20).put("p50_ms", 1800)
                .put("p95_ms", 4200);
        m.putObject("executions_by_model").put("deepseek-flash", 20);
        m.putArray("budgets").addObject().put("resource", "modelo").put("currency", "USD").put("limit", 30.0)
                .put("used", 0.42).put("percent", 1.4).put("stopped", false).putArray("alerts");
        return ok(m);
    }

    // ------------------------------------------------------------------ calendario de contacto (spec 012)

    @Override
    public synchronized Respuesta calendario(UUID cuentaPedida) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        return ok(calendario.deepCopy());
    }

    @Override
    public synchronized Respuesta cambiarCalendario(UUID cuentaPedida, JsonNode b, String clave) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        Respuesta repetida = repetida("calendario", b, clave);
        if (repetida != null) return repetida;
        if (b.path("expected_revision").asInt(-1) != calendario.path("revision").asInt()) {
            return error(409, "revision_obsoleta", "El calendario cambió; actualice la pantalla");
        }
        ObjectNode nuevo = calendario.deepCopy();
        for (String tope : List.of("tope_comercial_dia", "tope_comercial_semana", "tope_transaccional_dia")) {
            if (b.has(tope)) {
                if (!b.path(tope).isInt() || b.path(tope).asInt() < 0) return error(422, "calendario_invalido", "Los topes no pueden ser negativos");
                nuevo.put(tope, b.path(tope).asInt());
            }
        }
        for (String hora : List.of("hora_inicio", "hora_fin")) {
            if (b.has(hora)) {
                if (!b.path(hora).isString() || !b.path(hora).asString().matches("([01]\\d|2[0-3]):[0-5]\\d")) {
                    return error(422, "calendario_invalido", "La hora debe ser HH:MM");
                }
                nuevo.put(hora, b.path(hora).asString());
            }
        }
        if (b.has("zona")) nuevo.put("zona", b.path("zona").asString());
        if (nuevo.path("hora_inicio").asString().compareTo(nuevo.path("hora_fin").asString()) >= 0) {
            return error(422, "calendario_invalido", "El horario debe terminar después de empezar");
        }
        nuevo.put("revision", calendario.path("revision").asInt() + 1).put("actualizado_por", "consola")
                .put("actualizado_en", reloj.instant().toString());
        calendario = nuevo;
        return guardar("calendario", b, clave, ok(nuevo.deepCopy()));
    }

    @Override
    public synchronized Respuesta decisionesCalendario(UUID cuentaPedida, UUID conversacion, String cursor) {
        if (!cuenta.equals(cuentaPedida)) return error(403, "fuera_de_ambito", "Permiso o cuenta no autorizados");
        if (!conversaciones.containsKey(conversacion)) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        Instant ahora = reloj.instant();
        List<JsonNode> items = List.of(
                json.createObjectNode().put("id", Uuid7.nuevo().toString()).put("clase", "COMERCIAL").put("decision", "SUPRIMIDO")
                        .put("motivo", "calendario_tope_persona").putNull("campaign_id").putNull("retry_after")
                        .put("en", ahora.minus(Duration.ofHours(5)).toString()),
                json.createObjectNode().put("id", Uuid7.nuevo().toString()).put("clase", "COMERCIAL").put("decision", "REPROGRAMADO")
                        .put("motivo", "calendario_fuera_de_horario").putNull("campaign_id")
                        .put("retry_after", ahora.plus(Duration.ofHours(9)).toString()).put("en", ahora.minus(Duration.ofHours(1)).toString()));
        return ok(pagina(items, null));
    }

    // ------------------------------------------------------------------ escrituras

    @Override
    public synchronized Respuesta atencion(UUID conversacion, JsonNode comando, String clave) {
        Respuesta repetida = repetida("atencion:" + conversacion, comando, clave);
        if (repetida != null) return repetida;
        Conv c = conversaciones.get(conversacion);
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        String accion = comando.path("action").asString("");
        if (!Set.of("TOMAR", "DEVOLVER", "CERRAR").contains(accion) || !comando.path("expected_revision").isInt()) {
            return error(422, "peticion_invalida", "Revise los campos de la petición");
        }
        if (!comando.path("operador_id").isString()) {
            return error(422, "responsable_requerido", "El servicio debe indicar responsable");
        }
        UUID quien = UUID.fromString(comando.path("operador_id").asString());
        if (c.revision != comando.path("expected_revision").asInt()) {
            return error(409, "revision_obsoleta", "La conversación cambió; actualice la bandeja");
        }
        if (c.operador != null && !c.operador.equals(quien)) {
            return error(409, "responsable_ajeno", "Otro operador tiene esta conversación");
        }
        String anterior = c.state;
        if (accion.equals("TOMAR")) {
            if (!"TOMADA".equals(anterior)) { c.state = "TOMADA"; c.operador = quien; c.revision++; }
        } else {
            if (!quien.equals(c.operador)) return error(409, "responsable_requerido", "Primero tome la conversación");
            c.state = accion.equals("DEVOLVER") ? "AUTOMATICA" : "CERRADA";
            c.operador = accion.equals("DEVOLVER") ? null : quien;
            c.revision++;
            c.autorizacion = null;
        }
        Instant ahora = reloj.instant();
        Instant ventana = c.ultimaEntrada.plus(Duration.ofHours(24));
        ObjectNode r = json.createObjectNode().put("conversation_id", c.id.toString()).put("state", c.state)
                .put("revision", c.revision).put("window_until", ventana.toString());
        if (c.operador == null) r.putNull("operador_id"); else r.put("operador_id", c.operador.toString());
        if ("TOMADA".equals(c.state)) {
            if (ventana.isAfter(ahora)) {
                c.autorizacionHasta = ventana;
            } else if (!"TOMADA".equals(anterior) || c.autorizacionHasta == null || !c.autorizacionHasta.isAfter(ahora)) {
                c.autorizacionHasta = ahora.plus(Duration.ofHours(24));   // Ventana cerrada (spec 052): solo plantillas.
            }
            c.autorizacion = Uuid7.nuevo();
            r.set("subject_ref", sujeto(c));
            r.putObject("authorization_ref").put("id", c.autorizacion.toString()).put("revision", 1);
        }
        return guardar("atencion:" + conversacion, comando, clave, new Respuesta(200, r));
    }

    private ObjectNode sujeto(Conv c) {
        ObjectNode ultimo = c.mensajes.reversed().stream()
                .filter(m -> "ENTRANTE".equals(m.path("direction").asString())).findFirst().orElseThrow();
        return json.createObjectNode().put("account_id", cuenta.toString()).put("interlocutor", c.interlocutor)
                .put("conversation_id", c.id.toString()).put("message_id", ultimo.path("message_id").asString())
                .put("provider_message_id", "wamid.falso." + ultimo.path("sequence").asInt())
                .put("occurred_at", ultimo.path("occurred_at").asString()).put("evidence_hash", "0".repeat(64));
    }

    @Override
    public synchronized Respuesta enviar(UUID conversacion, JsonNode s, String clave) {
        Respuesta repetida = repetida("enviar:" + conversacion, s, clave);
        if (repetida != null) return repetida;
        Conv c = conversaciones.get(conversacion);
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        if (!cuenta.toString().equals(s.path("account_id").asString())) {
            return error(422, "peticion_invalida", "Revise los campos de la petición");
        }
        if (!"TOMADA".equals(c.state) || c.operador == null) {
            return error(403, "operador_no_responsable", "Primero tome la conversación");
        }
        if (c.autorizacion == null || !c.autorizacion.toString().equals(s.path("authorization_ref").path("id").asString())) {
            return error(403, "sin_autorizacion", "Autorización de atención humana requerida");
        }
        if (c.revision != s.path("expected_revision").asInt(-1)) {
            return error(409, "revision_obsoleta", "Envío rechazado por la política: revision_obsoleta");
        }
        JsonNode contenido = s.path("content");
        boolean ventanaAbierta = c.ultimaEntrada.plus(Duration.ofHours(24)).isAfter(reloj.instant());
        if ("template".equals(contenido.path("type").asString())) {
            JsonNode plantilla = null;
            for (JsonNode p : plantillas(cuenta).cuerpo().path("items")) {
                if (p.path("name").asString().equals(contenido.path("name").asString())) plantilla = p;
            }
            if (plantilla == null) return error(409, "plantilla_no_aprobada", "Envío rechazado por la política: plantilla_no_aprobada");
            Set<String> esperadas = new HashSet<>();
            plantilla.path("variables").forEach(v -> esperadas.add(v.asString()));
            if (!esperadas.equals(contenido.path("variables").propertyNames().stream().collect(java.util.stream.Collectors.toSet()))) {
                return error(409, "variables_plantilla_invalidas", "Envío rechazado por la política: variables_plantilla_invalidas");
            }
        } else if (!ventanaAbierta) {
            return error(409, "ventana_cerrada", "Envío rechazado por la política: ventana_cerrada");
        }
        if (contenido.path("archivo_id").isString() && c.mensajes.stream().anyMatch(m -> contenido.path("archivo_id").asString()
                .equals(m.path("content").path("archivo_id").asString()))) {
            return error(409, "archivo_ya_enviado", "Ese archivo ya se mandó");
        }
        ObjectNode m = mensaje(c, "SALIENTE", contenido.deepCopy(), reloj.instant(), "MANUAL");
        m.put("execution", "PENDIENTE").putNull("delivery");
        c.noLeidos = 0;
        c.marcadaNoLeida = false;
        c.enviados.put(UUID.fromString(m.path("message_id").asString()), reloj.instant());
        c.revision++;
        ObjectNode r = json.createObjectNode().put("envio_id", Uuid7.nuevo().toString()).put("execution", "PENDIENTE")
                .putNull("delivery").putNull("provider_id").putNull("reason").put("revision", 1);
        return guardar("enviar:" + conversacion, s, clave, new Respuesta(202, r));
    }

    @Override
    public synchronized Respuesta crearSeguimiento(JsonNode b, String clave) {
        Respuesta repetida = repetida("seguimiento", b, clave);
        if (repetida != null) return repetida;
        Conv c = b.path("conversation_id").isString() ? conversaciones.get(UUID.fromString(b.path("conversation_id").asString())) : null;
        if (c == null) return error(404, "conversacion_no_disponible", "Conversación no disponible");
        for (ObjectNode t : seguimientos.values()) {
            if (t.path("source_operation_id").asString().equals(b.path("source_operation_id").asString())) {
                return guardar("seguimiento", b, clave, new Respuesta(202, t.deepCopy()));
            }
        }
        if (!b.path("vencimiento").isString() || !Instant.parse(b.path("vencimiento").asString()).isAfter(reloj.instant())) {
            return error(422, "vencimiento_invalido", "El vencimiento debe ser futuro");
        }
        ObjectNode t = json.createObjectNode().put("id", Uuid7.nuevo().toString())
                .put("source_operation_id", b.path("source_operation_id").asString())
                .put("conversation_id", c.id.toString());
        if (b.path("responsable").isString()) t.put("responsable", b.path("responsable").asString());
        else t.putNull("responsable");
        t.put("vencimiento", b.path("vencimiento").asString()).put("evidencia", b.path("evidencia").asString(""))
                .put("estado", b.path("responsable").isString() ? "ASIGNADA" : "PENDIENTE").put("revision", 1);
        seguimientos.put(UUID.fromString(t.path("id").asString()), t);
        return guardar("seguimiento", b, clave, new Respuesta(202, t.deepCopy()));
    }

    @Override
    public synchronized Respuesta cambiarSeguimiento(UUID id, JsonNode b, String clave) {
        Respuesta repetida = repetida("seguimiento:" + id, b, clave);
        if (repetida != null) return repetida;
        ObjectNode t = seguimientos.get(id);
        if (t == null) return error(404, "seguimiento_no_disponible", "Seguimiento no disponible");
        if (t.path("revision").asInt() != b.path("expected_revision").asInt(-1)) {
            return error(409, "revision_obsoleta", "El seguimiento cambió; actualice la lista");
        }
        String actual = t.path("estado").asString();
        String nuevo = b.path("estado").asString("");
        if (!ABIERTOS.contains(actual)) return error(409, "seguimiento_cerrado", "El seguimiento ya está resuelto o cancelado");
        boolean valida = switch (actual) {
            case "PENDIENTE" -> Set.of("PENDIENTE", "ASIGNADA", "CANCELADA").contains(nuevo);
            default -> Set.of("PENDIENTE", "ASIGNADA", "RESUELTA", "CANCELADA").contains(nuevo);
        };
        if (!valida) return error(422, "transicion_invalida", "Primero asigne el seguimiento a un responsable");
        String responsable = b.path("responsable").isString() ? b.path("responsable").asString() : null;
        String antes = t.path("responsable").isString() ? t.path("responsable").asString() : null;
        if (nuevo.equals("PENDIENTE") && responsable != null) return error(422, "responsable_invalido", "Un pendiente no tiene responsable");
        if (nuevo.equals("ASIGNADA") && responsable == null) return error(422, "responsable_requerido", "Asignar exige responsable");
        if ((nuevo.equals("RESUELTA") || nuevo.equals("CANCELADA"))
                && (!Objects.equals(responsable, antes) || !b.path("vencimiento").asString("").equals(t.path("vencimiento").asString()))) {
            return error(422, "cierre_con_cambios", "Al cerrar no se cambia responsable ni vencimiento");
        }
        if (responsable == null) t.putNull("responsable"); else t.put("responsable", responsable);
        t.put("estado", nuevo).put("vencimiento", b.path("vencimiento").asString(t.path("vencimiento").asString()))
                .put("revision", t.path("revision").asInt() + 1);
        return guardar("seguimiento:" + id, b, clave, new Respuesta(200, t.deepCopy()));
    }

    // ------------------------------------------------------------------ apoyo

    /** Misma clave y mismo cuerpo: la misma respuesta; misma clave con otro cuerpo: 409, como el bot. */
    private Respuesta repetida(String ambito, JsonNode cuerpo, String clave) {
        if (clave == null || clave.isBlank() || clave.length() > 256) {
            return error(422, "clave_invalida", "Clave de idempotencia requerida");
        }
        Object[] previo = comandos.get(clave);
        if (previo == null) return null;
        if (!previo[0].equals(ambito + cuerpo)) return error(409, "idempotencia_conflicto", "Clave ya usada por otra petición");
        return (Respuesta) previo[1];
    }

    private Respuesta guardar(String ambito, JsonNode cuerpo, String clave, Respuesta r) {
        comandos.put(clave, new Object[] {ambito + cuerpo, r});
        return r;
    }

    private ObjectNode pagina(List<JsonNode> items, String cursor) {
        ObjectNode r = json.createObjectNode();
        r.putArray("items").addAll(items);
        return cursor == null ? r.putNull("next_cursor") : r.put("next_cursor", cursor);
    }

    private static int entero(String v, int porDefecto) {
        try {
            return v == null ? porDefecto : Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return porDefecto;
        }
    }

    private static Respuesta ok(ObjectNode cuerpo) {
        return new Respuesta(200, cuerpo);
    }

    /** Pasa por las mismas reglas que una respuesta real: un 403 de permiso es credencial rechazada. */
    private Respuesta error(int status, String codigo, String mensaje) {
        return BandejaConversacion.clasificar(new Respuesta(status, json.createObjectNode().put("code", codigo)
                .put("message", mensaje).put("retryable", false).put("correlation_id", Uuid7.nuevo().toString())));
    }
}
