package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Traduce un envío del CRM ({@link PeticionEnvio}: agenda, menú y botones del bot, inscripción,
 * recordatorio, consola) a la {@code SolicitudEnvio} del contrato
 * ({@code POST /v1/envios} de {@code contracts/openapi-chatbot-integration.yaml}) (T023).
 *
 * <p><b>Determinista.</b> Todo sale de la clave lógica y del instante lógico de la petición
 * ({@link PeticionEnvio#clave()}, {@link PeticionEnvio#momento()}): repetir el mismo envío produce
 * exactamente la misma solicitud, con el mismo {@code request_id}, y el servicio la deduplica.
 * Por eso aquí no se lee el reloj salvo para peticiones sin clave (consola), que no son repetibles.
 *
 * <p><b>Lo que el contrato no expresa no se aproxima.</b> Lo que no cabe (un PNG demasiado grande,
 * un menú sin opciones) lanza {@link NoTraducible}: es preferible que el envío falle a la vista a
 * mandar otra cosa. La entrada con QR viaja como plantilla con {@code header_image} y el menú de
 * lista como {@code interactive} con {@code rows}.
 *
 * <p>El sujeto y la autorización del contrato son referencias del CRM, no pruebas de canal: el CRM
 * no conoce los ids del servicio nuevo. Se derivan de forma estable y el servicio debe volver a
 * pasar su propio gate (baja, ventana, plantilla) antes de despachar.
 */
@Component
public class SolicitudesEnvio {
    static final int MAX_BOTONES = 3, MAX_TITULO_BOTON = 20, MAX_CUERPO_INTERACTIVO = 1024, MAX_TEXTO = 4096;
    static final int MAX_FILAS = 10, MAX_TITULO_FILA = 24, MAX_DESCRIPCION_FILA = 72, MAX_IMAGEN = 524288;
    static final int MAX_PIE = 1024, MAX_NOMBRE_ARCHIVO = 240;

    /** El contrato no admite este contenido: no se manda nada en su lugar. */
    public static class NoTraducible extends RuntimeException {
        public final String motivo;
        public NoTraducible(String motivo) { super(motivo); this.motivo = motivo; }
    }

    /** Una solicitud lista para enviar; {@code parte} distingue el pin que sigue a un mensaje. */
    public record Solicitud(String parte, String clave, UUID requestId, ObjectNode cuerpo) { }

    private final JsonContrato c;
    private final Clock reloj;
    private final String ambito;
    private final String idioma;
    private final Duration vigenciaRespuesta;
    private final Duration vigenciaAgenda;

    public SolicitudesEnvio(JsonContrato c, Clock reloj,
            @Value("${renaser.conversacion.envios.ambito:renaser}") String ambito,
            @Value("${renaser.meta.idioma-plantillas:es}") String idioma,
            @Value("${renaser.conversacion.envios.vigencia-respuesta-min:15}") long vigenciaRespuestaMin,
            @Value("${renaser.conversacion.envios.vigencia-agenda-min:360}") long vigenciaAgendaMin) {
        this.c = c; this.reloj = reloj; this.ambito = ambito; this.idioma = idioma;
        this.vigenciaRespuesta = Duration.ofMinutes(vigenciaRespuestaMin);
        this.vigenciaAgenda = Duration.ofMinutes(vigenciaAgendaMin);
    }

    public List<Solicitud> traducir(PeticionEnvio p, UUID cuenta) {
        if (cuenta == null || cuenta.version() != 7) throw new NoTraducible("cuenta_no_configurada");
        if (p.telefono() == null || !p.telefono().matches("\\+[0-9]{5,20}")) throw new NoTraducible("telefono_invalido");
        // Sin clave (consola) no hay reintento automático que deduplicar: se identifica por sí sola.
        String clave = p.clave() != null ? p.clave() : "sin-clave:" + Uuid7.nuevo(reloj);
        Instant momento = (p.momento() != null ? p.momento() : reloj.instant()).truncatedTo(ChronoUnit.MILLIS);
        var lista = new ArrayList<Solicitud>();
        lista.add(solicitud("", clave, momento, cuenta, p, contenido(p)));
        if (p.ubicacion() != null) {
            // La plantilla de ubicación y el texto con pin son dos mensajes bajo una sola decisión.
            ObjectNode pin = c.json.createObjectNode().put("type", "location")
                    .put("latitude", p.ubicacion().lat()).put("longitude", p.ubicacion().lng());
            String nombre = recortar(p.ubicacion().nombre() == null || p.ubicacion().nombre().isBlank()
                    ? "Ubicación" : p.ubicacion().nombre(), 256);
            pin.put("name", nombre).put("address", nombre);
            lista.add(solicitud(":ubicacion", clave, momento, cuenta, p, pin));
        }
        return lista;
    }

    /** Origen del contrato. El detalle del CRM (MENU, AGENTE…) cabe en la clave y en el outbox. */
    static String origen(OrigenEnvio o) {
        return switch (o) {
            case AGENDA, ENTREGA_PAGADA -> "AGENDA";
            case INSCRIPCION -> "INSCRIPCION";
            case CONSOLA -> "MANUAL";
            // Responden a lo que la persona acaba de escribir o pedir: cuentan como respuesta.
            case AGENTE, FALLBACK, MENU, A_PEDIDO -> "RESPUESTA";
        };
    }

    private Solicitud solicitud(String parte, String clave, Instant momento, UUID cuenta, PeticionEnvio p, ObjectNode contenido) {
        // Identificadores solo de la clave: si el instante cambia (mensaje reprocesado más tarde), la
        // clave de idempotencia es la misma y el servicio responde 409 en lugar de enviar otra vez.
        UUID requestId = v7(Instant.EPOCH, "envio:" + clave + parte);
        String telefono = p.telefono().substring(1);
        ObjectNode n = c.json.createObjectNode();
        n.put("request_id", requestId.toString());
        n.put("account_id", cuenta.toString());
        n.put("origin", origen(p.origen()));
        // Spec 044, D-05: para qué es el envío; ausente, como siempre.
        if (p.proposito() != null) {
            n.put("purpose", p.proposito());
            if (p.propositoRef() != null) n.put("purpose_ref", p.propositoRef());
        }
        UUID conversacion = v7(Instant.EPOCH, "conversacion:" + cuenta + ":" + p.telefono());
        ObjectNode s = n.putObject("subject_ref");
        s.put("account_id", cuenta.toString());
        s.put("interlocutor", telefono);
        s.put("conversation_id", conversacion.toString());
        s.put("message_id", v7(Instant.EPOCH, "mensaje:" + clave).toString());
        s.put("provider_message_id", clave.startsWith("respuesta:") ? clave.split(":", 3)[1] : "crm:" + clave);
        s.put("occurred_at", momento.toString());
        s.put("evidence_hash", JsonContrato.sha256(ambito + ":evidencia:" + clave));
        n.set("content", contenido);
        n.putObject("authorization_ref").put("id", v7(Instant.EPOCH, "autorizacion:" + origen(p.origen()) + ":" + p.telefono()).toString())
                .put("revision", 1);
        Duration vigencia = p.origen() == OrigenEnvio.AGENDA || p.origen() == OrigenEnvio.ENTREGA_PAGADA ? vigenciaAgenda : vigenciaRespuesta;
        Instant valido = momento.plus(vigencia);
        // Un envío con límite propio (el recordatorio de una cita) no sirve después de él (spec 040, FR-22).
        if (p.venceEn() != null && p.venceEn().isBefore(valido)) valido = p.venceEn().truncatedTo(ChronoUnit.MILLIS);
        n.put("valid_until", valido.toString());
        n.put("correlation_id", v7(Instant.EPOCH, "correlacion:" + clave).toString());
        n.put("conversation_id", conversacion.toString());
        n.put("expected_revision", 0);
        return new Solicitud(parte, clave + parte, requestId, n);
    }

    private ObjectNode contenido(PeticionEnvio p) {
        ObjectNode n = c.json.createObjectNode();
        switch (p.tipo()) {
            case TEXTO -> {
                if (p.texto() == null || p.texto().isBlank()) throw new NoTraducible("texto_vacio");
                if (p.texto().codePointCount(0, p.texto().length()) > MAX_TEXTO) throw new NoTraducible("texto_fuera_de_limite");
                n.put("type", "text").put("body", p.texto());
            }
            case PLANTILLA -> plantilla(n, p);
            case PLANTILLA_CON_IMAGEN -> {
                // La entrada con QR: la imagen viaja en bytes con su sha256 y el servicio la guarda como
                // medio privado; nunca una URL. Fuera del recorte, igual que la plantilla sin imagen.
                MediaAdjunto img = p.imagen();
                if (img == null || img.contenido() == null || img.contenido().length == 0) throw new NoTraducible("imagen_vacia");
                if (!"image/png".equals(img.mimeType())) throw new NoTraducible("imagen_no_png");
                if (img.contenido().length > MAX_IMAGEN) throw new NoTraducible("imagen_fuera_de_limite");
                plantilla(n, p);
                n.putObject("header_image").put("mime", "image/png")
                        .put("data_base64", Base64.getEncoder().encodeToString(img.contenido()))
                        .put("sha256", JsonContrato.sha256(img.contenido()));
            }
            case MEDIO -> {
                // Bienvenida (specs/019): el archivo viaja por enlace firmado, nunca en bytes (un video es de 16 MB).
                n.put("type", "media");
                medio(n, p.medio());
                // Un audio no lleva pie: WhatsApp lo rechaza (spec 040, FR-14).
                if (p.texto() != null && !p.texto().isBlank() && p.medio().tipo() != MedioPorEnlace.Tipo.AUDIO) {
                    n.put("caption", recortar(p.texto(), MAX_PIE));
                }
            }
            case PLANTILLA_CON_MEDIO -> {
                plantilla(n, p);
                medio(n.putObject("header_media"), p.medio());
            }
            case INTERACTIVO -> {
                MensajeInteractivo m = p.interactivo();
                if (m == null) throw new NoTraducible("interactivo_vacio");
                n.put("type", "interactive").put("body", recortar(m.texto(), MAX_CUERPO_INTERACTIVO));
                if (m.esLista()) {
                    if (m.filas().size() > MAX_FILAS) throw new NoTraducible("demasiadas_filas");
                    n.put("button_text", recortar(m.textoLista() == null || m.textoLista().isBlank()
                            ? "Ver opciones" : m.textoLista(), MAX_TITULO_BOTON));
                    ArrayNode filas = n.putArray("rows");
                    // Mismos recortes que el gateway de Meta: título 24, descripción 72; el id no cambia.
                    m.filas().forEach(f -> {
                        ObjectNode fila = filas.addObject().put("id", f.id()).put("title", recortar(f.titulo(), MAX_TITULO_FILA));
                        if (f.descripcion() != null && !f.descripcion().isBlank()) fila.put("description", recortar(f.descripcion(), MAX_DESCRIPCION_FILA));
                    });
                } else {
                    if (m.botones().isEmpty()) throw new NoTraducible("interactivo_vacio");
                    if (m.botones().size() > MAX_BOTONES) throw new NoTraducible("demasiados_botones");
                    ArrayNode botones = n.putArray("buttons");
                    // Mismo recorte que hace hoy el gateway de Meta: el id del botón no cambia.
                    m.botones().forEach(b -> botones.addObject().put("id", b.id()).put("title", recortar(b.titulo(), MAX_TITULO_BOTON)));
                }
            }
        }
        return n;
    }

    private static void medio(ObjectNode n, MedioPorEnlace m) {
        if (m == null) throw new NoTraducible("medio_vacio");
        if (!m.enlace().startsWith("https://")) throw new NoTraducible("medio_sin_https");
        n.put("kind", m.tipo().deWhatsApp()).put("link", m.enlace());
        if (m.tipo() == MedioPorEnlace.Tipo.DOCUMENTO && m.nombreArchivo() != null && !m.nombreArchivo().isBlank()) {
            n.put("filename", recortar(m.nombreArchivo(), MAX_NOMBRE_ARCHIVO));
        }
    }

    private void plantilla(ObjectNode n, PeticionEnvio p) {
        if (p.plantilla() == null || !p.plantilla().matches("[a-z0-9_]{1,512}")) throw new NoTraducible("plantilla_invalida");
        n.put("type", "template").put("name", p.plantilla()).put("language", idioma);
        List<String> params = p.params() == null ? List.of() : p.params();
        if (params.size() > 30) throw new NoTraducible("plantilla_demasiadas_variables");
        ObjectNode variables = n.putObject("variables");
        for (int i = 0; i < params.size(); i++) variables.put(String.valueOf(i + 1), params.get(i) == null ? "" : params.get(i));
        if (p.botonesRapidos().size() > 3) throw new NoTraducible("plantilla_demasiados_botones");
        if (!p.botonesRapidos().isEmpty()) {
            // Lo que vuelve al tocar cada botón: el bot reconoce el día en el payload (specs/021).
            ArrayNode payloads = n.putArray("quick_replies");
            p.botonesRapidos().forEach(payloads::add);
        }
    }

    /** UUIDv7 determinista: el instante dado en los 48 bits de tiempo y el resto de un hash de la semilla. */
    UUID v7(Instant momento, String semilla) {
        byte[] h;
        try {
            h = MessageDigest.getInstance("SHA-256").digest((ambito + ":" + semilla).getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        ByteBuffer b = ByteBuffer.wrap(h);
        long alto = (momento.toEpochMilli() << 16) | (0x7000L) | (b.getShort(0) & 0x0FFFL);
        long bajo = (b.getLong(8) & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(alto, bajo);
    }

    private static String recortar(String s, int max) {
        if (s == null || s.isBlank()) throw new NoTraducible("texto_vacio");
        return s.codePointCount(0, s.length()) <= max ? s : s.substring(0, s.offsetByCodePoints(0, max));
    }
}
