package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * El texto de una versión del flyer, con los límites de FR-002, que son los del flyer de UHGO
 * (specs/003, T012). Lo escriba la IA o una persona, el servidor lo comprueba aquí: el redactor
 * puede equivocarse y el editor a mano puede saltarse su contador.
 *
 * <p>Al construirlo se limpia (sin espacios en los extremos, un solo espacio entre palabras, los
 * opcionales en blanco pasan a {@code null}) y se comprueba <b>todo a la vez</b>: si algo falla,
 * {@link Invalido} trae la lista entera, cada fallo con su campo, para que la consola los marque
 * todos de una vez y no de uno en uno.
 *
 * <p>Cómo se mide (entrevista de T012):
 * <ul>
 *   <li><b>Caracteres, como se ven</b>: una letra con tilde, una ñ o un emoji cuentan uno, igual que
 *   en el contador del editor;</li>
 *   <li><b>palabras, separadas por espacios</b>, como las cuenta la plantilla de UHGO al repartir
 *   las líneas: «auto-liderazgo» es una palabra y «20 años» son dos.</li>
 * </ul>
 *
 * <p>Las mayúsculas no se tocan: la plantilla pone en mayúsculas el antetítulo, las etiquetas y el
 * botón al pintarlos. Y aquí no se mira si el texto lleva fechas, horas o sedes: eso es de
 * {@code RevisionFlyer}.
 */
