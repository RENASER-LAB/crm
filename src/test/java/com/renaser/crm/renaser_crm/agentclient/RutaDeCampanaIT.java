package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.PruebaConCampanasEncendidas;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;

/**
 * La ruta del bot por campaña de punta a punta (US4, T045), con {@code renaser.campanas.bot=true}: la
 * consola arma y enciende la ruta, el webhook de Meta entra, y lo que sale se lee del canal fake y de
 * la base. Nada simulado entre medio salvo el intake, que está espiado para ver qué le pasa el bot.
 */
class RutaDeCampanaIT extends PruebaConCampanasEncendidas {

    private static final String BOT = "/api/admin/bot";
    private static final String ATRIBUIDO = "+51987650401";
    private static final String SIN_CAMPANA = "+51987650402";
    private static final String NUEVO = "+51987650403";

    private Evento evento;
    private DiaEvento dia;
    private Campana campana;
    private Variante verde;

    @BeforeEach
    void preparar() throws Exception {
        evento = crearEvento("riqueza-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        evento.permitirInscripcionPorWhatsApp(true);
        evento = eventos.save(evento);
        crearDia(evento, LocalDate.now(zona).plusDays(2), LocalTime.of(9, 0), LocalTime.of(18, 0));
        dia = crearDia(evento, LocalDate.now(zona).plusDays(3), LocalTime.of(19, 0), LocalTime.of(22, 0));
        campana = campana(evento, dia, "Riqueza · Día 2");
        verde = variante(campana, "Verde");
    }

    // ------------------------------------------------------------------ consola

    @Test
    @DisplayName("consola: la ruta nace apagada, no se enciende sin entradas (409), y la lista de la campaña es aparte")
    void consolaDeLaRuta() throws Exception {
        mvc.perform(put("/api/admin/campanas/" + campana.getId() + "/ruta")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activa\":true}"))
                .andExpect(status().isConflict());

        armarRuta();

        mvc.perform(get(BOT + "/respuestas").param("campanaId", campana.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].campanaId").value(campana.getId().toString()))
                .andExpect(jsonPath("$[0].eventoId").value(evento.getId().toString()));
        mvc.perform(get(BOT + "/respuestas").param("eventoId", evento.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        assertThat(campanas.findById(campana.getId()).orElseThrow().isRutaActiva()).isTrue();
        assertThat(auditoria("CAMPANA_RUTA_ACTIVADA")).isEqualTo(1);

        mvc.perform(put("/api/admin/campanas/" + campana.getId() + "/ruta")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activa\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activa").value(false));
        assertThat(auditoria("CAMPANA_RUTA_DESACTIVADA")).isEqualTo(1);
    }

    @Test
    @DisplayName("consola: copiar la ruta del evento deja borradores en la campaña y lo audita")
    void copiarDelEvento() throws Exception {
        mvc.perform(post(BOT + "/respuestas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoId":"%s","titulo":"Precio","disparadores":["precio"],"texto":"10 soles",
                         "botones":[],"inicio":true}""".formatted(evento.getId())))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/admin/campanas/" + campana.getId() + "/ruta/copiar-del-evento"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.copiadas").value(1));

        mvc.perform(get(BOT + "/respuestas").param("campanaId", campana.getId().toString()))
                .andExpect(jsonPath("$[0].titulo").value("Precio"))
                .andExpect(jsonPath("$[0].borrador").value(true))
                .andExpect(jsonPath("$[0].activo").value(false));
        assertThat(auditoria("CAMPANA_RUTA_COPIADA")).isEqualTo(1);

        // En modo campaña los borradores se activan uno a uno, y se ordenan dentro de la ruta.
        UUID copia = jdbc.sql("select id from crm.bot_respuesta where campana_id = ?").param(campana.getId())
                .query(UUID.class).single();
        mvc.perform(put(BOT + "/respuestas/" + copia + "/activa")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.borrador").value(false))
                .andExpect(jsonPath("$.campanaId").value(campana.getId().toString()));
        mvc.perform(put(BOT + "/respuestas/orden").contentType(MediaType.APPLICATION_JSON).content("""
                        {"campanaId":"%s","ids":["%s"]}""".formatted(campana.getId(), copia)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(copia.toString()));
        mvc.perform(put("/api/admin/campanas/" + campana.getId() + "/ruta")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activa\":true}"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ el bot

    @Test
    @DisplayName("persona atribuida a la campaña dice hola: la ruta de la campaña; otra sin campaña: el menú de siempre")
    void atribuidaRecibeLaRuta() throws Exception {
        armarRuta();
        UUID asistente = registrar(evento, dia.getFecha(), ATRIBUIDO);
        atribuir(asistente, campana, verde);
        registrar(evento, dia.getFecha(), SIN_CAMPANA);

        escribe(ATRIBUIDO, "hola");
        MensajeInteractivo ruta = ultimoInteractivo(ATRIBUIDO);
        assertThat(ruta.texto()).isEqualTo("¡Hola Marge! Esta es la ruta de Riqueza 💚");
        assertThat(ruta.botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:INSCRIBIRME:" + evento.getId());
        assertThat(jdbc.sql("select campana_id from crm.bot_recorrido where telefono_normalizado = ? and paso = 'FLUJO'")
                .param(ATRIBUIDO).query(UUID.class).list()).containsExactly(campana.getId());

        escribe(SIN_CAMPANA, "hola");
        assertThat(ultimoInteractivo(SIN_CAMPANA).botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
    }

    @Test
    @DisplayName("sin código ni rastro: los próximos eventos publicados, nunca los que ya pasaron")
    void sinRastroRecibeProximos() throws Exception {
        Evento otro = crearEvento("otro-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        crearDiaFuturo(otro);
        Evento pasado = crearEvento("pasado-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        crearDia(pasado, LocalDate.now(zona).minusDays(5), LocalTime.of(9, 0), LocalTime.of(18, 0));

        escribe(NUEVO, "hola");

        MensajeInteractivo lista = ultimoInteractivo(NUEVO);
        assertThat(lista.filas()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactlyInAnyOrder("bot:EVENTO:" + evento.getId(), "bot:EVENTO:" + otro.getId());
        assertThat(pasos(NUEVO)).containsExactly("PROXIMOS_OFRECIDOS");
    }

    @Test
    @DisplayName("enlace (c:…) desde un número nuevo → ruta de la campaña → inscripción por chat atribuida, en su día, por WhatsApp")
    void enlaceDeCampanaHastaInscribirse() throws Exception {
        armarRuta();

        escribe(NUEVO, "Hola, quiero info de Riqueza (c:" + verde.getCodigo() + ")");
        assertThat(ultimoInteractivo(NUEVO).texto()).isEqualTo("¡Hola! Esta es la ruta de Riqueza 💚");
        Map<String, Object> interesado = jdbc.sql(
                        "select evento_id, campana_id, variante_id from crm.interesado where telefono_normalizado = ?")
                .param(NUEVO).query().singleRow();
        assertThat(interesado).containsEntry("campana_id", campana.getId()).containsEntry("variante_id", verde.getId())
                .containsEntry("evento_id", evento.getId());
        assertThat(pasos(NUEVO)).containsExactly("CAMPANA_ENTRADA", "FLUJO");

        // 1) «Quiero mi entrada» de la ruta, 2) el nombre, 3) la aceptación.
        toca(NUEVO, "bot:INSCRIBIRME:" + evento.getId(), "Quiero mi entrada");
        assertThat(ultimoTexto(NUEVO)).contains("nombre y apellido");
        assertThat(jdbc.sql("select campana_id, variante_id, dia_evento_id from crm.inscripcion_chat"
                        + " where telefono_normalizado = ?").param(NUEVO).query().singleRow())
                .containsEntry("campana_id", campana.getId())
                .containsEntry("variante_id", verde.getId())
                .containsEntry("dia_evento_id", dia.getId());
        escribe(NUEVO, "Lisa Simpson");
        escribe(NUEVO, "SÍ, ACEPTO");
        assertThat(ultimoTexto(NUEVO)).contains("Ya estás inscrito");

        ArgumentCaptor<SolicitudIntake> solicitudes = ArgumentCaptor.forClass(SolicitudIntake.class);
        verify(intake, atLeastOnce()).registrar(solicitudes.capture());
        SolicitudIntake solicitud = solicitudes.getAllValues().stream()
                .filter(s -> s.telefono().equals(NUEVO)).reduce((a, b) -> b).orElseThrow();
        assertThat(solicitud.campana()).isEqualTo(verde.getCodigo());
        assertThat(solicitud.dias()).containsExactly(dia.getFecha());
        assertThat(solicitud.consentimiento().canalOrigen()).isEqualTo(CanalOrigen.WHATSAPP);
        assertThat(solicitud.eventoSlug()).isEqualTo(evento.getSlug());

        // Inscrita solo en el día de la campaña.
        assertThat(jdbc.sql("""
                        select d.dia_evento_id from crm.inscripcion_dia d join crm.asistente a on a.id = d.asistente_id
                         where a.telefono_normalizado = ?""").param(NUEVO).query(UUID.class).list())
                .containsExactly(dia.getId());
    }

    @Test
    @DisplayName("(slug) y (c:…) en el mismo texto: gana el slug, la inscripción de siempre, sin campaña")
    void slugGana() throws Exception {
        armarRuta();

        escribe(NUEVO, "Hola, quiero mi entrada (" + evento.getSlug() + ") (c:" + verde.getCodigo() + ")");

        assertThat(ultimoTexto(NUEVO)).contains("nombre y apellido");
        assertThat(pasos(NUEVO)).isEmpty();
        assertThat(jdbc.sql("select campana_id from crm.inscripcion_chat where telefono_normalizado = ?")
                .param(NUEVO).query(UUID.class).optional()).isEmpty();
    }

    // ------------------------------------------------------------------ utilidades

    /** Una bienvenida de entrada con «Quiero mi entrada», creada desde la consola, y la ruta encendida. */
    private void armarRuta() throws Exception {
        mvc.perform(post(BOT + "/respuestas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"campanaId":"%s","titulo":"Bienvenida Riqueza","disparadores":["riqueza"],
                         "texto":"¡Hola{nombre}! Esta es la ruta de Riqueza 💚",
                         "botones":[{"titulo":"Quiero mi entrada","accion":"INSCRIBIRME"}],"inicio":true}"""
                        .formatted(campana.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventoId").value(evento.getId().toString()))
                .andExpect(jsonPath("$.campanaId").value(campana.getId().toString()));
        mvc.perform(put("/api/admin/campanas/" + campana.getId() + "/ruta")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activa\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activa").value(true));
    }

    private long auditoria(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ? and entidad_id = ?")
                .params(accion, campana.getId()).query(Long.class).single();
    }
}
