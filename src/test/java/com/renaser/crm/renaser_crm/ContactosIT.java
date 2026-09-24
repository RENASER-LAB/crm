package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.api.IndiceContactos;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * La ficha 360 de un contacto, su lista con filtros, y las etiquetas y notas del equipo.
 */
class ContactosIT extends PruebaDeContactos {

    private static final String ROSA = "+51911000001";
    private static final String LUIS = "+51911000002";
    private static final String BASE = "/api/admin/contactos";

    private Evento lima;
    private Evento arequipa;
    private UUID asistenteRosa;
    private UUID interesRosaArequipa;
    private UUID conversacionRosa;
    private UUID rosa;

    @BeforeEach
    void datos() {
        lima = crearEvento("lima-26", 15, 4);
        arequipa = crearEvento("arequipa-26", 15, 4);
        DiaEvento dia = crearDiaFuturo(lima);

        // Rosa: se inscribió en Lima por la landing, confirmó, entró con su QR; además le interesa
        // Arequipa, escribió por WhatsApp y el equipo la etiquetó.
        asistenteRosa = asistente(lima.getId(), "Rosa Díaz", ROSA, "CONFIRMADO");
        consentimiento(asistenteRosa, "LANDING");
        jdbc.sql("insert into crm.inscripcion_dia (id, asistente_id, dia_evento_id, creado_en) values (?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(asistenteRosa).param(dia.getId()).param(ts(hace(7200))).update();
        UUID ticket = ticket(asistenteRosa, dia.getId());
        escaneo(ticket, asistenteRosa, dia.getId());
        transicion(asistenteRosa, "REGISTRADO", "CONFIRMADO");
        interesado(lima.getId(), ROSA, "Rosa", "CALIENTE");
        interesRosaArequipa = interesado(arequipa.getId(), ROSA, "Rosita", "TIBIO");
        conversacionRosa = conversacion(ROSA, asistenteRosa, hace(120));
        mensaje(conversacionRosa, "ENTRANTE", "¿puedo llevar a mi hija?", null, hace(120));
        mensaje(conversacionRosa, "SALIENTE", "¡Claro que sí!", "READ", hace(100));
        etiqueta(ROSA, "vip");

        // Luis: solo escribió por Arequipa, frío.
        interesado(arequipa.getId(), LUIS, null, "FRIO");

        rosa = IndiceContactos.idDe(ROSA);
    }

    @Test
    @DisplayName("la ficha junta inscripción, consentimiento, tickets, interés, mensajes, etiquetas y línea de tiempo")
    void fichaDeTodasLasFuentes() throws Exception {
        mvc.perform(get(BASE + "/" + rosa))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(rosa.toString()))
                .andExpect(jsonPath("$.telefono").value(ROSA))
                .andExpect(jsonPath("$.telefonoEnmascarado").value(org.hamcrest.Matchers.not(ROSA)))
                .andExpect(jsonPath("$.nombre").value("Rosa Díaz"))
                .andExpect(jsonPath("$.nombres").value(containsInAnyOrder("Rosa Díaz", "Rosa", "Rosita")))
                .andExpect(jsonPath("$.email").value("rosa@x.pe"))
                .andExpect(jsonPath("$.canalOrigen").value("LANDING"))
                .andExpect(jsonPath("$.baja").value(false))
                .andExpect(jsonPath("$.consentimientos[0].evento").value("Evento lima-26"))
                .andExpect(jsonPath("$.inscripciones", hasSize(1)))
                .andExpect(jsonPath("$.inscripciones[0].estado").value("CONFIRMADO"))
                .andExpect(jsonPath("$.inscripciones[0].etapa").value("CONFIRMADO"))
                .andExpect(jsonPath("$.inscripciones[0].dias", hasSize(1)))
                .andExpect(jsonPath("$.inscripciones[0].tickets[0].estado").value("USADO"))
                .andExpect(jsonPath("$.interes", hasSize(2)))
                .andExpect(jsonPath("$.interes[*].etapa").value(containsInAnyOrder("CONFIRMADO", "INTERESADO")))
                .andExpect(jsonPath("$.conversacion.id").value(conversacionRosa.toString()))
                .andExpect(jsonPath("$.conversacion.ventanaAbierta").value(true))
                .andExpect(jsonPath("$.ultimosMensajes[0].texto").value("¡Claro que sí!"))
                .andExpect(jsonPath("$.etiquetas[0]").value("vip"))
                .andExpect(jsonPath("$.linea[*].tipo").value(org.hamcrest.Matchers.hasItems(
                        "INSCRIPCION", "INTERES", "CAMBIO_ESTADO", "ESCANEO", "MENSAJE_ENTRANTE", "MENSAJE_SALIENTE")))
                .andExpect(jsonPath("$.linea[*].titulo").value(hasItem("Confirmó su asistencia")));
    }

