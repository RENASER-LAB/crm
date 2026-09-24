package com.renaser.crm.renaser_crm.agentclient.application;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cómo se compara lo que escribe la persona con lo que el bot sabe reconocer.
 *
 * <p>Minúsculas, sin tildes y sin nada que no sea letra o número: «¡Hola! 👋», «HOLA» y «hola.» son
 * lo mismo. En WhatsApp la gente escribe como habla, con emojis y sin tildes, y el bot no puede
 * depender de que acierten con la ortografía.
 */
public final class TextoBot {

    private static final Pattern MARCAS = Pattern.compile("\\p{M}+");
    private static final Pattern NO_PALABRA = Pattern.compile("[^a-z0-9]+");

    /**
     * Lo que se contesta con el menú. Igualdad exacta, no «contiene»: «hola, ¿dónde es el evento?»
     * es una pregunta y la contesta quien sabe responderla.
     */
    private static final Set<String> SALUDOS = Set.of(
            "hola", "holi", "holis", "ola", "buenas", "buenos dias", "buen dia", "buenas tardes",
            "buenas noches", "hola buenas", "hola buen dia", "hola buenos dias", "hola buenas tardes",
            "hola buenas noches", "menu", "menu principal", "inicio", "opciones", "ayuda");

    private TextoBot() {
    }

    public static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String sinTildes = MARCAS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("");
        return NO_PALABRA.matcher(sinTildes.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }

    /**
     * Saludo o pedido de menú. Tolera letras estiradas («holaaa», «buenaaas») y un saludo seguido de
     * otra fórmula de saludo; una pregunta real («hola, ¿dónde es?») no lo es.
     */
    public static boolean esSaludo(String texto) {
        String normal = normalizar(texto);
        return SALUDOS.contains(normal) || SALUDOS.contains(sinLetrasRepetidas(normal));
    }

    /**
     * «Desactiva», «para ya», «no me escribas»: la persona quiere que el bot se calle. No es la
     * baja —esa es solo con la palabra BAJA, por ley— pero merece una respuesta que le diga cómo.
     * Igualdad exacta: «¿para cuándo es?» no es un pedido de parar.
     */
    public static boolean pideParar(String texto) {
        return PARAR.contains(sinLetrasRepetidas(normalizar(texto)));
    }

    private static final Set<String> PARAR = Set.of(
            "desactiva", "desactivar", "desactivate", "desactivalo", "desactivar bot", "desactiva el bot",
            "apagate", "apaga", "apaga el bot", "stop", "detente", "basta", "para", "para ya", "ya para",
            "no quiero", "no me escribas", "no me escriban", "no molesten", "no molestes",
            "deja de escribir", "dejen de escribir");

    /** «holaaa» → «hola», «buenaas» → «buenas». Solo para comparar contra listas cortas. */
    static String sinLetrasRepetidas(String texto) {
        return texto.replaceAll("(\\p{L})\\1+", "$1");
    }

    /**
     * La frase entera, como palabras completas: «precio» dispara en «¿cuál es el precio?» pero no en
     * «aprecio»; «cómo llego» dispara en «hola, como llego?».
     */
    public static boolean contieneFrase(String texto, String frase) {
        String buscada = normalizar(frase);
        if (buscada.isEmpty()) {
            return false;
        }
        return (" " + normalizar(texto) + " ").contains(" " + buscada + " ");
    }
}
