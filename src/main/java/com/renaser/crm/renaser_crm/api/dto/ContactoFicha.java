package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * La ficha 360 de una persona: todo lo que el CRM sabe de un teléfono, venga de la tabla que venga.
 *
 * <p>Aquí el teléfono va <b>completo</b>, como en el detalle de una conversación: quien abre la
 * ficha de alguien concreto suele estar por llamarle o escribirle. En las listas va tapado.
 *
 * @param nombres         todos los nombres con los que se inscribió o se presentó, sin repetir
 * @param canalOrigen     por dónde llegó la primera vez ({@code LANDING}, {@code CTWA},
 *                        {@code WHATSAPP}…), según su primer consentimiento; {@code null} si nunca
 *                        se inscribió
 * @param baja            pidió no recibir más mensajes (supresión por teléfono o asistente en BAJA)
 * @param linea           la historia de la persona, de lo más reciente a lo más antiguo
 */
public record ContactoFicha(UUID id, String telefono, String telefonoEnmascarado, String nombre,
                            List<String> nombres, String email, String canalOrigen, boolean baja,
                            Instant bajaDesde, List<Consentimiento> consentimientos,
                            List<Inscripcion> inscripciones, List<Interes> interes,
                            Conversacion conversacion, List<MensajeCorto> ultimosMensajes,
                            List<String> etiquetas, List<Nota> notas, List<Evento> linea) {

    public record Consentimiento(String evento, boolean aceptado, String textoVersion, String canalOrigen,
                                 Instant otorgadoEn, Instant revocadoEn) {
    }

    /**
     * Su inscripción en un evento.
     *
     * @param etapa  la etapa de la oportunidad en ese evento
     * @param motivo por qué está perdida, si lo está
     * @param manual la etapa la puso alguien del equipo
     */
    public record Inscripcion(UUID asistenteId, UUID eventoId, String evento, String estado, String etapa,
                              String motivo, boolean manual, Instant inscritoEn, List<LocalDate> dias,
                              List<Ticket> tickets) {
    }

    /**
     * @param estado {@code VIGENTE}, {@code USADO} (se escaneó), {@code INVALIDADO} (se reemitió) o
     *               {@code VENCIDO}
     */
    public record Ticket(UUID id, LocalDate dia, String estado, Instant emitidoEn, Instant escaneadoEn) {
    }

    /** Su interés en un evento (o sin evento, si solo escribió). */
    public record Interes(UUID eventoId, String evento, String temperatura, String origen, String etapa,
                          String motivo, boolean manual, Instant primerContacto, Instant ultimoContacto,
                          Instant convertidoEn) {
    }

    public record Conversacion(UUID id, boolean ventanaAbierta, Instant ultimoEntranteEn, Instant ultimaActividad) {
    }

    public record MensajeCorto(UUID id, String direccion, String texto, String estado, Instant creadoEn) {
    }

    public record Nota(UUID id, String texto, String autor, Instant creadoEn) {
    }

    /**
     * Un hito de su historia.
     *
     * @param tipo {@code INSCRIPCION}, {@code INTERES}, {@code MENSAJE_ENTRANTE},
     *             {@code MENSAJE_SALIENTE}, {@code ESCANEO}, {@code CAMBIO_ESTADO}, {@code NOTA},
     *             {@code BAJA}
     */
    public record Evento(String tipo, Instant cuando, String titulo, String detalle) {
    }
}
