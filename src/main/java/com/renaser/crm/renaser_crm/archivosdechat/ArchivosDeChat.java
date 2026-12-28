package com.renaser.crm.renaser_crm.archivosdechat;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos.NoValido;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.StickerWebp;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.ArchivosDeChatJdbc;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDelChat;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Un archivo del chat, desde que se elige hasta que sale (spec 053). Pertenece a un solo chat desde el primer paso; el navegador nunca manda ni ve
 * un enlace, y que salga una sola vez lo garantiza el bot, que lo reconoce por su id aunque llegue con otra clave.
 */
@Service
public class ArchivosDeChat {

    private static final Logger log = LoggerFactory.getLogger(ArchivosDeChat.class);
    /** Más que la ventana de 24 h: ningún envío puede esperar más que eso, y a WhatsApp le queda margen para bajarlo. */
    private static final Duration VIGENCIA_DEL_ENLACE = Duration.ofHours(26);
    /** Cuántas subidas a la vez: cada una ocupa disco local mientras se comprueba. */
    private static final int SUBIDAS_A_LA_VEZ = 4;
    /** Más de lo que una subida trabada conserva su turno: quien espera lo encuentra. */
    private static final int ESPERA_DE_TURNO_S = 20;
    /** Una subida que en este rato no pasa de este tamaño no va a terminar: deja su turno a otra. */
    private static final Duration TRAMO_DE_SUBIDA = Duration.ofSeconds(30);
    private static final long MINIMO_POR_TRAMO = 32 * 1024;
    public static final String TEMPORAL = "chat-archivo-";

    /** Lo que declara el navegador antes de subir. */
    public record Pedido(UUID id, String clase, String nombre, String tipo, long bytes, boolean notaDeVoz, Integer ancho, Integer alto,
                         Integer segundos) { }

    /** Un envío listo para el bot, y cómo estaba el archivo por si el bot no lo acepta. */
    public record Envio(JsonNode contenido, ArchivoDeChat antes, String clave) { }

