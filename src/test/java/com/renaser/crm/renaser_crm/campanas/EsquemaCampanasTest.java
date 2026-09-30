package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/** V17 sobre H2 con las entidades reales: si una columna no cuadra, esto cae antes que producción. */
class EsquemaCampanasTest extends PruebaDeIntegracion {

    @Autowired CampanaRepository campanas;
    @Autowired VarianteRepository variantes;
    @Autowired VersionRepository versiones;
    @Autowired CodigosCampana codigos;

    @Test
    @DisplayName("evento → campaña de un día → variante → versión se guardan y se leen")
    void jerarquia() {
        Evento evento = crearEvento("renaser-week", 0, 3);
        DiaEvento dia = crearDiaFuturo(evento);

        Campana campana = campanas.save(new Campana(Uuid7.nuevo(), evento.getId(), dia.getId(),
                "Riqueza · Mié 16", codigos.nuevo(), null, "test", reloj.instant()));
        Variante variante = variantes.save(new Variante(Uuid7.nuevo(), campana.getId(), "Verde",
                codigos.nuevo(), null, null, "test", reloj.instant()));
        versiones.save(new Version(Uuid7.nuevo(), variante.getId(), 1, "campanas/x/v1.html",
                "a".repeat(64), 1024, "[]", "test", reloj.instant()));

        assertThat(versiones.findByVarianteIdAndNumero(variante.getId(), 1)).isPresent();
        assertThat(campanas.findByEventoIdOrderByCreadoEnAsc(evento.getId()))
                .singleElement().extracting(Campana::getDiaEventoId).isEqualTo(dia.getId());
    }

    @Test
    @DisplayName("dos versiones con el mismo numero en la misma variante no entran")
    void numeroUnico() {
        Evento evento = crearEvento("renaser-week-2", 0, 3);
        Campana campana = campanas.save(new Campana(Uuid7.nuevo(), evento.getId(), null, "C", codigos.nuevo(),
                null, "test", reloj.instant()));
        Variante variante = variantes.save(new Variante(Uuid7.nuevo(), campana.getId(), "A", codigos.nuevo(),
                null, null, "test", reloj.instant()));
        versiones.saveAndFlush(new Version(Uuid7.nuevo(), variante.getId(), 1, "k1", "a".repeat(64), 1, "[]",
                "test", reloj.instant()));

        assertThatThrownBy(() -> versiones.saveAndFlush(new Version(Uuid7.nuevo(), variante.getId(), 1, "k2",
                "b".repeat(64), 1, "[]", "test", reloj.instant())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
