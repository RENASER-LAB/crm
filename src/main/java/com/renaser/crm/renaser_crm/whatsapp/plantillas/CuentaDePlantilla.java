package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;

/**
 * Elige en qué cuenta de WhatsApp (WABA) se crea, se lee o se sigue una plantilla (spec 032, FR-013).
 *
 * <ul>
 *   <li>Sin {@code cuentaId}: la cuenta por defecto del CRM, que es como siempre ha sido. Aquí devuelve {@code null}.</li>
 *   <li>Con el id de un número del bot: se comprueba que el bot lo conoce (una lista vieja no vale) y se devuelve ese id.
 *       La WABA y el token de ese número los resuelve el bot ({@code PlantillasDeCuenta}); el CRM nunca los ve.</li>
 *   <li>Con el id del número <b>principal</b> (el de Renaser): también es la cuenta por defecto, con el token del CRM,
 *       así que devuelve {@code null}. Una plantilla del principal no puede quedar duplicada en dos cuentas.</li>
 * </ul>
 */
@Component
public class CuentaDePlantilla {

    private final NumerosWhatsApp numeros;

    public CuentaDePlantilla(NumerosWhatsApp numeros) {
        this.numeros = numeros;
    }

    /**
     * @return {@code null} si es la cuenta por defecto; si no, el id del número cuya cuenta se usa
     * @throws RechazoConCodigoException 422 {@code numero_desconocido}; 503 {@code bot_no_disponible}
     */
    public UUID resolver(UUID cuentaId) {
        if (cuentaId == null) {
            return null;
        }
        try {
            if (numeros.disponibles().stream().noneMatch(n -> cuentaId.equals(n.cuentaId()))) {
                throw new RechazoConCodigoException(422, "numero_desconocido",
                        "Ese número de WhatsApp no está dado de alta en el bot: elige uno de la lista.");
            }
            return numeros.esPrincipal(cuentaId) ? null : cuentaId;
        } catch (NumerosWhatsApp.NoDisponible e) {
            throw new RechazoConCodigoException(503, "bot_no_disponible",
                    "El bot no contesta: no se puede saber la cuenta de WhatsApp de ese número ahora.");
        }
    }
}
