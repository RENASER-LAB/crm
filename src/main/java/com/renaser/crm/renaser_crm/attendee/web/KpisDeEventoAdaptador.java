package com.renaser.crm.renaser_crm.attendee.web;

import com.renaser.crm.renaser_crm.shared.ports.KpisDeEvento;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Entrega al módulo de agentes las mismas cifras que la pantalla de KPIs, por el puerto {@link KpisDeEvento}. */
@Component
class KpisDeEventoAdaptador implements KpisDeEvento {

    private final KpisService kpis;

    KpisDeEventoAdaptador(KpisService kpis) {
        this.kpis = kpis;
    }

    @Override
    public Kpis calcular(UUID eventoId, LocalDate desde, LocalDate hasta) {
        KpisResponse r = kpis.calcular(eventoId, desde, hasta);
        return new Kpis(r.embudo().interesados(), r.embudo().inscritos(), r.embudo().confirmados(),
                r.embudo().asistieron(),
                r.serie().stream().map(d -> new Dia(d.fecha(), d.inscritos())).toList());
    }
}
