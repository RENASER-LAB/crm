package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Captación desde redes: quien escribe por una publicación de Facebook, Instagram o TikTok.
 *
 * <p>El botón de cada publicación abre WhatsApp con un texto como «Hola, soy Natalia y vengo de
 * Instagram». Esa persona todavía no tiene evento: se la saluda, se le piden nombre completo y de
 * dónde es, y se la invita al grupo de WhatsApp.
 *
 * <pre>
 *   «… vengo de Instagram»  -> saludo y pide el nombre completo   (red)
 *   nombre completo         -> pide de dónde es                   (nombre)
 *   ciudad / distrito       -> enlace al grupo                    (ciudad)
 *   pregunta (precio, fecha…) en cualquier paso -> «está en el grupo»
 * </pre>
 *
 * <p>El paso se deduce del último mensaje que le mandamos ({@code HistorialSaliente}): si el
 * equipo escribe en medio, el recorrido se suelta y sigue el menú de siempre. Determinista: no
 * gasta modelo y lo que se le dice a la persona sale siempre igual. Mismos textos y casos que el
 * recorrido del servicio de conversaciones ({@code conversation-service/dominio/captacion.py}).
 */
@Component
public class CaptacionRedes {

    /** Lo que hay que hacer con un mensaje que es de este recorrido. */
    public record Respuesta(String texto, String red, String nombre, String ciudad, boolean alEquipo) {

        static Respuesta soloTexto(String texto) {
            return new Respuesta(texto, null, null, null, false);
        }

        static Respuesta paraElEquipo() {
            return new Respuesta(null, null, null, null, true);
        }
    }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS;

    // Incluye las formas cortas y los errores de tipeo frecuentes («face», «instagran», «tictoc»).
    static final Pattern RED = Pattern.compile(
            "\\b(instagr[ae][mn]|intagram|insta|facebook|face|fb|tik\\s?to[kc]|tic\\s?to[kc])\\b", FLAGS);

    // «vengo de Instagram», «te vi en face»: el texto de la publicación. Con esto entra cualquiera,
    // también quien ya fue a un evento; sin esto, solo quien todavía no es asistente.
    static final Pattern VENGO_DE = Pattern.compile(
            "\\b(?:vengo|vine|llegu[eé]|escribo|te vi|los vi|les vi|lo vi|vi)\\s+(?:de|desde|en|por)\\s+"
                    + "(?:el |la |tu |su )?(?:publicaci[oó]n (?:de |en )?)?"
                    + "(?:instagr[ae][mn]|intagram|insta|facebook|face|fb|tik\\s?to[kc]|tic\\s?to[kc])\\b", FLAGS);

    static final String SALUDO = "¡Hola! 😊 Qué alegría que nos escribas desde %s. Te damos la bienvenida a "
            + "RENASER.\n\nPara registrarte, ¿me compartes tu nombre completo?";
    // Marcas fijas al final de cada pregunta: con ellas se sabe en qué paso va la persona.
    static final String PIDE_NOMBRE = "¿me compartes tu nombre completo?";
    static final String PIDE_NOMBRE_OTRA_VEZ = "¿Me escribes tu nombre y apellido? Por ejemplo: Natalia Pérez.";
    static final String PIDE_CIUDAD = "¿De dónde nos escribes? Cuéntame tu ciudad o distrito.";
    static final String PIDE_CIUDAD_OTRA_VEZ =
            "¿Me dices solo el nombre de tu ciudad o distrito? Por ejemplo: Arequipa.";
    static final String GRUPO = "¡Listo%s! 🙌 Ya tenemos tus datos.\n\n"
            + "Te invito a nuestro grupo de WhatsApp, ahí compartimos los próximos eventos y novedades:\n%s";
    static final String SIN_GRUPO =
            "¡Listo%s! 🙌 Ya tenemos tus datos. En breve el equipo te comparte el enlace del grupo.";
    static final String OTRA_VEZ_GRUPO =
            "¡Hola de nuevo! 😊 Ya tenemos tus datos. Este es el enlace de nuestro grupo de WhatsApp:\n%s";
    /** Lo que dicen todos los mensajes de cierre: quien lo recibió ya completó el recorrido. */
    static final String YA_REGISTRADO = "Ya tenemos tus datos.";
    static final String EN_EL_GRUPO = "¡Buena pregunta! 😊 Esa información la compartimos en nuestro grupo de "
            + "WhatsApp; te paso el enlace en un momento.\n\n";
    static final String RESPUESTA_EN_GRUPO = "😊 Esa información la compartimos en nuestro grupo de WhatsApp:\n%s";
    static final String DESPEDIDA = "¡Con gusto! 🙌 Nos vemos en el grupo.";
    private static final Pattern GRACIAS = Pattern.compile("^¡Gracias, (.+?)! ");

