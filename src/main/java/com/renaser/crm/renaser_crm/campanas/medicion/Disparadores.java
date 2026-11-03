package com.renaser.crm.renaser_crm.campanas.medicion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lo que dispara una etapa en una landing subida (specs/025), en llano y según lo que tiene la página. Son los
 * del kit ({@code embudo.ts}) sin los del cuestionario ({@code paso:<n>}, {@code califico}), que quedan fuera.
 */
public final class Disparadores {

    /** Una opción de «Cuándo cuenta»: {@code disponible=false} con el motivo si la página no la puede cumplir. */
    public record Opcion(String valor, String etiqueta, boolean disponible, String motivo) {
    }

    /** Las etapas de la marca, como en el kit: se proponen las que esta página puede cumplir. */
    public static final List<String[]> DE_LA_MARCA = List.of(
            new String[] {"Entró", "entro"},
            new String[] {"Vio ponentes", "seccion:ponentes"},
            new String[] {"Vio precios", "seccion:planes"},
            new String[] {"Empezó formulario", "formulario"},
            new String[] {"Se registró", "registro"},
            new String[] {"Tocó pagar", "clic:pago"});

    private Disparadores() {
    }

    /** Todas las opciones, en el orden del recorrido: entrar, cuánto baja, las secciones, los botones y el registro. */
    public static List<Opcion> posibles(Deteccion d) {
        List<Opcion> lista = new ArrayList<>();
        lista.add(opcion("entro", d));
        for (String b : List.of("bajo:25", "bajo:50", "bajo:75", "bajo:100")) {
            lista.add(opcion(b, d));
        }
        for (Deteccion.Seccion s : d.secciones()) {
            lista.add(opcion("seccion:" + s.id(), d));
        }
        for (String c : List.of("clic:registro", "clic:whatsapp", "clic:pago")) {
            lista.add(opcion(c, d));
        }
        lista.add(opcion("formulario", d));
        lista.add(opcion("registro", d));
        return lista;
    }

    public static Opcion opcion(String valor, Deteccion d) {
        String falta = falta(valor, d).orElse(null);
        return new Opcion(valor, etiqueta(valor, d), falta == null, falta);
    }

    /** Por qué esta página no puede cumplir el disparador; vacío si lo puede cumplir. */
    public static Optional<String> falta(String valor, Deteccion d) {
        if (valor == null) {
            return Optional.of("Elige cuándo cuenta esta etapa.");
        }
        return switch (valor) {
            case "entro", "bajo:25", "bajo:50", "bajo:75", "bajo:100", "formulario", "registro" -> Optional.empty();
            case "clic:pago" -> d.pago() > 0 ? Optional.empty()
                    : Optional.of("Esta página no tiene enlace de pago: elige otro momento.");
            case "clic:whatsapp" -> d.whatsapp() > 0 ? Optional.empty()
                    : Optional.of("Esta página no tiene enlace de WhatsApp: elige otro momento.");
            case "clic:registro" -> d.registro() > 0 ? Optional.empty()
                    : Optional.of("Esta página no tiene un botón que lleve al formulario: elige otro momento.");
            default -> valor.startsWith("seccion:")
                    ? (d.tieneSeccion(valor.substring(8)) ? Optional.empty()
                            : Optional.of("Esta página no tiene esa sección: elige otro momento."))
                    : Optional.of("Ese momento no se puede medir en una página subida: elige otro.");
        };
    }

    /** «Al bajar a la mitad», «Al ver «Reserva tu lugar»»… */
    public static String etiqueta(String valor, Deteccion d) {
        return switch (valor) {
            case "entro" -> "Al entrar a la página";
            case "bajo:25" -> "Al bajar un cuarto de la página";
            case "bajo:50" -> "Al bajar a la mitad";
            case "bajo:75" -> "Al bajar tres cuartos";
            case "bajo:100" -> "Al llegar al final";
            case "clic:registro" -> "Al tocar un botón que lleva al formulario";
            case "clic:whatsapp" -> "Al tocar WhatsApp";
            case "clic:pago" -> "Al tocar pagar";
            case "formulario" -> "Al empezar a llenar el formulario";
            case "registro" -> "Al inscribirse (lo confirma el CRM)";
            default -> {
                if (valor.startsWith("seccion:")) {
                    String id = valor.substring(8);
                    String titulo = d.secciones().stream().filter(s -> s.id().equals(id)).map(Deteccion.Seccion::titulo)
                            .filter(t -> t != null && !t.isBlank()).findFirst().orElse(null);
                    yield titulo != null ? "Al ver «" + titulo + "»" : "Al ver la sección «" + id + "»";
                }
                yield valor;
            }
        };
    }
}
