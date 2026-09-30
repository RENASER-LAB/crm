package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/**
 * Encuentra en el formulario de diseño cuál es el nombre, el teléfono, el correo, la sesión y el
 * botón de envío, como lo haría una persona leyéndolo: por el tipo del campo, su {@code autocomplete},
 * su {@code name}/{@code id}, el {@code placeholder} y la etiqueta que lo acompaña.
 *
 * <p>Antes {@code registro.js} buscaba {@code #fullname}, {@code #email}, {@code #phone} y
 * {@code #session} a ciegas: una landing con otros ids (la de Alto Rendimiento usa
 * {@code rwNombre}/{@code rwTel}) no registraba a nadie. Ahora diseño entrega su HTML tal cual.
 *
 * <p>Cada dato necesita una señal clara (puntuación mínima). Mejor dejarlo sin detectar, y que la
 * revisión lo bloquee, que adivinar mal y registrar el correo como teléfono.
 */
final class DetectorCampos {

    private static final Pattern TELEFONO = patron("whats|wsp|wpp|tel[eé]fono|\\btel\\b|celular|m[oó]vil|phone|\\bcel\\b|n[uú]mero");
    private static final Pattern CORREO = patron("correo|e-?mail|\\bmail\\b");
    private static final Pattern APELLIDO = patron("apellido|last.?name|surname|family");
    private static final Pattern NOMBRE = patron("nombre|\\bname\\b|full.?name|fullname");
    private static final Pattern SESION = patron("sesi[oó]n|session|fecha|\\bd[ií]a\\b|horario|turno|funci[oó]n");
    /** Un texto que parece una fecha u hora: así se reconoce un selector de sesiones sin nombre. */
    private static final Pattern PARECE_FECHA = patron(
            "lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo"
                    + "|\\b\\d{1,2}\\s*(de\\s+)?(ene|feb|mar|abr|may|jun|jul|ago|sep|set|oct|nov|dic)"
                    + "|\\b\\d{1,2}[:.]\\d{2}|\\d\\s*(a\\.?\\s*m|p\\.?\\s*m)\\b");
    private static final Pattern ENVIO = patron(
            "enviar|env[ií]a|confirm|registr|reserv|postul|quiero|inscrib|asist|separa|unirme|acceder|obtener|apart|solicit");
    private static final Pattern PLACEHOLDER_OPCION = patron("^(selecciona|elige|escoge|--)");

    private static final Set<String> NO_SON_CAMPOS =
            Set.of("hidden", "submit", "button", "reset", "image", "checkbox", "file", "password", "radio", "range", "color");
    private static final int MINIMO = 4;

    private DetectorCampos() {
    }

    static FormularioDetectado detectar(Document doc) {
        Elements formularios = doc.select("form");
        if (formularios.isEmpty()) {
            return FormularioDetectado.VACIO;
        }
        // El formulario de registro es el que tiene teléfono; si hay varios, el más completo.
        return formularios.stream()
                .map(f -> detectarEn(doc, f))
                .max(Comparator.comparingInt(DetectorCampos::completitud))
                .orElse(FormularioDetectado.VACIO);
    }

    private static int completitud(FormularioDetectado f) {
        return (f.telefono() != null ? 8 : 0) + (f.nombre() != null ? 4 : 0) + (f.sesion() != null ? 2 : 0)
                + (f.correo() != null ? 1 : 0);
    }

    private static FormularioDetectado detectarEn(Document doc, Element form) {
        List<Element> campos = form.select("input, select").stream()
                .filter(e -> e.nameIs("select") || !NO_SON_CAMPOS.contains(tipo(e)))
                .toList();
        List<Element> textos = campos.stream().filter(e -> !e.nameIs("select")).toList();

        List<Element> usados = new ArrayList<>();
        Element telefono = mejor(textos, usados, e -> puntosTelefono(doc, e));
        Element correo = mejor(textos, usados, e -> puntosCorreo(doc, e));
        // El nombre antes que el apellido: «Nombres y apellidos» es un solo campo, el nombre completo.
        Element nombre = mejor(textos, usados, e -> puntosNombre(doc, e));
        Element apellido = mejor(textos, usados, e -> puntosApellido(doc, e));

        FormularioDetectado.Sesion sesion = null;
        List<String> opciones = List.of();
        Optional<Element> select = campos.stream().filter(e -> e.nameIs("select"))
                .filter(s -> puntosSesion(doc, s, opcionesDe(s)) >= MINIMO)
                .max(Comparator.comparingInt(s -> puntosSesion(doc, s, opcionesDe(s))));
        if (select.isPresent()) {
            sesion = new FormularioDetectado.Sesion("SELECT", select.get().cssSelector());
            opciones = opcionesDe(select.get());
        } else {
            Map.Entry<String, List<Element>> radios = gruposDeRadios(form).entrySet().stream()
                    .filter(g -> puntosRadios(doc, g.getKey(), g.getValue()) >= MINIMO)
                    .max(Comparator.comparingInt(g -> puntosRadios(doc, g.getKey(), g.getValue())))
                    .orElse(null);
            if (radios != null) {
                sesion = new FormularioDetectado.Sesion("RADIO",
                        form.cssSelector() + " input[type=radio][name=\"" + radios.getKey().replace("\"", "\\\"") + "\"]");
                opciones = radios.getValue().stream().map(r -> etiqueta(doc, r)).filter(t -> !t.isBlank()).toList();
            }
        }

        return new FormularioDetectado(form.cssSelector(), selector(nombre), selector(apellido), selector(correo),
                selector(telefono), sesion, selector(envio(form)), opciones);
    }

    // ------------------------------------------------------------------ puntuación

    private interface Puntos {
        int de(Element e);
    }

