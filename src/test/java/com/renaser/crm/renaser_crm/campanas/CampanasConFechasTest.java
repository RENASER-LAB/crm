package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** V18: el evento es solo un nombre y cada campaña trae sus fechas, su horario y su sede. */
class CampanasConFechasTest extends PruebaDeCampanas {

    @Autowired AsistenteRepository asistentes;
    @Autowired InscripcionDiaRepository inscripciones;
    @Autowired DominioMessagingContextSource contextos;

    private static final String DOS_DIAS = """
            {"nombre":"Arequipa","dias":[
              {"fecha":"2026-10-22","inicio":"17:00","fin":"20:00","sede":"Auditorio Umacollo","direccion":"Av. Belaúnde 117"},
              {"fecha":"2026-10-15","inicio":"09:00","fin":"12:00"}
            ]}""";

    /** Los null no viajan en el JSON de la API. */
    private static boolean sinValor(JsonNode nodo, String campo) {
        return !nodo.has(campo) || nodo.get(campo).isNull();
    }

    private UUID eventoSoloNombre(String nombre) throws Exception {
        JsonNode evento = json(postJson("/api/admin/eventos", "{\"nombre\":\"" + nombre + "\"}")
                .andExpect(status().isCreated()));
        assertThat(evento.get("dias")).isEmpty();
        return UUID.fromString(evento.get("id").asString());
    }

    @Test
    @DisplayName("un evento se crea solo con su nombre: slug del nombre (único) y sin días; publicado sin días da 409")
    void eventoSoloConNombre() throws Exception {
        JsonNode uno = json(postJson("/api/admin/eventos", "{\"nombre\":\"Renaser Ñandú · Week\"}")
                .andExpect(status().isCreated()));
        assertThat(uno.get("slug").asString()).isEqualTo("renaser-nandu-week");
        assertThat(uno.get("publicado").asBoolean()).isFalse();
        assertThat(uno.get("mensajeria").get("recordatoriosMin")).hasSize(2);

        JsonNode dos = json(postJson("/api/admin/eventos", "{\"nombre\":\"Renaser Ñandú · Week\"}")
                .andExpect(status().isCreated()));
        assertThat(dos.get("slug").asString()).isEqualTo("renaser-nandu-week-2");

        postJson("/api/admin/eventos", "{\"nombre\":\"Publicado\",\"publicado\":true}")
                .andExpect(status().isConflict());
        putJson("/api/admin/eventos/" + uno.get("id").asString(), "{\"nombre\":\"Renaser\",\"publicado\":true}")
                .andExpect(status().isConflict());
        // Sin mensajería en la edición: se queda la que tenía.
        JsonNode editado = json(putJson("/api/admin/eventos/" + uno.get("id").asString(), "{\"nombre\":\"Renaser\"}")
                .andExpect(status().isOk()));
        assertThat(editado.get("mensajeria").get("qrMin").asInt()).isEqualTo(1440);
    }

    @Test
    @DisplayName("una campaña con fechas crea sus días en el evento, con su sede, y el primero es su diaEventoId")
    void campanaConFechas() throws Exception {
        UUID evento = eventoSoloNombre("Renaser Week");

        JsonNode campana = json(postJson("/api/admin/eventos/" + evento + "/campanas", DOS_DIAS)
                .andExpect(status().isCreated()));

        JsonNode dias = campana.get("dias");
        assertThat(dias).hasSize(2);
        assertThat(dias.get(0).get("fecha").asString()).isEqualTo("2026-10-15");
        assertThat(sinValor(dias.get(0), "sede")).isTrue();
        assertThat(dias.get(1).get("inicio").asString()).isEqualTo("17:00");
        assertThat(dias.get(1).get("fin").asString()).isEqualTo("20:00");
        assertThat(dias.get(1).get("sede").asString()).isEqualTo("Auditorio Umacollo");
        assertThat(dias.get(1).get("inscritos").asLong()).isZero();
        assertThat(campana.get("diaEventoId").asString()).isEqualTo(dias.get(0).get("id").asString());

        JsonNode detalle = leer("/api/admin/eventos/" + evento);
        assertThat(detalle.get("dias")).hasSize(2);
        assertThat(detalle.get("dias").get(1).get("direccion").asString()).isEqualTo("Av. Belaúnde 117");
        assertThat(detalle.get("dias").get(1).get("lugarPropio").asBoolean()).isTrue();

        // La lista de campañas trae los mismos días.
        assertThat(leer("/api/admin/eventos/" + evento + "/campanas").get(0).get("dias")).hasSize(2);
    }

