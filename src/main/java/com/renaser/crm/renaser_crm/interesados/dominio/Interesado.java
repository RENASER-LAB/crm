package com.renaser.crm.renaser_crm.interesados.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Una persona y un evento que dejó a medias. {@code dia} solo viene en la etapa {@link Etapa#DIA}.
 *
 * @param clave          identifica su visita a la landing, para retirar lo suyo al desmarcar la casilla
 * @param campanaCodigo  código de la campaña o variante de la landing, si la landing lo informó
 * @param interesMensajeId el mensaje en que se ofreció, o en que va a salir
 */
public record Interesado(UUID id, String telefono, UUID eventoId, String nombre, Etapa etapa, LocalDate dia,
                         String clave, String campanaCodigo, Consentimiento consentimiento, Origen origen,
                         EstadoInteresado estado, String motivo, Instant ultimaActividad, UUID interesMensajeId,
                         Instant creadoEn) {

    /** De dónde llegó, para atribuir la campaña. */
    public record Origen(String utmSource, String utmCampaign, String utmContent, String ctwaClid) {
    }

    public Interesado con(EstadoInteresado nuevo, String porQue) {
        return new Interesado(id, telefono, eventoId, nombre, etapa, dia, clave, campanaCodigo, consentimiento, origen,
                nuevo, porQue, ultimaActividad, interesMensajeId, creadoEn);
    }
}
