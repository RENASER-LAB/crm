package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ArchivoRechazadoException;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * La foto de marca del flyer (specs/003, FR-017, FR-018, FR-023, T030).
 *
 * <ul>
 *   <li>El tipo se decide por los primeros bytes, como {@code tipoPorFirma} de UHGO, nunca por la
 *   extensión ni por el {@code Content-Type}: PNG, JPEG o WebP. Lo demás se rechaza diciendo por
 *   qué (415).</li>
 *   <li>Como mucho 7 MB (413).</li>
 *   <li>Se guarda junto a las landings, en {@code campanas/<campaña>/flyer/foto-<sha>.<ext>}: el rol
 *   de la EC2 ya puede leer y escribir ahí y el bucket no es público, así que no hay que tocar AWS
 *   (entrevista de T030). La clave sale del contenido, así que subir la misma foto otra vez no
 *   cambia nada (FR-033).</li>
 *   <li>Primero el almacén y después la base: si el almacén falla, la base no cambia (502) y la foto
 *   anterior sigue.</li>
 *   <li>Reemplazarla no borra la anterior, como pasa con las landings (entrevista de T030).</li>
 *   <li>Una foto nueva vuelve al encuadre centrado: el anterior era para otra foto.</li>
 *   <li>Subirla la elige como imagen del flyer, aunque haya un fondo con IA, que se conserva (specs/005,
 *   FR-130). Subir la misma foto otra vez con el fondo elegido solo vuelve a elegir la foto.</li>
 * </ul>
 *
 * <p>Si la foto es pequeña para el formato historia lo avisa la consola, que ve sus medidas al
 * cargarla (entrevista de T030, T034). El servidor no la decodifica.
 */
@Service
public class FotoFlyer {

    /**
     * Los bytes y su tipo, para servirla a la consola.
     *
     * @param etiqueta cambia si y solo si cambia la foto: sale de su clave, que sale de su contenido
     */
    public record Foto(byte[] contenido, String tipo, String etiqueta) {
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    /** Las marcas de {@code ftyp} de HEIF/HEIC, el formato de las fotos del iPhone. */
    private static final Set<String> HEIF = Set.of("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1");

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final AlmacenLandings almacen;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate transaccion;

    public FotoFlyer(CampanaRepository campanas, FlyerRepository flyers, AlmacenLandings almacen,
                     AuditoriaService auditoria, Clock reloj, PlatformTransactionManager transacciones) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /**
     * @throws RecursoNoEncontradoException  404 si la campaña no existe
     * @throws OperacionNoPermitidaException 409 si está archivada
     * @throws ArchivoRechazadoException     413 si pesa más de 7 MB; 415 si no es PNG, JPEG ni WebP
     */
    public Flyer subir(UUID campanaId, byte[] contenido) {
        editable(campanaId);
        if (contenido == null || contenido.length == 0) {
            throw new ArchivoRechazadoException("El archivo está vacío", false);
        }
        if (contenido.length > Flyer.FOTO_MAX_BYTES) {
            throw new ArchivoRechazadoException("La foto pesa " + mb(contenido.length)
                    + " y el máximo es 7 MB. Redúcela o expórtala en JPEG y vuelve a subirla", true);
        }
        String tipo = tipoPorFirma(contenido).orElseThrow(() -> new ArchivoRechazadoException(porQueNo(contenido), false));
        String clave = clave(campanaId, contenido, tipo);

        Optional<Flyer> actual = flyers.findById(campanaId);
        if (actual.isPresent() && clave.equals(actual.get().getFotoClave())) {
            return actual.get().getImagen() == Flyer.Imagen.FONDO ? volverALaFoto(campanaId) : actual.get();
        }
        almacen.guardar(clave, contenido, tipo);
        return transaccion.execute(estado -> {
            Instant ahora = reloj.instant();
            Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
            boolean reemplaza = flyer.tieneFoto();
            flyer.ponerFoto(clave, tipo, contenido.length, ahora);
            flyer.enfocar(Flyer.Foco.CENTRO, ahora);
            flyers.save(flyer);
            auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_FOTO, "FLYER", campanaId, null,
                    (reemplaza ? "reemplazada · " : "") + tipo + " · " + mb(contenido.length));
            return flyer;
        });
    }

