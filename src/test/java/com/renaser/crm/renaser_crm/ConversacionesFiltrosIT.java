package com.renaser.crm.renaser_crm;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Filtrar Conversaciones «directamente por chat»: por evento, por atención, sin leer, quién
 * escribió último, ventana, temperatura y etiqueta. Todos se combinan y los conteos de cada chip se
 * calculan con los demás filtros puestos.
 */
class ConversacionesFiltrosIT extends PruebaDeContactos {

    private static final String FALLBACK =
            "¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo y te respondemos por aquí muy pronto.";

    private static final String ANA = "+51900000101";
    private static final String BETO = "+51900000102";
    private static final String CARLA = "+51900000103";
    private static final String DANI = "+51900000104";

    private Evento lima;
    private Evento arequipa;
    private UUID ana;
    private UUID beto;
    private UUID carla;
    private UUID dani;

    @BeforeEach
    void datos() {
        lima = crearEvento("lima-26", 15, 4);
        arequipa = crearEvento("arequipa-26", 15, 4);

        // Ana: inscrita en Lima, caliente, etiquetada «vip». Escribió y nadie le contestó.
        UUID asistenteAna = asistente(lima.getId(), "Ana Quispe", ANA, "REGISTRADO");
        interesado(lima.getId(), ANA, "Ana", "CALIENTE");
        etiqueta(ANA, "vip");
        ana = conversacion(ANA, asistenteAna, hace(300));
        mensaje(ana, "ENTRANTE", "¿a qué hora abren?", null, hace(300));

        // Beto: tibio por Arequipa, sin inscribirse. Le contestó alguien del equipo.
        interesado(arequipa.getId(), BETO, "Beto", "TIBIO");
        beto = conversacion(BETO, null, hace(900));
        mensaje(beto, "ENTRANTE", "¿cuánto cuesta?", null, hace(900));
        respuestaDelEquipo(beto, BETO, "Es gratis 😊", hace(800));

        // Carla: escribió hace tres días y el bot le contestó. Ventana cerrada.
        carla = conversacion(CARLA, null, hace(3 * 86_400));
        mensaje(carla, "ENTRANTE", "hola", null, hace(3 * 86_400));
        mensaje(carla, "SALIENTE", "¡Hola! Estos son los eventos…", "READ", hace(3 * 86_400 - 5));

        // Dani: el bot le pasó el mensaje al equipo y nadie siguió. Frío en Lima.
        interesado(lima.getId(), DANI, null, "FRIO");
        dani = conversacion(DANI, null, hace(1200));
        mensaje(dani, "ENTRANTE", "¿hay estacionamiento?", null, hace(1200));
        mensaje(dani, "SALIENTE", FALLBACK, "DELIVERED", hace(1190));
    }

