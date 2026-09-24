package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Por dónde anda cada persona en el bot: qué flujo de un evento abrió, si llegó a «Inscribirme»,
 * si respondió la IA, y cuántos mensajes seguidos no supimos atender.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}, tablas {@code bot_recorrido} y
 * {@code bot_sin_coincidencia}, V13). Lo llama <b>P1</b> ({@code agentclient}) mientras contesta.
 *
 * <p><b>Nunca lanza.</b> Quien llama está contestando a una persona: un apunte que falla se loguea
 * y la respuesta sale igual.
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
        FLUJOS_OFRECIDOS
    }

    void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso);

    /**
     * Un mensaje más que no supimos atender.
     *
     * @return cuántos van seguidos (1 el primero). Una racha de hace más de 24 h no cuenta.
     */
    int sinCoincidencia(String telefono);

    /** Algo sí coincidió (o ya se le ofrecieron los flujos): la racha vuelve a cero. */
    void coincidio(String telefono);

    /** No anota nada: para quien no tiene base (pruebas, un P2 anterior). */
    RecorridoBot NINGUNO = new RecorridoBot() {
        @Override
        public void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso) {
        }

        @Override
        public int sinCoincidencia(String telefono) {
            return 0;
        }

        @Override
        public void coincidio(String telefono) {
        }
    };
}