    // Preguntas sobre el evento (precio, fecha, lugar…): la respuesta está en el grupo.
    static final Pattern PREGUNTA = Pattern.compile(
            "[?¿]|\\b(?:cu[aá]nto|costo|precio|cuesta|vale|pago|pagar|gratis|fecha|cu[aá]ndo|hora|horario|"
                    + "d[oó]nde|lugar|ubicaci[oó]n|direcci[oó]n|requisitos|incluye|virtual|presencial|"
                    + "informaci[oó]n|info)\\b", FLAGS);
    private static final Pattern CORTESIA = Pattern.compile(
            "^(?:ok[a-z]*|ya|listo|dale|perfecto|genial|bien|gracias|muchas gracias|mil gracias|de nada|chao|bye|"
                    + "[\\W_]+)[\\s!.,]*(?:gracias)?[\\s!.,\\W]*$", FLAGS);
    // Quien pide a una persona no sigue en el recorrido: pasa al equipo.
    private static final Pattern PIDE_PERSONA = Pattern.compile(
            "\\b(?:persona|humano|asesora?|alguien|operadora?|agente)\\b", FLAGS);

    // Palabras que no forman parte de un nombre ni de un lugar: saludos, respuestas sueltas y las
    // que delatan una frase («quiero pedir una pizza», «eres un bot», «en mi casa»).
    static final Set<String> NO_DATOS = Set.of((
            "hola holaa ola buenas buenos buen dia dias día días tarde tardes noche noches ok okay oki si sí no "
                    + "ya gracias listo bien hi hello saludos info información informacion quiero quisiera queria "
                    + "quería necesito puedo tengo eres es soy estoy un una uno el lo los le les mi mis tu tus que "
                    + "qué como cómo para por favor con sin bot pedir dar hablar nombre ciudad casa aquí aqui acá "
                    + "aca allá nomás nomas nada nose sé se cual cuál ninguno ninguna prefiero gusta nueva nuevo nuevas nuevos").split(" "));
    // «Buenos Aires», «Buenavista»: en un lugar, «buenos» no es un saludo.
    static final Set<String> NO_LUGARES = NO_DATOS.stream()
            .filter(p -> !Set.of("buenos", "buen", "buenas", "dia", "día", "san").contains(p))
            .collect(Collectors.toUnmodifiableSet());
    // Terceros o referencias sin resolver: «mi hermana», «ella»… no son datos de quien escribe.
    private static final Pattern REFERENTE_AMBIGUO = Pattern.compile(
            "\\b(?:ella|él|ellos|ellas|eso|esa|allí|ahí|aquí|hermana|hermano|amigo|amiga)\\b", FLAGS);

    private static final Pattern NOMBRE = Pattern.compile("^[^\\W\\d_]+(?:[ '-][^\\W\\d_]+){0,7}$", FLAGS);
    private static final Pattern ME_LLAMO = Pattern.compile("^(?:me llamo|mi nombre es)\\s+(.+?)[.!]?$", FLAGS);
    private static final Pattern PREFIJO_NOMBRE = Pattern.compile(
            "^(?:(?:hola|holaa|buenas(?: tardes| noches)?|buenos d[ií]as)[,!. ]*)?(?:me llamo|mi nombre es|soy)\\s+",
            FLAGS);
    private static final Pattern CIUDAD = Pattern.compile("^[^\\W\\d_]+(?:[ '\\-,.]+[^\\W\\d_]+){0,7}\\.?$", FLAGS);
    private static final Pattern PREFIJO_CIUDAD = Pattern.compile(
            "^(?:soy de|vivo en|estoy en|(?:te |les )?escribo desde|desde|de)\\s+", FLAGS);

