package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** Lo que consume la consola de P3: lista filtrada, detalle, eventos y cola offline. */
class ConsolaIT extends PruebaDeIntegracion {

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private AsistenteService asistenteService;

    @Autowired
    private TicketService tickets;

    @Test
    void listaFiltradaYConTelefonoEnmascarado() throws Exception {
        Evento congreso = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(congreso);
        Evento taller = crearEvento("taller", 15, 4);
        crearDiaFuturo(taller);

        alta(congreso, dia, "Ana Quispe", "+51999888777");
        alta(congreso, dia, "Bruno Salas", "+51999888778");
        alta(taller, null, "Carla Mamani", "+51999888779");

        mvc.perform(get("/api/asistentes").param("eventoId", congreso.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].telefonoEnmascarado").value("+51 9** *** 778"))
                .andExpect(jsonPath("$.items[0].dias.length()").value(1));

        mvc.perform(get("/api/asistentes").param("q", "ana"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].nombre").value("Ana Quispe"));

        mvc.perform(get("/api/asistentes").param("estado", "CONFIRMADO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void elDetalleTraeEscaneosYEnviosAunqueP1NoHayaProgramadoNada() throws Exception {
        Evento congreso = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(congreso);
        Asistente ana = alta(congreso, dia, "Ana Quispe", "+51999888777");
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), dia.getId());

        mvc.perform(post("/api/checkin/scan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + ticket.getToken() + "\",\"dispositivoId\":\"p1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("VALIDO"));

        mvc.perform(get("/api/asistentes/" + ana.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ASISTIO"))
                .andExpect(jsonPath("$.escaneos.length()").value(1))
                .andExpect(jsonPath("$.escaneos[0].modo").value("QR"))
                .andExpect(jsonPath("$.envios.length()").value(0));
    }

    @Test
    void elLoteDevuelveUnResultadoPorTokenEnOrden() throws Exception {
        Evento congreso = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(congreso);
        Asistente ana = alta(congreso, dia, "Ana Quispe", "+51999888777");
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), dia.getId());

        String cuerpo = """
                [{"token":"%s","dispositivoId":"puerta-1","escaneadoEn":null},
                 {"token":"%s","dispositivoId":"puerta-1","escaneadoEn":null},
                 {"token":"basura.basura","dispositivoId":"puerta-1","escaneadoEn":null}]"""
                .formatted(ticket.getToken(), ticket.getToken());

        mvc.perform(post("/api/checkin/scan/lote").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].resultado").value("VALIDO"))
                .andExpect(jsonPath("$[1].resultado").value("YA_ESCANEADO"))
                .andExpect(jsonPath("$[1].primerEscaneo").isNotEmpty())
                .andExpect(jsonPath("$[2].resultado").value("INVALIDO"));
    }

    @Test
    void listaLosEventosConSusDias() throws Exception {
        Evento congreso = crearEvento("congreso", 15, 4);
        crearDiaFuturo(congreso);

        mvc.perform(get("/api/eventos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].slug").value("congreso"))
                .andExpect(jsonPath("$[0].dias.length()").value(1));
    }

    @Test
    void unAsistenteInexistenteEs404() throws Exception {
        mvc.perform(get("/api/asistentes/" + java.util.UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    private Asistente alta(Evento evento, DiaEvento dia, String nombre, String telefono) {
        Asistente asistente = asistentes.save(Asistente.registrar(evento.getId(), nombre, telefono,
                null, reloj.instant()));
        if (dia != null) {
            asistenteService.asegurarInscripcion(asistente.getId(), dia.getId());
        }
        return asistente;
    }
}
