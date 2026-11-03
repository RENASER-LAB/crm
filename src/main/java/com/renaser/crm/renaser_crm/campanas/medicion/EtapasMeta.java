package com.renaser.crm.renaser_crm.campanas.medicion;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * El nombre de cada etapa en Meta: {@code Etapa_<prefijo>_<Nombre>} (specs/025). Es un contrato con el kit del
 * generador ({@code landing-service/contratos/src/embudo.ts}, {@code claveEtapa} y {@code eventoDeEtapa}): las dos
 * landings, la subida y la del generador, mandan los mismos nombres al Pixel. {@code EtapasMetaContratoTest} y
 * {@code embudo-contrato.test.ts} comparan los mismos ejemplos ({@code contracts/etapas-meta.json}).
 */
public final class EtapasMeta {

    /** Lo mismo que el kit: hasta 7 etapas. */
    public static final int MAX_ETAPAS = 7;
    /** Meta corta los nombres de eventos personalizados en 50 caracteres. */
    public static final int MAX_NOMBRE_EVENTO = 50;
    /** El nombre que ve la gente, como en el kit. */
    public static final int MAX_NOMBRE = 40;
    /** Letras sin tilde, números y {@code _}, de 1 a 24. */
    public static final Pattern PREFIJO = Pattern.compile("[A-Za-z0-9_]{1,24}");

    private static final Pattern MARCAS = Pattern.compile("[\\u0300-\\u036f]");
    private static final Pattern NO_ALFANUMERICO = Pattern.compile("[^A-Za-z0-9]+");
    private static final List<String> SIN_PESO = List.of("que", "de", "del", "la", "las", "el", "los", "y", "e", "o",
            "u", "en", "a", "al", "con", "para", "por", "tu", "tus", "su", "sus", "mi", "mis", "un", "una", "lo");

    private EtapasMeta() {
    }

    /** «Vio los precios» → {@code Vio_Los_Precios}: sin tildes, cada palabra con mayúscula, unidas por {@code _}. */
    public static String clave(String nombre) {
        if (nombre == null) {
            return "";
        }
        String sinTildes = MARCAS.matcher(Normalizer.normalize(nombre, Normalizer.Form.NFD)).replaceAll("");
        String limpio = NO_ALFANUMERICO.matcher(sinTildes).replaceAll(" ").strip();
        List<String> partes = new ArrayList<>();
        for (String p : limpio.split(" ")) {
            if (!p.isEmpty()) {
                partes.add(Character.toUpperCase(p.charAt(0)) + p.substring(1));
            }
        }
        return String.join("_", partes);
    }

    /** {@code Etapa_Sistema_Alto_Vio_Precios}; sin prefijo, {@code Etapa_Vio_Precios}. */
    public static String evento(String prefijo, String nombre) {
        List<String> partes = new ArrayList<>();
        partes.add("Etapa");
        if (prefijo != null && !prefijo.isEmpty()) {
            partes.add(prefijo);
        }
        String c = clave(nombre);
        if (!c.isEmpty()) {
            partes.add(c);
        }
        return String.join("_", partes);
    }

    /**
     * El prefijo que se propone a partir del nombre del evento: la primera y la última palabra con peso
     * («Mujeres que Crean Imperios» → {@code Mujeres_Imperios}, «Crea tu Reino» → {@code Crea_Reino}).
     */
    public static String prefijoPropuesto(String nombreEvento) {
        List<String> palabras = new ArrayList<>();
        for (String p : clave(nombreEvento).split("_")) {
            if (!p.isEmpty() && !SIN_PESO.contains(p.toLowerCase(Locale.ROOT))) {
                palabras.add(p);
            }
        }
        if (palabras.isEmpty()) {
            return "Landing";
        }
        String propuesto = palabras.size() == 1 ? palabras.getFirst()
                : palabras.getFirst() + "_" + palabras.getLast();
        return propuesto.length() > 24 ? propuesto.substring(0, 24).replaceAll("_+$", "") : propuesto;
    }
}
