package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Un mensaje de la bienvenida (specs/019): un texto, o una imagen, un video o un documento con texto al pie opcional.
 * Los límites son los de WhatsApp: lo que no cumple no se guarda, para que nunca falle al enviarse.
 *
 * @param plantillaRespaldo plantilla aprobada por Meta para cuando la ventana de 24 h está cerrada; {@code null} = sin
 *                          ventana, ese paso no sale (queda {@code SUPRIMIDO} con su motivo)
 * @param extras            hasta 2 redacciones más del texto (spec 044, G9): cada persona recibe siempre la misma, repartidas entre las 3;
 *                          vacío = una sola redacción, como siempre
 */
public record PasoBienvenida(int posicion, Tipo tipo, String texto, Archivo archivo, String plantillaRespaldo, List<String> extras) {

    public static final int REDACCIONES_EXTRA_MAX = 2;

    /** Con una sola redacción: la forma de antes de la spec 044. */
    public PasoBienvenida(int posicion, Tipo tipo, String texto, Archivo archivo, String plantillaRespaldo) {
        this(posicion, tipo, texto, archivo, plantillaRespaldo, List.of());
    }

    /** El texto y sus redacciones extra, en ese orden: lo que se reparte entre las personas. */
    public List<String> redacciones() {
        List<String> todas = new ArrayList<>();
        if (texto != null) {
            todas.add(texto);
        }
        todas.addAll(extras);
        return todas;
    }

    public static final int TEXTO_MAX = 1024;

    public enum Tipo {
        TEXTO(0, Set.of()),
        IMAGEN(5L * 1024 * 1024, Set.of("image/jpeg", "image/png")),
        VIDEO(16L * 1024 * 1024, Set.of("video/mp4", "video/3gpp")),
        DOCUMENTO(100L * 1024 * 1024, Set.of("application/pdf"));

        private final long maxBytes;
        private final Set<String> tipos;

        Tipo(long maxBytes, Set<String> tipos) {
            this.maxBytes = maxBytes;
            this.tipos = tipos;
        }

        public long maxBytes() {
            return maxBytes;
        }

        public Set<String> tipos() {
            return tipos;
        }

        public boolean llevaArchivo() {
            return this != TEXTO;
        }
    }

    /** Un archivo ya subido al almacén: la clave para leerlo, su nombre, su tipo y su tamaño. */
    public record Archivo(String clave, String nombre, String mime, long bytes) {

        public Archivo {
            Objects.requireNonNull(clave, "clave");
            Objects.requireNonNull(mime, "mime");
            if (bytes <= 0) {
                throw new IllegalArgumentException("El archivo está vacío");
            }
        }
    }

    public PasoBienvenida {
        Objects.requireNonNull(tipo, "tipo");
        if (posicion < 1 || posicion > Bienvenida.PASOS_MAX) {
            throw new IllegalArgumentException("Cada bienvenida tiene de 1 a " + Bienvenida.PASOS_MAX + " mensajes");
        }
        texto = texto == null || texto.isBlank() ? null : texto.strip();
        if (texto != null && texto.length() > TEXTO_MAX) {
            throw new IllegalArgumentException("El texto va hasta " + TEXTO_MAX + " caracteres");
        }
        if (tipo == Tipo.TEXTO) {
            if (texto == null) {
                throw new IllegalArgumentException("Un mensaje de texto necesita su texto");
            }
            if (archivo != null) {
                throw new IllegalArgumentException("Un mensaje de texto no lleva archivo");
            }
        } else {
            exigirArchivo(tipo, archivo);
        }
        plantillaRespaldo = plantillaRespaldo == null || plantillaRespaldo.isBlank() ? null : plantillaRespaldo.strip();
        extras = extras == null ? List.of() : extras.stream().map(e -> e == null ? "" : e.strip()).toList();
        if (extras.size() > REDACCIONES_EXTRA_MAX) {
            throw new IllegalArgumentException("Cada mensaje tiene hasta 3 redacciones");
        }
        if (!extras.isEmpty() && texto == null) {
            throw new IllegalArgumentException("Las redacciones extra necesitan la primera redacción");
        }
        if (extras.stream().anyMatch(e -> e.isEmpty() || e.length() > TEXTO_MAX)) {
            throw new IllegalArgumentException("Cada redacción va de 1 a " + TEXTO_MAX + " caracteres");
        }
    }

    /** Lo que se puede subir para ese tipo de mensaje; lo usa también la subida, antes de guardar el archivo. */
    public static void exigirArchivo(Tipo tipo, Archivo archivo) {
        if (archivo == null) {
            throw new IllegalArgumentException("Falta el archivo de " + nombre(tipo));
        }
        if (!tipo.tipos().contains(archivo.mime())) {
            throw new IllegalArgumentException("WhatsApp no acepta ese formato para " + nombre(tipo) + ": usa "
                    + String.join(", ", tipo.tipos()));
        }
        if (archivo.bytes() > tipo.maxBytes()) {
            throw new IllegalArgumentException("WhatsApp acepta " + nombre(tipo) + " de hasta "
                    + (tipo.maxBytes() / (1024 * 1024)) + " MB");
        }
    }

    private static String nombre(Tipo tipo) {
        return switch (tipo) {
            case TEXTO -> "texto";
            case IMAGEN -> "una imagen";
            case VIDEO -> "un video";
            case DOCUMENTO -> "un documento";
        };
    }
}
