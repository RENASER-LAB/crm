package com.renaser.crm.renaser_crm.agentclient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.campanas.PruebaConCampanasEncendidas;

/**
 * Los 70 escenarios del recorrido de redes por el webhook, contra el bot real (solo el canal es
 * fake). Escribe la transcripción en target/escenarios-captacion.txt para revisarla a mano.
 */
@TestPropertySource(properties = "renaser.bot.grupo-whatsapp=" + CaptacionRedesIT.ENLACE)
class CaptacionRedesEscenariosIT extends PruebaConCampanasEncendidas {

    record Escenario(String titulo, List<String> pasos) {
    }

    static final List<Escenario> ESCENARIOS = List.of(
            new Escenario("Feliz Instagram", List.of("Hola, soy Natalia y vengo de Instagram", "Natalia Pérez Quispe", "Soy de Arequipa")),
            new Escenario("Feliz Facebook fb y me llamo", List.of("hola vengo de fb", "Me llamo Rosa Díaz", "vivo en San Juan de Lurigancho")),
            new Escenario("Feliz TikTok tik tok", List.of("Holaa vengo de tik tok", "Carlos Mamani", "Puno")),
            new Escenario("No dice la red: solo Hola", List.of("Hola")),
            new Escenario("No dice la red: pide info", List.of("Hola, quiero información")),
            new Escenario("No dice la red: pregunta FAQ", List.of("¿Cuál es el horario?")),
            new Escenario("No dice la red y luego insiste", List.of("Hola", "hola??", "vengo de instagram")),
            new Escenario("Nombre de una palabra dos veces", List.of("vengo de instagram", "Natalia", "Natalia", "Lima")),
            new Escenario("Responde hola cuando se pide nombre", List.of("vengo de instagram", "hola", "hola", "Lima")),
            new Escenario("Pregunta en vez de dar nombre", List.of("vengo de tiktok", "¿cuánto cuesta?", "¿cuánto cuesta el evento?")),
            new Escenario("Nombre y ciudad juntos sin coma", List.of("vengo de facebook", "Natalia Pérez de Lima", "Lima")),
            new Escenario("Ciudad con dirección/números", List.of("vengo de instagram", "Ana Ruiz", "Av. Lima 123", "Lima")),
            new Escenario("Ciudad X y Y", List.of("vengo de instagram", "Ana Ruiz", "Lima y Callao", "Callao")),
            new Escenario("Red y luego hola seguidos", List.of("vengo de instagram", "hola")),
            new Escenario("Red dentro de una pregunta", List.of("lo vi en facebook, ¿cuál es el horario?")),
            new Escenario("Escribe gracias tras el grupo", List.of("vengo de instagram", "Ana Ruiz", "Cusco", "gracias")),
            new Escenario("Vuelve a decir vengo de instagram al final", List.of("vengo de instagram", "Ana Ruiz", "Cusco", "vengo de instagram")),
            new Escenario("Habla por un tercero", List.of("vengo de instagram, escribo por mi hermana", "María López", "Tacna")),
            new Escenario("Pide BAJA a mitad", List.of("vengo de instagram", "BAJA", "Ana Ruiz")),
            new Escenario("Emoji como respuesta", List.of("vengo de instagram", "👍")),
            new Escenario("IG mayúsculas", List.of("HOLA VENGO DE INSTAGRAM", "JUAN PEREZ", "LIMA")),
            new Escenario("IG con emojis", List.of("Hola 👋 vengo de Instagram 😍", "Lucía Torres", "Trujillo")),
            new Escenario("Facebook con 'Face'", List.of("hola te vi en face", "Pedro")),
            new Escenario("Typo 'instagran'", List.of("hola vengo de instagran")),
            new Escenario("Typo 'tiktok' pegado con punto", List.of("vengo de tiktok.", "Rosa Flores", "Ica")),
            new Escenario("Solo la palabra 'Instagram'", List.of("Instagram", "Ana Ruiz", "Lima")),
            new Escenario("'Me salió en TikTok'", List.of("Me salió en TikTok un video", "Ana Ruiz", "Lima")),
            new Escenario("Red en el segundo mensaje", List.of("Hola", "vengo de instagram")),
            new Escenario("Pregunta precio al pedir nombre", List.of("vengo de instagram", "cuanto cuesta", "Ana Ruiz", "Lima")),
            new Escenario("Pregunta fecha al pedir ciudad", List.of("vengo de tiktok", "Ana Ruiz", "¿cuándo es el evento?", "Lima")),
            new Escenario("Pregunta dónde es al pedir ciudad", List.of("vengo de tiktok", "Ana Ruiz", "donde es?", "Callao")),
            new Escenario("Ciudad con pregunta pegada", List.of("vengo de instagram", "Ana Ruiz", "Lima, ¿cuánto cuesta?", "Lima")),
            new Escenario("Pregunta tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "¿cuánto cuesta?")),
            new Escenario("Pregunta sin signos tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "y es gratis")),
            new Escenario("'ok' tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "ok")),
            new Escenario("'👍' tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "👍")),
            new Escenario("'Muchas gracias!!' tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "Muchas gracias!!")),
            new Escenario("Fuera de contexto tras el enlace", List.of("vengo de instagram", "Ana Ruiz", "Lima", "me puedes recomendar una película")),
            new Escenario("Insulto al pedir nombre", List.of("vengo de instagram", "eres un bot tonto", "no")),
            new Escenario("Fuera de contexto al pedir nombre", List.of("vengo de instagram", "quiero pedir una pizza", "ya")),
            new Escenario("Pregunta '¿eres un bot?'", List.of("vengo de instagram", "¿eres un bot?", "Ana Ruiz", "Lima")),
            new Escenario("Pide hablar con persona", List.of("vengo de instagram", "quiero hablar con una persona", "por favor")),
            new Escenario("Niega dar el nombre", List.of("vengo de instagram", "no quiero dar mi nombre", "no")),
            new Escenario("Número de teléfono como nombre", List.of("vengo de instagram", "987654321", "999888777")),
            new Escenario("DNI como nombre", List.of("vengo de instagram", "mi dni es 45678912", "Ana Ruiz", "Lima")),
            new Escenario("Nombre en minúsculas", List.of("vengo de fb", "ana ruiz", "lima")),
            new Escenario("Nombre con tilde y ñ", List.of("vengo de fb", "José Muñoz Ñique", "Chiclayo")),
            new Escenario("Nombre compuesto con guion", List.of("vengo de fb", "María-José Ruiz", "Piura")),
            new Escenario("Nombre largo 6 palabras", List.of("vengo de fb", "María del Carmen Ruiz de la Cruz", "Lima")),
            new Escenario("'Hola soy Ana Ruiz'", List.of("vengo de fb", "Hola soy Ana Ruiz", "Lima")),
            new Escenario("'Buenas, mi nombre es Ana Ruiz'", List.of("vengo de fb", "Buenas, mi nombre es Ana Ruiz", "Lima")),
            new Escenario("Nombre con punto final", List.of("vengo de fb", "Ana Ruiz.", "Lima.")),
            new Escenario("Ciudad 'Lima, Perú'", List.of("vengo de fb", "Ana Ruiz", "Lima, Perú")),
            new Escenario("Ciudad 'Soy de SJL'", List.of("vengo de fb", "Ana Ruiz", "Soy de SJL")),
            new Escenario("Ciudad otro país", List.of("vengo de fb", "Ana Ruiz", "Buenos Aires, Argentina")),
            new Escenario("Ciudad 'de aquí'", List.of("vengo de fb", "Ana Ruiz", "de aquí nomás", "Lima")),
            new Escenario("Ciudad 'en mi casa'", List.of("vengo de fb", "Ana Ruiz", "estoy en mi casa")),
            new Escenario("Ciudad emoji", List.of("vengo de fb", "Ana Ruiz", "📍", "Lima")),
            new Escenario("Ciudad muy larga", List.of("vengo de fb", "Ana Ruiz", "Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima Lima ")),
            new Escenario("Nombre y ciudad en un mensaje con coma", List.of("vengo de fb", "Ana Ruiz, Lima", "Lima")),
            new Escenario("Responde 'sí' al saludo", List.of("vengo de instagram", "sí", "Ana Ruiz", "Lima")),
            new Escenario("Saludo 'buenos días' al pedir nombre", List.of("vengo de instagram", "buenos días", "Ana")),
            new Escenario("Escribe 'menu'", List.of("menu")),
            new Escenario("Escribe 'quiero inscribirme' (sin red)", List.of("quiero inscribirme")),
            new Escenario("Red + quiero inscribirme", List.of("vengo de instagram quiero inscribirme")),
            new Escenario("Escribe 'baja' en minúscula al pedir ciudad", List.of("vengo de instagram", "Ana Ruiz", "baja")),
            new Escenario("Escribe en inglés", List.of("hi I come from instagram", "Ana Ruiz", "Lima")),
            new Escenario("Mensaje vacío de espacios", List.of("vengo de instagram", "Ana Ruiz")),
            new Escenario("Muchos mensajes de golpe", List.of("vengo de instagram", "hola", "soy nueva", "cuanto cuesta?")),
            new Escenario("Nombre y ciudad de golpe tras saludo", List.of("vengo de instagram", "Ana Ruiz", "Lima")));

    @Test
    @DisplayName("70 escenarios del recorrido de redes por el webhook")
    void escenarios() throws Exception {
        List<String> t = new ArrayList<>();
        int i = 0;
        for (Escenario e : ESCENARIOS) {
            i++;
            String tel = "+519876%05d".formatted(10000 + i);
            t.add("");
            t.add("### " + i + ". " + e.titulo());
            for (String paso : e.pasos()) {
                int antes = salientes(tel).size();
                escribe(tel, paso);
                t.add("👤 " + paso);
                List<Map<String, Object>> s = salientes(tel);
                t.add(s.size() == antes ? "🤖 (no responde)"
                        : "🤖 [" + s.getLast().get("estado") + "] "
                                + String.valueOf(s.getLast().get("texto")).replace("\n", " ⏎ "));
            }
            List<String> datos = new ArrayList<>();
            jdbc.sql("select nombre, origen from crm.interesado where telefono_normalizado = ?").param(tel)
                    .query().listOfRows().forEach(r -> datos.add("interesado(origen=" + r.get("origen")
                            + ", nombre=" + r.get("nombre") + ")"));
            jdbc.sql("select etiqueta from crm.contacto_etiqueta where telefono_normalizado = ? order by creado_en")
                    .param(tel).query(String.class).list().forEach(x -> datos.add("etiqueta=" + x));
            jdbc.sql("select texto from crm.contacto_nota where telefono_normalizado = ? order by creado_en")
                    .param(tel).query(String.class).list().forEach(x -> datos.add("nota=" + x));
            t.add("📋 " + String.join(", ", datos));
        }
        Files.write(Path.of("target", "escenarios-captacion.txt"), t);
    }
}
