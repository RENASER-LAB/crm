package com.renaser.crm.renaser_crm.seguimiento.dominio;

/** Las reglas del Validador del Seguimiento, con su resultado y su descripción para personas (la consola la muestra). */
public enum ReglaDeSeguimiento {
    OK(ResultadoValidacion.AUTOMATICO, "Pasó todas las reglas"),
    ETIQUETA_SIN_FRASE_REAL(ResultadoValidacion.REVISION, "Una etiqueta no citó una frase real de la conversación y se descartó"),
    AJUSTE_FUERA_DE_TOPE(ResultadoValidacion.REVISION, "El ajuste de la IA pasaba de ±10 puntos y no se aplicó"),
    AJUSTE_SIN_FRASE_REAL(ResultadoValidacion.REVISION, "El ajuste de la IA no traía motivo y una frase real y no se aplicó"),
    BORRADOR_INVALIDO(ResultadoValidacion.REVISION, "El borrador traía un dato personal o era demasiado largo"),
    EVENTO_NO_PERMITIDO(ResultadoValidacion.REVISION, "El borrador ofrecía un evento que no es de la marca o que ya se le ofreció"),
    SIN_PLANTILLA_APROBADA(ResultadoValidacion.REVISION, "Pasaron las 24 h y la plantilla seguimiento_interes no está aprobada"),
    YA_PAGO_SIN_OFERTA(ResultadoValidacion.REVISION, "Dice que ya pagó: se usó el texto amable fijo, sin oferta"),
    YA_PAGO_FUERA_DE_VENTANA(ResultadoValidacion.REVISION, "Dice que ya pagó y pasaron las 24 h: no se envía nada, el equipo verifica el pago"),
    BAJA_AUTOMATICA(ResultadoValidacion.BLOQUEADO, "Pidió que no le escriban con una frase inequívoca: se registró su baja"),
    REQUIERE_PERSONA(ResultadoValidacion.REVISION, "La conversación pide que una persona la mire antes de escribir"),
    NO_CONTACTO(ResultadoValidacion.BLOQUEADO, "Pidió que no le escriban: bloqueado, nunca se le escribe");

    private final ResultadoValidacion resultado;
    private final String descripcion;

    ReglaDeSeguimiento(ResultadoValidacion resultado, String descripcion) {
        this.resultado = resultado;
        this.descripcion = descripcion;
    }

    public ResultadoValidacion resultado() {
        return resultado;
    }

    public String descripcion() {
        return descripcion;
    }
}
