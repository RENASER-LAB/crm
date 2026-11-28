package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Instant;
import java.util.UUID;

/** Un aviso de una cita: cuándo sale y cómo le fue. Un reinicio no lo duplica: es único por cita y tipo. */
public record AvisoDeCita(UUID id, UUID citaId, TipoDeAviso tipo, Instant enviarEn, Estado estado, String motivo, int intentos,
                          Instant enviadoEn) {

    public enum Estado { PENDIENTE, ENVIADO, OMITIDO, CANCELADO }
}
