package com.renaser.crm.renaser_crm.recorridos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Las reglas de los flujos simples del recorrido (spec 039, R4, FR-18 a FR-22). Es el bloque opcional {@code flujos} de
 * la definición: sin él no se revisa nada y el recorrido se comporta como siempre.
 *
 * <p>{@link #forma} solo exige que el bloque tenga la forma esperada (se llama al guardar el borrador); {@link #completo}
 * dice todo lo que impide publicar, en palabras llanas y con el lugar exacto en {@code campo}:
 * {@code flujos.<id>}, {@code flujos.<id>.disparador} o {@code flujos.<id>.pasos.<n>} (n desde 0; dentro de una rama,
 * {@code flujos.<id>.pasos.<n>.si.<m>}). Un flujo tiene hasta 10 pasos contando esperas y los de sus dos ramas.
 */
final class ValidadorFlujos {

    static final int MAX_FLUJOS = 5;
    static final int MAX_PASOS = 10;
    static final int ESPERA_MIN = 15;
    static final int ESPERA_MAX = 10080;
    static final int MAX_MINUTOS_TOTALES = 14 * 24 * 60;
    static final int MAX_VARIANTES = 3;
    static final int MAX_LETRAS = 1024;

    private static final Pattern ID = Pattern.compile("^[a-z0-9_]{1,32}$");
    private static final Pattern PLANTILLA = Pattern.compile("^[a-z0-9_]{1,512}$");
    private static final Set<String> DISPARADORES = Set.of("FRASE_ENTRADA", "INSCRIPCION_CONFIRMADA", "PAGO_CONFIRMADO");
    private static final Set<String> ACCIONES = Set.of("ENVIAR_TEXTO", "ENVIAR_PLANTILLA", "ENVIAR_PASO",
            "ENVIAR_BIENVENIDA", "MARCAR_ETAPA");

    private ValidadorFlujos() {
    }

    // ------------------------------------------------------------------ forma

    /** Lo mínimo para poder guardar: es una lista de objetos conocidos. Lo demás se dice al publicar. */
    static void forma(JsonNode flujos, List<Falta> f) {
        if (flujos == null || flujos.isNull()) return;
        if (!flujos.isArray()) {
            f.add(new Falta(null, "flujos", "Los flujos no tienen la forma esperada."));
            return;
        }
        if (flujos.size() > MAX_FLUJOS) {
            f.add(new Falta(null, "flujos", "Son demasiados flujos: el máximo es " + MAX_FLUJOS + "."));
        }
        int i = 0;
        for (JsonNode fl : flujos) {
            String campo = "flujos." + (fl.isObject() && fl.path("id").isString() ? fl.get("id").asString() : i);
            i++;
            if (!fl.isObject()) {
                f.add(new Falta(null, campo, "Un flujo no tiene la forma esperada."));
                continue;
            }
            for (String clave : fl.propertyNames()) {
                if (!Set.of("id", "nombre", "activo", "disparador", "pasos").contains(clave)) {
                    f.add(new Falta(null, campo, "El flujo trae un dato que no existe: " + clave + "."));
                }
            }
            if (fl.has("activo") && !fl.get("activo").isBoolean()) {
                f.add(new Falta(null, campo, "El flujo debe estar marcado como activo o apagado."));
            }
            if (fl.has("pasos") && !fl.get("pasos").isArray()) {
                f.add(new Falta(null, campo + ".pasos", "Los pasos del flujo no tienen la forma esperada."));
            }
        }
    }

    // ------------------------------------------------------------------ completo

    static void completo(JsonNode d, String tipo, Set<String> idsDePasos, Set<String> etapas, DatosDeCampana datos,
                         PlantillasAprobadas plantillas, ValidadorRecorrido recorrido, List<Falta> f) {
        JsonNode flujos = d.get("flujos");
        if (flujos == null || flujos.isNull() || !flujos.isArray()) return;
        Set<String> vistos = new HashSet<>();
        for (JsonNode fl : flujos) {
            String id = fl.path("id").isString() ? fl.get("id").asString() : "";
            String campo = "flujos." + id;
            String nombre = fl.path("nombre").isString() ? fl.get("nombre").asString().strip() : "";
            String n = "El flujo «" + (nombre.isEmpty() ? id : nombre) + "» ";
            if (!ID.matcher(id).matches()) {
                f.add(new Falta(null, campo, n + "necesita un identificador de 1 a 32 letras minúsculas, números o guiones bajos."));
            } else if (!vistos.add(id)) {
                f.add(new Falta(null, campo, n + "repite el identificador de otro flujo: cada uno necesita el suyo."));
            }
            if (nombre.isEmpty() || nombre.length() > 60) {
                f.add(new Falta(null, campo, "Cada flujo necesita un nombre de 1 a 60 caracteres."));
            }
            disparador(fl.get("disparador"), tipo, campo, n, f);
            JsonNode pasos = fl.get("pasos");
            if (pasos == null || !pasos.isArray() || pasos.isEmpty()) {
                f.add(new Falta(null, campo + ".pasos", n + "no tiene pasos: agrega al menos una acción."));
                continue;
            }
            Estado e = new Estado();
            lista(pasos, campo + ".pasos", false, n, tipo, idsDePasos, etapas, datos, plantillas, recorrido, e, f);
            if (e.total > MAX_PASOS) {
                f.add(new Falta(null, campo + ".pasos", n + "tiene " + e.total + " pasos y el máximo es " + MAX_PASOS
                        + ", contando las esperas y los de sus dos ramas."));
            }
            if (e.acciones == 0) {
                f.add(new Falta(null, campo + ".pasos", n + "no envía nada: agrega un texto, una plantilla u otra acción."));
            }
            long minutos = duracion(pasos);
            if (minutos > MAX_MINUTOS_TOTALES) {
                f.add(new Falta(null, campo + ".pasos", n + "dura más de 14 días contando todas sus esperas."));
            }
        }
    }

    private static final class Estado {
        int total;
        int acciones;
    }

    private static void disparador(JsonNode disparador, String tipo, String campo, String n, List<Falta> f) {
        String t = disparador != null && disparador.path("tipo").isString() ? disparador.get("tipo").asString() : null;
        if (t == null || !DISPARADORES.contains(t)) {
            f.add(new Falta(null, campo + ".disparador", n + "necesita un disparador: frase de entrada, inscripción confirmada o pago confirmado."));
        } else if ("INSCRIPCION_CONFIRMADA".equals(t) && !"GRATUITO".equals(tipo)) {
            f.add(new Falta(null, campo + ".disparador", n + "se dispara con la inscripción confirmada, que solo existe en una conversación gratuita."));
        } else if ("PAGO_CONFIRMADO".equals(t) && !"PAGADO".equals(tipo)) {
            f.add(new Falta(null, campo + ".disparador", n + "se dispara con el pago confirmado, que solo existe en una conversación de pago."));
        }
    }

    private static void lista(JsonNode pasos, String campo, boolean enRama, String n, String tipo, Set<String> idsDePasos,
                              Set<String> etapas, DatosDeCampana datos, PlantillasAprobadas plantillas,
                              ValidadorRecorrido recorrido, Estado e, List<Falta> f) {
        int i = 0;
        for (JsonNode p : pasos) {
            String aqui = campo + "." + i;
            i++;
            e.total++;
            String t = p.path("tipo").isString() ? p.get("tipo").asString() : "";
            String paso = n + "(paso " + i + (enRama ? " de una rama" : "") + ") ";
            switch (t) {
                case "ESPERAR" -> {
                    int minutos = p.path("minutos").isInt() ? p.get("minutos").asInt() : -1;
                    if (minutos < ESPERA_MIN || minutos > ESPERA_MAX) {
                        f.add(new Falta(null, aqui, paso + "espera fuera de rango: va de 15 minutos a 7 días (10 080 minutos)."));
                    }
                }
                case "CONDICION" -> {
                    if (enRama) {
                        f.add(new Falta(null, aqui, paso + "pone una condición dentro de otra: una condición no cabe dentro de una rama."));
                        continue;
                    }
                    if (!"RESPONDIO".equals(p.path("condicion").asString(""))) {
                        f.add(new Falta(null, aqui, paso + "usa una condición que no existe: por ahora solo vale «respondió»."));
                    }
                    for (String rama : List.of("si", "no")) {
                        JsonNode r = p.get(rama);
                        if (r != null && !r.isNull() && !r.isArray()) {
                            f.add(new Falta(null, aqui + "." + rama, paso + "tiene la rama «" + rama + "» mal armada."));
                        } else if (r != null && r.isArray()) {
                            lista(r, aqui + "." + rama, true, n, tipo, idsDePasos, etapas, datos, plantillas, recorrido, e, f);
                        }
                    }
                }
                default -> {
                    if (!ACCIONES.contains(t)) {
                        f.add(new Falta(null, aqui, paso + "es de un tipo que no existe (" + t + ")."));
                        continue;
                    }
                    e.acciones++;
                    accion(p, t, aqui, paso, enRama, tipo, idsDePasos, etapas, datos, plantillas, recorrido, f);
                }
            }
        }
    }

    private static void accion(JsonNode p, String t, String campo, String paso, boolean enRama, String tipo, Set<String> idsDePasos,
                               Set<String> etapas, DatosDeCampana datos, PlantillasAprobadas plantillas,
                               ValidadorRecorrido recorrido, List<Falta> f) {
        switch (t) {
            case "ENVIAR_TEXTO" -> {
                JsonNode v = p.get("variantes");
                if (v == null || !v.isArray() || v.isEmpty() || v.size() > MAX_VARIANTES) {
                    f.add(new Falta(null, campo, paso + "necesita de 1 a " + MAX_VARIANTES + " variantes de texto."));
                    return;
                }
                JsonNode ab = p.get("ab");
                if (ab != null && !ab.isNull() && !ab.isBoolean()) {
                    f.add(new Falta(null, campo, paso + "tiene mal marcado el «medir A/B»: es sí o no."));
                } else if (ab != null && ab.isBoolean() && ab.asBoolean() && enRama) {
                    f.add(new Falta(null, campo, paso + "no puede medir A/B dentro de una rama: el A/B va en un paso de primer nivel."));
                } else if (ab != null && ab.isBoolean() && ab.asBoolean() && v.size() != 2) {
                    f.add(new Falta(null, campo, paso + "con «medir A/B» necesita exactamente 2 variantes de texto."));
                }
                for (JsonNode texto : v) {
                    String s = texto.isString() ? texto.asString() : "";
                    if (s.isBlank() || s.length() > MAX_LETRAS) {
                        f.add(new Falta(null, campo, paso + "tiene una variante vacía o de más de " + MAX_LETRAS + " caracteres."));
                        continue;
                    }
                    List<Falta> internas = new ArrayList<>();
                    recorrido.marcadores(null, paso, s.replace("{nombre}", ""), tipo, datos, internas);
                    internas.forEach(x -> f.add(new Falta(null, campo, x.mensaje())));
                }
            }
            case "ENVIAR_PLANTILLA" -> {
                String nombre = p.path("plantilla").asString("");
                if (!PLANTILLA.matcher(nombre).matches() || !plantillas.aprobada(nombre)) {
                    f.add(new Falta(null, campo, paso + "usa la plantilla «" + nombre + "», que no existe o no está aprobada por Meta."));
                }
            }
            case "ENVIAR_PASO" -> {
                String id = p.path("paso").asString("");
                if (!idsDePasos.contains(id)) {
                    f.add(new Falta(null, campo, paso + "envía un paso de la conversación que no existe («" + id + "»)."));
                }
            }
            case "ENVIAR_BIENVENIDA" -> {
                if (datos != null && !datos.hayBienvenida()) {
                    f.add(new Falta(null, campo, paso + "envía la bienvenida, pero esta campaña no tiene bienvenida cargada."));
                }
            }
            case "MARCAR_ETAPA" -> {
                String etapa = p.path("etapa").asString("");
                if (!etapas.contains(etapa)) {
                    f.add(new Falta(null, campo, paso + "marca una etapa que no existe en esta conversación («"
                            + etapa.toLowerCase(Locale.ROOT) + "»)."));
                }
            }
            default -> { }
        }
    }

    /** El camino más largo: las esperas del tronco más las de la rama que más tarda. */
    private static long duracion(JsonNode pasos) {
        long total = 0;
        for (JsonNode p : pasos) {
            String t = p.path("tipo").asString("");
            if ("ESPERAR".equals(t) && p.path("minutos").isInt()) {
                total += p.get("minutos").asInt();
            } else if ("CONDICION".equals(t)) {
                total += Math.max(espera(p.get("si")), espera(p.get("no")));
            }
        }
        return total;
    }

    private static long espera(JsonNode rama) {
        long total = 0;
        if (rama != null && rama.isArray()) {
            for (JsonNode p : rama) {
                if ("ESPERAR".equals(p.path("tipo").asString("")) && p.path("minutos").isInt()) total += p.get("minutos").asInt();
            }
        }
        return total;
    }
}