public record ContenidoFlyer(
        String antetitulo,
        String titular,
        String titularAcento,
        String bajada,
        String pregunta,
        List<String> etiquetas,
        List<String> puntos,
        String accion,
        String pie,
        String notaMargen) {

    public static final int ANTETITULO_MAX = 40;
    public static final int ANTETITULO_PALABRAS_MIN = 2;
    public static final int ANTETITULO_PALABRAS_MAX = 3;
    public static final int TITULAR_MAX = 45;
    public static final int BAJADA_MAX = 100;
    public static final int PREGUNTA_MAX = 70;
    public static final int ETIQUETAS_MAX = 4;
    public static final int PUNTOS_MIN = 1;
    public static final int PUNTOS_MAX = 2;
    public static final int PUNTO_MAX = 46;
    public static final int ACCION_MAX = 30;
    public static final int PIE_MAX = 60;
    public static final int NOTA_PALABRAS_MIN = 3;
    public static final int NOTA_PALABRAS_MAX = 5;

    /** Un carácter tal como se ve: una letra con su tilde, o un emoji aunque esté hecho de varios. */
    private static final Pattern GRAFEMA = Pattern.compile("\\X");
    private static final Pattern ESPACIOS = Pattern.compile("\\s+");

    /** Lo que falla y en qué campo: {@code titular}, {@code puntos[1]}, {@code etiquetas[0]}… */
    public record Falla(String campo, String mensaje) {
    }

    /** 422: el contenido no cumple FR-002. Trae todos los fallos, no solo el primero. */
    public static class Invalido extends DatoNoProcesableException {

        private final List<Falla> fallas;

        public Invalido(List<Falla> fallas) {
            super(fallas.stream().map(Falla::mensaje).reduce((a, b) -> a + " " + b).orElse("Contenido no válido."));
            this.fallas = List.copyOf(fallas);
        }

        public List<Falla> fallas() {
            return fallas;
        }
    }

    public ContenidoFlyer {
        antetitulo = limpio(antetitulo);
        titular = limpio(titular);
        titularAcento = limpio(titularAcento);
        bajada = limpio(bajada);
        pregunta = limpio(pregunta);
        etiquetas = lista(etiquetas);
        puntos = lista(puntos);
        accion = limpio(accion);
        pie = limpio(pie);
        notaMargen = limpio(notaMargen);

        List<Falla> fallas = new ArrayList<>();
        if (obligatorio(fallas, "antetitulo", "El antetítulo", antetitulo)) {
            maximo(fallas, "antetitulo", "El antetítulo", antetitulo, ANTETITULO_MAX);
            palabras(fallas, "antetitulo", "El antetítulo", antetitulo, ANTETITULO_PALABRAS_MIN, ANTETITULO_PALABRAS_MAX);
        }
        if (obligatorio(fallas, "titular", "El titular", titular)) {
            maximo(fallas, "titular", "El titular", titular, TITULAR_MAX);
        }
        if (obligatorio(fallas, "titularAcento", "La segunda parte del titular", titularAcento)) {
            maximo(fallas, "titularAcento", "La segunda parte del titular", titularAcento, TITULAR_MAX);
        }
        if (obligatorio(fallas, "bajada", "La bajada", bajada)) {
            maximo(fallas, "bajada", "La bajada", bajada, BAJADA_MAX);
        }
        if (pregunta != null) {
            maximo(fallas, "pregunta", "La pregunta", pregunta, PREGUNTA_MAX);
        }
        if (etiquetas != null) {
            if (etiquetas.size() > ETIQUETAS_MAX) {
                fallas.add(new Falla("etiquetas", "Las etiquetas son " + ETIQUETAS_MAX + " como mucho (hay "
                        + etiquetas.size() + ")."));
            }
            for (int i = 0; i < etiquetas.size(); i++) {
                if (cuantasPalabras(etiquetas.get(i)) != 1) {
                    fallas.add(new Falla("etiquetas[" + i + "]", "Cada etiqueta es una sola palabra: «"
                            + etiquetas.get(i) + "» tiene " + cuantasPalabras(etiquetas.get(i)) + "."));
                }
            }
        }
        if (puntos == null || puntos.size() < PUNTOS_MIN || puntos.size() > PUNTOS_MAX) {
            fallas.add(new Falla("puntos", "Los puntos son " + PUNTOS_MIN + " o " + PUNTOS_MAX + " (hay "
                    + (puntos == null ? 0 : puntos.size()) + ")."));
        }
        if (puntos != null) {
            for (int i = 0; i < puntos.size(); i++) {
                maximo(fallas, "puntos[" + i + "]", "El punto " + (i + 1), puntos.get(i), PUNTO_MAX);
            }
        }
        if (obligatorio(fallas, "accion", "El botón", accion)) {
            maximo(fallas, "accion", "El botón", accion, ACCION_MAX);
        }
        if (pie != null) {
            maximo(fallas, "pie", "El pie", pie, PIE_MAX);
        }
        if (notaMargen != null) {
            palabras(fallas, "notaMargen", "La nota al margen", notaMargen, NOTA_PALABRAS_MIN, NOTA_PALABRAS_MAX);
        }
        if (!fallas.isEmpty()) {
            throw new Invalido(fallas);
        }
    }

    /** Caracteres tal como se ven (grafemas), no unidades internas: un emoji es uno. */
    public static int caracteres(String texto) {
        return texto == null ? 0 : (int) GRAFEMA.matcher(texto).results().count();
    }

    /** Palabras separadas por espacios, como las cuenta la plantilla de UHGO. */
    public static int cuantasPalabras(String texto) {
        String limpio = limpio(texto);
        return limpio == null ? 0 : ESPACIOS.split(limpio).length;
    }

    private static String limpio(String texto) {
        if (texto == null) {
            return null;
        }
        String unEspacio = ESPACIOS.matcher(texto.strip()).replaceAll(" ");
        return unEspacio.isEmpty() ? null : unEspacio;
    }

    /** Sin elementos en blanco; una lista que se queda vacía pasa a {@code null}. */
    private static List<String> lista(List<String> textos) {
        if (textos == null) {
            return null;
        }
        List<String> limpios = textos.stream().map(ContenidoFlyer::limpio).filter(Objects::nonNull).toList();
        return limpios.isEmpty() ? null : limpios;
    }

    private static boolean obligatorio(List<Falla> fallas, String campo, String nombre, String valor) {
        if (valor == null) {
            fallas.add(new Falla(campo, nombre + " no puede ir vacío."));
            return false;
        }
        return true;
    }

    private static void maximo(List<Falla> fallas, String campo, String nombre, String valor, int max) {
        int n = caracteres(valor);
        if (n > max) {
            fallas.add(new Falla(campo, nombre + " admite hasta " + max + " caracteres (tiene " + n + ")."));
        }
    }

    private static void palabras(List<Falla> fallas, String campo, String nombre, String valor, int min, int max) {
        int n = cuantasPalabras(valor);
        if (n < min || n > max) {
            fallas.add(new Falla(campo, nombre + " lleva de " + min + " a " + max + " palabras (tiene " + n + ")."));
        }
    }
}
