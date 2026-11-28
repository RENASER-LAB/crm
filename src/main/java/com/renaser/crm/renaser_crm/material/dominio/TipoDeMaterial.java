package com.renaser.crm.renaser_crm.material.dominio;

import com.renaser.crm.renaser_crm.shared.ArchivosPermitidos;
import java.util.Set;

/**
 * Los tipos de pieza, con los formatos que WhatsApp admite por enlace y su techo en MB (también el valor inicial de cada marca).
 * Un {@code ENLACE} no guarda archivo: es una URL https que el bot manda como texto.
 */
public enum TipoDeMaterial {
    IMAGEN(ArchivosPermitidos.IMAGENES, 5, "image", "la imagen"),
    VIDEO(ArchivosPermitidos.VIDEOS, 16, "video", "el video"),
    AUDIO(ArchivosPermitidos.AUDIOS, 16, "audio", "el audio"),
    PDF(ArchivosPermitidos.PDFS, 100, "document", "el PDF"),
    ENLACE(Set.of(), 0, "link", "el enlace");

    private final Set<String> mimes;
    private final int techoMb;
    private final String kind;
    private final String queEs;

    TipoDeMaterial(Set<String> mimes, int techoMb, String kind, String queEs) {
        this.mimes = mimes;
        this.techoMb = techoMb;
        this.kind = kind;
        this.queEs = queEs;
    }

    public Set<String> mimes() {
        return mimes;
    }

    /** El máximo de WhatsApp en MB; 0 en un enlace. */
    public int techoMb() {
        return techoMb;
    }

    /** Cómo se llama el medio en el contrato con el bot ({@code image}, {@code video}, {@code audio}, {@code document}, {@code link}). */
    public String kind() {
        return kind;
    }

    public String queEs() {
        return queEs;
    }

    public boolean tieneArchivo() {
        return this != ENLACE;
    }
}
