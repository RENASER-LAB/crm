package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;

/**
 * Las reglas con las que Meta rechaza una plantilla <b>en el acto</b>, comprobadas antes de mandarla.
 *
 * <p>Meta responde a estos errores con un 400 en inglés y un código; aquí se explican en castellano y
 * sin gastar una llamada. Las reglas salen de la documentación de Graph API y de los rechazos que ya
 * sufrimos ({@code meta/plantillas/README.md}): una variable que abre o cierra el cuerpo, aunque
 * lleve un punto detrás, se rechaza.
 */
public final class ValidadorPlantilla {

    static final int MAX_NOMBRE = 512;
    static final int MAX_CUERPO = 1024;
    static final int MAX_BOTONES = 3;
    static final int MAX_TEXTO_BOTON = 25;
    static final int MAX_EJEMPLO = 200;

    private static final Pattern NOMBRE = Pattern.compile("[a-z0-9]+(_[a-z0-9]+)*");
    private static final Pattern IDIOMA = Pattern.compile("[a-z]{2,3}(_[A-Z]{2})?");
    /** Cualquier llave doble, bien o mal escrita: {@code {{1}}}, {@code {{ nombre }}}, {@code {{}}}. */
    private static final Pattern LLAVES = Pattern.compile("\\{\\{(.*?)}}");
    private static final Pattern NUMERO = Pattern.compile("\\s*(\\d+)\\s*");
    /** Lo que no cuenta como texto entre dos variables o en los bordes: espacios y puntuación. */
    private static final Pattern SIN_PALABRAS = Pattern.compile("[\\s\\p{Punct}¡¿«»“”‘’…·–—]*");

    private ValidadorPlantilla() {
    }

    /**
     * @return la categoría de Meta ({@code UTILITY} o {@code MARKETING})
     * @throws DatoNoProcesableException con el motivo, en palabras de la consola
     */
    public static String validar(String nombre, String categoria, String idioma, String cuerpo,
                                 List<String> ejemplos, List<String> botones) {
        validarNombre(nombre);
        String categoriaMeta = categoriaMeta(categoria);
        if (idioma == null || !IDIOMA.matcher(idioma).matches()) {
            throw new DatoNoProcesableException("El idioma va como código de Meta: «es», «es_PE», «en_US»…");
        }
        int variables = validarCuerpo(cuerpo);
        validarEjemplos(variables, ejemplos);
        validarBotones(botones);
        return categoriaMeta;
    }