    private final String enlaceGrupo;

    public CaptacionRedes(@Value("${renaser.bot.grupo-whatsapp:}") String enlaceGrupo) {
        this.enlaceGrupo = enlaceGrupo == null ? "" : enlaceGrupo.strip();
    }

    /**
     * @param texto        lo que acaba de escribir la persona
     * @param anterior     el último mensaje que le mandamos (vacío si ninguno)
     * @param puedeEmpezar si basta nombrar la red para abrir el recorrido (quien aún no es asistente);
     *                     si no, hace falta decir «vengo de …» / «te vi en …»
     * @return vacío si el mensaje no es de este recorrido: sigue el menú de siempre
     */
    public Optional<Respuesta> atender(String texto, String anterior, boolean puedeEmpezar) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        texto = texto.strip();
        anterior = anterior == null ? "" : anterior;
        boolean enNombre = anterior.endsWith(PIDE_NOMBRE) || anterior.endsWith(PIDE_NOMBRE_OTRA_VEZ);
        boolean enCiudad = anterior.endsWith(PIDE_CIUDAD) || anterior.endsWith(PIDE_CIUDAD_OTRA_VEZ);

        if ((enNombre || enCiudad) && PIDE_PERSONA.matcher(texto).find()) {
            return Optional.of(Respuesta.paraElEquipo());
        }
        if ((enNombre || enCiudad) && PREGUNTA.matcher(texto).find()) {
            // Pregunta a mitad del registro: se le dice dónde está la respuesta y se repite el paso.
            return Optional.of(Respuesta.soloTexto(EN_EL_GRUPO + (enNombre ? PIDE_NOMBRE_OTRA_VEZ : PIDE_CIUDAD)));
        }

        if (enNombre) {
            Optional<Respuesta> juntos = nombreYCiudad(texto);
            if (juntos.isPresent()) {
                return juntos;
            }
            // A la segunda se acepta un solo nombre: mejor eso que preguntar en bucle.
            boolean segunda = anterior.endsWith(PIDE_NOMBRE_OTRA_VEZ);
            String nombre = nombre(texto, segunda);
            if (nombre == null) {
                return Optional.of(segunda ? Respuesta.paraElEquipo() : Respuesta.soloTexto(PIDE_NOMBRE_OTRA_VEZ));
            }
            return Optional.of(new Respuesta("¡Gracias, " + deCortesia(nombre) + "! " + PIDE_CIUDAD,
                    null, nombre, null, false));
        }

        if (enCiudad) {
            String ciudad = ciudad(texto);
            if (ciudad == null) {
                return Optional.of(anterior.endsWith(PIDE_CIUDAD_OTRA_VEZ) ? Respuesta.paraElEquipo()
                        : Respuesta.soloTexto(PIDE_CIUDAD_OTRA_VEZ));
            }
            Matcher gracias = GRACIAS.matcher(anterior);
            return Optional.of(cierre(gracias.find() ? gracias.group(1) : "", null, ciudad));
        }

