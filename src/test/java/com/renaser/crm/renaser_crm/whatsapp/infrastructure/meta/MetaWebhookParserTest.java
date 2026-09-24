package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.renaser.crm.renaser_crm.shared.events.EstadoEntrega;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;

import tools.jackson.databind.ObjectMapper;

class MetaWebhookParserTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MetaWebhookParser parser = new MetaWebhookParser(objectMapper);

    @Test
    void mensajeDeTexto() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.TEXTO1", "timestamp": "1789000000",
                  "type": "text", "text": {"body": "¿a que hora empieza?"}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.TEXTO);
        assertThat(mensaje.texto()).isEqualTo("¿a que hora empieza?");
        assertThat(mensaje.telefono()).isEqualTo("+51987654321");
        assertThat(mensaje.claveIdempotencia()).isEqualTo("wamid.TEXTO1");
    }

    @ParameterizedTest
    @CsvSource({"CONFIRMO", "NO_PODRE"})
    @DisplayName("interactive.button_reply trae el id exacto del contrato")
    void botonInteractivo(String id) {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.BOTON", "timestamp": "1789000000",
                  "type": "interactive",
                  "interactive": {"type": "button_reply", "button_reply": {"id": "%s", "title": "x"}}
                }]""".formatted(id)));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.BOTON);
        assertThat(mensaje.botonId()).isEqualTo(id);
    }

    /**
     * Las respuestas rápidas de una PLANTILLA no llegan como {@code interactive}: llegan como
     * {@code type=button} con {@code button.payload}. Y {@code confirmacion_registro} es una
     * plantilla, así que este es el camino que se usa de verdad en producción.
     */
    @Test
    @DisplayName("boton de plantilla: type=button con payload")
    void botonDePlantilla() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.BTNPLANTILLA", "timestamp": "1789000000",
                  "type": "button", "button": {"payload": "CONFIRMO", "text": "Confirmo"}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.BOTON);
        assertThat(mensaje.botonId()).isEqualTo("CONFIRMO");
        assertThat(mensaje.texto()).as("el boton de plantilla sigue como antes: sin texto").isNull();
    }

    @Test
    @DisplayName("boton de plantilla sin payload: el texto visible hace de id")
    void botonDePlantillaSinPayload() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.BTNSINPAYLOAD", "timestamp": "1789000000",
                  "type": "button", "button": {"text": "No podré"}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.botonId()).isEqualTo("No podré");
    }

    @Test
    @DisplayName("boton de un menu interactivo: id propio tal cual y el titulo como texto")
    void botonInteractivoConIdPropio() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.MENUBTN", "timestamp": "1789000000",
                  "type": "interactive",
                  "context": {"from": "51900000000", "id": "wamid.MENU"},
                  "interactive": {"type": "button_reply",
                                  "button_reply": {"id": "menu.eventos", "title": "Próximos eventos"}}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.BOTON);
        assertThat(mensaje.botonId()).isEqualTo("menu.eventos");
        assertThat(mensaje.texto()).isEqualTo("Próximos eventos");
        assertThat(mensaje.respondeA()).isEqualTo("wamid.MENU");
    }

    /** Antes se leía y se tiraba como «sin contenido útil»: tocar una fila no hacía nada. */
    @Test
    @DisplayName("fila de lista: llega como BOTON con el id de la fila, igual que un boton")
    void filaDeLista() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.LISTA", "timestamp": "1789000000",
                  "type": "interactive",
                  "interactive": {"type": "list_reply",
                                  "list_reply": {"id": "evento.dirige-tu-vida", "title": "Dirige tu vida",
                                                 "description": "Sábado 10 am"}}
                }]"""));

        assertThat(lote.entradas()).hasSize(1);
        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.BOTON);
        assertThat(mensaje.botonId()).isEqualTo("evento.dirige-tu-vida");
        assertThat(mensaje.texto()).isEqualTo("Dirige tu vida");
        assertThat(mensaje.claveIdempotencia()).isEqualTo("wamid.LISTA");
    }

    /**
     * El botón de una plantilla llega con {@code context.id}: el wamid del mensaje al que responde.
     * Es lo que permite saber de qué inscripción habla alguien apuntado a varios eventos.
     */
    @Test
    @DisplayName("un boton trae el mensaje al que responde; un texto suelto, no")
    void respuestaGuardaElMensajeOriginal() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.RESPUESTA", "timestamp": "1789000000",
                  "context": {"from": "51928439930", "id": "wamid.CONFIRMACION_DEL_MARTES"},
                  "type": "button", "button": {"payload": "CONFIRMO", "text": "Confirmo"}
                }, {
                  "from": "51987654321", "id": "wamid.SUELTO", "timestamp": "1789000001",
                  "type": "text", "text": {"body": "hola"}
                }]"""));

        assertThat(((EntradaWebhook.Mensaje) lote.entradas().get(0)).respondeA())
                .isEqualTo("wamid.CONFIRMACION_DEL_MARTES");
        assertThat(((EntradaWebhook.Mensaje) lote.entradas().get(1)).respondeA()).isNull();
    }

    @Test
    @DisplayName("nfm_reply de seleccion_dias: el flow_token identifica el Flow y no viaja a los datos")
    void flowSeleccionDias() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.FLOW1", "timestamp": "1789000000",
                  "type": "interactive",
                  "interactive": {"type": "nfm_reply", "nfm_reply": {
                     "name": "flow",
                     "response_json": "{\\"flow_token\\":\\"seleccion_dias:abc\\",\\"dias\\":[\\"d1\\",\\"d2\\"]}"
                  }}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.tipo()).isEqualTo(TipoMensaje.FLOW);
        assertThat(mensaje.flowId()).isEqualTo("seleccion_dias");
        assertThat(mensaje.flowDatos()).containsEntry("dias", List.of("d1", "d2"));
        assertThat(mensaje.flowDatos()).doesNotContainKey("flow_token");
    }

    @Test
    @DisplayName("nfm_reply de feedback sin flow_token: se deduce por la forma de los datos")
    void flowFeedbackSinToken() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [{
                  "from": "51987654321", "id": "wamid.FLOW2", "timestamp": "1789000000",
                  "type": "interactive",
                  "interactive": {"type": "nfm_reply", "nfm_reply": {
                     "name": "flow",
                     "response_json": "{\\"calificacion\\":5,\\"bien\\":\\"todo\\",\\"mejorar\\":\\"nada\\"}"
                  }}
                }]"""));

        EntradaWebhook.Mensaje mensaje = (EntradaWebhook.Mensaje) lote.entradas().get(0);
        assertThat(mensaje.flowId()).isEqualTo("feedback_evento");
        assertThat(mensaje.flowDatos())
                .containsEntry("calificacion", 5)
                .containsEntry("bien", "todo")
                .containsEntry("mejorar", "nada");
    }

    @ParameterizedTest
    @CsvSource({"sent,SENT", "delivered,DELIVERED", "read,READ", "failed,FAILED"})
    void estadosDeEntrega(String crudo, EstadoEntrega esperado) {
        EntradaWebhook.Lote lote = parsear(valor("""
                "statuses": [{
                  "id": "wamid.SALIENTE", "status": "%s", "timestamp": "1789000000",
                  "recipient_id": "51987654321"
                }]""".formatted(crudo)));

        EntradaWebhook.Estado estado = (EntradaWebhook.Estado) lote.entradas().get(0);
        assertThat(estado.estado()).isEqualTo(esperado);
        assertThat(estado.providerMessageId()).isEqualTo("wamid.SALIENTE");
    }

    /**
     * Un mismo mensaje saliente genera sent, delivered y read. Si la clave del inbox fuera sólo
     * el wamid, la UNIQUE descartaría dos de las tres.
     */
    @Test
    @DisplayName("cada estado del mismo mensaje tiene su propia clave de idempotencia")
    void estadosDelMismoMensajeNoColisionan() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "statuses": [
                  {"id": "wamid.X", "status": "sent", "timestamp": "1", "recipient_id": "51987654321"},
                  {"id": "wamid.X", "status": "delivered", "timestamp": "2", "recipient_id": "51987654321"},
                  {"id": "wamid.X", "status": "read", "timestamp": "3", "recipient_id": "51987654321"}
                ]"""));

        assertThat(lote.entradas())
                .extracting(EntradaWebhook::claveIdempotencia)
                .containsExactly("wamid.X:SENT", "wamid.X:DELIVERED", "wamid.X:READ");
    }

    @Test
    void errorDeEntregaSeResume() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "statuses": [{
                  "id": "wamid.F", "status": "failed", "timestamp": "1", "recipient_id": "51987654321",
                  "errors": [{"code": 131047, "title": "Re-engagement message"}]
                }]"""));

        EntradaWebhook.Estado estado = (EntradaWebhook.Estado) lote.entradas().get(0);
        assertThat(estado.errorResumen()).contains("131047").contains("Re-engagement");
    }

    @Test
    @DisplayName("un tipo no soportado se ignora sin tumbar el resto del lote")
    void tipoNoSoportadoNoRompeElLote() {
        EntradaWebhook.Lote lote = parsear(valor("""
                "messages": [
                  {"from": "51987654321", "id": "wamid.AUDIO", "timestamp": "1", "type": "audio"},
                  {"from": "51987654321", "id": "wamid.OK", "timestamp": "2",
                   "type": "text", "text": {"body": "hola"}}
                ]"""));

        assertThat(lote.entradas()).hasSize(1);
        assertThat(lote.entradas().get(0).claveIdempotencia()).isEqualTo("wamid.OK");
    }

    @Test
    void payloadSinEntradasDaLoteVacio() {
        assertThat(parser.parsear(null).estaVacio()).isTrue();
        assertThat(parsear("{\"object\":\"whatsapp_business_account\"}").estaVacio()).isTrue();
    }

    // ------------------------------------------------------------------ utilidades

    private EntradaWebhook.Lote parsear(String json) {
        return parser.parsear(objectMapper.readValue(json, MetaWebhookPayload.class));
    }

    /** Envuelve el fragmento en la estructura real de Meta: entry -> changes -> value. */
    private static String valor(String interior) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages",
                  "value":{"messaging_product":"whatsapp",
                           "metadata":{"display_phone_number":"15550000000","phone_number_id":"PNID"},
                           %s}
                }]}]}""".formatted(interior);
    }
}
