package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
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

    public ConfigDelRegistro(CampanasProperties propiedades,
                             @Value("${renaser.correo.base-entrada:}") String baseEntrada) {
        this.propiedades = propiedades;
        this.baseEntrada = baseEntrada == null ? "" : baseEntrada.replaceAll("/+$", "");
    }

    public MontadorLanding.Config config() {
        return new MontadorLanding.Config(propiedades.apiBase(),
                baseEntrada.isBlank() ? propiedades.apiBase() : baseEntrada,
                propiedades.consentimiento().version(), propiedades.consentimiento().texto(),
                propiedades.prefijoPais(), propiedades.whatsapp().numero(), propiedades.whatsapp().saludo());
    }

    public String endpointRegistro() {
        return propiedades.endpointRegistro();
    }
}
