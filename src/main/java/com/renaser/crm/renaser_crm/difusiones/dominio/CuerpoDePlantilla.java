package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** El texto de una plantilla con sus {@code {{n}}} llenos: lo que ve la persona en WhatsApp y la vista previa de la consola. */
public final class CuerpoDePlantilla {

    private static final Pattern VARIABLE = Pattern.compile("\\{\\{(\\d+)}}");

    private CuerpoDePlantilla() {
    }

    /** Una variable sin valor se deja como está ({@code {{2}}}) para que se note que falta. */
    public static String llenar(String cuerpo, Map<String, String> valores) {
        if (cuerpo == null) {
            return "";
        }
        Matcher m = VARIABLE.matcher(cuerpo);
        StringBuilder salida = new StringBuilder();
        while (m.find()) {
            String valor = valores.get(m.group(1));
            m.appendReplacement(salida, Matcher.quoteReplacement(valor == null ? m.group() : valor));
        }
        m.appendTail(salida);
        return salida.toString();
    }
}
