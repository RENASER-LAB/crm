package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo.Opcion;

/**
 * La forma exacta del cuerpo {@code type: interactive}. Meta no avisa de un campo mal puesto con
 * nada útil —un 400 genérico—, así que la forma se fija aquí y no en producción.
 */
class CloudApiWhatsAppGatewayTest {

    private static final String URL = "https://graph.facebook.com/v23.0/PNID/messages";
    private static final String RESPUESTA = "{\"messages\":[{\"id\":\"wamid.MENU\"}]}";

    private MockRestServiceServer servidor;
    private CloudApiWhatsAppGateway gateway;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        gateway = new CloudApiWhatsAppGateway(builder.build(), new MetaProperties("app-id", "secreto", "token",
                "PNID", "waba", "", "v23.0", "https://graph.facebook.com", 3000, 10000, 1048576, "es", 1, 900000));
    }

    @Test
    @DisplayName("botones: interactive.type=button y cada opcion como reply con su id")
    void botones() {
        servidor.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.messaging_product").value("whatsapp"))
                .andExpect(jsonPath("$.to").value("51987654321"))
                .andExpect(jsonPath("$.type").value("interactive"))
                .andExpect(jsonPath("$.interactive.type").value("button"))
                .andExpect(jsonPath("$.interactive.body.text").value("¿En qué te ayudo?"))
                .andExpect(jsonPath("$.interactive.action.buttons", hasSize(2)))
                .andExpect(jsonPath("$.interactive.action.buttons[0].type").value("reply"))
                .andExpect(jsonPath("$.interactive.action.buttons[0].reply.id").value("menu.eventos"))
                .andExpect(jsonPath("$.interactive.action.buttons[0].reply.title").value("Próximos eventos"))
                .andExpect(jsonPath("$.interactive.action.buttons[1].reply.id").value("menu.ubicacion"))
                .andExpect(jsonPath("$.interactive.action.sections").doesNotExist())
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));

        String id = gateway.sendInteractive("+51987654321", MensajeInteractivo.conBotones("¿En qué te ayudo?",
                List.of(Opcion.de("menu.eventos", "Próximos eventos"), Opcion.de("menu.ubicacion", "Ubicación"))));

        assertThat(id).isEqualTo("wamid.MENU");
        servidor.verify();
    }

    @Test
    @DisplayName("lista: action.button y una seccion sin titulo con sus filas")
    void lista() {
        servidor.expect(requestTo(URL))
                .andExpect(jsonPath("$.type").value("interactive"))
                .andExpect(jsonPath("$.interactive.type").value("list"))
                .andExpect(jsonPath("$.interactive.body.text").value("Elige un evento"))
                .andExpect(jsonPath("$.interactive.action.button").value("Ver eventos"))
                .andExpect(jsonPath("$.interactive.action.buttons").doesNotExist())
                .andExpect(jsonPath("$.interactive.action.sections", hasSize(1)))
                .andExpect(jsonPath("$.interactive.action.sections[0].title").doesNotExist())
                .andExpect(jsonPath("$.interactive.action.sections[0].rows", hasSize(2)))
                .andExpect(jsonPath("$.interactive.action.sections[0].rows[0].id").value("evento.dirige"))
                .andExpect(jsonPath("$.interactive.action.sections[0].rows[0].title").value("Dirige tu vida"))
                .andExpect(jsonPath("$.interactive.action.sections[0].rows[0].description").value("Sábado 10 am"))
                .andExpect(jsonPath("$.interactive.action.sections[0].rows[1].description").doesNotExist())
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));

        gateway.sendInteractive("+51987654321", MensajeInteractivo.conLista("Elige un evento", "Ver eventos",
                List.of(new Opcion("evento.dirige", "Dirige tu vida", "Sábado 10 am"),
                        Opcion.de("evento.otro", "Otro"))));

        servidor.verify();
    }

    @Test
    @DisplayName("los textos largos se recortan con «…» al limite de Meta; el envio no se pierde")
    void recortaTextosLargos() {
        String titulo = "Próximos eventos del mes que viene";
        String descripcion = "d".repeat(100);
        var cuerpo = gateway.cuerpoInteractivo("+51987654321", MensajeInteractivo.conLista("x".repeat(2000),
                "Abrir la lista de todas las opciones", List.of(new Opcion("fila", titulo, descripcion))));

        @SuppressWarnings("unchecked")
        var interactivo = (java.util.Map<String, Object>) cuerpo.get("interactive");
        @SuppressWarnings("unchecked")
        var accion = (java.util.Map<String, Object>) interactivo.get("action");
        @SuppressWarnings("unchecked")
        var fila = ((List<java.util.Map<String, List<java.util.Map<String, Object>>>>) accion.get("sections"))
                .get(0).get("rows").get(0);

        String textoCuerpo = (String) ((java.util.Map<?, ?>) interactivo.get("body")).get("text");
        assertThat(textoCuerpo).hasSize(1024).endsWith("…");
        assertThat((String) accion.get("button")).hasSize(20).endsWith("…");
        assertThat((String) fila.get("title")).isEqualTo("Próximos eventos del me…").hasSize(24);
        assertThat((String) fila.get("description")).hasSize(72).endsWith("…");
        assertThat(fila.get("id")).isEqualTo("fila");
    }

    @Test
    @DisplayName("titulo de boton a 20 caracteres, sin partir un emoji por la mitad")
    void recortaTituloDeBoton() {
        assertThat(CloudApiWhatsAppGateway.recortar("Confirmar mi asistencia hoy", 20))
                .isEqualTo("Confirmar mi asiste…");
        String conEmoji = "🎉".repeat(25);
        String recortado = CloudApiWhatsAppGateway.recortar(conEmoji, 20);
        assertThat(recortado.codePointCount(0, recortado.length())).isEqualTo(20);
        assertThat(recortado).isEqualTo("🎉".repeat(19) + "…");
        assertThat(CloudApiWhatsAppGateway.recortar("Corto", 20)).isEqualTo("Corto");
    }

    @Test
    @DisplayName("mas de 3 botones o 10 filas: se envian los primeros, no se rechaza el menu")
    void recortaOpcionesDeMas() {
        List<Opcion> cuatro = IntStream.range(0, 4).mapToObj(i -> Opcion.de("b" + i, "Botón " + i)).toList();
        List<Opcion> doce = IntStream.range(0, 12).mapToObj(i -> Opcion.de("f" + i, "Fila " + i)).toList();

        servidor.expect(requestTo(URL))
                .andExpect(jsonPath("$.interactive.action.buttons", hasSize(3)))
                .andExpect(jsonPath("$.interactive.action.buttons[2].reply.id").value("b2"))
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));
        servidor.expect(requestTo(URL))
                .andExpect(jsonPath("$.interactive.action.sections[0].rows", hasSize(10)))
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));

        gateway.sendInteractive("+51987654321", MensajeInteractivo.conBotones("Elige", cuatro));
        gateway.sendInteractive("+51987654321", MensajeInteractivo.conLista("Elige", "Ver", doce));

        servidor.verify();
    }

    @Test
    @DisplayName("botones y filas a la vez, o ninguno: es un error de quien arma el menu")
    void exactamenteBotonesOFilas() {
        var ambos = new MensajeInteractivo("x", List.of(Opcion.de("a", "A")), "Ver", List.of(Opcion.de("b", "B")));
        var ninguno = new MensajeInteractivo("x", List.of(), null, List.of());

        assertThatThrownBy(() -> gateway.sendInteractive("+51987654321", ambos))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gateway.sendInteractive("+51987654321", ninguno))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("el id no se recorta: volveria distinto en el webhook y no casaria con nada")
    void idLargoFalla() {
        var mensaje = MensajeInteractivo.conBotones("x", List.of(Opcion.de("i".repeat(257), "A")));

        assertThatThrownBy(() -> gateway.sendInteractive("+51987654321", mensaje))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("256");
    }

    private static final String ENLACE = "https://crm.example.pe/archivos/bienvenida?clave=k&exp=1&firma=ab";

    @Test
    @DisplayName("bienvenida: video por enlace con pie, sin subir nada a Meta")
    void videoPorEnlace() {
        servidor.expect(requestTo(URL))
                .andExpect(jsonPath("$.type").value("video"))
                .andExpect(jsonPath("$.video.link").value(ENLACE))
                .andExpect(jsonPath("$.video.caption").value("¡Bienvenida!"))
                .andExpect(jsonPath("$.video.filename").doesNotExist())
                .andExpect(jsonPath("$.video.id").doesNotExist())
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));

        gateway.sendMedio("+51987654321", new MedioPorEnlace(MedioPorEnlace.Tipo.VIDEO, ENLACE, "video/mp4", "v.mp4"),
                "¡Bienvenida!");
        servidor.verify();
    }

    @Test
    @DisplayName("bienvenida con la ventana cerrada: plantilla con encabezado de documento por enlace")
    void plantillaConDocumentoPorEnlace() {
        servidor.expect(requestTo(URL))
                .andExpect(jsonPath("$.type").value("template"))
                .andExpect(jsonPath("$.template.name").value("bienvenida_guia"))
                .andExpect(jsonPath("$.template.components[0].type").value("header"))
                .andExpect(jsonPath("$.template.components[0].parameters[0].type").value("document"))
                .andExpect(jsonPath("$.template.components[0].parameters[0].document.link").value(ENLACE))
                .andExpect(jsonPath("$.template.components[0].parameters[0].document.filename").value("guia.pdf"))
                .andExpect(jsonPath("$.template.components[1].parameters[0].text").value("Ana"))
                .andRespond(withSuccess(RESPUESTA, MediaType.APPLICATION_JSON));

        gateway.sendTemplateConMedio("+51987654321", "bienvenida_guia", List.of("Ana"),
                new MedioPorEnlace(MedioPorEnlace.Tipo.DOCUMENTO, ENLACE, "application/pdf", "guia.pdf"));
        servidor.verify();
    }
}
