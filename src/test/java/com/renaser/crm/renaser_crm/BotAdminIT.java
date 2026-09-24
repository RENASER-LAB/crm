package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** Lo que contesta el bot, configurado desde la consola: lo que se guarda y lo que ve el runtime. */
class BotAdminIT extends PruebaDeIntegracion {

    private static final String BASE = "/api/admin/bot";

    @Autowired
    private RespuestasBotSource fuente;

    @Test
    @DisplayName("sin menu guardado se entrega el de por defecto; guardado, manda el del equipo")
    void menuPorDefectoYGuardado() throws Exception {
        mvc.perform(get(BASE + "/menu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.porDefecto").value(true))
                .andExpect(jsonPath("$.saludo").value(RespuestasDelBot.SALUDO_POR_DEFECTO))
                .andExpect(jsonPath("$.opciones.length()").value(3))
                .andExpect(jsonPath("$.opciones[0].accion").value("PROXIMOS_EVENTOS"))
                .andExpect(jsonPath("$.opciones[2].accion").value("HABLAR_CON_PERSONA"));
        assertThat(fuente.menu()).isEqualTo(RespuestasDelBot.MENU_POR_DEFECTO);

        mvc.perform(put(BASE + "/menu").contentType(MediaType.APPLICATION_JSON).content("""
                        {"saludo":"Hola{nombre}, ¿qué necesitas?",
                         "opciones":[{"titulo":" Eventos ","accion":"proximos_eventos","destino":"%s"},
                                     {"titulo":"Mi entrada","accion":"MI_ENTRADA"}]}"""
                        .formatted(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.porDefecto").value(false))
                .andExpect(jsonPath("$.opciones[0].titulo").value("Eventos"))
                .andExpect(jsonPath("$.opciones[0].destino").doesNotExist());

        assertThat(fuente.menu().saludo()).isEqualTo("Hola{nombre}, ¿qué necesitas?");
        assertThat(fuente.menu().opciones()).extracting(RespuestasBotSource.Boton::accion)
                .containsExactly(Accion.PROXIMOS_EVENTOS, Accion.MI_ENTRADA);

        mvc.perform(delete(BASE + "/menu")).andExpect(jsonPath("$.porDefecto").value(true));
        assertThat(fuente.menu()).isEqualTo(RespuestasDelBot.MENU_POR_DEFECTO);
    }

    @Test
    @DisplayName("un menu que WhatsApp no aceptaria se rechaza con un mensaje claro")
    void menuInvalido() throws Exception {
        mvc.perform(put(BASE + "/menu").contentType(MediaType.APPLICATION_JSON).content("""
                        {"saludo":"Hola","opciones":[{"titulo":"Un botón con demasiado texto","accion":"MENU"}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La opción «Un botón con demasiado texto» pasa de 20 caracteres (WhatsApp no lo acepta)."));
        mvc.perform(put(BASE + "/menu").contentType(MediaType.APPLICATION_JSON).content("""
                        {"saludo":"Hola","opciones":[{"titulo":"Algo","accion":"VOLAR"}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Acción desconocida")));
    }

    @Test
    @DisplayName("respuestas: crear, listar por grupo, editar, apagar, ordenar y borrar; el runtime ve solo las activas")
    void idaYVuelta() throws Exception {
        Evento evento = crearEvento("dirige-18", 15, 4);
        String precio = crear(null, "Precios", "[\"precio\",\"¿Cuánto cuesta?\"]", "[]");
        String horario = crear(null, "Horario", "[\"hora\"]",
                "[{\"titulo\":\"Ver precios\",\"accion\":\"RESPUESTA\",\"destino\":\"" + precio + "\"},"
                        + "{\"titulo\":\"Menú\",\"accion\":\"MENU\"}]");
        String delEvento = crear(evento.getId(), "Qué llevar", "[\"llevar\"]",
                "[{\"titulo\":\"Precios\",\"accion\":\"RESPUESTA\",\"destino\":\"" + precio + "\"}]");

        mvc.perform(get(BASE + "/respuestas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].titulo").value("Precios"))
                .andExpect(jsonPath("$[1].botones[0].destino").value(precio))
                .andExpect(jsonPath("$[1].orden").value(1));
        mvc.perform(get(BASE + "/respuestas").param("eventoId", evento.getId().toString()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(delEvento))
                .andExpect(jsonPath("$[0].eventoId").value(evento.getId().toString()));

        assertThat(fuente.generales()).extracting(RespuestasBotSource.RespuestaBot::titulo)
                .containsExactly("Precios", "Horario");
        assertThat(fuente.deEvento(evento.getId())).singleElement()
                .satisfies(r -> assertThat(r.botones().getFirst().destino()).isEqualTo(UUID.fromString(precio)));

        // editar
        mvc.perform(put(BASE + "/respuestas/" + precio).contentType(MediaType.APPLICATION_JSON).content("""
                        {"titulo":"Precios 2026","disparadores":["precio"],"texto":"La entrada es libre.","botones":[]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.titulo").value("Precios 2026"))
                .andExpect(jsonPath("$.activo").value(true));

        // ordenar
        mvc.perform(put(BASE + "/respuestas/orden").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"" + horario + "\",\"" + precio + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(horario));
        assertThat(fuente.generales()).extracting(RespuestasBotSource.RespuestaBot::titulo)
                .containsExactly("Horario", "Precios 2026");

        // apagar: la consola la sigue viendo, el runtime no
        mvc.perform(put(BASE + "/respuestas/" + precio + "/activa").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activo\":false}"))
                .andExpect(jsonPath("$.activo").value(false));
        assertThat(fuente.generales()).extracting(RespuestasBotSource.RespuestaBot::titulo).containsExactly("Horario");
        assertThat(fuente.porId(UUID.fromString(precio))).isEmpty();
        mvc.perform(get(BASE + "/respuestas")).andExpect(jsonPath("$.length()").value(2));

        // borrar: mientras la muestran botones, no
        mvc.perform(delete(BASE + "/respuestas/" + precio))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("«Horario»")));
        mvc.perform(delete(BASE + "/respuestas/" + delEvento)).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/respuestas/" + horario)).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/respuestas/" + precio)).andExpect(status().isNoContent());
        mvc.perform(get(BASE + "/respuestas")).andExpect(jsonPath("$.length()").value(0));

        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion like 'BOT_%'").query(Long.class).single())
                .isGreaterThanOrEqualTo(8);
    }

    @Test
    @DisplayName("reglas que necesitan la base: destino que existe, no a si misma, evento que existe, palabra libre")
    void reglasConBase() throws Exception {
        String precio = crear(null, "Precios", "[\"precio\"]", "[]");

        mvc.perform(post(BASE + "/respuestas").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(null, "Otra", "[\"otra\"]",
                                "[{\"titulo\":\"Ver\",\"accion\":\"RESPUESTA\",\"destino\":\"" + UUID.randomUUID() + "\"}]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("El botón «Ver» apunta a una respuesta que ya no existe."));

        mvc.perform(put(BASE + "/respuestas/" + precio).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(null, "Precios", "[\"precio\"]",
                                "[{\"titulo\":\"Otra vez\",\"accion\":\"RESPUESTA\",\"destino\":\"" + precio + "\"}]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("misma respuesta")));

        mvc.perform(post(BASE + "/respuestas").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(UUID.randomUUID(), "X", "[\"x\"]", "[]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("evento")));

        mvc.perform(post(BASE + "/respuestas").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(null, "Costos", "[\"PRECIO\"]", "[]")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("«precio» ya activa la respuesta «Precios». Cada palabra lleva a una sola respuesta."));

        // una respuesta de un evento no sirve para el menú, que lo ve todo el que escribe
        Evento evento = crearEvento("dirige-19", 15, 4);
        String delEvento = crear(evento.getId(), "Qué llevar", "[\"llevar\"]", "[]");
        mvc.perform(put(BASE + "/menu").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"saludo\":\"Hola\",\"opciones\":[{\"titulo\":\"Llevar\",\"accion\":\"RESPUESTA\",\"destino\":\""
                                + delEvento + "\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("respuesta general")));

        mvc.perform(put(BASE + "/respuestas/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(null, "X", "[\"x\"]", "[]")))
                .andExpect(status().isNotFound());
    }

    private String crear(UUID eventoId, String titulo, String disparadores, String botones) throws Exception {
        String json = mvc.perform(post(BASE + "/respuestas").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo(eventoId, titulo, disparadores, botones)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activo").value(true))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    private static String cuerpo(UUID eventoId, String titulo, String disparadores, String botones) {
        return """
                {"eventoId":%s,"titulo":"%s","disparadores":%s,"texto":"Texto de %s","botones":%s}"""
                .formatted(eventoId == null ? "null" : "\"" + eventoId + "\"", titulo, disparadores, titulo, botones);
    }
}