    private final ArchivosDeChatJdbc repositorio;
    private final AlmacenDeArchivos almacen;
    private final EnlacesDelChat enlaces;
    private final BandejaConversacion bot;
    private final ObjectMapper json;
    private final Clock reloj;
    final Semaphore turnos = new Semaphore(SUBIDAS_A_LA_VEZ, true);
    private final Map<UUID, Subida> subiendo = new ConcurrentHashMap<>();
    private final Duration trabada;
    /** Quita el turno a las subidas a las que ya no les llega nada. Solo mira la hora: un hilo alcanza para todas. */
    private final ScheduledThreadPoolExecutor vigia = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().name("subidas-del-chat").daemon().factory());
    /** Las pruebas la cambian para que falle. */
    Path carpeta = Path.of(System.getProperty("java.io.tmpdir"));

    public ArchivosDeChat(ArchivosDeChatJdbc repositorio, AlmacenDeArchivos almacen, EnlacesDelChat enlaces, BandejaConversacion bot,
                          ObjectMapper json, Clock reloj, @Value("${renaser.archivos-de-chat.subida-trabada-ms:15000}") long trabadaMs) {
        this.repositorio = repositorio;
        this.almacen = almacen;
        this.enlaces = enlaces;
        this.bot = bot;
        this.json = json;
        this.reloj = reloj;
        this.trabada = Duration.ofMillis(trabadaMs);
    }

    @PreDestroy
    void apagar() {
        vigia.shutdownNow();
    }

    // ------------------------------------------------------------------ subir

    /** Anota el archivo en su chat si WhatsApp lo aceptaría y si a ese chat se le puede escribir ahora. Repetirlo devuelve cómo va. */
    public ArchivoDeChat registrar(UUID conversacion, Pedido p) {
        if (p.id() == null || p.id().version() != 7) throw new RechazoConCodigoException(422, "archivo_invalido", "Falta el identificador del archivo.");
        TipoDeArchivo tipo = TipoDeArchivo.de(p.clase(), p.tipo()).orElseThrow(() -> new RechazoConCodigoException(422, "tipo_no_aceptado",
                "WhatsApp no acepta ese tipo de archivo."));
        if (p.bytes() <= 0) throw new RechazoConCodigoException(422, "archivo_vacio", "Ese archivo está vacío.");
        if (p.bytes() > tipo.tope()) {
            throw new RechazoConCodigoException(422, "archivo_muy_pesado", "Ese archivo pesa demasiado: WhatsApp acepta hasta " + tipo.topeEnPalabras() + ".");
        }
        if (tipo == TipoDeArchivo.WEBP) throw new RechazoConCodigoException(422, "sticker_no_encontrado", "Un sticker se manda desde los del equipo.");
        boolean voz = p.notaDeVoz();
        if (voz && tipo != TipoDeArchivo.OGG) throw new RechazoConCodigoException(422, "tipo_no_aceptado", "Una nota de voz va en OGG.");
        Optional<ArchivoDeChat> previo = repositorio.buscar(p.id());
        if (previo.isPresent()) return elMismo(previo.get(), conversacion, tipo, p);
        exigirPermiso(conversacion);
        var nuevo = new ArchivoDeChat(p.id(), conversacion, "campanas/chat/" + conversacion + "/" + p.id(), tipo.clase(), voz, nombre(p.nombre(), tipo),
                tipo.mime(), p.bytes(), entre(p.ancho(), 16_384), entre(p.alto(), 16_384), entre(p.segundos(), 86_400), ArchivoDeChat.SUBIENDO, null,
                null, null, reloj.instant(), null);
        try {
            repositorio.insertar(nuevo);
            return nuevo;
        } catch (DuplicateKeyException e) {
            return elMismo(repositorio.buscar(p.id()).orElseThrow(ArchivosDeChat::noEsta), conversacion, tipo, p);
        }
    }

    /**
     * Un sticker del equipo no se sube otra vez: el chat se queda con su propia copia y desde aquí es un archivo más. La copia dice de cuál es, así
     * el mismo id nunca vale para otro.
     */
    ArchivoDeChat registrarSticker(UUID conversacion, UUID id, UUID sticker, Supplier<byte[]> suyo) {
        if (id == null || id.version() != 7) throw new RechazoConCodigoException(422, "archivo_invalido", "Falta el identificador del archivo.");
        TipoDeArchivo tipo = TipoDeArchivo.WEBP;
        ArchivoDeChat a = repositorio.buscar(id).orElse(null);
        if (a == null) {
            if (!puede(exigirPermiso(conversacion), tipo.clase())) throw botSinStickers();
            byte[] bytes = suyo.get();
            a = new ArchivoDeChat(id, conversacion, "campanas/chat/" + conversacion + "/" + id, tipo.clase(), false, "Sticker", tipo.mime(),
                    bytes.length, StickerWebp.LADO, StickerWebp.LADO, null, ArchivoDeChat.SUBIENDO, null, null, null, reloj.instant(), sticker);
            try {
                repositorio.insertar(a);
            } catch (DuplicateKeyException e) {
                a = repositorio.buscar(id).orElseThrow(ArchivosDeChat::noEsta);
            }
        }
        if (!a.conversacionId().equals(conversacion) || !sticker.equals(a.stickerId()) || ArchivoDeChat.BORRANDO.equals(a.estado())) {
            throw new RechazoConCodigoException(409, "archivo_distinto", "Ese archivo ya se usó. Vuelve a elegirlo.");
        }
        if (a.listo()) return a;
        almacen.guardar(a.clave(), suyo.get(), a.mime());
        boolean listo = repositorio.listo(id, null, null);
        Optional<ArchivoDeChat> quedo = repositorio.buscar(id).filter(ArchivoDeChat::listo);
        // Dos pedidos iguales a la vez dejan la misma copia; si no quedó ninguna, es que se canceló.
        if (!listo && quedo.isEmpty()) borrar(a);
        return quedo.orElseThrow(() -> new RechazoConCodigoException(409, "archivo_cancelado", "Ese archivo se canceló."));
    }

    private static ArchivoDeChat elMismo(ArchivoDeChat a, UUID conversacion, TipoDeArchivo tipo, Pedido p) {
        if (!a.conversacionId().equals(conversacion) || !a.mime().equals(tipo.mime()) || a.bytes() != p.bytes() || a.notaDeVoz() != p.notaDeVoz()
                || ArchivoDeChat.BORRANDO.equals(a.estado())) {
            throw new RechazoConCodigoException(409, "archivo_distinto", "Ese archivo ya se usó. Vuelve a elegirlo.");
        }
        return a;
    }

    /** Un bot anterior no dice qué clases manda. */
    private static boolean puede(JsonNode permiso, String clase) {
        for (JsonNode c : permiso.path("clases")) {
            if (clase.equals(c.asString(""))) return true;
        }
        return false;
    }

    private JsonNode exigirPermiso(UUID conversacion) {
        Respuesta r = delBot(() -> bot.permisoDeArchivos(conversacion));
        if (!r.ok()) {
            if (r.codigo() == null) throw botAnterior();
            throw new RechazoConCodigoException(r.status(), r.codigo(), r.cuerpo().path("message").asString("El bot rechazó la acción."));
        }
        if (r.cuerpo().path("permitido").asBoolean(false)) return r.cuerpo();
        String motivo = r.cuerpo().path("motivo").asString("no_permitido");
        throw new RechazoConCodigoException("solo_whatsapp".equals(motivo) ? 422 : 409, motivo, switch (motivo) {
            case "solo_whatsapp" -> "Los archivos solo se pueden mandar por WhatsApp.";
            case "ventana_cerrada" -> "Pasaron más de 24 horas desde su último mensaje: WhatsApp solo deja mandarle una plantilla.";
            case "baja_vigente" -> "Esta persona pidió no recibir más mensajes.";
            default -> "Ahora no se le puede mandar un archivo.";
        });
    }

    /** El CRM se actualiza unos minutos antes que el bot. */
    private static RechazoConCodigoException botAnterior() {
        return new RechazoConCodigoException(409, "bot_sin_archivos",
                "El bot se está actualizando y todavía no puede mandar archivos. Vuelve a intentarlo en unos minutos.");
    }

    static RechazoConCodigoException botSinStickers() {
        return new RechazoConCodigoException(409, "bot_sin_stickers",
                "El bot se está actualizando y todavía no puede con los stickers. Vuelve a intentarlo en unos minutos.");
    }

    static <T> T delBot(Supplier<T> llamada) {
        try {
            return llamada.get();
        } catch (NoDisponible e) {
            throw new RechazoConCodigoException(503, "bandeja_no_disponible", "Sin conexión con el bot. Vuelve a intentarlo en un momento.");
        } catch (CredencialRechazada e) {
            throw new RechazoConCodigoException(502, "bandeja_credencial",
                    "El bot no acepta la credencial de la consola. Avisa a quien administra el servidor.");
        }
    }

    /**
     * Recibe los bytes por partes en un archivo temporal, comprueba qué son de verdad y los pasa al almacén. Nunca hay en memoria más que un
     * tramo. Repetirlo con el archivo ya listo no lo cambia.
     */
    public ArchivoDeChat subir(UUID conversacion, UUID id, InputStream cuerpo) throws IOException {
        ArchivoDeChat a = deEsteChat(conversacion, id).orElseThrow(ArchivosDeChat::noEsta);
        if (a.listo()) return a;
        var subida = new Subida();
        if (subiendo.putIfAbsent(id, subida) != null) throw new RechazoConCodigoException(409, "subida_en_curso", "Ese archivo todavía se está subiendo.");
        try {
            if (!turnos.tryAcquire(ESPERA_DE_TURNO_S, TimeUnit.SECONDS)) {
                throw new RechazoConCodigoException(503, "subidas_ocupadas", "Se están subiendo muchos archivos. Vuelve a intentarlo en un momento.");
            }
            try {
                subida.llego();
                vigilar(id, subida, trabada);
                return conTemporal(a, cuerpo, subida);
            } finally {
                if (subida.paso.getAndSet(Paso.SIN_TURNO) != Paso.SIN_TURNO) turnos.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RechazoConCodigoException(503, "subidas_ocupadas", "Se interrumpió la subida. Vuelve a intentarlo.");
        } finally {
            subiendo.remove(id, subida);
        }
    }

    private enum Paso { LLEGANDO, GUARDANDO, SIN_TURNO }

    /** Una subida con su turno. Quien la pasa a SIN_TURNO es quien lo devuelve: una sola vez. */
    private static final class Subida {
        final AtomicReference<Paso> paso = new AtomicReference<>(Paso.LLEGANDO);
        private volatile long ultimo;

        void llego() {
            ultimo = System.nanoTime();
        }

        Duration callada() {
            return Duration.ofNanos(System.nanoTime() - ultimo);
        }
    }

    /**
     * A una subida a la que no le llega nada se le quita el turno, y ese archivo se puede volver a subir. Su hilo sigue esperando en la lectura
     * hasta que el servidor la corta, como en cualquier pedido: al despertar ve que ya no tiene turno, borra su temporal, que es solo suyo, y no
     * guarda nada.
     */
    private void vigilar(UUID id, Subida subida, Duration falta) {
        vigia.schedule(() -> {
            if (subida.paso.get() != Paso.LLEGANDO) return;
            Duration queda = trabada.minus(subida.callada());
            if (queda.isPositive()) {
                vigilar(id, subida, queda);
            } else if (subida.paso.compareAndSet(Paso.LLEGANDO, Paso.SIN_TURNO)) {
                subiendo.remove(id, subida);
                turnos.release();
            }
        }, falta.toMillis() + 1, TimeUnit.MILLISECONDS);
    }

    private ArchivoDeChat conTemporal(ArchivoDeChat a, InputStream cuerpo, Subida subida) throws IOException {
        Path temporal = Files.createTempFile(carpeta, TEMPORAL, null);
        try {
            return guardar(a, cuerpo, temporal, subida);
        } finally {
            Files.deleteIfExists(temporal);
        }
    }

    private ArchivoDeChat guardar(ArchivoDeChat a, InputStream cuerpo, Path temporal, Subida subida) throws IOException {
        recibir(cuerpo, temporal, a.bytes(), subida);
        if (!subida.paso.compareAndSet(Paso.LLEGANDO, Paso.GUARDANDO)) throw incompleta();
        TipoDeArchivo tipo = TipoDeArchivo.de(a.clase(), a.mime()).orElseThrow();
        InspectorDeArchivos.Resultado visto;
        try {
            visto = InspectorDeArchivos.comprobar(temporal, tipo, a.notaDeVoz());
        } catch (NoValido e) {
            if (repositorio.porBorrar(a.id())) repositorio.quitar(a.id());
            throw new RechazoConCodigoException(422, e.codigo(), e.getMessage());
        }
        almacen.guardarDesde(a.clave(), temporal, a.mime());
        if (!repositorio.listo(a.id(), visto.ancho(), visto.alto())) {
            borrar(a);
            throw new RechazoConCodigoException(409, "archivo_cancelado", "Ese archivo se canceló.");
        }
        return repositorio.buscar(a.id()).orElseThrow(ArchivosDeChat::noEsta);
    }

    private void recibir(InputStream cuerpo, Path destino, long esperados, Subida subida) throws IOException {
        long total = 0;
        long delTramo = 0;
        Instant tramo = reloj.instant();
        try (OutputStream salida = Files.newOutputStream(destino)) {
            byte[] b = new byte[64 * 1024];
            int n;
            while ((n = leer(cuerpo, b)) >= 0) {
                subida.llego();
                if (subida.paso.get() == Paso.SIN_TURNO) throw incompleta();
                total += n;
                if (total > esperados) throw new RechazoConCodigoException(422, "tamano_distinto", "El archivo cambió mientras se subía. Vuelve a elegirlo.");
                salida.write(b, 0, n);
                delTramo += n;
                if (Duration.between(tramo, reloj.instant()).compareTo(TRAMO_DE_SUBIDA) >= 0) {
                    if (delTramo < MINIMO_POR_TRAMO && total < esperados) throw incompleta();
                    delTramo = 0;
                    tramo = reloj.instant();
                }
            }
        }
        if (total < esperados) throw incompleta();
    }

    private static int leer(InputStream cuerpo, byte[] b) {
        try {
            return cuerpo.read(b);
        } catch (IOException e) {
            throw incompleta();
        }
    }

    private static RechazoConCodigoException incompleta() {
        return new RechazoConCodigoException(400, "subida_incompleta", "El archivo no llegó completo. Vuelve a intentarlo.");
    }

    /** Cancelar lo que todavía no se mandó. Repetirlo no es un error. */
    public void cancelar(UUID conversacion, UUID id) {
        Optional<ArchivoDeChat> a = deEsteChat(conversacion, id);
        if (a.isEmpty()) return;
        if (!repositorio.porBorrar(id)) throw new RechazoConCodigoException(409, "archivo_ya_enviado", "Ese archivo ya se mandó.");
        // Si todavía está llegando, lo borra quien lo recibe al terminar (o la limpieza).
        if (!subiendo.containsKey(id)) borrar(a.get());
    }

    /** Primero el archivo y después su fila: si algo falla, la limpieza lo vuelve a intentar. */
    public void borrar(ArchivoDeChat a) {
        almacen.eliminar(a.clave());
        repositorio.quitar(a.id());
    }

    // ------------------------------------------------------------------ mandar

    /**
     * El contenido que recibe el bot. El archivo debe ser de ese chat y estar completo. Con la misma clave sale siempre lo mismo (también el
     * enlace), para que el bot reconozca un reintento.
     */
    public Envio preparar(UUID conversacion, JsonNode pedido, String clave) {
        if (clave == null || clave.isBlank()) throw new RechazoConCodigoException(422, "clave_invalida", "Falta la clave del envío.");
        ArchivoDeChat a = idDe(pedido).flatMap(id -> deEsteChat(conversacion, id)).orElseThrow(ArchivosDeChat::noEsta);
        if (!a.listo()) throw new RechazoConCodigoException(409, "archivo_incompleto", "Ese archivo no terminó de subir. Vuelve a elegirlo.");
        // Todo lo que se puede rechazar aquí va antes de atarlo: atado, ya no se puede cancelar.
        String pie = "audio".equals(a.clase()) || esSticker(a) ? "" : pedido.path("caption").asString("").strip();
        if (pie.length() > 1024) throw new RechazoConCodigoException(422, "texto_muy_largo", "El texto de un archivo llega a 1024 letras.");
        Instant vence = a.enlaceVence();
        if (!clave.equals(a.envioClave())) {
            Instant ahora = reloj.instant();
            vence = ahora.plus(VIGENCIA_DEL_ENLACE).truncatedTo(ChronoUnit.SECONDS);
            if (!repositorio.atar(a, clave, vence, ahora)) {
                throw new RechazoConCodigoException(409, "envio_en_curso", "Ese archivo ya se está mandando.");
            }
        }
        ObjectNode c = json.createObjectNode().put("type", "media").put("kind", a.clase()).put("link", enlaces.enlace(a.id(), vence))
                .put("archivo_id", a.id().toString());
        if ("document".equals(a.clase())) c.put("filename", a.nombre());
        if (a.notaDeVoz()) c.put("voice", true);
        if (!pie.isEmpty()) c.put("caption", pie);
        return new Envio(c, a, clave);
    }

    /**
     * El bot no aceptó el envío y el archivo vuelve a como estaba. Si era el primer intento con esa clave, queda libre; si era un reintento, sigue
     * atado a ella, porque el primero pudo salir. Un bot anterior no conoce los campos nuevos.
     */
    public void rechazado(Envio e, Respuesta r) {
        String codigo = r.codigo() == null ? "" : r.codigo();
        if (!"idempotencia_conflicto".equals(codigo)) repositorio.soltar(e.antes(), e.clave());
        if ("peticion_invalida".equals(codigo)) throw esSticker(e.antes()) ? botSinStickers() : botAnterior();
    }

    private static boolean esSticker(ArchivoDeChat a) {
        return TipoDeArchivo.WEBP.clase().equals(a.clase());
    }

    // ------------------------------------------------------------------ ver

    public Optional<ArchivoDeChat> deEsteChat(UUID conversacion, UUID id) {
        return repositorio.buscar(id).filter(a -> a.conversacionId().equals(conversacion) && !ArchivoDeChat.BORRANDO.equals(a.estado()));
    }

    /** El que pide WhatsApp con el enlace firmado. */
    public Optional<ArchivoDeChat> porEnlace(UUID id, long exp, String firma) {
        return enlaces.valido(id, exp, firma) ? repositorio.buscar(id).filter(ArchivoDeChat::listo) : Optional.empty();
    }

    public InputStream abrir(ArchivoDeChat a, long desde, long largo) {
        return almacen.abrir(a.clave(), desde, largo);
    }

    /**
     * Lo que la pantalla necesita de cada archivo mandado desde aquí: nombre, tipo, peso y medidas. Modifica los mensajes: el enlace, que es solo para
     * WhatsApp, no llega al navegador. Si algo falla el historial se ve igual.
     */
    public void describir(Iterable<? extends JsonNode> mensajes) {
        List<ObjectNode> contenidos = new ArrayList<>();
        for (JsonNode m : mensajes) {
            if (m.path("content") instanceof ObjectNode c && "media".equals(c.path("type").asString("")) && idDe(c).isPresent()) {
                c.remove("link");
                contenidos.add(c);
            }
        }
        if (contenidos.isEmpty()) return;
        try {
            Map<UUID, ArchivoDeChat> archivos = repositorio.buscar(contenidos.stream().map(c -> idDe(c).orElseThrow()).collect(Collectors.toSet()))
                    .stream().collect(Collectors.toMap(ArchivoDeChat::id, Function.identity()));
            for (ObjectNode c : contenidos) {
                ArchivoDeChat a = archivos.get(idDe(c).orElseThrow());
                if (a == null) continue;
                c.putObject("archivo").put("nombre", a.nombre()).put("tipo", a.mime()).put("bytes", a.bytes()).put("ancho", a.ancho())
                        .put("alto", a.alto()).put("segundos", a.segundos());
            }
        } catch (RuntimeException e) {
            log.warn("Archivos del chat sin sus datos: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ apoyo

    private static Optional<UUID> idDe(JsonNode contenido) {
        try {
            return contenido.path("archivo_id").isString() ? Optional.of(UUID.fromString(contenido.path("archivo_id").asString())) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static RechazoConCodigoException noEsta() {
        return new RechazoConCodigoException(404, "archivo_no_encontrado", "Ese archivo no está en este chat. Vuelve a elegirlo.");
    }

    private static Integer entre(Integer n, int tope) {
        return n == null || n < 1 || n > tope ? null : n;
    }

    /** Sin carpetas ni caracteres raros, y siempre con la extensión de lo que de verdad es. */
    static String nombre(String dado, TipoDeArchivo tipo) {
        String n = dado == null ? "" : dado.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\\p{Cf}\"<>:|?*]", "_").strip().replaceFirst("^\\.+", "");
        String extension = "." + tipo.extension();
        if (tipo == TipoDeArchivo.JPEG && n.toLowerCase(java.util.Locale.ROOT).endsWith(".jpeg")) extension = "";
        if (n.isBlank()) n = "archivo";
        if (!n.toLowerCase(java.util.Locale.ROOT).endsWith(extension)) n += extension;
        int sobra = n.length() - 200;
        return sobra <= 0 ? n : n.substring(0, 200 - extension.length()) + extension;
    }
}