    @Test
    @DisplayName("la ficha se abre con el id del contacto, de un asistente, de un interesado o de una conversación")
    void cualquierClaveLlevaALaMismaFicha() throws Exception {
        for (UUID clave : new UUID[] {rosa, asistenteRosa, interesRosaArequipa, conversacionRosa}) {
            mvc.perform(get(BASE + "/" + clave))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(rosa.toString()));
        }
        mvc.perform(get(BASE + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/no-es-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("la baja por teléfono se ve en la ficha y en la línea de tiempo")
    void baja() throws Exception {
        suprimir(ROSA);
        mvc.perform(get(BASE + "/" + rosa))
                .andExpect(jsonPath("$.baja").value(true))
                .andExpect(jsonPath("$.bajaDesde").isNotEmpty())
                .andExpect(jsonPath("$.linea[0].tipo").value("BAJA"));
    }

    @Test
    @DisplayName("la lista junta a la persona una vez, con sus eventos, y filtra por evento, etapa, etiqueta, temperatura y texto")
    void listaConFiltros() throws Exception {
        mvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.conteos.todas").value(2))
                .andExpect(jsonPath("$.conteos.CONFIRMADO").value(1))
                .andExpect(jsonPath("$.conteos.NUEVO").value(1));

        mvc.perform(get(BASE).param("etiqueta", "VIP"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(rosa.toString()))
                .andExpect(jsonPath("$.items[0].telefono").value(org.hamcrest.Matchers.not(ROSA)))
                .andExpect(jsonPath("$.items[0].eventos", hasSize(2)))
                .andExpect(jsonPath("$.items[0].conversacionId").value(conversacionRosa.toString()));

        mvc.perform(get(BASE).param("eventoId", arequipa.getId().toString()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.conteos.INTERESADO").value(1))
                .andExpect(jsonPath("$.conteos.NUEVO").value(1));
        mvc.perform(get(BASE).param("eventoId", arequipa.getId().toString()).param("etapa", "INTERESADO"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].etapa").value("INTERESADO"));
        mvc.perform(get(BASE).param("eventoId", lima.getId().toString()))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(BASE).param("temperatura", "FRIO"))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(BASE).param("temperatura", "TIBIO").param("eventoId", arequipa.getId().toString()))
                .andExpect(jsonPath("$.items[0].id").value(rosa.toString()));
        mvc.perform(get(BASE).param("q", "rosita")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(BASE).param("q", "000002")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(BASE).param("etapa", "NADA")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("etiquetas: se normalizan, no se repiten, se sugieren y se quitan; las malas son 400")
    void etiquetas() throws Exception {
        UUID luis = IndiceContactos.idDe(LUIS);
        etiquetar(luis, "  Pregunta   por BECA ").andExpect(status().isOk())
                .andExpect(jsonPath("$.etiquetas[0]").value("pregunta por beca"));
        etiquetar(luis, "pregunta por beca").andExpect(jsonPath("$.etiquetas", hasSize(1)));
        etiquetar(luis, "vip").andExpect(jsonPath("$.etiquetas", hasSize(2)));

        etiquetar(luis, "").andExpect(status().isBadRequest());
        etiquetar(luis, "<script>").andExpect(status().isBadRequest());
        etiquetar(luis, "x".repeat(41)).andExpect(status().isBadRequest());
        etiquetar(UUID.randomUUID(), "vip").andExpect(status().isNotFound());

        mvc.perform(get(BASE + "/etiquetas"))
                .andExpect(jsonPath("$[0].etiqueta").value("vip"))
                .andExpect(jsonPath("$[0].personas").value(2));

        mvc.perform(delete(BASE + "/" + luis + "/etiquetas/VIP"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.etiquetas", hasSize(1)));
        // Quitar una que no está no es un error.
        mvc.perform(delete(BASE + "/" + luis + "/etiquetas/vip")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("notas: se guardan con autor, se validan y solo se borran desde su propia ficha")
    void notas() throws Exception {
        String cuerpo = mvc.perform(post(BASE + "/" + rosa + "/notas").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texto\":\"  Viene con su hija  \",\"autor\":\"Mili\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.texto").value("Viene con su hija"))
                .andExpect(jsonPath("$.autor").value("Mili"))
                .andReturn().getResponse().getContentAsString();
        String notaId = JsonPath.read(cuerpo, "$.id");

        mvc.perform(post(BASE + "/" + rosa + "/notas").contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"sin autor\"}"))
                .andExpect(jsonPath("$.autor").value("consola"));
        mvc.perform(post(BASE + "/" + rosa + "/notas").contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "/" + rosa + "/notas").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"texto\":\"" + "a".repeat(2001) + "\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(get(BASE + "/" + rosa))
                .andExpect(jsonPath("$.notas", hasSize(2)))
                .andExpect(jsonPath("$.linea[*].tipo").value(hasItem("NOTA")));

        // Desde la ficha de otra persona no se borra, aunque se conozca el id.
        mvc.perform(delete(BASE + "/" + IndiceContactos.idDe(LUIS) + "/notas/" + notaId))
                .andExpect(status().isNotFound());
        mvc.perform(delete(BASE + "/" + rosa + "/notas/" + notaId)).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/" + rosa + "/notas/" + notaId)).andExpect(status().isNotFound());

        assertThat(jdbc.sql("select count(*) from crm.contacto_nota").query(Integer.class).single()).isEqualTo(1);
    }

    private org.springframework.test.web.servlet.ResultActions etiquetar(UUID clave, String etiqueta) throws Exception {
        return mvc.perform(post(BASE + "/" + clave + "/etiquetas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"etiqueta\":\"" + etiqueta + "\"}"));
    }
}
