package com.renaser.crm.renaser_crm.agentclient.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.agentclient.application.CaptacionRedes.Respuesta;

class CaptacionRedesTest {

    static final String ENLACE = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp";
    private final CaptacionRedes captacion = new CaptacionRedes(ENLACE);

    /** Conversación entera: cada respuesta del bot pasa a ser «el último mensaje que le mandamos». */
    private List<Optional<Respuesta>> conversar(CaptacionRedes bot, String... textos) {
        List<Optional<Respuesta>> respuestas = new ArrayList<>();
        String anterior = "";
        for (String texto : textos) {
            Optional<Respuesta> r = bot.atender(texto, anterior, true);
            respuestas.add(r);
            if (r.isPresent() && r.get().texto() != null) {
                anterior = r.get().texto();
            }
        }
        return respuestas;
    }

    private List<Optional<Respuesta>> conversar(String... textos) {
        return conversar(captacion, textos);
    }

    @Test
    @DisplayName("de Instagram al grupo: saludo, nombre, ciudad y enlace, con cada dato")
    void recorridoCompleto() {
        var r = conversar("Hola, soy Natalia y vengo de Instagram", "Natalia Pérez Quispe", "Soy de Arequipa");
        assertThat(r.get(0).orElseThrow().texto()).contains("desde Instagram").contains("nombre completo");
        assertThat(r.get(0).orElseThrow().red()).isEqualTo("instagram");
        assertThat(r.get(1).orElseThrow().texto()).startsWith("¡Gracias, Natalia!");
        assertThat(r.get(1).orElseThrow().nombre()).isEqualTo("Natalia Pérez Quispe");
        assertThat(r.get(2).orElseThrow().texto()).startsWith("¡Listo, Natalia!").contains(ENLACE);
        assertThat(r.get(2).orElseThrow().ciudad()).isEqualTo("Arequipa");
    }

    @Test
    @DisplayName("cada red, con sus formas cortas y errores de tipeo")
    void redes() {
        for (String[] caso : new String[][] {
                {"hola vengo de tiktok", "TikTok"}, {"vengo de Tik Tok", "TikTok"}, {"tictoc", "TikTok"},
                {"te vi en face", "Facebook"}, {"vengo de fb", "Facebook"},
                {"vengo de insta", "Instagram"}, {"vengo de instagran", "Instagram"}}) {
            assertThat(captacion.atender(caso[0], "", true).orElseThrow().texto()).contains("desde " + caso[1]);
        }
        assertThat(captacion.atender("quiero instalar la app", "", true)).isEmpty();
        assertThat(captacion.atender("Hola", "", true)).isEmpty();
    }

    @Test
    @DisplayName("quien ya es asistente entra solo si dice «vengo de …»; nombrar la red en una pregunta no basta")
    void asistente() {
        assertThat(captacion.atender("¿el evento de facebook a qué hora es?", "", false)).isEmpty();
        assertThat(captacion.atender("tengo instagram", "", false)).isEmpty();
        for (String texto : new String[] {"Muchacho vengo de Instagram", "Hola, vine de TikTok",
                "te vi en face", "vengo de la publicación de Instagram", "Hola soy Natalia y vengo desde fb"}) {
            assertThat(captacion.atender(texto, "", false)).as(texto).isPresent();
        }
    }

    @Test
    @DisplayName("un solo nombre se repregunta una vez y luego se acepta; un saludo nunca es nombre")
    void nombres() {
        var r = conversar("vengo de tiktok", "Natalia", "Natalia");
        assertThat(r.get(1).orElseThrow().texto()).isEqualTo(CaptacionRedes.PIDE_NOMBRE_OTRA_VEZ);
        assertThat(r.get(2).orElseThrow().nombre()).isEqualTo("Natalia");
        var saludo = conversar("vengo de tiktok", "hola", "buenas tardes");
        assertThat(saludo.get(2).orElseThrow().alEquipo()).isTrue();
        assertThat(CaptacionRedes.nombre("Buenas, mi nombre es Ana Ruiz", false)).isEqualTo("Ana Ruiz");
        assertThat(CaptacionRedes.nombre("Me llamo Rosa Díaz", false)).isEqualTo("Rosa Díaz");
        assertThat(CaptacionRedes.nombre("María del Carmen Ruiz de la Cruz", false))
                .isEqualTo("María del Carmen Ruiz de la Cruz");
        assertThat(CaptacionRedes.nombre("quiero pedir una pizza", true)).isNull();
        assertThat(CaptacionRedes.nombre("eres un bot tonto", true)).isNull();
        assertThat(CaptacionRedes.nombre("987654321", true)).isNull();
        assertThat(CaptacionRedes.nombre("soy nueva", true)).isNull();
        assertThat(CaptacionRedes.deCortesia("JUAN PEREZ")).isEqualTo("Juan");
        assertThat(CaptacionRedes.deCortesia("maría-josé ruiz")).isEqualTo("María-José");
    }

