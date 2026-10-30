package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.campanas.NumeroDelEvento;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lo que el HTML final necesita del CRM y no de la landing: a dónde registrar, dónde vive
 * {@code /entrada}, el texto del consentimiento y el prefijo del país.
 *
 * <p>{@code baseEntrada} se lee como propiedad y no del módulo {@code correo}: es solo un origen y
 * no merece una dependencia entre módulos. Vacío (en local) vale {@code apiBase}, porque
 * {@code /entrada} la sirve el mismo CRM.
 */
@Component
public class ConfigDelRegistro {

    private final CampanasProperties propiedades;
    private final String baseEntrada;
    private final NumeroDelEvento numeros;

    public ConfigDelRegistro(CampanasProperties propiedades, NumeroDelEvento numeros,
                             @Value("${renaser.correo.base-entrada:}") String baseEntrada) {
        this.propiedades = propiedades;
        this.numeros = numeros;
        this.baseEntrada = baseEntrada == null ? "" : baseEntrada.replaceAll("/+$", "");
    }

    public MontadorLanding.Config config() {
        return config(propiedades.whatsapp().numero());
    }

    /** La del evento: el botón de WhatsApp de su landing lleva a su primer número (spec 025) y, sin él, al de siempre. */
    public MontadorLanding.Config config(UUID eventoId) {
        return config(numeros.de(eventoId));
    }

    private MontadorLanding.Config config(String numeroWhatsapp) {
        return new MontadorLanding.Config(propiedades.apiBase(),
                baseEntrada.isBlank() ? propiedades.apiBase() : baseEntrada,
                propiedades.consentimiento().version(), propiedades.consentimiento().texto(),
                propiedades.prefijoPais(), numeroWhatsapp, propiedades.whatsapp().saludo());
    }

    public String endpointRegistro() {
        return propiedades.endpointRegistro();
    }
}
