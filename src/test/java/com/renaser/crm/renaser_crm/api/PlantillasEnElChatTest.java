package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas.Texto;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 049: el chat muestra el texto de la plantilla con los datos de la persona. */
class PlantillasEnElChatTest {

    static final UUID PRINCIPAL = UUID.fromString("0199aabc-0000-7000-8000-0000000000f1");
    static final UUID OTRO = UUID.fromString("0199aabc-0000-7000-8000-0000000000f2");
    static final String CUERPO = "Hola {{1}}, te recordamos que {{2}} comienza en {{3}}.\nLa cita es en {{4}}.";

    final ObjectMapper json = new ObjectMapper();
    final CatalogoPlantillas catalogo = mock(CatalogoPlantillas.class);
    final NumerosWhatsApp numeros = mock(NumerosWhatsApp.class);
    final PlantillasEnElChat chat = new PlantillasEnElChat(catalogo, numeros, Clock.systemUTC());

    @BeforeEach
    void principal() {
        when(numeros.esPrincipal(PRINCIPAL)).thenReturn(true);
    }

    JsonNode pagina(String... items) {
        return json.readTree("{\"items\":[" + String.join(",", items) + "],\"next_cursor\":\"c1\"}");
    }

    static String plantilla(String variables) {
        return "{\"message_id\":\"m\",\"content\":{\"type\":\"template\",\"name\":\"recordatorio_evento\",\"language\":\"es\",\"variables\":"
                + variables + "}}";
    }

    @Test
    @DisplayName("AC-01 y AC-02: texto con sus datos (de pago y gratuito), botones, y lo demás intacto")
    void textoConDatos() {
        when(catalogo.textos("recordatorio_evento", "es")).thenReturn(List.of(new Texto(null, CUERPO, List.of("Voy", "No podré"), null)));

        JsonNode r = chat.agregar(pagina(
                plantilla("{\"1\":\"Rosa\",\"2\":\"el taller (S/ 30.00)\",\"3\":\"1 hora\",\"4\":\"Lima\"}"),
                plantilla("{\"1\":\"Juan $1\",\"2\":\"la masterclass {{4}}\",\"3\":\"1 hora\",\"4\":\"Zoom\"}"),
                "{\"message_id\":\"t\",\"content\":{\"type\":\"text\",\"body\":\"hola\"}}"), PRINCIPAL);

        assertThat(r.at("/items/0/plantilla/texto").asString())
                .isEqualTo("Hola Rosa, te recordamos que el taller (S/ 30.00) comienza en 1 hora.\nLa cita es en Lima.");
        assertThat(r.at("/items/0/plantilla/botones").toString()).isEqualTo("[\"Voy\",\"No podré\"]");
        // Un dato con «$» o con llaves sale tal cual.
        assertThat(r.at("/items/1/plantilla/texto").asString())
                .isEqualTo("Hola Juan $1, te recordamos que la masterclass {{4}} comienza en 1 hora.\nLa cita es en Zoom.");
        assertThat(r.at("/items/2").has("plantilla")).isFalse();
        assertThat(r.path("next_cursor").asString()).isEqualTo("c1");
        verify(catalogo, times(1)).textos("recordatorio_evento", "es");
    }

    @Test
    @DisplayName("FR-002: sin el dato, la marca se queda como está")
    void faltaUnDato() {
        assertThat(PlantillasEnElChat.conDatos("Hola {{1}}, {{ nombre }} y {{2}}", json.readTree("{\"1\":\"Rosa\",\"nombre\":\"Ana\"}")))
                .isEqualTo("Hola Rosa, Ana y {{2}}");
    }

    @Test
    @DisplayName("AC-04: cada número con su texto; sin saber el número y con textos distintos, no se adivina")
    void porCuenta() {
        when(catalogo.textos("recordatorio_evento", "es"))
                .thenReturn(List.of(new Texto(null, "Renaser", List.of(), null), new Texto(OTRO, "Paraíso", List.of(), null)));
        JsonNode p = pagina(plantilla("{}"));

        assertThat(chat.agregar(p, PRINCIPAL).at("/items/0/plantilla/texto").asString()).isEqualTo("Renaser");
        assertThat(chat.agregar(p, OTRO).at("/items/0/plantilla/texto").asString()).isEqualTo("Paraíso");
        assertThat(chat.agregar(p, null).at("/items/0").has("plantilla")).isFalse();
        chat.agregar(p, PRINCIPAL);
        verify(numeros, times(1)).esPrincipal(PRINCIPAL);
        // Un número secundario sin texto propio: no se muestra el de otro, y no se le pregunta al bot en cada refresco.
        UUID sinTexto = UUID.randomUUID();
        for (int i = 0; i < 3; i++) assertThat(chat.agregar(p, sinTexto).at("/items/0").has("plantilla")).isFalse();
        verify(numeros, times(1)).esPrincipal(sinTexto);
    }

    @Test
    @DisplayName("AC-03: sin texto guardado, o si falla la lectura, el mensaje queda como lo dio el bot")
    void sinTexto() {
        JsonNode p = pagina(plantilla("{}"));
        when(catalogo.textos("recordatorio_evento", "es")).thenReturn(List.of());
        assertThat(chat.agregar(p, PRINCIPAL)).isEqualTo(p);

        when(catalogo.textos("recordatorio_evento", "es")).thenThrow(new IllegalStateException("base caída"));
        assertThat(chat.agregar(p, PRINCIPAL)).isEqualTo(p);
        assertThat(chat.agregar(null, PRINCIPAL)).isNull();
    }

    @Test
    @DisplayName("Spec 052: las que se pueden mandar traen su texto, con las marcas sin reemplazar")
    void disponiblesConSuTexto() {
        when(catalogo.textos("recordatorio_evento", "es")).thenReturn(List.of(new Texto(null, CUERPO, List.of("Voy"), null)));
        JsonNode r = chat.conTexto(json.readTree("""
                {"items":[{"name":"recordatorio_evento","language":"es","variables":["1"]},{"name":"otra","language":"es","variables":[]}]}"""), PRINCIPAL);
        assertThat(r.at("/items/0/texto").asString()).isEqualTo(CUERPO);
        assertThat(r.at("/items/0/botones/0").asString()).isEqualTo("Voy");
        assertThat(r.at("/items/1").has("texto")).isFalse();
    }
}