    @Test
    @DisplayName("ciudades: con prefijo y país sí; frases, números y basura no")
    void ciudades() {
        assertThat(CaptacionRedes.ciudad("vivo en San Juan de Lurigancho")).isEqualTo("San Juan de Lurigancho");
        assertThat(CaptacionRedes.ciudad("Buenos Aires, Argentina")).isEqualTo("Buenos Aires, Argentina");
        assertThat(CaptacionRedes.ciudad("Lima.")).isEqualTo("Lima");
        assertThat(CaptacionRedes.ciudad("estoy en mi casa")).isNull();
        assertThat(CaptacionRedes.ciudad("de aquí nomás")).isNull();
        assertThat(CaptacionRedes.ciudad("Av. Lima 123")).isNull();
        assertThat(CaptacionRedes.ciudad("Lima y Callao")).isNull();
        assertThat(CaptacionRedes.ciudad("no")).isNull();
    }

    @Test
    @DisplayName("nombre y ciudad en un mensaje cierran de una")
    void juntos() {
        var r = conversar("vengo de fb", "Ana Ruiz, Lima");
        assertThat(r.get(1).orElseThrow().texto()).contains(ENLACE);
        assertThat(r.get(1).orElseThrow().nombre()).isEqualTo("Ana Ruiz");
        assertThat(r.get(1).orElseThrow().ciudad()).isEqualTo("Lima");
    }

    @Test
    @DisplayName("preguntas: a mitad del registro van al grupo y se repite el paso; después, el enlace")
    void preguntas() {
        var r = conversar("vengo de instagram", "¿cuánto cuesta?", "Ana Ruiz", "Lima", "y es gratis",
                "Muchas gracias!!", "me recomiendas una película");
        assertThat(r.get(1).orElseThrow().texto()).startsWith("¡Buena pregunta!")
                .endsWith(CaptacionRedes.PIDE_NOMBRE_OTRA_VEZ);
        assertThat(r.get(2).orElseThrow().nombre()).isEqualTo("Ana Ruiz");
        assertThat(r.get(4).orElseThrow().texto()).contains(ENLACE);
        assertThat(r.get(5).orElseThrow().texto()).isEqualTo(CaptacionRedes.DESPEDIDA);
        assertThat(r.get(6)).isEmpty();
    }

    @Test
    @DisplayName("pedir una persona pasa al equipo; quien ya terminó recibe el enlace sin repetir preguntas")
    void personaYOtraVez() {
        assertThat(conversar("vengo de instagram", "quiero hablar con una persona").get(1).orElseThrow().alEquipo())
                .isTrue();
        var r = conversar("vengo de instagram", "Ana Ruiz", "Cusco", "vengo de instagram");
        assertThat(r.get(3).orElseThrow().texto()).contains(ENLACE).doesNotContain("nombre completo");
        assertThat(r.get(3).orElseThrow().red()).isNull();
    }

    @Test
    @DisplayName("si el equipo escribe en medio, el recorrido se suelta")
    void equipoEnMedio() {
        assertThat(captacion.atender("Ana Ruiz", "Hola, soy Carla del equipo", true)).isEmpty();
    }

    @Test
    @DisplayName("sin enlace configurado toma los datos y avisa que el equipo lo comparte")
    void sinEnlace() {
        var r = conversar(new CaptacionRedes(""), "vengo de instagram", "Ana Ruiz", "Cusco");
        assertThat(r.get(2).orElseThrow().texto()).contains("el equipo te comparte").doesNotContain("chat.whatsapp");
        assertThat(r.get(2).orElseThrow().ciudad()).isEqualTo("Cusco");
    }
}
