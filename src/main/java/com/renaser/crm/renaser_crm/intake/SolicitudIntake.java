package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import java.time.LocalDate;
import java.util.List;

/**
 * Entrada del registro, ya desacoplada del JSON de la API.
 *
 * @param dias        fechas a las que se inscribe; vacío = todos los días abiertos del evento
 * @param campana     código de variante o de campaña (HTML final u origen que encontró el bot);
 *                    opcional, y uno desconocido no impide el registro
 * @param campanaVersion versión del HTML final, si viene de la landing
 */
public record SolicitudIntake(String eventoSlug, String nombre, String telefono, String email,
                              List<LocalDate> dias, DatosConsentimiento consentimiento,
                              String utmSource, String ctwaClid, String utmCampaign, String utmContent,
                              String campana, Integer campanaVersion, boolean requierePago) {

    public SolicitudIntake {
        dias = dias == null ? List.of() : List.copyOf(dias);
    }

    /** Sin decir si se paga: lo decide la campaña o el evento ({@code CobroDeCampanas}). */
    public SolicitudIntake(String eventoSlug, String nombre, String telefono, String email,
                           List<LocalDate> dias, DatosConsentimiento consentimiento,
                           String utmSource, String ctwaClid, String utmCampaign, String utmContent,
                           String campana, Integer campanaVersion) {
        this(eventoSlug, nombre, telefono, email, dias, consentimiento, utmSource, ctwaClid, utmCampaign,
                utmContent, campana, campanaVersion, false);
    }

    /** La forma de siempre, sin campaña: las landings y la inscripción por chat anteriores. */
    public SolicitudIntake(String eventoSlug, String nombre, String telefono, String email,
                           List<LocalDate> dias, DatosConsentimiento consentimiento,
                           String utmSource, String ctwaClid) {
        this(eventoSlug, nombre, telefono, email, dias, consentimiento, utmSource, ctwaClid, null, null, null, null, false);
    }

    public record DatosConsentimiento(boolean aceptado, String textoVersion, String textoAceptado,
                                      String ip, CanalOrigen canalOrigen) {
    }
}
