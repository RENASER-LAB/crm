package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.PruebaDeRutasDeCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;

/**
 * Regresión de V17 con {@code renaser.campanas.bot=false} (el valor por defecto): aunque haya una
 * campaña con su ruta encendida, una persona atribuida y un enlace {@code (c:…)}, el bot contesta
 * exactamente lo de antes: el menú de siempre, nada de rutas de campaña, ni próximos eventos al saludo,
 * ni interesados o recorridos con campaña.
 */
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration",
        "renaser.campanas.bot=false"})
class RutaDeCampanaApagadaIT extends PruebaDeRutasDeCampana {

    private static final String ATRIBUIDO = "+51987650501";
    private static final String NUEVO = "+51987650502";
    private static final String OTRO = "+51987650503";
    private static final List<String> MENU = List.of("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
    private static final String TEXTO_DE_LA_RUTA = "¡Hola{nombre}! Esta es la ruta de Riqueza 💚";

    @Autowired private IntakeService intake;

    private Evento evento;
    private DiaEvento dia;
    private Campana campana;
    private Variante verde;

    @BeforeEach
    void preparar() throws Exception {
        evento = crearEvento("apagada-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDiaFuturo(evento);
        campana = campana(evento, dia, "Riqueza");
        verde = variante(campana, "Verde");
        // La consola funciona igual con el interruptor apagado: la ruta existe y está encendida.
        mvc.perform(post("/api/admin/bot/respuestas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"campanaId":"%s","titulo":"Bienvenida Riqueza","disparadores":["riqueza"],
                         "texto":"%s","botones":[],"inicio":true}""".formatted(campana.getId(), TEXTO_DE_LA_RUTA)))
                .andExpect(status().isCreated());
        mvc.perform(put("/api/admin/campanas/" + campana.getId() + "/ruta")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activa\":true}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("persona atribuida dice hola: el menú de siempre, no la ruta de la campaña")
    void atribuidaRecibeElMenu() throws Exception {
        UUID asistente = intake.registrar(new SolicitudIntake(evento.getSlug(), "Marge Simpson", ATRIBUIDO, null,
                List.of(dia.getFecha()), new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo",
                        "127.0.0.1", CanalOrigen.LANDING), null, null)).asistenteId();
        atribuir(asistente, campana, verde);

        escribe(ATRIBUIDO, "hola");
        assertThat(ultimoInteractivo(ATRIBUIDO).botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactlyElementsOf(MENU);

        // La palabra de la ruta de la campaña no la dispara: esa ruta no existe para el bot.
        escribe(ATRIBUIDO, "riqueza");
        assertThat(salientes(ATRIBUIDO)).extracting(f -> String.valueOf(f.get("texto")))
                .noneMatch(t -> t.contains("ruta de Riqueza"));
    }

    @Test
    @DisplayName("el enlace (c:…) desde un número nuevo: el menú de siempre y un interesado sin campaña")
    void enlaceCaeEnElMenu() throws Exception {
        escribe(NUEVO, "Hola, quiero info de Riqueza (c:" + verde.getCodigo() + ")");

        assertThat(ultimoInteractivo(NUEVO).botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactlyElementsOf(MENU);
        assertThat(pasos(NUEVO)).isEmpty();
        List<Map<String, Object>> interesados = jdbc.sql(
                        "select evento_id, campana_id, variante_id from crm.interesado where telefono_normalizado = ?")
                .param(NUEVO).query().listOfRows();
        assertThat(interesados).singleElement().satisfies(i -> {
            assertThat(i.get("evento_id")).isNull();
            assertThat(i.get("campana_id")).isNull();
            assertThat(i.get("variante_id")).isNull();
        });
    }

    @Test
    @DisplayName("un saludo sin rastro: el menú de siempre, no la lista de próximos eventos")
    void saludoSinRastroRecibeElMenu() throws Exception {
        escribe(OTRO, "hola");

        MensajeInteractivo menu = ultimoInteractivo(OTRO);
        assertThat(menu.texto()).isEqualTo("¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?");
        assertThat(menu.botones()).extracting(MensajeInteractivo.Opcion::id).containsExactlyElementsOf(MENU);
        assertThat(pasos(OTRO)).isEmpty();
    }
}
