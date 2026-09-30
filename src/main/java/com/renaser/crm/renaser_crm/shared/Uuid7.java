package com.renaser.crm.renaser_crm.shared;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * UUID versión 7 (RFC 9562): 48 bits de milisegundos Unix delante y 74 bits aleatorios detrás.
 *
 * <p>Por qué v7 en las tablas nuevas y no el {@link UUID#randomUUID()} (v4) de siempre: al ser
 * ordenable por tiempo, cada fila nueva cae al final del índice B-tree en vez de en un punto
 * cualquiera, así que el índice no se fragmenta y ordenar por id es ordenar por fecha de alta. Los
 * v4 que ya existen conviven sin problema en la misma columna {@code uuid}.
 *
 * <p>No es monótono dentro del mismo milisegundo (la parte aleatoria decide). Para desempatar
 * inserciones del mismo milisegundo está la columna de fecha de cada tabla.
 */
public final class Uuid7 {

    private static final SecureRandom AZAR = new SecureRandom();

    private Uuid7() {
    }

    public static UUID nuevo() {
        return nuevo(System.currentTimeMillis());
    }

    public static UUID nuevo(Clock reloj) {
        return nuevo(reloj.millis());
    }

    static UUID nuevo(long milisegundos) {
        byte[] b = new byte[16];
        AZAR.nextBytes(b);
        for (int i = 0; i < 6; i++) {
            b[i] = (byte) (milisegundos >>> (40 - 8 * i));
        }
        b[6] = (byte) ((b[6] & 0x0f) | 0x70); // versión 7
        b[8] = (byte) ((b[8] & 0x3f) | 0x80); // variante RFC 9562 (10xx)

        long alto = 0;
        long bajo = 0;
        for (int i = 0; i < 8; i++) {
            alto = (alto << 8) | (b[i] & 0xff);
            bajo = (bajo << 8) | (b[i + 8] & 0xff);
        }
        return new UUID(alto, bajo);
    }

    /** Milisegundos Unix que lleva dentro un UUIDv7. */
    public static long milisegundosDe(UUID id) {
        if (id.version() != 7) {
            throw new IllegalArgumentException("No es un UUIDv7: " + id);
        }
        return id.getMostSignificantBits() >>> 16;
    }
}
