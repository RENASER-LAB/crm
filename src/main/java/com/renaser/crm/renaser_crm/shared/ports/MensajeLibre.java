package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Lo que viaja en {@code POST /agent/redactar-mensaje} (espejo de {@code contracts/openapi-agent.yaml}):
 * un recordatorio o una encuesta de la agenda escritos como <b>texto libre</b>, porque la persona
 * nos escribió hace poco y la ventana de 24 h de WhatsApp sigue abierta.
 *
 * <p>Los datos van ya resueltos y en el formato en que tienen que aparecer («jueves 2 de octubre»,
 * «17:00»): el agente los copia, no los calcula. Lo que devuelve se valida aquí otra vez; si no
 * cumple, Spring arma un texto de respaldo con los mismos datos.
 *
 * <p>Los nombres de campo van en camelCase, como en las rutas de la consola.
 */
public final class MensajeLibre {

    public static final int MAX_TEXTO = 600;
    public static final int MAX_MENSAJES = 6;
    public static final int MAX_TEXTO_MENSAJE = 300;

    private MensajeLibre() {
    }

    public enum Tipo {
        RECORDATORIO,
        ENCUESTA
    }

    /** @param direccion {@code ENTRANTE} o {@code SALIENTE} */
    public record MensajeReciente(String direccion, String texto) {
    }

    /**
     * @param tiempoRestante   «2 horas», «30 minutos»; solo en recordatorios
     * @param minutosRestantes ídem, en número
     * @param ultimosMensajes  los últimos de la conversación, del más viejo al más nuevo; puede ir vacío
     */
    public record Peticion(Tipo tipo, String nombre, String evento, String campana, String fecha,
                           String inicio, String fin, String sede, String direccion,
                           Integer minutosRestantes, String tiempoRestante,
                           List<MensajeReciente> ultimosMensajes) {

        public Peticion {
            ultimosMensajes = ultimosMensajes == null ? List.of() : List.copyOf(ultimosMensajes);
        }
    }

    /** @param motivo por qué {@code disponible=false} (trazas) */
    public record Resultado(boolean disponible, String texto, String motivo) {

        /**
         * ¿Se puede mandar tal cual? El agente ya valida, pero Spring no se fía: largo, sin
         * marcadores, con la fecha y la hora que se le dieron, y terminando en una pregunta.
         */
        public boolean enviable(Peticion peticion) {
            if (!disponible || texto == null || texto.isBlank()) {
                return false;
            }
            String t = texto.strip();
            if (t.codePointCount(0, t.length()) > MAX_TEXTO || t.contains("[COMPLETAR")) {
                return false;
            }
            if (peticion.tipo() == Tipo.RECORDATORIO
                    && (!contiene(t, peticion.fecha()) || !contiene(t, peticion.inicio()))) {
                return false;
            }
            return terminaEnPregunta(t);
        }

        private static boolean contiene(String texto, String dato) {
            return dato == null || dato.isBlank() || texto.toLowerCase().contains(dato.strip().toLowerCase());
        }
    }

    /** Termina en «?», sin contar los emojis ni los espacios que vengan detrás. */
    public static boolean terminaEnPregunta(String texto) {
        int i = texto.length();
        while (i > 0) {
            int cp = texto.codePointBefore(i);
            if (Character.isLetterOrDigit(cp) || cp == '?' || cp == '.' || cp == '!') {
                return cp == '?';
            }
            i -= Character.charCount(cp);
        }
        return false;
    }
}