        boolean terminado = anterior.contains(YA_REGISTRADO) || anterior.equals(DESPEDIDA)
                || anterior.startsWith(RESPUESTA_EN_GRUPO.substring(0, 20));
        Matcher red = RED.matcher(texto);
        if (terminado && !enlaceGrupo.isEmpty() && !red.find()) {
            // Ya tiene el enlace: preguntas al grupo, un «gracias» se despide; lo demás, menú de siempre.
            if (PREGUNTA.matcher(texto).find()) {
                return Optional.of(Respuesta.soloTexto(RESPUESTA_EN_GRUPO.formatted(enlaceGrupo)));
            }
            return CORTESIA.matcher(texto).matches() ? Optional.of(Respuesta.soloTexto(DESPEDIDA)) : Optional.empty();
        }
        red.reset();
        if (!red.find()) {
            return Optional.empty();
        }
        if (terminado) {
            // Ya completó el recorrido: no se le vuelven a pedir los datos.
            return enlaceGrupo.isEmpty() ? Optional.empty()
                    : Optional.of(Respuesta.soloTexto(OTRA_VEZ_GRUPO.formatted(enlaceGrupo)));
        }
        if (!puedeEmpezar && !VENGO_DE.matcher(texto).find()) {
            return Optional.empty();
        }
        String laRed = nombreRed(red.group(1));
        return Optional.of(new Respuesta(SALUDO.formatted(laRed), laRed.toLowerCase(Locale.ROOT), null, null, false));
    }

    /** «Ana Ruiz, Lima» en un mensaje: los dos datos de una vez. */
    private Optional<Respuesta> nombreYCiudad(String texto) {
        int coma = texto.indexOf(',');
        if (coma < 0) {
            return Optional.empty();
        }
        String nombre = nombre(texto.substring(0, coma), false);
        String ciudad = ciudad(texto.substring(coma + 1));
        return nombre != null && ciudad != null ? Optional.of(cierre(deCortesia(nombre), nombre, ciudad))
                : Optional.empty();
    }

    private Respuesta cierre(String trato, String nombre, String ciudad) {
        String coma = trato.isEmpty() ? "" : ", " + trato;
        if (enlaceGrupo.isEmpty()) {
            // Sin enlace configurado no se inventa uno: el equipo lo manda a mano.
            return new Respuesta(SIN_GRUPO.formatted(coma), null, nombre, ciudad, false);
        }
        return new Respuesta(GRUPO.formatted(coma, enlaceGrupo), null, nombre, ciudad, false);
    }

    static String nombreRed(String red) {
        String r = red.toLowerCase(Locale.ROOT);
        if (r.startsWith("insta") || r.startsWith("intagram")) {
            return "Instagram";
        }
        if (r.startsWith("face") || r.startsWith("fb")) {
            return "Facebook";
        }
        return "TikTok";
    }

    static String nombre(String texto, boolean permitirUno) {
        texto = texto.strip();
        Matcher m = ME_LLAMO.matcher(texto);
        String valor = recortar(m.matches() ? m.group(1) : PREFIJO_NOMBRE.matcher(texto).replaceFirst(""));
        if (!valor.isEmpty() && valor.length() <= 80 && NOMBRE.matcher(valor).matches()
                && (permitirUno || valor.split(" ").length >= 2)
                && !(" " + valor.toLowerCase(Locale.ROOT) + " ").contains(" y ")
                && !REFERENTE_AMBIGUO.matcher(valor).find()
                && sinPalabrasVacias(valor, NO_DATOS)) {
            return valor;
        }
        return null;
    }

    static String ciudad(String texto) {
        String valor = recortar(PREFIJO_CIUDAD.matcher(texto.strip()).replaceFirst(""));
        if (!valor.isEmpty() && valor.length() <= 80 && CIUDAD.matcher(valor).matches()
                && !(" " + valor.toLowerCase(Locale.ROOT) + " ").contains(" y ")
                && sinPalabrasVacias(valor, NO_LUGARES)) {
            return valor;
        }
        return null;
    }

    /** Para dirigirse a la persona: «JUAN» o «ana» se escriben «Juan» y «Ana». */
    static String deCortesia(String nombre) {
        String primero = nombre.split(" ")[0];
        StringBuilder sb = new StringBuilder();
        boolean inicio = true;
        for (char c : primero.toCharArray()) {
            sb.append(inicio ? Character.toUpperCase(c) : Character.toLowerCase(c));
            inicio = c == '-' || c == '\'';
        }
        return sb.toString();
    }

    private static boolean sinPalabrasVacias(String valor, Set<String> vacias) {
        return Arrays.stream(valor.toLowerCase(Locale.ROOT).split("\\s+"))
                .map(p -> p.replaceAll("^[,.'\\-]+|[,.'\\-]+$", ""))
                .noneMatch(vacias::contains);
    }

    private static String recortar(String valor) {
        return valor.replaceAll("^[\\s.!]+|[\\s.!]+$", "");
    }
}
