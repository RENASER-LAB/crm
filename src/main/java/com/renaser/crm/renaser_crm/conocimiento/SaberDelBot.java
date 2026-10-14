package com.renaser.crm.renaser_crm.conocimiento;

import com.renaser.crm.renaser_crm.conversationclient.PublicacionesConversacion;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Le pone a cada pregunta si el bot ya la conoce: si ya consultó el feed con su revisión vigente (o,
 * si se retiró, con su tombstone). La consola lo muestra como «El bot ya la conoce» o «El bot la
 * aprende en un minuto». Lo calcula el feed, que es quien anota lo que el bot recibió.
 */
@Component
public class SaberDelBot {

    private final PublicacionesConversacion feed;

    public SaberDelBot(PublicacionesConversacion feed) {
        this.feed = feed;
    }

    public List<GestionFaq.Vista> conEstado(List<ConocimientoFaq> faqs) {
        return faqs.stream().map(this::conEstado).toList();
    }

    public GestionFaq.Vista conEstado(ConocimientoFaq f) {
        return GestionFaq.Vista.de(f, feed.faqEntregada(f.id(), f.revision(), f.retirada()));
    }
}
