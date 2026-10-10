package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.PruebaConCampanasEncendidas;

/**
 * Quien llega desde una publicación en redes, de punta a punta: el webhook de Meta entra, el bot
 * saluda, pide nombre y ciudad, manda el enlace del grupo, y los datos quedan en la ficha (nombre
 * en interesados; red y ciudad como etiquetas y nota del contacto). Con el bot de campañas
 * encendido, como en producción.
 */
@TestPropertySource(properties = "renaser.bot.grupo-whatsapp=" + CaptacionRedesIT.ENLACE)
class CaptacionRedesIT extends PruebaConCampanasEncendidas {

    static final String ENLACE = "https://chat.whatsapp.com/AbCdEfGhIjKlMnOp";
    private static final String NATALIA = "+51987650501";
    private static final String SIN_RED = "+51987650502";
    private static final String ASISTENTE = "+51987650503";

    @Test
    @DisplayName("de Instagram al grupo: saludo, nombre, ciudad, enlace y preguntas al grupo; todo queda en la ficha")
    void deInstagramAlGrupo() throws Exception {
        escribe(NATALIA, "Hola, soy Natalia y vengo de Instagram");
        assertThat(ultimoTexto(NATALIA)).contains("desde Instagram").contains("nombre completo");

        escribe(NATALIA, "Natalia Pérez");
        assertThat(ultimoTexto(NATALIA)).startsWith("¡Gracias, Natalia!").contains("ciudad o distrito");

        escribe(NATALIA, "Soy de Arequipa, Perú");
        assertThat(ultimoTexto(NATALIA)).startsWith("¡Listo, Natalia!").contains(ENLACE);

        escribe(NATALIA, "¿cuánto cuesta?");
        assertThat(ultimoTexto(NATALIA)).contains("grupo de WhatsApp").contains(ENLACE);
        escribe(NATALIA, "gracias");
        assertThat(ultimoTexto(NATALIA)).isEqualTo("¡Con gusto! 🙌 Nos vemos en el grupo.");

        Map<String, Object> interesado = jdbc.sql(
                        "select nombre, origen from crm.interesado where telefono_normalizado = ?")
                .param(NATALIA).query().singleRow();
        assertThat(interesado).containsEntry("nombre", "Natalia Pérez").containsEntry("origen", "REDES");
        assertThat(jdbc.sql("select etiqueta from crm.contacto_etiqueta where telefono_normalizado = ?")
                .param(NATALIA).query(String.class).list()).containsExactlyInAnyOrder("instagram", "arequipa");
        assertThat(jdbc.sql("select texto from crm.contacto_nota where telefono_normalizado = ?")
                .param(NATALIA).query(String.class).list()).containsExactly("Ciudad: Arequipa, Perú");
    }

    @Test
    @DisplayName("sin decir de dónde viene: el bot de siempre; un asistente entra solo con «vengo de …»")
    void fueraDelRecorrido() throws Exception {
        escribe(SIN_RED, "hola");
        assertThat(salientes(SIN_RED)).isNotEmpty();
        assertThat(ultimoTexto(SIN_RED)).doesNotContain("nombre completo");

        Evento evento = crearEvento("redes-" + java.util.UUID.randomUUID().toString().substring(0, 8), 15, 30);
        registrar(evento, crearDiaFuturo(evento).getFecha(), ASISTENTE);
        escribe(ASISTENTE, "tengo facebook");
        assertThat(salientes(ASISTENTE).stream().map(String::valueOf))
                .noneMatch(s -> s.contains("nombre completo"));
        escribe(ASISTENTE, "Muchacho vengo de Instagram");
        assertThat(ultimoTexto(ASISTENTE)).contains("desde Instagram").contains("nombre completo");
    }
}
