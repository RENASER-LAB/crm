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

    /**
     * Meta no respondió, limitó el uso tras los reintentos o devolvió otro error. Si fue un error de
     * Meta, lleva su código y su subcódigo (specs/008, research R3), para que cada lector distinga los
     * que tienen su propio motivo, como el «Fatal» 2207086 de las vistas en Facebook (R6).
     */
    public static final class NoDisponible extends FalloMeta {

        private final Integer codigoMeta;
        private final Integer subcodigoMeta;

        public NoDisponible(String mensaje) {
            this(mensaje, null, null);
        }

        /**
         * @param codigoMeta    el {@code error.code} de Meta; nulo si no hubo respuesta de Meta
         * @param subcodigoMeta el {@code error.error_subcode}; nulo si Meta no lo dio
         */
        public NoDisponible(String mensaje, Integer codigoMeta, Integer subcodigoMeta) {
            super(mensaje);
            this.codigoMeta = codigoMeta;
            this.subcodigoMeta = subcodigoMeta;
        }

        @Override
        public String codigo() {
            return "META_NO_DISPONIBLE";
        }

        /** El {@code error.code} de Meta, o nulo si el fallo fue de red o de formato. */
        public Integer codigoMeta() {
            return codigoMeta;
        }

        /** El {@code error.error_subcode} de Meta, o nulo. */
        public Integer subcodigoMeta() {
            return subcodigoMeta;
        }

        /** Si fue un corte (sin respuesta de Meta) o su «inténtalo más tarde» (código 2): no dice nada de lo que se pidió. */
        public boolean esPasajero() {
            return codigoMeta == null || codigoMeta == 2;
        }

        /**
         * Si Meta limitó el uso (sus códigos 4, 17, 32, 613 y 80001) y {@code ClienteGraphMeta} ya agotó los reintentos:
         * quien lee muchas cosas se detiene y sigue más tarde (spec 050, FR-011).
         */
        public boolean esLimiteDeUso() {
            return codigoMeta != null && java.util.Set.of(4, 17, 32, 613, 80001).contains(codigoMeta);
        }

        /** Si Meta respondió con este código y este subcódigo. */
        public boolean es(int codigo, int subcodigo) {
            return codigoMeta != null && codigoMeta == codigo && subcodigoMeta != null && subcodigoMeta == subcodigo;
        }
    }
}
