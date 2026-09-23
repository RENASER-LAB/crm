package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;

/**
 * La hora de un día de evento es hora de pared: «19:00» en la app es «19:00» en la base.
 *
 * <p>Regresión de un bug real: con {@code hibernate.jdbc.time_zone=UTC} la app guardaba 19:00
 * como 00:00 y lo deshacía al leer. Dentro de la app cuadraba; un evento cargado por SQL con
 * su hora real salía cinco horas antes en los WhatsApp y su QR caducaba antes de empezar.
 */
class HorasDelEventoIT extends PruebaDeIntegracion {

    @Autowired
    private DiaEventoRepository diasEvento;

    @Test
    @DisplayName("la hora que guarda la app es la misma que se ve en la base")
    void laHoraNoSeCorre() {
        Evento evento = crearEvento("horas", 15, 4);
        DiaEvento dia = crearDia(evento, LocalDate.now(zona).plusDays(3), LocalTime.of(19, 0), LocalTime.of(21, 0));

        String enLaBase = jdbc.sql("select cast(inicio as varchar) from crm.dia_evento where id = ?")
                .param(dia.getId()).query(String.class).single();

        assertThat(enLaBase).startsWith("19:00");
        assertThat(diasEvento.findById(dia.getId()).orElseThrow().getInicio()).isEqualTo(LocalTime.of(19, 0));
    }

    @Test
    @DisplayName("un día cargado por SQL con su hora real se lee con esa hora")
    void loCargadoPorSqlSeLeeIgual() {
        Evento evento = crearEvento("horas-sql", 15, 4);
        DiaEvento dia = crearDia(evento, LocalDate.now(zona).plusDays(3), LocalTime.of(9, 0), LocalTime.of(10, 0));
        jdbc.sql("update crm.dia_evento set inicio = '19:00', fin = '21:00' where id = ?").param(dia.getId()).update();

        assertThat(diasEvento.findById(dia.getId()).orElseThrow().getInicio()).isEqualTo(LocalTime.of(19, 0));
    }
}
