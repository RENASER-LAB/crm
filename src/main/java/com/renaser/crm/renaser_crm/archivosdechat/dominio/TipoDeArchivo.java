package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Lo que acepta WhatsApp por la API de la nube, con su límite de peso. Cualquier otro tipo no se sube. */
public enum TipoDeArchivo {
    JPEG("image", "image/jpeg", "jpg"),
    PNG("image", "image/png", "png"),
    MP4("video", "video/mp4", "mp4"),
    TRES_GP("video", "video/3gpp", "3gp"),
    OGG("audio", "audio/ogg", "ogg"),
    MP3("audio", "audio/mpeg", "mp3"),
    M4A("audio", "audio/mp4", "m4a"),
    AAC("audio", "audio/aac", "aac"),
    AMR("audio", "audio/amr", "amr"),
    /** Fijo o animado; el tope de cada uno lo mira {@link StickerWebp}. */
    WEBP("sticker", "image/webp", "webp"),
    PDF("document", "application/pdf", "pdf"),
    DOC("document", "application/msword", "doc"),
    DOCX("document", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
    XLS("document", "application/vnd.ms-excel", "xls"),
    XLSX("document", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
    PPT("document", "application/vnd.ms-powerpoint", "ppt"),
    PPTX("document", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"),
    TXT("document", "text/plain", "txt");

    private static final long MB = 1024L * 1024;
    /** El archivo más grande que se puede subir: el de un documento. */
    public static final long TOPE = 100 * MB;

    private final String clase;
    private final String mime;
    private final String extension;

    TipoDeArchivo(String clase, String mime, String extension) {
        this.clase = clase;
        this.mime = mime;
        this.extension = extension;
    }

    public String clase() {
        return clase;
    }

    public String mime() {
        return mime;
    }

    public String extension() {
        return extension;
    }

    public long tope() {
        return switch (clase) {
            case "image" -> 5 * MB;
            case "document" -> TOPE;
            case "sticker" -> StickerWebp.TOPE_ANIMADO;
            default -> 16 * MB;
        };
    }

    /** Lo que se lee en un aviso: «5 MB». */
    public String topeEnPalabras() {
        return tope() < MB ? tope() / 1024 + " KB" : tope() / MB + " MB";
    }

    public static Optional<TipoDeArchivo> de(String clase, String mime) {
        String base = mime == null ? "" : mime.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(t -> t.clase.equals(clase) && t.mime.equals(base)).findFirst();
    }
}
