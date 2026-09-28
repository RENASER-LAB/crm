package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.EstadoDelBot;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El bot en pausa, con el camino entrante de producción: webhook firmado → inbox → worker. El
 * mensaje queda en {@code crm.mensaje} (lo que lista {@code /conversaciones}) y no sale nada; al
 * reanudar, el mismo número vuelve a recibir el menú.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "renaser.meta.app-secret=secreto-de-integracion",
        "renaser.meta.verify-token=verify-de-integracion"
})
class PausaDelBotWebhookIT extends BaseIntegracion {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MetaSignatureVerifier verificador;

    @Autowired
    private InboxProcesador procesador;

    @Autowired
    private EstadoDelBot estado;

    @Autowired
    private GatewayGrabador grabador;

    @Autowired
    private JdbcClient jdbc;

    /** La base de estas pruebas no se vacía entre corridas: el bot no puede quedarse en pausa. */
    @AfterEach
    void reanudar() {
        estado.cambiar(true, "prueba");
    }

    @Test
    @DisplayName("en pausa el mensaje se guarda y no se contesta; reanudado, vuelve a contestar")
    void enPausaSeGuardaSinContestar() throws Exception {
        // Un número por corrida: la base es persistente y otro «hola» ya le habría dado el menú.
        String numero = "5197" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
        grabador.limpiar();

        estado.cambiar(false, "prueba");
        recibir(numero, "hola");

        assertThat(mensajes(numero, "ENTRANTE")).isEqualTo(1);
        assertThat(mensajes(numero, "SALIENTE")).as("en pausa no sale nada").isZero();
        assertThat(grabador.envios()).as("ni una llamada a Meta").isEmpty();

        estado.cambiar(true, "prueba");
        recibir(numero, "hola de nuevo");

        assertThat(mensajes(numero, "ENTRANTE")).isEqualTo(2);
        assertThat(grabador.envios()).as("reanudado, el menú vuelve a salir")
                .extracting(GatewayGrabador.Envio::to).contains("+" + numero);
    }

    private void recibir(String numero, String texto) throws Exception {
        byte[] cuerpo = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages",
                  "value":{"messaging_product":"whatsapp",
                           "metadata":{"display_phone_number":"51928439930","phone_number_id":"PNID"},
                           "messages":[{"from":"%s","id":"wamid.PAUSA.%s","timestamp":"%s",
                                        "type":"text","text":{"body":"%s"}}]}
                }]}]}""".formatted(numero, UUID.randomUUID(), Instant.now().getEpochSecond(), texto)
                .getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", verificador.cabeceraPara(cuerpo, "secreto-de-integracion"))
                        .content(cuerpo))
                .andExpect(status().isOk());
        procesador.procesarPendientes();
    }

    private long mensajes(String numero, String direccion) {
        return jdbc.sql("""
                        select count(*) from crm.mensaje m join crm.conversacion c on c.id = m.conversacion_id
                        where c.telefono_normalizado = ? and m.direccion = ?""")
                .params("+" + numero, direccion).query(Long.class).single();
    }
}
