package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Lo que hace el CRM con un mensaje que le llega por el webhook ahora que no tiene bot propio (el bot
 * de Spring se quitó; contesta el de {@code conversation-service}, ver
 * {@code docs/limpieza-bot-antiguo.md}).
 *
 * <p>Con el camino entrante de producción —webhook firmado → inbox → worker— el mensaje queda en
 * {@code crm.mensaje} (lo que lista {@code /conversaciones}) y <b>no sale ninguna respuesta
 * automática</b>, ni en LEGADO ni en RETORNO: es lo que pasa tras {@code encender-chatbot.sh retorno}.
 * Una persona contesta desde la consola.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "renaser.meta.app-secret=secreto-de-integracion",
        "renaser.meta.verify-token=verify-de-integracion"
})
class EntranteSinBotIT extends BaseIntegracion {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MetaSignatureVerifier verificador;

    @Autowired
    private InboxProcesador procesador;

    @Autowired
    private GatewayGrabador grabador;

    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("LEGADO: el mensaje se guarda para el equipo y no se contesta solo")
    void enLegadoSeGuardaSinContestar() throws Exception {
        comprobarQueSeGuardaSinContestar(new Canal(mockMvc, verificador, procesador, grabador, jdbc));
    }

    /** {@code encender-chatbot.sh retorno}: el webhook vuelve al CRM y el bot nuevo queda en SOMBRA. */
    @Nested
    class EnRetorno {
        @DynamicPropertySource
        static void fase(DynamicPropertyRegistry r) { EmisorUnicoIT.configurarFase(r, "RETORNO"); }

        // Los del contexto de esta clase (RETORNO), no los de la clase de fuera (LEGADO).
        @Autowired ApplicationContext propio;
        @Autowired MockMvc mvc;
        @Autowired MetaSignatureVerifier firma;
        @Autowired InboxProcesador worker;
        @Autowired GatewayGrabador meta;
        @Autowired JdbcClient base;

        @Test
        @DisplayName("RETORNO: el mensaje se guarda para el equipo y no se contesta solo")
        void enRetornoSeGuardaSinContestar() throws Exception {
            assertThat(propio.getBean(RutaDeSalida.class).fase()).isEqualTo(RutaDeSalida.Fase.RETORNO);
            ServicioConversacionFalso.limpiar();
            comprobarQueSeGuardaSinContestar(new Canal(mvc, firma, worker, meta, base));
            assertThat(ServicioConversacionFalso.RECIBIDAS).as("ni se delega al servicio nuevo").isEmpty();
        }
    }

    /** Lo que hace falta del contexto de cada fase para mandar un webhook y leer lo que quedó. */
    private record Canal(MockMvc mvc, MetaSignatureVerifier firma, InboxProcesador worker,
                         GatewayGrabador meta, JdbcClient base) { }

    private static void comprobarQueSeGuardaSinContestar(Canal canal) throws Exception {
        // Un número por corrida: la base de estas pruebas es persistente.
        String numero = "5197" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
        canal.meta().limpiar();

        recibir(canal, numero, "hola");
        recibir(canal, numero, "quiero información del evento");

        assertThat(mensajes(canal, numero, "ENTRANTE")).as("los dos mensajes quedan en /conversaciones").isEqualTo(2);
        assertThat(mensajes(canal, numero, "SALIENTE")).as("sin bot no sale nada").isZero();
        assertThat(canal.meta().envios()).as("ni una llamada a Meta").isEmpty();
    }

    private static void recibir(Canal canal, String numero, String texto) throws Exception {
        byte[] cuerpo = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages",
                  "value":{"messaging_product":"whatsapp",
                           "metadata":{"display_phone_number":"51928439930","phone_number_id":"PNID"},
                           "messages":[{"from":"%s","id":"wamid.SINBOT.%s","timestamp":"%s",
                                        "type":"text","text":{"body":"%s"}}]}
                }]}]}""".formatted(numero, UUID.randomUUID(), Instant.now().getEpochSecond(), texto)
                .getBytes(StandardCharsets.UTF_8);
        canal.mvc().perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", canal.firma().cabeceraPara(cuerpo, "secreto-de-integracion"))
                        .content(cuerpo))
                .andExpect(status().isOk());
        canal.worker().procesarPendientes();
    }

    private static long mensajes(Canal canal, String numero, String direccion) {
        return canal.base().sql("""
                        select count(*) from crm.mensaje m join crm.conversacion c on c.id = m.conversacion_id
                        where c.telefono_normalizado = ? and m.direccion = ?""")
                .params("+" + numero, direccion).query(Long.class).single();
    }
}
