package com.renaser.crm.renaser_crm.material.dominio;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una pieza de la biblioteca de una marca. Nunca se borra: se desactiva (un envío ya hecho puede apuntar a ella).
 *
 * @param descripcion corta; es lo que verá el agente con IA del Sprint 2
 * @param palabras    las que fija el equipo; el bot compara por palabra completa, sin tildes ni mayúsculas
 * @param archivo     la referencia al almacén, o nulo en un {@code ENLACE}
 * @param enlaceUrl   la URL https de un {@code ENLACE}, o nula
 */
public record Material(UUID id, UUID marcaId, TipoDeMaterial tipo, String nombre, String descripcion, List<String> palabras,
                       Archivo archivo, String enlaceUrl, boolean activo, Instant creadaEn, Instant actualizadaEn) {

    public static final int NOMBRE_MAXIMO = 120;
    public static final int DESCRIPCION_MAXIMA = 300;
    public static final int PALABRAS_MAXIMO = 20;
    public static final int PALABRA_MINIMA = 2;
    public static final int PALABRA_MAXIMA = 40;
    public static final int ENLACE_MAXIMO = 500;

    /** El archivo en el almacén; los bytes no viven en la base. */
    public record Archivo(String clave, String nombre, String mime, long bytes) {
    }

    public Material {
        palabras = List.copyOf(palabras);
    }
}
