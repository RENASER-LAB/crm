package com.renaser.crm.renaser_crm.conocimiento;

import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Le pone a cada pregunta si el bot ya la conoce: si ya consultó el feed con su revisión vigente.
 * La consola lo muestra como «El bot ya la conoce» o «El bot la aprende en un minuto».
 */
@Component
public class SaberDelBot {

    public List<GestionFaq.Vista> conEstado(List<ConocimientoFaq> faqs) {
        return faqs.stream().map(this::conEstado).toList();
    }

    public GestionFaq.Vista conEstado(ConocimientoFaq f) {
        return GestionFaq.Vista.de(f, null);
    }
}
