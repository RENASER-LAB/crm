package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;

/**
 * Los cupos de cada campaña (ya existían en sus condiciones, pero nadie los aplicaba) y los minutos de reserva que se
 * agregaron en V50. Los minutos se leen con SQL a la vista: no hace falta tocar la entidad ni las condiciones.
 */
@Service
public class PoliticaDeCuposCampanas implements PoliticaDeCupos {

    private final CampanaRepository campanas;
    private final JdbcClient jdbc;

    public PoliticaDeCuposCampanas(CampanaRepository campanas, JdbcClient jdbc) {
        this.campanas = campanas;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Politica> de(UUID campanaId) {
        return campanas.findById(campanaId).map(this::politica);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Politica> delEvento(UUID eventoId) {
        return campanas.findByEventoIdOrderByCreadoEnAsc(eventoId).stream().filter(c -> !c.archivada())
                .map(this::politica).toList();
    }

    private Politica politica(Campana c) {
        return jdbc.sql("select reserva_link_min, reserva_cip_min from crm.campana where id = ?").param(c.getId())
                .query((rs, n) -> new Politica(c.getId(), c.getEventoId(), c.getNombre(), c.getCupos(),
                        (Integer) rs.getObject(1), (Integer) rs.getObject(2)))
                .single();
    }
}
