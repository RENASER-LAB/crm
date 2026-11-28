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
 * @param vip             tiene una orden de pago {@code PAGADA} (spec 042, A-01): la ficha muestra la insignia «VIP»
 * @param baja            pidió no recibir más mensajes (supresión por teléfono o asistente en BAJA)
 * @param linea           la historia de la persona, de lo más reciente a lo más antiguo
 * @param contactosRed    las fichas de redes vinculadas a este teléfono, vacía si nunca llegó por una red
 * @param atribuciones    de qué campaña, variante y versión vino cada inscripción, con sus UTM
 *                        (specs/001-campanas-landing-html, US4 esc. 1); vacía si nunca llegó por una
 */
public record ContactoFicha(UUID id, String telefono, String telefonoEnmascarado, String nombre,
                            List<String> nombres, String email, String canalOrigen, boolean baja,
                            Instant bajaDesde, List<Consentimiento> consentimientos,
                            List<Inscripcion> inscripciones, List<Interes> interes,
                            Conversacion conversacion, List<MensajeCorto> ultimosMensajes,
                            List<String> etiquetas, List<Nota> notas, List<Evento> linea,
                            List<Atribucion> atribuciones, List<ContactoRed> contactosRed,
                            List<Calificacion> calificaciones, boolean vip) {

    /** Lo que el agente (o el panel) aprendió de la persona en una marca (spec 041): temperatura, negocio, dolor y notas cortas. */
    public record Calificacion(UUID marcaId, String marca, String temperatura, String dolor, String negocio, String notas, String origen,
                               Instant actualizadaEn) {
    }

    /**
     * Una ficha de red (Instagram, Facebook) vinculada a este teléfono por el código de un solo uso (specs/014).
     *
     * @param unidaA si la ficha se unió a otra del mismo teléfono (se puede deshacer); {@code null} si es la principal
     */
    public record ContactoRed(UUID id, String red, String usuario, String cuenta, String campana, String publicacionExterna,
                              Instant vinculadoEn, UUID unidaA, Instant unidaEn) {
    }

    /**
     * Una atribución a campaña: por dónde llegó a una inscripción.
     *
     * @param version        número de versión del HTML final; {@code null} si llegó por el chat o
     *                       por el enlace general de la campaña
     * @param canal          {@code LANDING} o {@code WHATSAPP}
     * @param utm            utm_source, utm_campaign, utm_content y ctwa_clid, los que trajo
     * @param primera        la primera atribución de ese asistente: la que cuenta en el embudo
     * @param desdeArchivada se registró con el HTML de una variante ya archivada
     * @param marcaOrganizadora la marca del evento (spec 029): de ella es la inscripción
     * @param cuenta         la cuenta de Meta que anunció la variante, si tiene ({@code @usuario}); puede ser de otra marca
     * @param marcaDeLaCuenta la marca de esa cuenta
     */
    public record Atribucion(UUID asistenteId, UUID eventoId, String evento, UUID campanaId, String campana,
                         UUID varianteId, String variante, Integer version, String canal,
                         java.util.Map<String, String> utm, boolean primera, boolean desdeArchivada,
                         Instant creadoEn, String marcaOrganizadora, String cuenta, String marcaDeLaCuenta) {
    }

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