    static void validarNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            throw new DatoNoProcesableException("La plantilla necesita un nombre");
        }
        if (nombre.length() > MAX_NOMBRE) {
            throw new DatoNoProcesableException("El nombre admite hasta " + MAX_NOMBRE + " caracteres");
        }
        if (!NOMBRE.matcher(nombre).matches()) {
            throw new DatoNoProcesableException("El nombre va en minúsculas, sin tildes ni espacios, con guion "
                    + "bajo entre palabras (ej. recordatorio_taller)");
        }
    }

    /** UTILIDAD → UTILITY, MARKETING → MARKETING. Autenticación no: tiene un formato fijo aparte. */
    static String categoriaMeta(String categoria) {
        String valor = categoria == null ? "" : categoria.trim().toUpperCase(Locale.ROOT);
        return switch (valor) {
            case "UTILIDAD", "UTILITY" -> "UTILITY";
            case "MARKETING" -> "MARKETING";
            default -> throw new DatoNoProcesableException("La categoría es UTILIDAD (avisos de algo en lo que la "
                    + "persona ya está: su inscripción, su entrada) o MARKETING (promociones)");
        };
    }

    /** @return cuántas variables tiene el cuerpo */
    static int validarCuerpo(String cuerpo) {
        if (cuerpo == null || cuerpo.isBlank()) {
            throw new DatoNoProcesableException("El cuerpo del mensaje no puede ir vacío");
        }
        if (cuerpo.length() > MAX_CUERPO) {
            throw new DatoNoProcesableException("El cuerpo admite hasta " + MAX_CUERPO + " caracteres (tiene "
                    + cuerpo.length() + ")");
        }
        Matcher m = LLAVES.matcher(cuerpo);
        int esperada = 1;
        int finAnterior = -1;
        while (m.find()) {
            Matcher numero = NUMERO.matcher(m.group(1));
            if (!numero.matches()) {
                throw new DatoNoProcesableException("Las variables se escriben con números: {{1}}, {{2}}… («"
                        + m.group() + "» no vale)");
            }
            int n = Integer.parseInt(numero.group(1));
            if (n != esperada) {
                throw new DatoNoProcesableException("Las variables van en orden y sin saltos: {{1}}, {{2}}, {{3}}… "
                        + "(se esperaba {{" + esperada + "}} y aparece {{" + n + "}})");
            }
            // Entre dos variables basta un signo («{{1}}, {{2}}»): Meta rechaza solo las pegadas. En los
            // bordes no: ahí un punto detrás no cuenta como texto.
            if (finAnterior >= 0 && cuerpo.substring(finAnterior, m.start()).isBlank()) {
                throw new DatoNoProcesableException("Dos variables no pueden ir juntas: escribe alguna palabra entre {{"
                        + (n - 1) + "}} y {{" + n + "}}");
            }
            finAnterior = m.end();
            esperada++;
        }
        int variables = esperada - 1;
        if (variables > 0) {
            Matcher primera = LLAVES.matcher(cuerpo);
            primera.find();
            if (sinPalabras(cuerpo.substring(0, primera.start()))) {
                throw new DatoNoProcesableException("El mensaje no puede empezar con una variable: pon alguna palabra "
                        + "antes (ej. «Hola {{1}}»)");
            }
            if (sinPalabras(cuerpo.substring(finAnterior))) {
                throw new DatoNoProcesableException("El mensaje no puede terminar en una variable, ni aunque lleve un "
                        + "punto detrás: añade alguna palabra al final (ej. «… en {{4}}. Te esperamos.»)");
            }
        }
        return variables;
    }

    static void validarEjemplos(int variables, List<String> ejemplos) {
        List<String> lista = ejemplos == null ? List.of() : ejemplos;
        if (lista.size() != variables) {
            throw new DatoNoProcesableException("Meta pide un ejemplo por variable: el cuerpo tiene " + variables
                    + " y llegaron " + lista.size());
        }
        for (int i = 0; i < lista.size(); i++) {
            String ejemplo = lista.get(i);
            if (ejemplo == null || ejemplo.isBlank()) {
                throw new DatoNoProcesableException("Falta el ejemplo de {{" + (i + 1) + "}}");
            }
            if (ejemplo.length() > MAX_EJEMPLO || ejemplo.contains("\n") || ejemplo.contains("\t")) {
                throw new DatoNoProcesableException("El ejemplo de {{" + (i + 1) + "}} va en una línea y con hasta "
                        + MAX_EJEMPLO + " caracteres");
            }
        }
    }

    static void validarBotones(List<String> botones) {
        List<String> lista = botones == null ? List.of() : botones;
        if (lista.size() > MAX_BOTONES) {
            throw new DatoNoProcesableException("Hasta " + MAX_BOTONES + " botones de respuesta rápida");
        }
        for (String boton : lista) {
            if (boton == null || boton.isBlank()) {
                throw new DatoNoProcesableException("Un botón no puede ir sin texto");
            }
            if (boton.strip().length() > MAX_TEXTO_BOTON) {
                throw new DatoNoProcesableException("El texto de un botón admite hasta " + MAX_TEXTO_BOTON
                        + " caracteres («" + boton.strip() + "»)");
            }
        }
        if (lista.stream().map(b -> b.strip().toLowerCase(Locale.ROOT)).distinct().count() < lista.size()) {
            throw new DatoNoProcesableException("Dos botones no pueden decir lo mismo");
        }
    }

    /** El mayor {@code {{n}}} del cuerpo; 0 si no tiene. Para las que llegan de Meta, sin validar. */
    public static int contarVariables(String cuerpo) {
        if (cuerpo == null) {
            return 0;
        }
        int maximo = 0;
        Matcher m = LLAVES.matcher(cuerpo);
        while (m.find()) {
            Matcher numero = NUMERO.matcher(m.group(1));
            if (numero.matches()) {
                maximo = Math.max(maximo, Integer.parseInt(numero.group(1)));
            }
        }
        return maximo;
    }

    private static boolean sinPalabras(String tramo) {
        return SIN_PALABRAS.matcher(tramo).matches();
    }
}
