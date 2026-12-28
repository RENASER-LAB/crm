package com.renaser.crm.renaser_crm.archivosdechat;

import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.InspectorDeArchivos.NoValido;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.Sticker;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.StickerWebp;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.TipoDeArchivo;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.StickersJdbc;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Medio;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La colección de stickers del equipo (spec 055). Mandar uno le deja al chat su propia copia, que sigue el camino de cualquier archivo
 * ({@link ArchivosDeChat}): quitarlo de aquí no cambia lo mandado ni lo que está por salir.
 */
@Service
public class Stickers {

    private static final Logger log = LoggerFactory.getLogger(Stickers.class);
    /** De sobra para un equipo; el panel los enseña todos juntos. */
    public static final int TOPE = 200;
    /** Lo que se puede deshacer, y más de lo que un sticker ya tocado espera en el navegador para salir. */
    private static final Duration QUITADOS = Duration.ofHours(24);

    private final StickersJdbc repositorio;
    private final AlmacenDeArchivos almacen;
    private final ArchivosDeChat archivos;
    private final BandejaConversacion bot;
    private final TransactionTemplate transaccion;
    private final Clock reloj;

    public Stickers(StickersJdbc repositorio, AlmacenDeArchivos almacen, ArchivosDeChat archivos, BandejaConversacion bot,
                    PlatformTransactionManager transacciones, Clock reloj) {
        this.repositorio = repositorio;
        this.almacen = almacen;
        this.archivos = archivos;
        this.bot = bot;
        this.transaccion = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    public List<Sticker> todos() {
        return repositorio.todos();
    }

    public byte[] bytes(UUID id) {
        return almacen.leer(repositorio.buscar(id).orElseThrow(Stickers::noEsta).clave());
    }

    /** Lo deja listo en ese chat, para mandarlo como cualquier archivo. Repetirlo con el mismo id no hace otro. */
    public ArchivoDeChat ponerEnElChat(UUID conversacion, UUID archivoId, UUID stickerId) {
        return archivos.registrarSticker(conversacion, archivoId, stickerId, () -> bytes(stickerId));
    }

    // ------------------------------------------------------------------ guardar

    /** Lee lo justo para saber si pesa de más. */
    public Sticker guardar(InputStream cuerpo) throws IOException {
        return guardar(cuerpo.readNBytes(StickerWebp.TOPE_ANIMADO + 1));
    }

    /** El mismo sticker no se guarda dos veces, tampoco si dos personas lo hacen a la vez. */
    private Sticker guardar(byte[] recibidos) {
        byte[] bytes = StickerWebp.sinSobras(recibidos);
        boolean animado;
        try {
            animado = StickerWebp.animado(bytes);
        } catch (NoValido e) {
            throw new RechazoConCodigoException(422, e.codigo(), e.getMessage());
        }
        String huella = huella(bytes);
        Optional<Sticker> previo = repositorio.porHuella(huella);
        if (previo.isPresent() && previo.get().quitadoEn() == null) return previo.get();
        Instant ahora = reloj.instant();
        if (previo.isPresent() && siCabe(() -> repositorio.recuperar(previo.get().id(), ahora))) {
            return repositorio.buscar(previo.get().id()).orElseThrow(Stickers::noEsta);
        }
        if (repositorio.cuantos() >= TOPE) throw llenos();
        UUID id = Uuid7.nuevo();
        var nuevo = new Sticker(id, huella, "campanas/stickers/" + id, bytes.length, animado, ahora, null);
        // Primero sus bytes: la colección es de todos y ninguno debe verse roto.
        almacen.guardar(nuevo.clave(), bytes, TipoDeArchivo.WEBP.mime());
        try {
            siCabe(() -> {
                repositorio.insertar(nuevo);
                return true;
            });
            return nuevo;
        } catch (DuplicateKeyException | RechazoConCodigoException e) {
            almacen.eliminar(nuevo.clave());
            // Otra persona guardó el mismo justo antes, quizá en el último sitio.
            return repositorio.porHuella(huella).orElseThrow(() -> e);
        }
    }

    /** Contar y sumar es una sola cosa: dos personas a la vez no pasan del tope. */
    private boolean siCabe(Supplier<Boolean> sumar) {
        return transaccion.execute(t -> {
            repositorio.enFila();
            if (repositorio.cuantos() >= TOPE) throw llenos();
            return sumar.get();
        });
    }

    /** El que mandó la persona. El bot solo lo da si ese mensaje es de ese chat, y dice si de verdad es un sticker. */
    public Sticker guardarRecibido(UUID conversacion, UUID mensaje) throws IOException {
        Medio m = ArchivosDeChat.delBot(() -> bot.medio(conversacion, mensaje));
        try (InputStream cuerpo = m.cuerpo()) {
            if (m.status() / 100 != 2) {
                throw new RechazoConCodigoException(m.status() == 503 ? 503 : 404, "sticker_no_disponible", "Ese sticker ya no está disponible en WhatsApp.");
            }
            if (m.clase() == null) throw ArchivosDeChat.botSinStickers();
            if (!TipoDeArchivo.WEBP.clase().equals(m.clase())) throw noEsSticker();
            return guardar(cuerpo);
        }
    }

    /** Uno que mandó el equipo desde ese chat. */
    public Sticker guardarEnviado(UUID conversacion, UUID archivoId) {
        ArchivoDeChat a = archivos.deEsteChat(conversacion, archivoId).filter(ArchivoDeChat::listo).orElseThrow(Stickers::noEsta);
        if (!TipoDeArchivo.WEBP.clase().equals(a.clase())) throw noEsSticker();
        return guardar(almacen.leer(a.clave()));
    }

    // ------------------------------------------------------------------ quitar

    /** Repetirlo no es un error. */
    public void quitar(UUID id) {
        repositorio.quitar(id, reloj.instant());
    }

    /** Deshacer: vuelve a su sitio. */
    public void recuperar(UUID id) {
        Sticker s = repositorio.buscar(id).orElseThrow(Stickers::noEsta);
        if (s.quitadoEn() != null && !siCabe(() -> repositorio.recuperar(id, s.guardadoEn()))) throw noEsta();
    }

    /** Borra del todo los que se quitaron hace más de un día. Si algo falla, la próxima pasada lo reintenta. */
    void limpiar(Instant ahora) {
        for (Sticker s : repositorio.porBorrar(ahora.minus(QUITADOS), TOPE)) {
            try {
                almacen.eliminar(s.clave());
                repositorio.borrar(s.id());
            } catch (RuntimeException e) {
                log.error("stickers.borrado_fallo id={} causa={} - se reintenta en la próxima pasada", s.id(), e.toString());
            }
        }
    }

    // ------------------------------------------------------------------ apoyo

    private static String huella(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RechazoConCodigoException llenos() {
        return new RechazoConCodigoException(409, "stickers_llenos", "Ya hay " + TOPE + " stickers. Quita alguno para guardar otro.");
    }

    private static RechazoConCodigoException noEsSticker() {
        return new RechazoConCodigoException(422, "no_es_sticker", "Ese mensaje no es un sticker.");
    }

    private static RechazoConCodigoException noEsta() {
        return new RechazoConCodigoException(404, "sticker_no_encontrado", "Ese sticker ya no está entre los del equipo.");
    }
}
