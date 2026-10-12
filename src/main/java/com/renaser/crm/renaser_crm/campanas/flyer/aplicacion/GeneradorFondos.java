package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

/**
 * Quien pinta el fondo sintético del flyer (specs/003, FR-020, FR-022, R8, T042): la API de
 * imágenes de OpenAI, un degradado de prueba en local, o nadie si está apagado. <b>Nunca lanza</b>:
 * si no puede, devuelve un resultado no disponible con su motivo.
 *
 * <p>Vive en la aplicación, como {@link RedactorFlyer}: quien pide el fondo no depende de cómo se
 * llega al servicio.
 */
public interface GeneradorFondos {

    /** «Sin texto, sin logos y sin personas reconocibles» lo añade siempre cada implementación real. */
    Resultado generar(String escena);

    /** {@code false} si está apagado o le falta la clave: la pantalla lo dice (FR-022). */
    boolean disponible();

    /**
     * Lo que gastó la imagen, si el servicio lo informó. Cada número es {@code null} si no.
     *
     * @param modelo la clave de su tarifa en {@code renaser.campanas.flyers.precios}
     */
    record Uso(String modelo, Integer tokensEntrada, Integer tokensEntradaCache, Integer tokensSalida) {
    }

    /**
     * @param imagen       los bytes, PNG, JPEG o WebP; {@code null} si no está disponible
     * @param uso          {@code null} si no se informó: el costo queda como desconocido, nunca 0
     * @param llegoAlServicio la petición llegó al servicio y pudo gastar: el uso se registra aunque
     *                     falle (FR-031). {@code false} si está apagado o no se pudo conectar
     */
    record Resultado(boolean disponible, String motivo, byte[] imagen, Uso uso, boolean llegoAlServicio) {

        public static Resultado lista(byte[] imagen, Uso uso) {
            return new Resultado(true, null, imagen, uso, true);
        }

        /** Llegó al servicio y no hubo imagen. */
        public static Resultado noDisponible(String motivo, Uso uso) {
            return new Resultado(false, motivo, null, uso, true);
        }

        /** Ni siquiera se llamó: apagado, sin clave o sin conexión. */
        public static Resultado sinLlamada(String motivo) {
            return new Resultado(false, motivo, null, null, false);
        }
    }
}
