package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/**
 * Cambiar la hora de un día que ya tiene inscritos (el caso del 26): se deja, y todo lo que
 * dependía de la hora se mueve con ella. La fecha sigue sin moverse.
 */
@TestPropertySource(properties = "renaser.gestion-eventos=true")
class HorarioDelDiaIT extends PruebaDeIntegracion {

    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService asistenteService;
    @Autowired private TicketService tickets;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;

    private Evento evento;
    private DiaEvento dia;
    private UUID ana;
    private LocalDate fecha;

    @BeforeEach
    void inscritaConEntrada() {
        registro.leerDelDominio(dominio);
        evento = crearEvento("con-hora", 15, 4);
        fecha = LocalDate.now(zona).plusDays(3);
        dia = crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
        ana = asistentes.save(Asistente.registrar(evento.getId(), "Ana", "+51999888777", null, reloj.instant())).getId();
        asistenteService.asegurarInscripcion(ana, dia.getId());
        tickets.emitir(ana, dia.getId()); // programa la entrada a −qr_min del inicio
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
    }

    @Test
    void conInscritosLaHoraSeCambiaYLaAgendaYLasEntradasLaSiguen() throws Exception {
        Instant qrAntes = qrProgramado();
        assertThat(qrAntes).isEqualTo(enLima(18, 0).minusSeconds(1440 * 60L));

        cambiar(fecha, "19:30", "23:00").andExpect(status().isOk());

        assertThat(qrProgramado()).isEqualTo(enLima(19, 30).minusSeconds(1440 * 60L));
        assertThat(jdbc.sql("select expira_en from crm.ticket_checkin where asistente_id = ?")
                .param(ana).query(Timestamp.class).single().toInstant())
                .isEqualTo(enLima(23, 0));
    }

    @Test
    void conInscritosLaFechaNoSeMueve() throws Exception {
        cambiar(fecha.plusDays(1), "18:00", "21:00").andExpect(status().isConflict());
        assertThat(qrProgramado()).isEqualTo(enLima(18, 0).minusSeconds(1440 * 60L));
    }

    private org.springframework.test.web.servlet.ResultActions cambiar(LocalDate nuevaFecha, String inicio, String fin)
            throws Exception {
        return mvc.perform(put("/api/admin/eventos/" + evento.getId() + "/dias/" + dia.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fecha\":\"" + nuevaFecha + "\",\"inicio\":\"" + inicio + "\",\"fin\":\"" + fin + "\"}"));
    }

    private Instant qrProgramado() {
        return jdbc.sql("select send_at from crm.envio_programado where asistente_id = ? and plantilla = 'entrada_evento'"
                        + " and estado = 'PENDIENTE'")
                .param(ana).query(Timestamp.class).single().toInstant();
    }

    private Instant enLima(int hora, int minuto) {
        return fecha.atTime(hora, minuto).atZone(evento.getZona()).toInstant();
    }
}
