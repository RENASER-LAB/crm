package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

/** Lo que dice la pantalla cuando la IA no pudo (FR-031 y FR-036): para personas, nunca el código técnico ni el texto de la IA. */
final class MotivosParaPersonas {

    static final String BLOQUEADA = "La IA devolvió algo que no se pudo comprobar con las cifras, así que no se muestra. Prueba volver a generarlo.";

    private MotivosParaPersonas() {
    }

    static String de(String motivo) {
        if (motivo == null) return "No se pudo generar el análisis.";
        return switch (motivo) {
            case "sin_sesion" -> "La suscripción de ChatGPT del agente no está conectada. Este análisis no usa ninguna clave pagada.";
            case "sesion_vencida" -> "La sesión de ChatGPT del agente venció. Hay que volver a conectarla.";
            case "limite_plan" -> "La suscripción de ChatGPT llegó a su límite de uso. Prueba más tarde.";
            case "modelo_no_disponible" -> "El modelo de la IA no está disponible ahora. Prueba más tarde.";
            case "sin_clave" -> "La IA no tiene cómo conectarse. Este análisis no usa ninguna clave pagada.";
            case "timeout" -> "La IA tardó demasiado en responder. Prueba de nuevo.";
            case "salida_invalida" -> BLOQUEADA;
            case "interrumpida" -> "El análisis se interrumpió antes de terminar. Prueba de nuevo.";
            default -> "No se pudo generar el análisis.";
        };
    }
}