    @Test
    @DisplayName("editar los días: se actualizan por id, se crean los nuevos y se quitan los que faltan; con inscritos, 409")
    void editarDias() throws Exception {
        UUID evento = eventoSoloNombre("Renaser Week");
        JsonNode campana = json(postJson("/api/admin/eventos/" + evento + "/campanas", DOS_DIAS)
                .andExpect(status().isCreated()));
        String id = campana.get("id").asString();
        String dia15 = campana.get("dias").get(0).get("id").asString();
        String dia22 = campana.get("dias").get(1).get("id").asString();

        JsonNode editada = json(putJson("/api/admin/campanas/" + id, """
                {"nombre":"Arequipa","dias":[
                  {"id":"%s","fecha":"2026-10-22","inicio":"18:00","fin":"21:00","sede":"Hotel Libertador"},
                  {"fecha":"2026-10-29","inicio":"17:00","fin":"20:00"}
                ]}""".formatted(dia22)).andExpect(status().isOk()));

        assertThat(editada.get("dias")).hasSize(2);
        assertThat(editada.get("dias").get(0).get("id").asString()).isEqualTo(dia22);
        assertThat(editada.get("dias").get(0).get("inicio").asString()).isEqualTo("18:00");
        assertThat(editada.get("dias").get(0).get("sede").asString()).isEqualTo("Hotel Libertador");
        assertThat(sinValor(editada.get("dias").get(0), "direccion")).isTrue();
        assertThat(editada.get("diaEventoId").asString()).isEqualTo(dia22);
        assertThat(dias.findById(UUID.fromString(dia15))).isEmpty();

        // Con alguien inscrito el 22, ese día no se puede quitar.
        Evento ev = eventos.findById(evento).orElseThrow();
        Asistente maria = asistentes.save(Asistente.registrar(ev.getId(), "María", "+51987654321", null,
                reloj.instant()));
        inscripciones.save(new InscripcionDia(maria.getId(), UUID.fromString(dia22), reloj.instant()));
        putJson("/api/admin/campanas/" + id, "{\"nombre\":\"Arequipa\",\"dias\":[]}")
                .andExpect(status().isConflict());

        // El contexto de mensajería lleva el lugar de ese día; el otro, el del evento (vacío).
        MessagingContext contexto = contextos.loadForMessaging(maria.getId()).orElseThrow();
        assertThat(contexto.dias()).anySatisfy(d -> {
            assertThat(d.id()).isEqualTo(UUID.fromString(dia22));
            assertThat(d.lugar().sede()).isEqualTo("Hotel Libertador");
        });
    }

    @Test
    @DisplayName("la consola de antes, solo con diaEventoId, sigue funcionando y deja ese día como el de la campaña")
    void consolaDeAntes() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "Riqueza", dia(16).getId());
        assertThat(leer("/api/admin/campanas/" + campana).get("dias")).hasSize(1);

        JsonNode editada = json(putJson("/api/admin/campanas/" + campana,
                "{\"nombre\":\"Riqueza\",\"diaEventoId\":\"" + dia(17).getId() + "\"}").andExpect(status().isOk()));

        assertThat(editada.get("diaEventoId").asString()).isEqualTo(dia(17).getId().toString());
        assertThat(editada.get("dias")).singleElement()
                .satisfies(d -> assertThat(d.get("id").asString()).isEqualTo(dia(17).getId().toString()));
        assertThat(dias.findById(dia(16).getId())).isPresent();
    }

    @Test
    @DisplayName("un día del evento que aún no es de la campaña, mandado con su id, pasa a ser suyo y se actualiza")
    void diaDelEventoConId() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "Riqueza", null);

        JsonNode editada = json(putJson("/api/admin/campanas/" + campana, """
                {"nombre":"Riqueza","dias":[{"id":"%s","fecha":"2026-09-18","inicio":"19:00","fin":"22:00",
                 "sede":"Teatro Municipal"}]}""".formatted(dia(18).getId())).andExpect(status().isOk()));

        assertThat(editada.get("diaEventoId").asString()).isEqualTo(dia(18).getId().toString());
        assertThat(editada.get("dias")).singleElement().satisfies(d -> {
            assertThat(d.get("fin").asString()).isEqualTo("22:00");
            assertThat(d.get("sede").asString()).isEqualTo("Teatro Municipal");
        });

        Evento otro = crearEvento("otro", 0, 3);
        putJson("/api/admin/campanas/" + campana, """
                {"nombre":"Riqueza","dias":[{"id":"%s","fecha":"2026-09-18","inicio":"19:00","fin":"22:00"}]}"""
                .formatted(crearDiaFuturo(otro).getId())).andExpect(status().is(422));
    }
}
