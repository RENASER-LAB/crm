package com.renaser.crm.renaser_crm.redes.aplicacion;

/**
 * Por qué no se pudo leer de Meta (specs/006, research R2). El mensaje nunca lleva la clave: el lector
 * real la borra antes de crear la excepción (FR-005). El {@link #codigo()} es el de la API
 * ({@code ProblemaRedes.codigo}).
 */
public abstract sealed class FalloMeta extends RuntimeException
        permits FalloMeta.SinClave, FalloMeta.ClaveInvalida, FalloMeta.NoDisponible {

    private FalloMeta(String mensaje) {
        super(mensaje);
    }

    public abstract String codigo();

    /** El servidor no tiene clave de Meta. */
    public static final class SinClave extends FalloMeta {

        public SinClave() {
            super("Falta la clave de Meta en la configuración del servidor (RENASER_REDES_META_TOKEN).");
        }

        @Override
        public String codigo() {
            return "SIN_CLAVE";
        }
    }

    /** Meta dice que la clave venció o no vale (su código 190). */
    public static final class ClaveInvalida extends FalloMeta {

        public ClaveInvalida() {
            super("La clave de Meta venció o no es válida. Hay que generar una nueva y ponerla en el servidor.");
        }

        @Override
        public String codigo() {
            return "CLAVE_INVALIDA";
        }
    }

    /** Meta no respondió, limitó el uso tras los reintentos o devolvió otro error. */
    public static final class NoDisponible extends FalloMeta {

        public NoDisponible(String mensaje) {
            super(mensaje);
        }

        @Override
        public String codigo() {
            return "META_NO_DISPONIBLE";
        }
    }
}
