package com.renaser.crm.renaser_crm.whatsapp;

/**
 * Dueño del número que envía, según la fase de migración (T045). Lo implementa
 * {@code conversationclient} solo cuando {@code renaser.conversacion.envios.habilitado=true};
 * sin implementación todo número está en {@link Fase#LEGADO} y nada cambia.
 *
 * <p>Lo consulta únicamente {@code MensajeriaSalienteImpl}, después del gate: la baja, la
 * ventana y los topes siguen decidiéndose aquí para todos los orígenes.
 */
public interface RutaDeSalida {

    enum Fase {
        /** Java manda por Meta, como siempre. */
        LEGADO,
        /** Java manda por Meta y refleja la solicitud al servicio nuevo, que no envía nada. */
        SOMBRA,
        /** Java manda por Meta; se comprueba que el servicio nuevo esté listo. */
        PREPARADO,
        /** Java nunca llama a Meta: entrega la solicitud estable al servicio nuevo. */
        NUEVO,
        /** Vuelta atrás: Java manda por Meta, como en LEGADO. */
        RETORNO
    }

    /** Fase del número configurado para salir ({@code renaser.meta.phone-number-id}): el principal. */
    Fase fase();

    /**
     * Fase de la cuenta (el número de WhatsApp) por la que sale una petición (spec 025, R12). {@code null} es el
     * principal ({@link #fase()}); una cuenta que no está configurada es un número que solo existe en el bot y sale
     * como {@link Fase#NUEVO}, así hay un único despachador por número.
     */
    default Fase fase(java.util.UUID cuenta) {
        return fase();
    }

    /** NUEVO: entrega al servicio de conversación por la cuenta de la petición. Nunca lanza: los fallos vuelven como resultado. */
    Delegado delegar(PeticionEnvio peticion);

    /** SOMBRA: refleja lo que Java acaba de mandar. Nunca lanza ni altera el envío real. */
    void reflejar(PeticionEnvio peticion);

    /** PREPARADO: comprueba (con caché) que el servicio nuevo esté listo. Solo informa. */
    boolean listo();

    /**
     * Lo que respondió el servicio nuevo.
     *
     * @param estado      cómo debe verlo quien pidió el envío
     * @param providerId  id del proveedor si el servicio ya lo tiene (ACEPTADO)
     * @param motivo      texto para outbox y logs
     */
    record Delegado(ResultadoEnvio.Estado estado, String providerId, String motivo) { }
}
