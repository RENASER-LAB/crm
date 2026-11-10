package com.renaser.crm.renaser_crm.agentes.dominio;

/** Las reglas del Validador, con su resultado y su descripción para personas (la consola la muestra). */
public enum Regla {
    OK(ResultadoValidacion.AUTOMATICO, "Pasó todas las reglas"),
    TEXTO_VACIO(ResultadoValidacion.BLOQUEADO, "La IA no devolvió texto"),
    DATO_PERSONAL(ResultadoValidacion.BLOQUEADO, "El texto trae un teléfono o un correo"),
    INGRESOS_EN_GRATUITO(ResultadoValidacion.BLOQUEADO, "El evento es gratuito y el texto habla de ingresos"),
    CIFRA_NO_CALCULADA(ResultadoValidacion.BLOQUEADO, "El texto trae una cifra que el CRM no calculó"),
    LARGO_EXCEDIDO(ResultadoValidacion.REVISION, "El texto pasa el largo máximo"),
    FUERA_DE_ALCANCE(ResultadoValidacion.REVISION, "El texto no nombra el evento o la semana de la tarea"),
    FALTA_INGRESOS(ResultadoValidacion.REVISION, "El evento es de pago y el texto no habla de ingresos"),
    // Propuestas de mejora (spec 032).
    TIPO_NO_PERMITIDO(ResultadoValidacion.BLOQUEADO, "El tipo de propuesta no es uno de los permitidos"),
    SIN_DATO(ResultadoValidacion.BLOQUEADO, "La propuesta no trae el dato del CRM que la respalda"),
    DATO_NO_EN_CONTEXTO(ResultadoValidacion.BLOQUEADO, "El dato de la propuesta no es una cifra que el CRM calculó"),
    POCA_EVIDENCIA(ResultadoValidacion.REVISION, "Hay poca muestra: menos visitas y registros que el mínimo"),
    IMPLICA_ACCION_DE_PERSONA(ResultadoValidacion.REVISION, "Implica gastar, publicar o cambiar precios: la ejecuta una persona");

    private final ResultadoValidacion resultado;
    private final String descripcion;

    Regla(ResultadoValidacion resultado, String descripcion) {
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
