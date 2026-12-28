package com.renaser.crm.renaser_crm.conversationclient;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lo que la consola necesita del servicio de conversación para atender (spec 011, research R2): una lista
 * cerrada de llamadas a {@code /v1}, siempre con la credencial de servicio del CRM. El bot es la autoridad de
 * mensajes, historial y toma; esto no guarda nada.
 *
 * <p>Tres resultados, para que el proxy no los confunda:
 * <ul>
 *   <li>{@link Respuesta}: el bot contestó (2xx o un error de dominio con su {@code code});</li>
 *   <li>{@link CredencialRechazada}: el bot no acepta la credencial del CRM (401, o 403 por permiso o cuenta);</li>
 *   <li>{@link NoDisponible}: no hubo respuesta útil (red, timeout, 5xx o fuera de contrato).</li>
 * </ul>
 *
 * <p>En {@code dev} sin bandeja configurada se usa {@link BandejaFalsa} (principio VI); fuera de {@code dev} y
 * apagada, toda llamada es {@link NoDisponible}.
 */
public interface BandejaConversacion {

    /** Respuesta del bot ya leída. {@code cuerpo} es JSON (nunca null en un 2xx). */
    record Respuesta(int status, JsonNode cuerpo) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }

        /** El {@code code} del error del bot, o null. */
        public String codigo() {
            return cuerpo != null && cuerpo.path("code").isString() ? cuerpo.path("code").asString() : null;
        }
    }

    /** El bot no respondió o respondió algo que no se puede usar. Nunca lleva la credencial ni el cuerpo. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /** El bot rechazó la credencial de servicio del CRM o el operador «consola» (vencida, revocada o sin permiso). */
    final class CredencialRechazada extends RuntimeException {
        public final int status;
        public final String codigo;

        public CredencialRechazada(int status, String codigo) {
            super("credencial rechazada por el bot: " + status + " " + codigo);
            this.status = status;
            this.codigo = codigo;
        }
    }

    /** 403 del bot que son de la conversación y no de la credencial: pasan al proxy como error de dominio. */
    Set<String> PROHIBIDOS_DE_DOMINIO = Set.of("operador_no_responsable", "sin_autorizacion", "responsable_ajeno");

    /** La cuenta de WhatsApp del bot que atiende la consola (la pone el CRM; el navegador nunca la elige). */
    UUID cuenta();

    /** El operador «consola» del bot («Consola del equipo»): en su nombre se toma, se responde y se asigna. */
    UUID operador();

    /** {@code GET /v1/cuentas}. */
    Respuesta cuentas();

    /** {@code GET /v1/conversaciones}; {@code filtros} solo admite los de {@link #FILTROS}. */
    Respuesta conversaciones(UUID cuenta, Map<String, String> filtros);

    /** Los filtros de la lista que conoce el bot. */
    java.util.List<String> FILTROS = java.util.List.of("state", "pending", "postulantes", "search", "telefonos", "no_leidas",
            "archivadas", "cursor", "limit", "canal", "cuenta_red");

    /** {@code PATCH /v1/conversaciones/{id}/marcas}: leída, archivada o fijada (spec 052). */
    Respuesta marcar(UUID conversacion, JsonNode cambio);

    /** {@code GET /v1/conversaciones/{id}/mensajes}. */
    Respuesta mensajes(UUID conversacion, String cursor, Integer limit);

    /**
     * {@code GET /v1/conversaciones/{id}/pase} (spec 042, R19): por qué la conversación espera a una persona, con su resumen de 3 líneas. Un
     * bot (o un cliente) que no lo maneja responde que no está disponible y la ficha sigue sin tarjeta.
     */
    default Respuesta pase(UUID conversacion) {
        throw new NoDisponible("este cliente del bot no maneja el pase a humano");
    }

    /**
     * {@code GET /v1/conversaciones/{id}/scorecard} (spec 043, R24): el puntaje del coach de la conversación, tal cual lo da el bot. Un bot que no
     * lo maneja responde que no está disponible y la consola muestra «sin calificar».
     */
    default Respuesta scorecard(UUID conversacion) {
        throw new NoDisponible("este cliente del bot no maneja el puntaje del coach");
    }

    /**
     * {@code GET /v1/coach/resumen-semana} (spec 043, FR-18): promedios de scorecards, objeciones y motivos de pase de la semana de una marca, sin
     * teléfonos ni texto de mensajes. Un bot que no lo maneja responde que no está disponible y el informe sale solo con las cifras del CRM.
     */
    default Respuesta coachResumenSemana(UUID marca, java.time.LocalDate desde, java.time.LocalDate hasta) {
        throw new NoDisponible("este cliente del bot no maneja el resumen del coach");
    }

    /**
     * {@code GET /v1/conversaciones/{id}/archivos} (spec 053): si a ese chat se le puede mandar un archivo ahora. Un bot anterior no conoce la ruta:
     * contesta 404 sin {@code code}.
     */
    default Respuesta permisoDeArchivos(UUID conversacion) {
        throw new NoDisponible("este cliente del bot no maneja los archivos del chat");
    }

    /** {@code POST /v1/conversaciones/vigentes} (spec 053): de esas conversaciones (hasta 200), las que siguen en el historial. */
    default Respuesta vigentes(java.util.Collection<UUID> conversaciones) {
        throw new NoDisponible("este cliente del bot no maneja los archivos del chat");
    }

    /**
     * {@code POST /v1/conversaciones/{id}/mensajes/{mensaje}/seguir} (spec 053): dejar de esperar la confirmación de un mensaje del equipo. No lo
     * vuelve a mandar. Un bot anterior no conoce la ruta: contesta 404 sin {@code code}.
     */
    default Respuesta seguirSinEsperar(UUID conversacion, UUID mensaje) {
        throw new NoDisponible("este cliente del bot no maneja los envíos en duda");
    }

    /** {@code POST /v1/conversaciones/{id}/mensajes} con {@code Idempotency-Key}. */
    Respuesta enviar(UUID conversacion, JsonNode solicitud, String clave);

    /** {@code POST /v1/conversaciones/{id}/atencion} con {@code Idempotency-Key}. */
    Respuesta atencion(UUID conversacion, JsonNode comando, String clave);

    /** {@code GET /v1/plantillas}: plantillas aprobadas de servicio, vigentes. */
    Respuesta plantillas(UUID cuenta);

    /** {@code GET /v1/seguimientos} con los filtros opcionales de la spec 011. */
    Respuesta seguimientos(UUID cuenta, UUID conversacion, Boolean abiertos, String cursor, Integer limit);

    /** {@code POST /v1/seguimientos} con {@code Idempotency-Key}. */
    Respuesta crearSeguimiento(JsonNode cuerpo, String clave);

    /** {@code PATCH /v1/seguimientos/{id}} con {@code Idempotency-Key}. */
    Respuesta cambiarSeguimiento(UUID id, JsonNode cuerpo, String clave);

    /** {@code GET /v1/metricas}. */
    Respuesta metricas(UUID cuenta, String desde, String hasta);

    /** {@code GET /v1/calendario}: horario y topes de contacto por persona de la cuenta (spec 012). */
    Respuesta calendario(UUID cuenta);

    /** {@code PUT /v1/calendario} con {@code Idempotency-Key}: cambia horario y topes; lleva la revisión esperada. */
    Respuesta cambiarCalendario(UUID cuenta, JsonNode cambio, String clave);

    /** {@code GET /v1/calendario/decisiones}: lo reprogramado o suprimido de una conversación, con su motivo. */
    Respuesta decisionesCalendario(UUID cuenta, UUID conversacion, String cursor);

    /** {@code GET /v1/contactos}: una página (hasta 1000) de quienes le escribieron al bot por WhatsApp (spec 024). */
    Respuesta contactos(String cursor);

    /**
     * {@code GET /v1/contactos?account_id=<cuenta>&solo_cuenta=true}: solo quienes le escribieron a ese número, sin
     * juntar los demás del ámbito (spec 025). Sin {@code cuentaId} es la de siempre.
     */
    default Respuesta contactos(String cursor, UUID cuentaId) {
        return contactos(cursor);
    }

    /** {@code GET /v1/numeros}: los números de WhatsApp del bot (spec 025). El token nunca viene. */
    Respuesta numeros();

    /** {@code POST /v1/numeros/conectar} con {@code Idempotency-Key}: pasa el code del registro integrado de Meta. */
    Respuesta conectarNumero(JsonNode cuerpo, String clave);

    /** {@code PATCH /v1/numeros/{id}} con {@code If-Match: <revision>}. */
    Respuesta cambiarNumero(UUID id, long revision, JsonNode cambio);

    /** {@code POST /v1/numeros/{id}/comprobar}: revisa en Meta, solo leyendo, si el número está bien conectado. */
    Respuesta comprobarNumero(UUID id);

    /**
     * {@code GET /v1/numeros/{id}/plantillas}: las plantillas de la cuenta de WhatsApp de ese número, leídas en Meta por el
     * bot con el token de esa cuenta (spec 032). {@code items} va como lo entrega Graph.
     */
    default Respuesta plantillasDeNumero(UUID id) {
        throw new NoDisponible("este cliente del bot no maneja las plantillas de un número");
    }

    /** {@code POST /v1/numeros/{id}/plantillas}: crea la plantilla (en la forma de Graph) en la cuenta de ese número. */
    default Respuesta crearPlantillaDeNumero(UUID id, JsonNode plantilla) {
        throw new NoDisponible("este cliente del bot no maneja las plantillas de un número");
    }

    /** {@code POST /v1/recorridos/{campana}/flujos/{flujo}/simular} (spec 039): lo que haría el flujo vigente, sin enviar ni escribir. */
    default Respuesta simularFlujo(UUID campana, String flujo) {
        throw new NoDisponible("este cliente del bot no maneja los flujos");
    }

    /** {@code GET /v1/recorridos/{campana}/flujos/{flujo}/ejecuciones?pagina=}: los pasos del flujo por persona (teléfono enmascarado). */
    default Respuesta ejecucionesDeFlujo(UUID campana, String flujo, int pagina) {
        throw new NoDisponible("este cliente del bot no maneja los flujos");
    }

    /** {@code POST /v1/recorridos/{campana}/flujos/{flujo}/ejecutar} con {@code Idempotency-Key}: ejecuta de verdad para una persona. */
    default Respuesta ejecutarFlujo(UUID campana, String flujo, UUID recorrido, String clave) {
        throw new NoDisponible("este cliente del bot no maneja los flujos");
    }

    /** {@code GET /v1/recorridos/{campana}/personas}: a quién se puede ejecutar un flujo de prueba (teléfono enmascarado). */
    default Respuesta personasDelRecorrido(UUID campana) {
        throw new NoDisponible("este cliente del bot no maneja los flujos");
    }

    /** {@code POST /v1/clientes/aplicar} (spec 040, C8): altas y bajas de clientes de un número, idempotentes. */
    default Respuesta aplicarClientes(JsonNode cuerpo) {
        throw new NoDisponible("este cliente del bot no maneja los clientes por número");
    }

    /** {@code POST /v1/clientes/reconciliar} (spec 040, C8): reemplaza la lista de clientes de ese número. */
    default Respuesta reconciliarClientes(JsonNode cuerpo) {
        throw new NoDisponible("este cliente del bot no maneja los clientes por número");
    }

    /** {@code GET /v1/historial} (spec 040, C8): los mensajes de una persona en las cuentas dadas, juntos y por hora. */
    default Respuesta historial(String interlocutor, java.util.List<UUID> cuentas, String cursor, int limite) {
        throw new NoDisponible("este cliente del bot no maneja el historial único");
    }

    /**
     * {@code GET /v1/agente/acciones} (spec 041, C-08): las acciones que el agente hizo con una persona en esas cuentas entre dos horas, para
     * mezclarlas en su historial. Un bot sin agente (o un cliente que no lo maneja) responde que no está disponible y el historial sigue igual.
     */
    default Respuesta accionesDelAgente(String interlocutor, java.util.List<UUID> cuentas, String desde, String hasta, int limite) {
        throw new NoDisponible("este cliente del bot no maneja las acciones del agente");
    }

    /** {@code GET /v1/agente/mediciones} (spec 041, C-09): tiempos y descartes del agente, solo lectura. */
    default Respuesta medicionesDelAgente(UUID cuentaId) {
        throw new NoDisponible("este cliente del bot no maneja las mediciones del agente");
    }

    /** {@code GET /v1/capturas?estado=PENDIENTE} (spec 042, R22): las capturas de pago que esperan a una persona del equipo. */
    default Respuesta capturasPendientes() {
        throw new NoDisponible("este cliente del bot no maneja las capturas de pago");
    }

    /** {@code GET /v1/capturas/{id}}. */
    default Respuesta captura(UUID id) {
        throw new NoDisponible("este cliente del bot no maneja las capturas de pago");
    }

    /** {@code GET /v1/capturas/{id}/archivo}: los bytes y su tipo; {@code null} si no hay archivo. */
    default Archivo archivoDeCaptura(UUID id) {
        throw new NoDisponible("este cliente del bot no maneja las capturas de pago");
    }

    /** {@code POST /v1/capturas/{id}/resolver} con {@code Idempotency-Key}: {@code {estado, por, nota}}. */
    default Respuesta resolverCaptura(UUID id, JsonNode cuerpo, String clave) {
        throw new NoDisponible("este cliente del bot no maneja las capturas de pago");
    }

    /** Un archivo tal como lo sirve el bot. */
    record Archivo(byte[] bytes, String tipo) {
    }

    /**
     * {@code GET /v1/conversaciones/{id}/mensajes/{mensaje}/medio} (spec 048): el archivo que mandó la persona, en streaming.
     * Un 404, 413 u otro 4xx y un 503 del bot vuelven con su {@code status} y su cuerpo; quien lo recibe copia todo y cierra
     * {@code cuerpo}.
     *
     * @param tipo        {@code Content-Type} del bot
     * @param longitud    {@code Content-Length} del bot, o {@code null}
     * @param disposicion {@code Content-Disposition} del bot, o {@code null}
     * @param clase       {@code X-Medio-Clase} del bot (image, video, audio, sticker, document), o {@code null} si es un bot anterior (spec 055)
     */
    record Medio(int status, String tipo, String longitud, String disposicion, String clase, java.io.InputStream cuerpo) {
    }

    default Medio medio(UUID conversacion, UUID mensaje) {
        throw new NoDisponible("este cliente del bot no maneja los archivos de los mensajes");
    }

    /**
     * Cliente HTTP real. Mismas reglas que {@link ConversationClient}: HTTPS salvo loopback, solo el origen,
     * sin redirecciones, HTTP/1.1 explícito y un timeout corto. Nunca reintenta por su cuenta: quien reintenta
     * (la consola) repite la misma {@code Idempotency-Key} con el mismo cuerpo.
     */
    final class Http implements BandejaConversacion {
        private static final int MAX_BYTES = 4 * 1024 * 1024;
        private final URI base;
        private final String token;
        private final Duration timeout;
        private final UUID cuentaFija;
        private final UUID operadorFijo;
        private final ObjectMapper json;
        private final HttpClient http;
        /** Lo que dijo {@code GET /v1/consola}; se vuelve a preguntar si el bot rechaza la credencial. */
        private volatile UUID[] consola;

        public Http(String baseUrl, String token, BandejaPropiedades p, ObjectMapper json) {
            this(baseUrl, token, Duration.ofMillis(p.timeoutMs()), p.cuentaId(), p.operadorId(), json);
        }

        /**
         * {@code cuenta} y {@code operador} pueden ir vacíos (lo normal): se le preguntan al bot en la primera llamada,
         * así el CRM no necesita variables propias de la bandeja.
         */
        public Http(String baseUrl, String token, Duration timeout, UUID cuenta, UUID operador, ObjectMapper json) {
            URI uri = URI.create(baseUrl == null ? "" : baseUrl.trim());
            boolean local = Set.of("localhost", "127.0.0.1", "::1", "[::1]").contains(uri.getHost());
            if (!"https".equals(uri.getScheme()) && !(local && "http".equals(uri.getScheme()))) {
                throw new IllegalArgumentException("La bandeja requiere HTTPS hacia el bot; HTTP solo en loopback");
            }
            if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                    || !(uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
                throw new IllegalArgumentException("Configure solo el origen del servicio de conversación");
            }
            if (token == null || token.isBlank() || timeout.isNegative() || timeout.isZero() || timeout.toSeconds() > 10) {
                throw new IllegalArgumentException("Credencial y timeout (≤10 s) de la bandeja requeridos");
            }
            this.base = URI.create(uri.getScheme() + "://" + uri.getRawAuthority());
            this.token = token;
            this.timeout = timeout;
            this.cuentaFija = cuenta;
            this.operadorFijo = operador;
            this.json = json;
            this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(timeout)
                    .followRedirects(HttpClient.Redirect.NEVER).build();
        }

        @Override
        public UUID cuenta() {
            return cuentaFija != null ? cuentaFija : consola()[0];
        }

        @Override
        public UUID operador() {
            return operadorFijo != null ? operadorFijo : consola()[1];
        }

        /** {@code GET /v1/consola}: la cuenta y el operador «consola» de esta credencial, según el bot. */
        private UUID[] consola() {
            UUID[] vigente = consola;
            if (vigente != null) return vigente;
            Respuesta r = llamar("GET", "/v1/consola", Map.of(), null, null);
            if (!r.ok()) {
                // 404 consola_no_configurada: el bot aún no dejó lista la consola (lo hace solo, cada minuto).
                throw new CredencialRechazada(r.status(), r.codigo());
            }
            try {
                vigente = new UUID[] {UUID.fromString(r.cuerpo().path("account_id").asString()),
                        UUID.fromString(r.cuerpo().path("operador_id").asString())};
            } catch (RuntimeException e) {
                throw new NoDisponible("respuesta de /v1/consola fuera de contrato");
            }
            consola = vigente;
            return vigente;
        }

        @Override
        public Respuesta cuentas() {
            return llamar("GET", "/v1/cuentas", Map.of(), null, null);
        }

        @Override
        public Respuesta conversaciones(UUID cuenta, Map<String, String> filtros) {
            var q = new LinkedHashMap<String, String>();
            q.put("account_id", cuenta.toString());
            for (String k : FILTROS) {
                if (filtros.get(k) != null) q.put(k, filtros.get(k));
            }
            return llamar("GET", "/v1/conversaciones", q, null, null);
        }

        @Override
        public Respuesta mensajes(UUID conversacion, String cursor, Integer limit) {
            var q = new LinkedHashMap<String, String>();
            if (cursor != null) q.put("cursor", cursor);
            if (limit != null) q.put("limit", limit.toString());
            return llamar("GET", "/v1/conversaciones/" + conversacion + "/mensajes", q, null, null);
        }

        @Override
        public Respuesta pase(UUID conversacion) {
            return llamar("GET", "/v1/conversaciones/" + conversacion + "/pase", Map.of(), null, null);
        }

        @Override
        public Respuesta scorecard(UUID conversacion) {
            return llamar("GET", "/v1/conversaciones/" + conversacion + "/scorecard", Map.of(), null, null);
        }

        @Override
        public Respuesta coachResumenSemana(UUID marca, java.time.LocalDate desde, java.time.LocalDate hasta) {
            return llamar("GET", "/v1/coach/resumen-semana", Map.of("marca_id", marca.toString(), "desde", desde.toString(), "hasta", hasta.toString(), "incluir_ganadoras", "false"),
                    null, null);
        }

        @Override
        public Respuesta enviar(UUID conversacion, JsonNode solicitud, String clave) {
            return llamar("POST", "/v1/conversaciones/" + conversacion + "/mensajes", Map.of(), solicitud, clave);
        }

        @Override
        public Respuesta permisoDeArchivos(UUID conversacion) {
            return llamar("GET", "/v1/conversaciones/" + conversacion + "/archivos", Map.of(), null, null);
        }

        @Override
        public Respuesta vigentes(java.util.Collection<UUID> conversaciones) {
            var cuerpo = json.createObjectNode();
            var ids = cuerpo.putArray("ids");
            conversaciones.forEach(c -> ids.add(c.toString()));
            return llamar("POST", "/v1/conversaciones/vigentes", Map.of(), cuerpo, null);
        }

        @Override
        public Respuesta seguirSinEsperar(UUID conversacion, UUID mensaje) {
            return llamar("POST", "/v1/conversaciones/" + conversacion + "/mensajes/" + mensaje + "/seguir", Map.of(),
                    json.createObjectNode().put("operador_id", operador().toString()), null);
        }

        @Override
        public Respuesta marcar(UUID conversacion, JsonNode cambio) {
            return llamar("PATCH", "/v1/conversaciones/" + conversacion + "/marcas", Map.of(), cambio, null);
        }

        @Override
        public Respuesta atencion(UUID conversacion, JsonNode comando, String clave) {
            return llamar("POST", "/v1/conversaciones/" + conversacion + "/atencion", Map.of(), comando, clave);
        }

        @Override
        public Respuesta plantillas(UUID cuenta) {
            return llamar("GET", "/v1/plantillas", Map.of("account_id", cuenta.toString()), null, null);
        }

        @Override
        public Respuesta seguimientos(UUID cuenta, UUID conversacion, Boolean abiertos, String cursor, Integer limit) {
            var q = new LinkedHashMap<String, String>();
            q.put("account_id", cuenta.toString());
            if (conversacion != null) q.put("conversation_id", conversacion.toString());
            if (abiertos != null) q.put("abiertos", abiertos.toString());
            if (cursor != null) q.put("cursor", cursor);
            if (limit != null) q.put("limit", limit.toString());
            return llamar("GET", "/v1/seguimientos", q, null, null);
        }

        @Override
        public Respuesta crearSeguimiento(JsonNode cuerpo, String clave) {
            return llamar("POST", "/v1/seguimientos", Map.of(), cuerpo, clave);
        }

        @Override
        public Respuesta cambiarSeguimiento(UUID id, JsonNode cuerpo, String clave) {
            return llamar("PATCH", "/v1/seguimientos/" + id, Map.of(), cuerpo, clave);
        }

        @Override
        public Respuesta metricas(UUID cuenta, String desde, String hasta) {
            var q = new LinkedHashMap<String, String>();
            q.put("account_id", cuenta.toString());
            if (desde != null) q.put("desde", desde);
            if (hasta != null) q.put("hasta", hasta);
            return llamar("GET", "/v1/metricas", q, null, null);
        }

        @Override
        public Respuesta calendario(UUID cuenta) {
            return llamar("GET", "/v1/calendario", Map.of("account_id", cuenta.toString()), null, null);
        }

        @Override
        public Respuesta cambiarCalendario(UUID cuenta, JsonNode cambio, String clave) {
            return llamar("PUT", "/v1/calendario", Map.of("account_id", cuenta.toString()), cambio, clave);
        }

        @Override
        public Respuesta decisionesCalendario(UUID cuenta, UUID conversacion, String cursor) {
            var q = new LinkedHashMap<String, String>();
            q.put("account_id", cuenta.toString());
            q.put("conversation_id", conversacion.toString());
            if (cursor != null) q.put("cursor", cursor);
            return llamar("GET", "/v1/calendario/decisiones", q, null, null);
        }

        @Override
        public Respuesta contactos(String cursor) {
            return contactos(cursor, null);
        }

        @Override
        public Respuesta contactos(String cursor, UUID cuentaId) {
            var q = new LinkedHashMap<String, String>();
            q.put("account_id", (cuentaId != null ? cuentaId : cuenta()).toString());
            if (cuentaId != null) q.put("solo_cuenta", "true");
            q.put("limit", "1000");
            if (cursor != null) q.put("cursor", cursor);
            return llamar("GET", "/v1/contactos", q, null, null);
        }

        @Override
        public Respuesta aplicarClientes(JsonNode cuerpo) {
            return llamar("POST", "/v1/clientes/aplicar", Map.of(), cuerpo, null);
        }

        @Override
        public Respuesta reconciliarClientes(JsonNode cuerpo) {
            return llamar("POST", "/v1/clientes/reconciliar", Map.of(), cuerpo, null);
        }

        @Override
        public Respuesta historial(String interlocutor, java.util.List<UUID> cuentas, String cursor, int limite) {
            StringBuilder ruta = new StringBuilder("/v1/historial?interlocutor=").append(URLEncoder.encode(interlocutor, StandardCharsets.UTF_8))
                    .append("&limit=").append(limite);
            cuentas.forEach(c -> ruta.append("&cuentas=").append(c));
            if (cursor != null) ruta.append("&cursor=").append(URLEncoder.encode(cursor, StandardCharsets.UTF_8));
            return llamar("GET", ruta.toString(), Map.of(), null, null);
        }

        @Override
        public Respuesta accionesDelAgente(String interlocutor, java.util.List<UUID> cuentas, String desde, String hasta, int limite) {
            StringBuilder ruta = new StringBuilder("/v1/agente/acciones?interlocutor=").append(URLEncoder.encode(interlocutor, StandardCharsets.UTF_8))
                    .append("&limit=").append(limite);
            cuentas.forEach(c -> ruta.append("&cuentas=").append(c));
            if (desde != null) ruta.append("&desde=").append(URLEncoder.encode(desde, StandardCharsets.UTF_8));
            if (hasta != null) ruta.append("&hasta=").append(URLEncoder.encode(hasta, StandardCharsets.UTF_8));
            return llamar("GET", ruta.toString(), Map.of(), null, null);
        }

        @Override
        public Respuesta medicionesDelAgente(UUID cuentaId) {
            // El bot mide por número: account_id es obligatorio (si no, 422).
            return llamar("GET", "/v1/agente/mediciones", Map.of("account_id", cuentaId.toString()), null, null);
        }

        @Override
        public Respuesta capturasPendientes() {
            return llamar("GET", "/v1/capturas", Map.of("estado", "PENDIENTE"), null, null);
        }

        @Override
        public Respuesta captura(UUID id) {
            return llamar("GET", "/v1/capturas/" + id, Map.of(), null, null);
        }

        @Override
        public Archivo archivoDeCaptura(UUID id) {
            var peticion = HttpRequest.newBuilder(base.resolve("/v1/capturas/" + id + "/archivo")).timeout(timeout)
                    .header("Authorization", "Bearer " + token).GET().build();
            try {
                HttpResponse<byte[]> r = http.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
                if (r.statusCode() == 404) return null;
                // El mismo criterio que el resto: credencial rechazada y caídas se distinguen de un archivo que no está.
                clasificar(new Respuesta(r.statusCode(), json.createObjectNode()));
                if (r.statusCode() / 100 != 2 || r.body() == null || r.body().length > MAX_BYTES) {
                    throw new NoDisponible("el bot no dio el archivo de la captura");
                }
                return new Archivo(r.body(), r.headers().firstValue("Content-Type").orElse("application/octet-stream"));
            } catch (IOException e) {
                throw new NoDisponible("sin respuesta del bot (" + e.getClass().getSimpleName() + ")");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NoDisponible("interrumpido");
            }
        }

        @Override
        public Medio medio(UUID conversacion, UUID mensaje) {
            var peticion = HttpRequest.newBuilder(base.resolve("/v1/conversaciones/" + conversacion + "/mensajes/" + mensaje + "/medio"))
                    .timeout(timeout).header("Authorization", "Bearer " + token).GET().build();
            HttpResponse<java.io.InputStream> r;
            try {
                // El timeout corre hasta recibir las cabeceras; el cuerpo se copia a medida que llega, sin cargarlo en memoria.
                r = http.send(peticion, HttpResponse.BodyHandlers.ofInputStream());
            } catch (IOException e) {
                throw new NoDisponible("sin respuesta del bot (" + e.getClass().getSimpleName() + ")");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NoDisponible("interrumpido");
            }
            int status = r.statusCode();
            boolean propaga = status / 100 == 2 || status == 503 || (status / 100 == 4 && status != 401 && status != 403);
            if (!propaga) {
                try {
                    r.body().close();
                } catch (IOException ignorado) {
                    // ya se va a descartar
                }
                try {
                    clasificar(new Respuesta(status, json.createObjectNode()));
                } catch (CredencialRechazada e) {
                    consola = null;
                    throw e;
                }
                throw new NoDisponible("el bot respondió " + status);
            }
            return new Medio(status, r.headers().firstValue("Content-Type").orElse("application/octet-stream"),
                    r.headers().firstValue("Content-Length").orElse(null), r.headers().firstValue("Content-Disposition").orElse(null),
                    r.headers().firstValue("X-Medio-Clase").orElse(null), r.body());
        }

        @Override
        public Respuesta resolverCaptura(UUID id, JsonNode cuerpo, String clave) {
            return llamar("POST", "/v1/capturas/" + id + "/resolver", Map.of(), cuerpo, clave);
        }

        @Override
        public Respuesta numeros() {
            return llamar("GET", "/v1/numeros", Map.of(), null, null);
        }

        @Override
        public Respuesta conectarNumero(JsonNode cuerpo, String clave) {
            return llamar("POST", "/v1/numeros/conectar", Map.of(), cuerpo, clave);
        }

        @Override
        public Respuesta cambiarNumero(UUID id, long revision, JsonNode cambio) {
            return llamar("PATCH", "/v1/numeros/" + id, Map.of(), cambio, null, Map.of("If-Match", Long.toString(revision)));
        }

        @Override
        public Respuesta comprobarNumero(UUID id) {
            return llamar("POST", "/v1/numeros/" + id + "/comprobar", Map.of(), null, null);
        }

        @Override
        public Respuesta plantillasDeNumero(UUID id) {
            return llamar("GET", "/v1/numeros/" + id + "/plantillas", Map.of(), null, null);
        }

        @Override
        public Respuesta crearPlantillaDeNumero(UUID id, JsonNode plantilla) {
            return llamar("POST", "/v1/numeros/" + id + "/plantillas", Map.of(), plantilla, null);
        }

        @Override
        public Respuesta simularFlujo(UUID campana, String flujo) {
            return llamar("POST", rutaDeFlujo(campana, flujo) + "/simular", Map.of(), null, null);
        }

        @Override
        public Respuesta ejecucionesDeFlujo(UUID campana, String flujo, int pagina) {
            return llamar("GET", rutaDeFlujo(campana, flujo) + "/ejecuciones", Map.of("pagina", Integer.toString(pagina)),
                    null, null);
        }

        @Override
        public Respuesta ejecutarFlujo(UUID campana, String flujo, UUID recorrido, String clave) {
            return llamar("POST", rutaDeFlujo(campana, flujo) + "/ejecutar", Map.of(),
                    json.createObjectNode().put("recorrido_id", recorrido.toString()), clave);
        }

        @Override
        public Respuesta personasDelRecorrido(UUID campana) {
            return llamar("GET", "/v1/recorridos/" + campana + "/personas", Map.of(), null, null);
        }

        /** El id del flujo va en la ruta: solo letras minúsculas, números y guiones bajos (nunca un {@code /} ni un {@code ..}). */
        private static String rutaDeFlujo(UUID campana, String flujo) {
            if (flujo == null || !flujo.matches("^[a-z0-9_]{1,32}$")) {
                throw new IllegalArgumentException("El identificador del flujo no es válido");
            }
            return "/v1/recorridos/" + campana + "/flujos/" + flujo;
        }

        private Respuesta llamar(String metodo, String ruta, Map<String, String> query, JsonNode cuerpo, String clave) {
            return llamar(metodo, ruta, query, cuerpo, clave, Map.of());
        }

        private Respuesta llamar(String metodo, String ruta, Map<String, String> query, JsonNode cuerpo, String clave,
                                 Map<String, String> cabeceras) {
            StringJoiner qs = new StringJoiner("&", "?", "").setEmptyValue("");
            query.forEach((k, v) -> qs.add(k + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8)));
            var peticion = HttpRequest.newBuilder(base.resolve(ruta + qs)).timeout(timeout)
                    .header("Authorization", "Bearer " + token)
                    .header("Accept", "application/json");
            if (clave != null) peticion.header("Idempotency-Key", clave);
            cabeceras.forEach(peticion::header);
            if (cuerpo != null) {
                peticion.header("Content-Type", "application/json").method(metodo,
                        HttpRequest.BodyPublishers.ofString(json.writeValueAsString(cuerpo), StandardCharsets.UTF_8));
            } else {
                peticion.method(metodo, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<byte[]> r;
            try {
                r = http.send(peticion.build(), HttpResponse.BodyHandlers.ofByteArray());
            } catch (IOException e) {
                throw new NoDisponible("sin respuesta del bot (" + e.getClass().getSimpleName() + ")");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NoDisponible("interrumpido");
            }
            try {
                return interpretar(r.statusCode(), r.body());
            } catch (CredencialRechazada e) {
                consola = null; // credencial rotada u operador rehecho: se vuelve a preguntar
                throw e;
            }
        }

        private Respuesta interpretar(int status, byte[] cuerpo) {
            JsonNode leido = null;
            if (cuerpo != null && cuerpo.length > 0 && cuerpo.length <= MAX_BYTES) {
                try {
                    leido = json.readTree(cuerpo);
                } catch (RuntimeException ignorado) {
                    // Fuera de contrato: se decide abajo por el estado.
                }
            }
            return clasificar(new Respuesta(status, leido));
        }
    }

    /** Las mismas reglas para el cliente real y para el falso: qué es credencial, qué es caída, qué es dominio. */
    static Respuesta clasificar(Respuesta r) {
        // Meta no contestó al bot al conectar o comprobar un número (spec 025): es un error de dominio con su código, no
        // una caída del bot.
        if (r.status() == 503 && "meta_no_disponible".equals(r.codigo())) {
            return r;
        }
        if (r.status() >= 500 || (r.status() >= 300 && r.status() < 400)) {
            throw new NoDisponible("el bot respondió " + r.status());
        }
        // Set.of no admite contains(null): un 403 sin código es de credencial.
        if (r.status() == 401 || (r.status() == 403 && (r.codigo() == null || !PROHIBIDOS_DE_DOMINIO.contains(r.codigo())))) {
            throw new CredencialRechazada(r.status(), r.codigo());
        }
        if (r.ok() && (r.cuerpo() == null || !r.cuerpo().isObject())) {
            throw new NoDisponible("respuesta del bot fuera de contrato");
        }
        return r;
    }

    /**
     * Elige la implementación al arrancar. Con conexión con el bot (la dirección y la credencial de los envíos) y sin
     * {@code habilitada=false}, la real (también en {@code dev}, para probar contra el bot local); sin conexión en
     * {@code dev}, la falsa; sin conexión fuera de {@code dev} o apagada, una que siempre dice «no disponible».
     */
    @Configuration
    class Configuracion {
        @Bean
        BandejaConversacion bandejaConversacion(BandejaPropiedades p, Environment entorno, ObjectMapper json, Clock reloj,
                @Value("${renaser.conversacion.envios.base-url:}") String baseUrl,
                @Value("${renaser.conversacion.envios.token:}") String tokenEnvios) {
            p.validar();
            String token = p.credencial(tokenEnvios);
            boolean conexion = baseUrl != null && !baseUrl.isBlank() && token != null && !token.isBlank();
            if (p.exigida() && !conexion) {
                throw new IllegalArgumentException("La bandeja encendida necesita RENASER_CONVERSACION_ENVIOS_BASE_URL"
                        + " y RENASER_CONVERSACION_ENVIOS_TOKEN (la conexión con el bot)");
            }
            if (conexion && !p.apagada()) {
                return new Http(baseUrl, token, p, json);
            }
            if (entorno.matchesProfiles("dev")) {
                return new BandejaFalsa(p, json, reloj);
            }
            return new Apagada(p);
        }
    }

    /** Sin configurar fuera de {@code dev}: la consola dice «sin conexión con el bot» y nada más. */
    final class Apagada implements BandejaConversacion {
        private final BandejaPropiedades p;

        public Apagada(BandejaPropiedades p) {
            this.p = p;
        }

        private static RuntimeException no() {
            return new NoDisponible("bandeja apagada (RENASER_CONVERSACION_BANDEJA_HABILITADA=false)");
        }

        @Override public UUID cuenta() { return p.cuentaId(); }
        @Override public UUID operador() { return p.operadorId(); }
        @Override public Respuesta cuentas() { throw no(); }
        @Override public Respuesta conversaciones(UUID cuenta, Map<String, String> filtros) { throw no(); }
        @Override public Respuesta mensajes(UUID conversacion, String cursor, Integer limit) { throw no(); }
        @Override public Respuesta enviar(UUID conversacion, JsonNode solicitud, String clave) { throw no(); }
        @Override public Respuesta marcar(UUID conversacion, JsonNode cambio) { throw no(); }
        @Override public Respuesta atencion(UUID conversacion, JsonNode comando, String clave) { throw no(); }
        @Override public Respuesta plantillas(UUID cuenta) { throw no(); }
        @Override public Respuesta seguimientos(UUID cuenta, UUID conversacion, Boolean abiertos, String cursor, Integer limit) { throw no(); }
        @Override public Respuesta crearSeguimiento(JsonNode cuerpo, String clave) { throw no(); }
        @Override public Respuesta cambiarSeguimiento(UUID id, JsonNode cuerpo, String clave) { throw no(); }
        @Override public Respuesta metricas(UUID cuenta, String desde, String hasta) { throw no(); }
        @Override public Respuesta calendario(UUID cuenta) { throw no(); }
        @Override public Respuesta cambiarCalendario(UUID cuenta, JsonNode cambio, String clave) { throw no(); }
        @Override public Respuesta decisionesCalendario(UUID cuenta, UUID conversacion, String cursor) { throw no(); }
        @Override public Respuesta contactos(String cursor) { throw no(); }
        @Override public Respuesta numeros() { throw no(); }
        @Override public Respuesta conectarNumero(JsonNode cuerpo, String clave) { throw no(); }
        @Override public Respuesta cambiarNumero(UUID id, long revision, JsonNode cambio) { throw no(); }
        @Override public Respuesta comprobarNumero(UUID id) { throw no(); }
    }
}