    @Test
    @DisplayName("sin filtros siguen saliendo todas, y pendientes=true funciona como antes")
    void loDeSiempreSigueIgual() throws Exception {
        lista().andExpect(jsonPath("$.total").value(4));
        lista("pendientes", "true")
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(ana.toString(), dani.toString())));
    }

    @Test
    @DisplayName("cada filtro deja solo lo suyo")
    void cadaFiltro() throws Exception {
        solo(ana, "eventoId", lima.getId().toString(), "etiqueta", "VIP");
        solo(ana, "atencion", "RESPONDER");
        solo(dani, "atencion", "PASADO_AL_EQUIPO");
        solo(ana, "sinLeer", "true");
        solo(beto, "ultimo", "EQUIPO");
        solo(carla, "ventana", "CERRADA");
        solo(beto, "temperatura", "TIBIO");
        solo(ana, "etiqueta", " Vip ");
        solo(beto, "eventoId", arequipa.getId().toString());

        lista("ultimo", "BOT")
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(carla.toString(), dani.toString())));
        lista("ultimo", "PERSONA").andExpect(jsonPath("$.total").value(1));
        lista("eventoId", lima.getId().toString())
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(ana.toString(), dani.toString())));
    }

    @Test
    @DisplayName("los filtros se combinan (Y), y la búsqueda de texto va con ellos")
    void seCombinan() throws Exception {
        solo(dani, "eventoId", lima.getId().toString(), "ultimo", "BOT");
        lista("eventoId", arequipa.getId().toString(), "ultimo", "BOT").andExpect(jsonPath("$.total").value(0));
        lista("eventoId", lima.getId().toString(), "atencion", "CUALQUIERA", "ventana", "ABIERTA")
                .andExpect(jsonPath("$.total").value(2));
        solo(ana, "q", "quispe", "eventoId", lima.getId().toString());
        lista("q", "quispe", "eventoId", arequipa.getId().toString()).andExpect(jsonPath("$.total").value(0));
        // El nombre que dio al bot también se busca, aunque no esté inscrito.
        solo(beto, "q", "beto");
    }

    @Test
    @DisplayName("cada fila dice quién escribió último, su temperatura, etiquetas y su ficha")
    void resumenEnriquecido() throws Exception {
        lista("etiqueta", "vip")
                .andExpect(jsonPath("$.items[0].ultimoRespondio").value("PERSONA"))
                .andExpect(jsonPath("$.items[0].temperatura").value("CALIENTE"))
                .andExpect(jsonPath("$.items[0].etiquetas[0]").value("vip"))
                .andExpect(jsonPath("$.items[0].contactoId").isNotEmpty());
        lista("q", "beto").andExpect(jsonPath("$.items[0].nombre").value("Beto"));
    }

    @Test
    @DisplayName("los conteos de cada chip se calculan con los demás filtros, no con el suyo")
    void conteosPorFaceta() throws Exception {
        lista("atencion", "RESPONDER")
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.conteos.todas").value(4))
                .andExpect(jsonPath("$.conteos['atencion.RESPONDER']").value(1))
                .andExpect(jsonPath("$.conteos['atencion.PASADO_AL_EQUIPO']").value(1))
                .andExpect(jsonPath("$.conteos['atencion.CUALQUIERA']").value(2))
                // Con «Responder» puesto, solo Ana: quién escribió último cuenta sobre ella.
                .andExpect(jsonPath("$.conteos['ultimo.PERSONA']").value(1))
                .andExpect(jsonPath("$.conteos['ultimo.BOT']").value(0))
                .andExpect(jsonPath("$.conteos.sinLeer").value(1));

        lista("eventoId", lima.getId().toString())
                .andExpect(jsonPath("$.conteos.todas").value(2))
                .andExpect(jsonPath("$.conteos['temperatura.CALIENTE']").value(1))
                .andExpect(jsonPath("$.conteos['temperatura.FRIO']").value(1))
                .andExpect(jsonPath("$.conteos['temperatura.TIBIO']").value(0))
                .andExpect(jsonPath("$.conteos['ventana.ABIERTA']").value(2))
                .andExpect(jsonPath("$.conteos['ventana.CERRADA']").value(0));
    }

    @Test
    @DisplayName("un valor que no existe es un 400 que explica cuáles valen")
    void valorInvalido() throws Exception {
        mvc.perform(get("/api/conversaciones").param("ultimo", "ROBOT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("PERSONA")));
        mvc.perform(get("/api/conversaciones").param("eventoId", "no-es-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el detalle trae el id de la ficha del contacto")
    void detalleConFicha() throws Exception {
        mvc.perform(get("/api/conversaciones/" + ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactoId").isNotEmpty());
        lista("etiqueta", "etiqueta-que-no-existe").andExpect(jsonPath("$.total").value(0));
        lista().andExpect(jsonPath("$.items[*].ultimoRespondio").value(hasItem("EQUIPO")));
    }

    private ResultActions lista(String... params) throws Exception {
        var peticion = get("/api/conversaciones");
        for (int i = 0; i < params.length; i += 2) {
            peticion = peticion.param(params[i], params[i + 1]);
        }
        return mvc.perform(peticion).andExpect(status().isOk());
    }

    private void solo(UUID esperada, String... params) throws Exception {
        lista(params)
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(esperada.toString()));
    }
}
