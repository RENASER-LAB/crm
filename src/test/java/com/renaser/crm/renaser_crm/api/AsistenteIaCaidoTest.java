package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Con el agente caído (un cliente que no conoce las ayudas de consola: todo vacío) la API responde
 * <b>503 con un mensaje amable</b>, nunca un 500.
 */
class AsistenteIaCaidoTest {

    private static final UUID CONVERSACION = UUID.randomUUID();

    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        ConversacionConsultaService conversaciones = mock(ConversacionConsultaService.class);
        given(conversaciones.detalle(CONVERSACION)).willReturn(new ConversacionDetalle(CONVERSACION, "+51900000001",
                "+51******001", "Rosa", null, null, null, true, null,
                List.of(new ConversacionDetalle.Mensaje(UUID.randomUUID(), "ENTRANTE", "TEXTO", "hola", null, null,
                        null, null, null, null, null, null, null, Instant.parse("2026-09-20T15:00:00Z")))));
        AgentClient caido = (AgentRequest r) -> Optional.empty();
        AsistenteIaService ia = new AsistenteIaService(conversaciones, mock(EventoRepository.class),
                mock(DiaEventoRepository.class), caido);
        mvc = MockMvcBuilders.standaloneSetup(new ResumenIaController(ia), new BotRedaccionController(ia))
                .setControllerAdvice(new ManejadorDeErrores())
                .build();
    }

    @Test
    @DisplayName("resumir con el agente caido: 503 con mensaje para la persona")
    void resumir503() throws Exception {
        mvc.perform(post("/api/conversaciones/{id}/resumen-ia", CONVERSACION))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(AsistenteIaService.NO_DISPONIBLE));
    }

    @Test
    @DisplayName("redactar con el agente caido: 503 con mensaje para la persona")
    void redactar503() throws Exception {
        mvc.perform(post("/api/admin/bot/redactar").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"descripcion\":\"el precio del evento\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(AsistenteIaService.NO_DISPONIBLE));
    }

    @Test
    @DisplayName("al modelo no llegan telefonos ni DNI escritos en el chat")
    void taparNumerosLargos() {
        assertThat(AsistenteIaService.tapar("llámame al 987 654 321 o al +51987654321, DNI 45678912"))
                .isEqualTo("llámame al [número] o al [número], DNI [número]");
        assertThat(AsistenteIaService.tapar("somos 3 personas, a las 10:00 del 20/10")).isEqualTo(
                "somos 3 personas, a las 10:00 del 20/10");
    }
}
