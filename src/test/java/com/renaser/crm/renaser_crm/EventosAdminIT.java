package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.ConfiguracionDeEventos;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;

/** Gestión de eventos desde la consola: lo que se guarda, lo que se protege y lo que ve el bot. */
class EventosAdminIT extends PruebaDeIntegracion {

    @Autowired
    private ConfiguracionDeEventos configuracion;

    @Autowired
    private EventoInfoSource infoEventos;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private AsistenteService asistenteService;

    private final String manana = LocalDate.now().plusDays(1).toString();

    @Test
    @DisplayName("crear un evento lo deja listo: días, secuencia propia e información para el bot")
    void crearUnEvento() throws Exception {
        String id = crear("taller-liderazgo", false);

        mvc.perform(get("/api/admin/eventos/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("taller-liderazgo"))
                .andExpect(jsonPath("$.lugar.direccion").value("Av. Ejército 101"))
                .andExpect(jsonPath("$.dias[0].inicio").value("19:00"))
                .andExpect(jsonPath("$.mensajeria.recordatoriosMin[0]").value(720))
                .andExpect(jsonPath("$.mensajeria.origen").value("CRM"))
                .andExpect(jsonPath("$.enlaceRegistro").value("/pase?evento=taller-liderazgo"));

        EventConfig config = configuracion.load("taller-liderazgo");
        assertThat(config.recordatoriosMin()).containsExactly(720);
        assertThat(config.dias()).singleElement()
                .satisfies(d -> assertThat(d.inicio()).isEqualTo(LocalTime.of(19, 0)));

        assertThat(infoEventos.de(UUID.fromString(id))).get().satisfies(info -> {
            assertThat(info.mapsUrl()).isEqualTo("https://maps.app.goo.gl/abc");
            assertThat(info.notas()).extracting(EventoInfoSource.Nota::tipo).containsExactly("UBICACION");
        });
    }

    /** El caso de producción: un evento de antes (solo en la base), al que se le carga la dirección. */
    @Test
    @DisplayName("guardar la direccion de un evento de antes llega al bot con su enlace de Maps")
    void direccionDeUnEventoDeAntesLlegaAlBot() throws Exception {
        Evento viejo = crearEvento("alto-rendimiento", 15, 4);
        crearDia(viejo, LocalDate.now().plusDays(3), LocalTime.of(17, 0), LocalTime.of(23, 59));
        String cuerpo = """
                {"nombre":"Evento alto-rendimiento","publicado":true,
                 "lugar":{"sede":"Arequipa","direccion":"Av. Ejército 101, 2.º piso"},
                 "mensajeria":{"recordatoriosMin":[1440,120],"qrMin":1440,"encuestaPostMin":120,"topeMensajesDia":4,"cierreRegistroMin":15},
                 "info":[]}""";

        mvc.perform(put("/api/admin/eventos/" + viejo.getId()).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lugar.direccion").value("Av. Ejército 101, 2.º piso"));

        assertThat(infoEventos.de(viejo.getId())).get().satisfies(info -> {
            assertThat(info.direccion()).isEqualTo("Av. Ejército 101, 2.º piso");
            assertThat(info.mapsUrl()).startsWith("https://www.google.com/maps/search/?api=1&query=Av.+Ej");
        });
    }

    @Test
    @DisplayName("la inscripcion por WhatsApp nace apagada y se activa por evento")
    void inscripcionPorWhatsAppEsOpcional() throws Exception {
        Evento evento = crearEvento("con-whatsapp", 15, 4);
        mvc.perform(get("/api/admin/eventos/" + evento.getId()))
                .andExpect(jsonPath("$.inscripcionWhatsapp").value(false));
        String cuerpo = """
                {"nombre":"Evento con-whatsapp","publicado":true,"inscripcionWhatsapp":true,
                 "mensajeria":{"recordatoriosMin":[1440,120],"qrMin":1440,"encuestaPostMin":120,"topeMensajesDia":4,"cierreRegistroMin":15},
                 "info":[]}""";

        mvc.perform(put("/api/admin/eventos/" + evento.getId()).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inscripcionWhatsapp").value(true));

        // Una consola vieja no manda el campo: guardar no la apaga.
        mvc.perform(put("/api/admin/eventos/" + evento.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo.replace("\"inscripcionWhatsapp\":true,", "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inscripcionWhatsapp").value(true));
    }

    @Test
    @DisplayName("un evento en borrador no aparece en el registro publico")
    void elBorradorNoEsPublico() throws Exception {
        crear("borrador-oculto", false);
        crear("ya-publicado", true);

        mvc.perform(get("/api/eventos"))
                .andExpect(jsonPath("$[*].slug", hasItem("ya-publicado")))
                .andExpect(jsonPath("$[*].slug", not(hasItem("borrador-oculto"))));
    }

    @Test
    @DisplayName("un slug repetido o mal formado se rechaza")
    void slugInvalido() throws Exception {
        crear("repetido", true);
        mvc.perform(post("/api/admin/eventos").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("repetido", true)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/eventos").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo("Con Mayúsculas", true)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("un dia con inscritos no cambia de fecha ni se borra; uno sin inscritos si")
    void diasConInscritos() throws Exception {
        String id = crear("con-gente", true);
        UUID eventoId = UUID.fromString(id);
        DiaEvento dia = dias.findByEventoIdOrderByFechaAsc(eventoId).getFirst();
        Asistente ana = asistentes.save(Asistente.registrar(eventoId, "Ana", "+51999888777", null, reloj.instant()));
        asistenteService.asegurarInscripcion(ana.getId(), dia.getId());

        String otraFecha = "{\"fecha\":\"" + dia.getFecha().plusDays(5) + "\",\"inicio\":\"20:00\",\"fin\":\"22:00\"}";
        mvc.perform(put("/api/admin/eventos/" + id + "/dias/" + dia.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(otraFecha))
                .andExpect(status().isConflict());
        // La hora sí: el caso del 26 (ver HorarioDelDiaIT, que sigue la agenda y las entradas).
        String otraHora = "{\"fecha\":\"" + dia.getFecha() + "\",\"inicio\":\"20:00\",\"fin\":\"22:00\"}";
        mvc.perform(put("/api/admin/eventos/" + id + "/dias/" + dia.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(otraHora))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/eventos/" + id + "/dias/" + dia.getId()))
                .andExpect(status().isConflict());

        String otro = LocalDate.now().plusDays(2).toString();
        mvc.perform(post("/api/admin/eventos/" + id + "/dias").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fecha\":\"" + otro + "\",\"inicio\":\"09:00\",\"fin\":\"12:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias.length()").value(2));
    }

    @Test
    @DisplayName("un evento que solo esta en la base ya no se queda sin mensajes")
    void eventoSinNotaUsaValoresPorDefecto() {
        Evento evento = crearEvento("solo-en-la-base", 15, 8);
        crearDia(evento, LocalDate.now().plusDays(3), LocalTime.of(17, 0), LocalTime.of(23, 59));

        EventConfig config = configuracion.load("solo-en-la-base");

        assertThat(config.recordatoriosMin()).isEqualTo(ConfiguracionDeEventos.RECORDATORIOS_POR_DEFECTO);
        assertThat(config.qrMin()).isEqualTo(ConfiguracionDeEventos.QR_POR_DEFECTO);
        assertThat(config.topeMensajesDia()).isEqualTo(8);
        assertThat(configuracion.origenDe(evento)).isEqualTo(ConfiguracionDeEventos.Origen.DEFECTO);
    }

    @Test
    @DisplayName("el tablero pone a cada persona en su columna y enseña la secuencia planeada")
    void tablero() throws Exception {
        String id = crear("tablero", true);
        asistentes.save(Asistente.registrar(UUID.fromString(id), "Ana", "+51999888777", null, reloj.instant()));

        mvc.perform(get("/api/admin/eventos/" + id + "/tablero"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.columnas[0].estado").value("REGISTRADO"))
                .andExpect(jsonPath("$.columnas[0].personas[0].nombre").value("Ana"))
                .andExpect(jsonPath("$.columnas[0].personas[0].telefono", not("+51999888777")))
                .andExpect(jsonPath("$.secuencia[0].etiqueta").value("Confirmación de registro · al registrarse"));
    }

    private String crear(String slug, boolean publicado) throws Exception {
        String respuesta = mvc.perform(post("/api/admin/eventos").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(slug, publicado)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.id");
    }

    private String cuerpo(String slug, boolean publicado) {
        return """
                {"slug":"%s","nombre":"Taller de Liderazgo","descripcion":"Una tarde práctica","publicado":%s,
                 "lugar":{"sede":"Arequipa","direccion":"Av. Ejército 101","mapsUrl":"https://maps.app.goo.gl/abc"},
                 "mensajeria":{"recordatoriosMin":[720],"qrMin":720,"encuestaPostMin":60,"topeMensajesDia":8,"cierreRegistroMin":-60},
                 "info":[{"tipo":"UBICACION","texto":"Entrada por la puerta lateral, frente al parque."}],
                 "dias":[{"fecha":"%s","inicio":"19:00","fin":"21:00"}]}
                """.formatted(slug, publicado, manana);
    }
}