    /** La misma foto otra vez con la imagen con IA elegida: no se guarda de nuevo, solo se vuelve a elegir (FR-130). */
    private Flyer volverALaFoto(UUID campanaId) {
        return transaccion.execute(estado -> {
            Flyer flyer = flyers.findById(campanaId).orElseThrow();
            flyer.elegirImagen(Flyer.Imagen.FOTO, reloj.instant());
            flyers.save(flyer);
            auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_IMAGEN, "FLYER", campanaId, null,
                    AjustesFlyer.nombre(Flyer.Imagen.FOTO));
            return flyer;
        });
    }

    /**
     * Cambiar el encuadre sin volver a subir la foto (FR-018). El mismo encuadre otra vez no
     * cambia nada ni deja otro rastro.
     *
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada o el flyer no tiene foto
     */
    public Flyer enfocar(UUID campanaId, Flyer.Foco foco) {
        if (foco == null) {
            throw new DatoNoProcesableException("Falta el encuadre: IZQUIERDA, CENTRO o DERECHA");
        }
        editable(campanaId);
        return transaccion.execute(estado -> {
            Flyer flyer = flyers.findById(campanaId).filter(Flyer::tieneFoto)
                    .orElseThrow(() -> new OperacionNoPermitidaException("El flyer no tiene foto que encuadrar"));
            Flyer.Foco antes = flyer.getFotoFoco();
            if (antes == foco) {
                return flyer;
            }
            flyer.enfocar(foco, reloj.instant());
            flyers.save(flyer);
            auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_FOTO_ENCUADRE, "FLYER", campanaId, null,
                    antes + " → " + foco);
            return flyer;
        });
    }

    /**
     * Los bytes de la foto, solo para la consola (FR-023). Se puede ver aunque la campaña esté archivada.
     *
     * @throws RecursoNoEncontradoException 404 si la campaña no existe o no tiene foto
     */
    public Foto leer(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        Flyer flyer = flyers.findById(campanaId).filter(Flyer::tieneFoto)
                .orElseThrow(() -> new RecursoNoEncontradoException("El flyer no tiene foto"));
        String clave = flyer.getFotoClave();
        return new Foto(almacen.leer(clave), flyer.getFotoTipo(), clave.substring(clave.lastIndexOf('/') + 1));
    }

    private void editable(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
    }

    // ---- lo que no depende de la base

    /** PNG, JPEG o WebP por sus primeros bytes; vacío si no es ninguno de los tres. */
    static Optional<String> tipoPorFirma(byte[] b) {
        if (empieza(b, PNG)) {
            return Optional.of("image/png");
        }
        if (empieza(b, JPEG)) {
            return Optional.of("image/jpeg");
        }
        if (ascii(b, 0, 4).equals("RIFF") && ascii(b, 8, 12).equals("WEBP")) {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }

    /** Por qué no se acepta, en palabras de quien sube la foto (FR-017). */
    static String porQueNo(byte[] b) {
        if (ascii(b, 4, 8).equals("ftyp") && HEIF.contains(ascii(b, 8, 12))) {
            return "Es una foto HEIC, el formato de las fotos del iPhone. Guárdala o compártela como JPEG y vuelve a subirla";
        }
        if (ascii(b, 0, 5).equals("%PDF-")) {
            return "Es un PDF, no una foto. Sube la foto en PNG, JPEG o WebP";
        }
        return "No es una imagen PNG, JPEG ni WebP. Se mira lo que hay dentro del archivo, no su nombre";
    }

    /** {@code campanas/<campaña>/flyer/foto-<sha>.<ext>}: la misma foto, la misma clave. */
    static String clave(UUID campanaId, byte[] contenido, String tipo) {
        String ext = switch (tipo) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            case "image/webp" -> "webp";
            default -> throw new IllegalArgumentException("Tipo de foto desconocido: " + tipo);
        };
        return "campanas/" + campanaId + "/flyer/foto-" + HuellaEvento.sha256(contenido).substring(0, 16) + "." + ext;
    }

    /** «7.1 MB» (en es-PE el decimal es el punto), redondeado hacia arriba para que lo que pasa del máximo nunca parezca el máximo. */
    static String mb(int bytes) {
        return String.format(Locale.forLanguageTag("es-PE"), "%.1f MB", Math.ceil(bytes * 10.0 / 1_048_576) / 10);
    }

    private static boolean empieza(byte[] b, byte[] firma) {
        return b.length >= firma.length && Arrays.equals(b, 0, firma.length, firma, 0, firma.length);
    }

    private static String ascii(byte[] b, int desde, int hasta) {
        return b.length < hasta ? "" : new String(b, desde, hasta - desde, StandardCharsets.ISO_8859_1);
    }
}
