package com.renaser.crm.renaser_crm.whatsapp;

import java.util.function.Supplier;

/**
 * Clave lógica estable de las respuestas a un mensaje entrante.
 *
 * <p>Las respuestas del bot (menú, botones, inscripción, agente, rescate) se deciden en el mismo
 * hilo que atiende el mensaje recibido. Abrir un <i>turno</i> con el {@code wamid} entrante hace
 * que cada respuesta sin clave propia reciba {@code respuesta:<wamid>:<n>}, en el orden en que
 * sale. Si el mismo mensaje se vuelve a procesar, las respuestas llevan las mismas claves y el
 * despachador nuevo no las duplica (T023/T045).
 *
 * <p>El instante del turno es el de su atención: si el mismo mensaje se reprocesa más tarde, la
 * solicitud repetida difiere en fechas y el servicio nuevo la rechaza como conflicto de
 * idempotencia, que también evita el duplicado.
 *
 * <p>Fuera de un turno no se inventa nada: la petición conserva la clave que trajo o ninguna.
 */
public final class ClaveDeEnvio {
    private record Turno(String entrante, java.time.Instant inicio, int[] siguiente) { }
    private static final ThreadLocal<Turno> TURNO = new ThreadLocal<>();

    private ClaveDeEnvio() { }

    /** Atiende un mensaje entrante dentro de su turno; los turnos anidados reutilizan el exterior. */
    public static <T> T enTurno(String providerMessageIdEntrante, Supplier<T> trabajo) {
        if (providerMessageIdEntrante == null || providerMessageIdEntrante.isBlank() || TURNO.get() != null) {
            return trabajo.get();
        }
        TURNO.set(new Turno(providerMessageIdEntrante, java.time.Instant.now(), new int[] {0}));
        try {
            return trabajo.get();
        } finally {
            TURNO.remove();
        }
    }

    public static void atenderEnTurno(String providerMessageIdEntrante, Runnable trabajo) {
        enTurno(providerMessageIdEntrante, () -> { trabajo.run(); return null; });
    }

    /** La petición con clave: la suya si la trae; si no, la siguiente del turno abierto. */
    public static PeticionEnvio asignar(PeticionEnvio p) {
        if (p.clave() != null) {
            return p;
        }
        Turno turno = TURNO.get();
        return turno == null ? p : p.conClave("respuesta:" + turno.entrante() + ":" + turno.siguiente()[0]++, turno.inicio());
    }
}
