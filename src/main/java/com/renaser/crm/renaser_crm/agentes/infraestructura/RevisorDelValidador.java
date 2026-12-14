package com.renaser.crm.renaser_crm.agentes.infraestructura;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.agentes.dominio.Validador;
import com.renaser.crm.renaser_crm.shared.ports.RevisorDeSalidaDeIA;

/** El Validador de los agentes (spec 028) como puerto, para el análisis de contenido (spec 050, FR-034). */
@Component
class RevisorDelValidador implements RevisorDeSalidaDeIA {

    private final Validador validador = new Validador();

    @Override
    public List<String> numerosSobrantes(String texto, LocalDate desde, LocalDate hasta, Collection<BigDecimal> permitidos) {
        return validador.numerosSobrantes(texto, new Validador.Alcance(null, desde, hasta, null, permitidos));
    }

    @Override
    public boolean tieneDatoPersonal(String texto) {
        return Validador.tieneDatoPersonal(texto);
    }
}
