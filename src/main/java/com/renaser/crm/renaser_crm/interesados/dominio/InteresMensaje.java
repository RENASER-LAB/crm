package com.renaser.crm.renaser_crm.interesados.dominio;

import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Un mensaje que el CRM le pide al bot. Se guarda antes de llamar: el reintento manda la misma {@code solicitud} con la
 * misma {@code Idempotency-Key} (su id) y no pueden salir dos.
 *
 * @param cuentaId nula = el número principal
 */
public record InteresMensaje(UUID id, String telefono, String nombre, UUID cuentaId, List<UUID> eventos,
                             InteresAlBot.Solicitud solicitud, EstadoMensaje estado, int intentos, Instant debidoEn,
                             Instant proximoIntentoEn) {

    public InteresMensaje {
        eventos = List.copyOf(eventos);
    }

    public String plantilla() {
        return solicitud.plantilla().nombre();
    }
}
