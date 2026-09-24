package com.renaser.crm.renaser_crm;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.api.IndiceContactos;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * El pipeline de oportunidades se deriva solo: interés, estado del asistente y baja. Lo único que
 * se guarda es «Perdido» puesto a mano, y se puede deshacer.
 */
class OportunidadesIT extends PruebaDeContactos {

    private static final String BASE = "/api/admin/oportunidades";

    private static final String NUEVA = "+51922000001";
    private static final String TIBIA = "+51922000002";
    private static final String INSCRITA = "+51922000003";
    private static final String CONFIRMADA = "+51922000004";
    private static final String ASISTIO = "+51922000005";
    private static final String NO_VINO = "+51922000006";
    private static final String CANCELO = "+51922000007";
    private static final String DE_BAJA = "+51922000008";

    private Evento lima;
    private Evento arequipa;

    @BeforeEach
    void datos() {
        lima = crearEvento("lima-26", 15, 4);
        arequipa = crearEvento("arequipa-26", 15, 4);

        interesado(lima.getId(), NUEVA, null, "FRIO");
        interesado(lima.getId(), TIBIA, "Tania", "TIBIO");
        // Inscrita en Lima, y además interesada (caliente) en Arequipa: dos oportunidades.
        asistente(lima.getId(), "Inés", INSCRITA, "REGISTRADO");
        interesado(lima.getId(), INSCRITA, "Inés", "CALIENTE");
        interesado(arequipa.getId(), INSCRITA, "Inés", "CALIENTE");
        asistente(lima.getId(), "Cora", CONFIRMADA, "CONFIRMADO");
        asistente(lima.getId(), "Ada", ASISTIO, "RESPONDIO");
        asistente(lima.getId(), "Noe", NO_VINO, "NO_SHOW");
        asistente(lima.getId(), "Cami", CANCELO, "CANCELADO");
        // Solo escribió, caliente, y luego pidió la baja por teléfono.
        interesado(lima.getId(), DE_BAJA, "Bea", "CALIENTE");
        suprimir(DE_BAJA);
        // Escribió sin elegir evento: no entra en el tablero de ningún evento.
        interesado(null, "+51922000099", null, "FRIO");
    }

    @Test
    @DisplayName("cada persona cae en su columna, en orden, con los conteos")
    void derivacion() throws Exception {
        tablero(lima.getId())
                .andExpect(jsonPath("$.evento").value("Evento lima-26"))
                .andExpect(jsonPath("$.total").value(8))
                .andExpect(jsonPath("$.columnas[*].etapa").value(org.hamcrest.Matchers.contains(
                        "NUEVO", "INTERESADO", "INSCRITO", "CONFIRMADO", "ASISTIO", "PERDIDO")))
                .andExpect(jsonPath("$.columnas[0].total").value(1))
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].nombre").value("Tania"))
                .andExpect(jsonPath("$.columnas[2].tarjetas[0].nombre").value("Inés"))
                .andExpect(jsonPath("$.columnas[3].tarjetas[0].nombre").value("Cora"))
                .andExpect(jsonPath("$.columnas[4].tarjetas[0].nombre").value("Ada"))
                .andExpect(jsonPath("$.columnas[5].total").value(3))
                .andExpect(jsonPath("$.columnas[5].tarjetas[*].motivo")
                        .value(containsInAnyOrder("NO_SHOW", "CANCELADO", "BAJA")))
                .andExpect(jsonPath("$.columnas[5].tarjetas[*].manual")
                        .value(containsInAnyOrder(false, false, false)));
    }

    @Test
    @DisplayName("una persona en dos eventos tiene una oportunidad en cada uno, y avanzan por separado")
    void dosEventos() throws Exception {
        tablero(arequipa.getId())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.columnas[1].tarjetas[0].contactoId")
                        .value(IndiceContactos.idDe(INSCRITA).toString()));
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[2].tarjetas", hasSize(1)));
    }

    @Test
    @DisplayName("«Perdido» a mano se guarda con su motivo, solo en ese evento, y «volver» lo deshace")
    void perdidoAManoYVolver() throws Exception {
        UUID ines = IndiceContactos.idDe(INSCRITA);
        mvc.perform(put(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Se mudó a Lima\",\"autor\":\"Mili\"}"))
                .andExpect(status().isNoContent());

        tablero(arequipa.getId())
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].manual").value(true))
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].motivo").value("A_MANO"))
                .andExpect(jsonPath("$.columnas[5].tarjetas[0].motivoTexto").value("Marcado a mano: Se mudó a Lima"));
        // En Lima sigue inscrita.
        tablero(lima.getId()).andExpect(jsonPath("$.columnas[2].tarjetas[0].nombre").value("Inés"));

        // Marcar dos veces no duplica; sin cuerpo también vale.
        mvc.perform(put(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNoContent());
        tablero(arequipa.getId()).andExpect(jsonPath("$.columnas[5].total").value(1));

        mvc.perform(delete(BASE + "/" + ines + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNoContent());
        tablero(arequipa.getId())
                .andExpect(jsonPath("$.columnas[5].total").value(0))
                .andExpect(jsonPath("$.columnas[1].total").value(1));
    }

    @Test
    @DisplayName("no se inventan oportunidades: fuera del evento o evento inexistente es 404")
    void soloOportunidadesQueExisten() throws Exception {
        UUID cora = IndiceContactos.idDe(CONFIRMADA);
        mvc.perform(put(BASE + "/" + cora + "/eventos/" + arequipa.getId() + "/perdido"))
                .andExpect(status().isNotFound());
        mvc.perform(put(BASE + "/" + UUID.randomUUID() + "/eventos/" + lima.getId() + "/perdido"))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE).param("eventoId", UUID.randomUUID().toString())).andExpect(status().isNotFound());
        mvc.perform(get(BASE)).andExpect(status().isBadRequest());
        mvc.perform(put(BASE + "/" + cora + "/eventos/" + lima.getId() + "/perdido")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"" + "m".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions tablero(UUID evento) throws Exception {
        return mvc.perform(get(BASE).param("eventoId", evento.toString())).andExpect(status().isOk());
    }
}