    /** El de más puntos, si llega al mínimo. Un campo no puede ser dos datos a la vez. */
    private static Element mejor(List<Element> candidatos, List<Element> usados, Puntos puntos) {
        Element elegido = null;
        int maximo = MINIMO - 1;
        for (Element e : candidatos) {
            int p = usados.contains(e) ? 0 : puntos.de(e);
            if (p > maximo) {
                maximo = p;
                elegido = e;
            }
        }
        if (elegido != null) {
            usados.add(elegido);
        }
        return elegido;
    }

    private static int puntosTelefono(Document doc, Element e) {
        int p = 0;
        if ("tel".equals(tipo(e))) p += 6;
        if (e.attr("autocomplete").toLowerCase(Locale.ROOT).startsWith("tel")) p += 6;
        if ("tel".equalsIgnoreCase(e.attr("inputmode"))) p += 2;
        if (TELEFONO.matcher(descripcion(doc, e)).find()) p += 4;
        return p;
    }

    private static int puntosCorreo(Document doc, Element e) {
        int p = 0;
        if ("email".equals(tipo(e))) p += 6;
        if (e.attr("autocomplete").toLowerCase(Locale.ROOT).startsWith("email")) p += 6;
        if (CORREO.matcher(descripcion(doc, e)).find()) p += 4;
        return p;
    }

    /** Solo el campo que es apellido y nada más: «Nombres y apellidos» es el nombre completo. */
    private static int puntosApellido(Document doc, Element e) {
        String texto = descripcion(doc, e);
        int p = 0;
        if (e.attr("autocomplete").equalsIgnoreCase("family-name")) p += 6;
        if (APELLIDO.matcher(texto).find() && !NOMBRE.matcher(texto).find()) p += 4;
        return p;
    }

    private static int puntosNombre(Document doc, Element e) {
        String auto = e.attr("autocomplete").toLowerCase(Locale.ROOT);
        int p = 0;
        if (auto.equals("name") || auto.equals("given-name")) p += 6;
        if (NOMBRE.matcher(descripcion(doc, e)).find()) p += 4;
        return p;
    }

    private static int puntosSesion(Document doc, Element select, List<String> opciones) {
        int p = 0;
        if (SESION.matcher(descripcion(doc, select)).find()) p += 4;
        if (opciones.stream().anyMatch(o -> PARECE_FECHA.matcher(o).find())) p += 4;
        return p;
    }

    private static int puntosRadios(Document doc, String nombre, List<Element> radios) {
        int p = 0;
        if (SESION.matcher(nombre).find()) p += 4;
        if (radios.stream().anyMatch(r -> PARECE_FECHA.matcher(etiqueta(doc, r)).find())) p += 4;
        return p;
    }

    /**
     * El botón que envía. Con varios, gana el que dice «confirmar», «registrarme», «quiero mi
     * lugar»…; a igualdad, el último, que en un formulario por pasos es el del final.
     */
    private static Element envio(Element form) {
        Elements botones = form.select("button, input[type=submit]");
        Element elegido = null;
        int maximo = 0;
        for (Element b : botones) {
            String tipo = b.nameIs("button") ? (b.hasAttr("type") ? tipo(b) : "submit") : "submit";
            if (!"submit".equals(tipo) && !ENVIO.matcher(b.text()).find()) {
                continue;
            }
            int p = ("submit".equals(tipo) ? 3 : 0)
                    + (ENVIO.matcher(b.nameIs("input") ? b.attr("value") : b.text()).find() ? 4 : 0);
            if (p >= maximo) {
                maximo = p;
                elegido = b;
            }
        }
        return elegido;
    }

    // ------------------------------------------------------------------ lectura

    static List<String> opcionesDe(Element select) {
        return select.select("option").stream()
                .filter(o -> !(o.hasAttr("disabled") && o.attr("value").isBlank()))
                .map(o -> o.text().strip())
                .filter(t -> !t.isEmpty() && !PLACEHOLDER_OPCION.matcher(t).find())
                .toList();
    }

    private static Map<String, List<Element>> gruposDeRadios(Element form) {
        Map<String, List<Element>> grupos = new LinkedHashMap<>();
        for (Element r : form.select("input[type=radio][name]")) {
            grupos.computeIfAbsent(r.attr("name"), k -> new ArrayList<>()).add(r);
        }
        return grupos;
    }

    /** Todo lo que dice qué es un campo, en minúsculas: atributos y la etiqueta que se lee. */
    private static String descripcion(Document doc, Element e) {
        return String.join(" ", e.id(), e.attr("name"), e.attr("placeholder"), e.attr("aria-label"),
                e.attr("autocomplete"), etiqueta(doc, e)).toLowerCase(Locale.ROOT);
    }

    /**
     * La etiqueta: {@code <label for>}, la {@code <label>} que lo envuelve, o la primera
     * {@code <label>} de su contenedor (el patrón «.field > label + input»).
     */
    static String etiqueta(Document doc, Element e) {
        if (!e.id().isEmpty()) {
            for (Element l : doc.select("label[for]")) {
                if (l.attr("for").equals(e.id())) {
                    return l.text();
                }
            }
        }
        for (Element p = e.parent(); p != null; p = p.parent()) {
            if (p.nameIs("label")) {
                return p.text();
            }
        }
        Element padre = e.parent();
        if (padre != null) {
            Element l = padre.selectFirst("> label");
            if (l != null) {
                return l.text();
            }
        }
        return "";
    }

    private static String tipo(Element e) {
        return e.attr("type").toLowerCase(Locale.ROOT);
    }

    private static String selector(Element e) {
        return e == null ? null : e.cssSelector();
    }

    private static Pattern patron(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
