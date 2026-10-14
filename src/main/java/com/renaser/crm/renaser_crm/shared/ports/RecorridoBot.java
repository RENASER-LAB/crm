package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Por dónde anda cada persona en el bot ({@code bot_recorrido}, V13): hoy, la entrada por el enlace
 * {@code (c:…)} de una campaña que atribuye el bot de conversación ({@code AtribucionesConversacion}).
 * Lo leen el embudo de campañas, los KPIs y la búsqueda de origen.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}). Los demás pasos (flujo, «Inscribirme», IA) los anotaba
 * el bot de Spring, que se quitó; quedan en la tabla como historia y los KPIs los siguen leyendo.
 *
 * <p><b>Nunca lanza.</b> Quien llama está atendiendo a una persona: un apunte que falla se loguea
 * y sigue.
 */
public interface RecorridoBot {

    /** Qué pasó. {@link #FLUJO} lleva el id de la respuesta de entrada. */
    enum Paso {
        /** Abrió un flujo del evento (tocó o escribió una respuesta de entrada). */
        FLUJO,
        /** Tocó «Inscribirme» de un evento. */
        INSCRIBIRME,
        /** Nada coincidía y la IA respondió con los datos del evento. */
        IA_RESPONDIO,
        /** Nada coincidía, la IA lo intentó y no supo: pasó al equipo. */
        IA_NO_SUPO,
        /** Tras varios mensajes sin coincidencia se le ofrecieron los flujos del evento. */
        FLUJOS_OFRECIDOS,
        /** Escribió con el enlace {@code (c:…)} de una campaña o variante (V17). */
        CAMPANA_ENTRADA,
        /** Saludó sin código ni rastro en el CRM y se le ofrecieron los próximos eventos (V17). */
        PROXIMOS_OFRECIDOS
    }

    void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso);

    /**
     * Igual, con la campaña y la variante por las que va la persona (V17): mide hasta dónde llega
     * cada campaña (FR-024) y deja el rastro con el que el bot la reconoce 24 h sin el código.
     *
     * <p>Por defecto ignora la campaña: una implementación anterior a V17 sigue funcionando igual.
     */
    default void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso, UUID campanaId,
                        UUID varianteId) {
        anotar(telefono, eventoId, respuestaId, paso);
    }

    /** No anota nada: para quien no tiene base (pruebas, un P2 anterior). */
    RecorridoBot NINGUNO = new RecorridoBot() {
        @Override
        public void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso) {
        }
    };
}
