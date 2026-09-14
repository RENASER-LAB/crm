package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import java.time.LocalDate;
import java.util.List;

/**
 * Entrada del registro, ya desacoplada del JSON de la API.
 *
 * @param dias fechas a las que se inscribe; vacío = todos los días abiertos del evento
 */
public record SolicitudIntake(String eventoSlug, String nombre, String telefono, String email,
                              List<LocalDate> dias, DatosConsentimiento consentimiento,
                              String utmSource, String ctwaClid) {

    public SolicitudIntake {
        dias = dias == null ? List.of() : List.copyOf(dias);
    }

    public record DatosConsentimiento(boolean aceptado, String textoVersion, String textoAceptado,
                                      String ip, CanalOrigen canalOrigen) {
    }
}
