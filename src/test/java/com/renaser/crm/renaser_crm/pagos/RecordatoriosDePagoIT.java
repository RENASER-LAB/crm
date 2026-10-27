package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;

/**
 * El flujo completo de un evento de pago, mirando la agenda de envíos (specs/017 y 018-R0):
 * inscripción sin pago → nada que la lleve a la puerta; pago → entrada, recordatorios, ubicación y encuesta
 * programados; reembolso → todo lo pendiente se cancela.
 *
 * <p>La agenda lee a la persona del dominio ({@code leerDelDominio}), como en producción: el registro en
 * memoria de devsupport no conoce a quien entra por el intake.
 */
@TestPropertySource(properties = "renaser.gestion-eventos=true")
class RecordatoriosDePagoIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";
    private static final long T0 = 1_791_900_000_000L;

    @Autowired private AsistenteRepository asistentes;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;

    private DiaEvento dia;

    @BeforeEach
    void eventoDePago() {
        registro.leerDelDominio(dominio);
        Evento evento = crearEvento("taller-de-pago", 15, 4);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(3), LocalTime.of(18, 0), LocalTime.of(21, 0));
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
    }

    @Test
    void sinPagoNadaParaLaPuertaConPagoTodoYConReembolsoSeCancela() throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"taller-de-pago","nombre":"Ana Quispe","telefono":"%s",
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"},
                         "requierePago":true}""".formatted(TELEFONO)))
                .andExpect(status().isCreated());
        UUID ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
        // Antes de pagar solo puede estar la confirmación del registro: ni entrada ni recordatorios del día.
        assertThat(delDia(ana, "PENDIENTE")).isEmpty();

        aviso("aviso-1", "PURCHASE_APPROVED", T0, "PROCESADO");

        List<String> programados = delDia(ana, "PENDIENTE");
        assertThat(programados).contains("entrada_evento");
        // Recordatorio(s), ubicación con el último y encuesta al terminar: más de lo que da la entrada sola.
        assertThat(programados.stream().filter(p -> !p.equals("entrada_evento")).count()).isGreaterThanOrEqualTo(3);

        aviso("aviso-2", "PURCHASE_REFUNDED", T0 + 5_000, "PROCESADO");

        assertThat(delDia(ana, "PENDIENTE")).isEmpty();
        assertThat(delDia(ana, "CANCELADO")).containsAll(programados.stream()
                .filter(p -> !p.equals("entrada_evento")).toList());
    }

    /** Plantillas programadas para ese día en ese estado (sin la confirmación del registro, que no es del día). */
    private List<String> delDia(UUID asistente, String estado) {
        return jdbc.sql("select plantilla from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                        + " and estado = ? order by plantilla")
                .params(asistente, dia.getId(), estado).query(String.class).list();
    }

    private void aviso(String id, String tipo, long creado, String resultado) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"id":"%s","creation_date":%d,"event":"%s","version":"2.0.0",
                                 "data":{"product":{"id":4512345,"name":"Taller"},
                                   "buyer":{"email":null,"name":"Ana Quispe","checkout_phone":"999888777","checkout_phone_code":"51"},
                                   "purchase":{"transaction":"HPR1","status":"APPROVED",
                                     "price":{"value":30.0,"currency_value":"PEN"},"origin":{"src":"taller-de-pago"}}}}"""
                                .formatted(id, creado, tipo)))
                .andExpect(status().isOk())
                .andExpect(content().string(resultado));
    }
}
