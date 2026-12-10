package com.renaser.crm.renaser_crm.recorridos;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Revisa la conversación de una campaña antes de guardarla y antes de publicarla (FR-013). Dos niveles:
 *
 * <ul>
 *   <li>{@link #forma}: lo que dice el esquema {@code recorrido-definicion.schema.json} (campos, tipos, largos,
 *   listas cerradas). Si falla, el borrador no se guarda (422).</li>
 *   <li>{@link #completo}: además las reglas que el esquema no expresa (botones, alcanzabilidad, destinos,
 *   <b>marcadores de la lista cerrada</b>, plantillas aprobadas) y la <b>veracidad</b>: fechas, horas, montos y cupos
 *   escritos a mano que no coinciden con la campaña. Sin faltas, se puede publicar.</li>
 * </ul>
 *
 * <p>Todo mensaje va en español llano, dice en qué paso está y, cuando hay un dato correcto, lo trae junto con el
 * marcador que lo escribe solo ({@code {{fecha}}}, {@code {{precio}}}…).
 */
@Component
public class ValidadorRecorrido {
    /** Los únicos marcadores que el bot sabe llenar con los datos vigentes de la campaña. */
    public static final Set<String> MARCADORES = Set.of("evento", "fecha", "hora", "lugar", "como_llegar", "precio",
            "enlace_pago", "grupo", "quien_dirige", "enlace");

    static final Set<String> ESTADOS_GRATUITO = Set.of("INTERES", "INSCRIPCION", "CONFIRMACION", "CHECKIN", "EXPERIENCIA",
            "SIGUIENTE_PASO");
    static final Set<String> ESTADOS_PAGADO = Set.of("INTERES", "CONDICIONES", "CHECKOUT", "PAGO_CONFIRMADO", "PREPARACION",
            "CHECKIN");
    /** Estados que solo fija un hecho del CRM: su paso solo se alcanza por hecho y ninguna opción puede llevar a él. */
    static final Set<String> ESTADOS_DE_HECHO = Set.of("PAGO_CONFIRMADO", "CHECKIN");
    static final Set<String> ACCIONES = Set.of("IR_A_PASO", "DATO_EVENTO", "INSCRIBIR", "ENLACE_PAGO", "UNIRSE_GRUPO",
            "REENVIAR_QR", "DERIVAR", "TERMINAR");
    static final Set<String> CAMPOS = Set.of("fecha", "hora", "lugar", "como_llegar", "precio", "quien_dirige");
    static final Pattern ID_PASO = Pattern.compile("^[a-z0-9_]{1,32}$");
    static final Pattern ID_OPCION = Pattern.compile("^[a-z0-9_]{1,16}$");

    private static final Pattern MARCADOR = Pattern.compile("\\{\\{\\s*([^{}]*?)\\s*}}");
    private static final Pattern LLAVES = Pattern.compile("[{}]");
    private static final String MESES = "enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre";
    private static final Pattern FECHA_LARGA = Pattern.compile("\\b(\\d{1,2})\\s+de\\s+(" + MESES + ")(?:\\s+(?:de(?:l)?\\s+)?(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FECHA_BARRA = Pattern.compile("(?<![\\d/])(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?(?![\\d/])");
    private static final Pattern FECHA_ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern HORA_DOS_PUNTOS = Pattern.compile("(?<![\\d:])(\\d{1,2}):(\\d{2})(?!\\d)(?:\\s*([ap])\\.?\\s?m\\.?)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HORA_AMPM = Pattern.compile("(?<![\\d:])(\\d{1,2})\\s*([ap])\\.?\\s?m\\b\\.?", Pattern.CASE_INSENSITIVE);
    private static final String NUM = "(\\d{1,3}(?:[.,]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)";
    private static final Pattern MONTO_ANTES = Pattern.compile("(?:S/\\.?|US\\$|USD|PEN|\\$)\\s?" + NUM, Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTO_DESPUES = Pattern.compile("\\b" + NUM + "\\s?(?:soles|d[oó]lares|USD|PEN)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CUPOS = Pattern.compile("\\b(\\d{1,6})\\s+(?:cupos?|vacantes?|plazas?|lugares)\\b", Pattern.CASE_INSENSITIVE);

    private final PlantillasAprobadas plantillas;

    public ValidadorRecorrido(PlantillasAprobadas plantillas) {
        this.plantillas = plantillas;
    }

    // ------------------------------------------------------------------ forma (esquema)

    /** Lo que el esquema exige. Vacío = la forma es válida. {@code tipoDelFlujo} es el que se eligió al crear. */
    public List<Falta> forma(JsonNode d, String tipoDelFlujo) {
        List<Falta> f = new ArrayList<>();
        if (d == null || !d.isObject()) {
            f.add(new Falta(null, "pasos", "La conversación no tiene la forma esperada."));
            return f;
        }
        sobrantes(d, Set.of("tipo", "inicio", "pasos", "seguimiento", "flujos"), null, f);
        String tipo = texto(d, "tipo");
        if (!"GRATUITO".equals(tipo) && !"PAGADO".equals(tipo)) {
            f.add(new Falta(null, "tipo", "El tipo de conversación debe ser GRATUITO o PAGADO."));
        } else if (tipoDelFlujo != null && !tipoDelFlujo.equals(tipo)) {
            f.add(new Falta(null, "tipo", "Esta campaña tiene una conversación " + tipoDelFlujo.toLowerCase(Locale.ROOT)
                    + ": el tipo no se puede cambiar."));
        }
        String inicio = texto(d, "inicio");
        if (inicio == null || !ID_PASO.matcher(inicio).matches()) {
            f.add(new Falta(null, "inicio", "Falta indicar con qué paso empieza la conversación."));
        }
        JsonNode pasos = d.get("pasos");
        if (pasos == null || !pasos.isArray() || pasos.isEmpty()) {
            f.add(new Falta(null, "pasos", "La conversación necesita al menos un paso."));
            return f;
        }
        if (pasos.size() > 12) {
            f.add(new Falta(null, "pasos", "Son demasiados pasos: el máximo es 12."));
        }
        for (JsonNode p : pasos) formaPaso(p, f);
        formaSeguimiento(d.get("seguimiento"), f);
        ValidadorFlujos.forma(d.get("flujos"), f);
        return f;
    }

    // ------------------------------------------------------------------ seguimiento si no responde (spec 036, R5)

    static final int SEGUIMIENTO_MAX_PASOS = 5;
    static final int SEGUIMIENTO_MIN_MINUTOS = 15;
    static final int SEGUIMIENTO_MAX_MINUTOS = 10080;
    static final int SEGUIMIENTO_MAX_LINEAS = 3;
    static final int SEGUIMIENTO_MAX_LETRAS = 600;
    private static final Pattern NOMBRE_PLANTILLA = Pattern.compile("^[a-z0-9_]{1,512}$");
    /** Variables del seguimiento: {nombre} (una llave) y {{evento}} {{fecha}} {{hora}}. */
    private static final Pattern VARIABLE_SEGUIMIENTO = Pattern.compile("\\{nombre}|\\{\\{\\s*(?:evento|fecha|hora)\\s*}}");

    /** El bloque {@code seguimiento} es opcional: sin él, el recorrido se comporta como siempre. */
    private void formaSeguimiento(JsonNode s, List<Falta> f) {
        if (s == null || s.isNull()) return;
        String campo = "seguimiento";
        if (!s.isObject()) {
            f.add(new Falta(null, campo, "El seguimiento si no responde no tiene la forma esperada."));
            return;
        }
        sobrantes(s, Set.of("activo", "pasos"), null, f);
        if (s.has("activo") && !s.get("activo").isBoolean()) {
            f.add(new Falta(null, campo, "El seguimiento debe estar marcado como activo o apagado."));
        }
        JsonNode pasos = s.get("pasos");
        if (pasos == null || !pasos.isArray()) {
            f.add(new Falta(null, campo, "El seguimiento no tiene la lista de pasos."));
            return;
        }
        if (pasos.size() > SEGUIMIENTO_MAX_PASOS) {
            f.add(new Falta(null, campo, "El seguimiento tiene demasiados pasos: el máximo es " + SEGUIMIENTO_MAX_PASOS + "."));
        }
        int anterior = 0, n = 0;
        for (JsonNode p : pasos) {
            n++;
            String q = "El paso " + n + " del seguimiento ";
            if (!p.isObject()) {
                f.add(new Falta(null, campo, q + "no tiene la forma esperada."));
                continue;
            }
            sobrantes(p, Set.of("tras_minutos", "tipo", "variantes", "plantilla", "ab"), null, f);
            JsonNode t = p.get("tras_minutos");
            if (t == null || !t.isInt() || t.asInt() < SEGUIMIENTO_MIN_MINUTOS || t.asInt() > SEGUIMIENTO_MAX_MINUTOS) {
                f.add(new Falta(null, campo, q + "debe escribir a los " + SEGUIMIENTO_MIN_MINUTOS + " minutos o más y hasta 7 días ("
                        + SEGUIMIENTO_MAX_MINUTOS + " minutos)."));
            } else {
                if (t.asInt() <= anterior) {
                    f.add(new Falta(null, campo, q + "debe escribir después que el paso anterior: los tiempos tienen que ir creciendo."));
                }
                anterior = t.asInt();
            }
            String tipo = texto(p, "tipo");
            medirAb(p, tipo, q, campo, f);
            if ("TEXTO".equals(tipo)) {
                if (p.has("plantilla")) f.add(new Falta(null, campo, q + "es de texto y no puede llevar plantilla."));
                JsonNode v = p.get("variantes");
                if (v == null || !v.isArray() || v.isEmpty() || v.size() > 3) {
                    f.add(new Falta(null, campo, q + "necesita de 1 a 3 variantes de texto."));
                } else {
                    for (JsonNode x : v) textoSeguimiento(x, q, campo, f);
                }
            } else if ("PLANTILLA".equals(tipo)) {
                if (p.has("variantes")) f.add(new Falta(null, campo, q + "es de plantilla y no puede llevar variantes de texto."));
                String pl = texto(p, "plantilla");
                if (pl == null || !NOMBRE_PLANTILLA.matcher(pl).matches()) {
                    f.add(new Falta(null, campo, q + "necesita el nombre de una plantilla (letras minúsculas, números y _)."));
                }
            } else {
                f.add(new Falta(null, campo, q + "debe ser de tipo TEXTO o PLANTILLA."));
            }
        }
    }

    /** «Medir A/B» (spec 043): es sí o no, y solo vale en un paso de texto con exactamente 2 variantes (la misma regla que en los flujos). */
    private static void medirAb(JsonNode p, String tipo, String q, String campo, List<Falta> f) {
        JsonNode ab = p.get("ab");
        if (ab == null || ab.isNull()) return;
        if (!ab.isBoolean()) {
            f.add(new Falta(null, campo, q + "tiene mal marcado el «medir A/B»: es sí o no."));
        } else if (ab.asBoolean() && (!"TEXTO".equals(tipo) || p.path("variantes").size() != 2)) {
            f.add(new Falta(null, campo, q + "con «medir A/B» necesita ser de texto y llevar exactamente 2 variantes."));
        }
    }

    private static void textoSeguimiento(JsonNode x, String q, String campo, List<Falta> f) {
        if (x == null || !x.isString() || x.asString().isBlank()) {
            f.add(new Falta(null, campo, q + "tiene una variante vacía."));
            return;
        }
        String t = x.asString();
        if (t.codePointCount(0, t.length()) > SEGUIMIENTO_MAX_LETRAS) {
            f.add(new Falta(null, campo, q + "tiene una variante de más de " + SEGUIMIENTO_MAX_LETRAS + " letras."));
        }
        if (t.strip().split("\\R", -1).length > SEGUIMIENTO_MAX_LINEAS) {
            f.add(new Falta(null, campo, q + "tiene una variante de más de " + SEGUIMIENTO_MAX_LINEAS + " líneas."));
        }
        if (LLAVES.matcher(VARIABLE_SEGUIMIENTO.matcher(t).replaceAll("")).find()) {
            f.add(new Falta(null, campo, q + "usa una variable que no existe. Solo se pueden usar {nombre}, {{evento}}, {{fecha}} y {{hora}}."));
        }
    }

    /** Un seguimiento encendido solo puede usar plantillas aprobadas: fuera de las 24 horas no hay otra forma de escribir. */
    private void plantillasDelSeguimiento(JsonNode d, List<Falta> f) {
        JsonNode s = d.get("seguimiento");
        if (s == null || !s.path("activo").asBoolean(false)) return;
        for (JsonNode p : s.get("pasos")) {
            if ("PLANTILLA".equals(texto(p, "tipo")) && !plantillas.aprobada(texto(p, "plantilla"))) {
                f.add(new Falta(null, "seguimiento", "El seguimiento usa la plantilla \"" + texto(p, "plantilla")
                        + "\", que no existe o todavía no está aprobada por WhatsApp."));
            }
        }
    }

    private void formaPaso(JsonNode p, List<Falta> f) {
        if (!p.isObject()) {
            f.add(new Falta(null, "pasos", "Hay un paso que no tiene la forma esperada."));
            return;
        }
        String id = texto(p, "id");
        String ref = id != null && ID_PASO.matcher(id).matches() ? id : null;
        if (ref == null) f.add(new Falta(null, "pasos", "Un paso no tiene un identificador válido (letras minúsculas, números y _)."));
        sobrantes(p, Set.of("id", "titulo", "estado", "alcanza_por_hecho", "mensaje", "presentacion", "opciones", "recordatorio"), ref, f);
        String titulo = texto(p, "titulo");
        if (titulo == null || titulo.isBlank() || titulo.length() > 60) {
            f.add(new Falta(ref, "titulo", "El nombre del paso debe tener entre 1 y 60 letras."));
        }
        String estado = texto(p, "estado");
        if (estado == null || !(ESTADOS_GRATUITO.contains(estado) || ESTADOS_PAGADO.contains(estado))) {
            f.add(new Falta(ref, "estado", nombre(p) + "no tiene un estado válido."));
        }
        if (p.has("alcanza_por_hecho") && !p.get("alcanza_por_hecho").isBoolean()) {
            f.add(new Falta(ref, "estado", nombre(p) + "tiene mal marcado si se alcanza por un hecho."));
        }
        JsonNode m = p.get("mensaje");
        if (m == null || !m.isObject()) {
            f.add(new Falta(ref, "mensaje", nombre(p) + "no tiene mensaje."));
        } else {
            boolean tieneTexto = m.has("texto"), tienePlantilla = m.has("plantilla");
            sobrantes(m, Set.of("texto", "plantilla"), ref, f);
            if (tieneTexto == tienePlantilla) {
                f.add(new Falta(ref, "mensaje", nombre(p) + "debe tener un texto o una plantilla aprobada, no las dos ni ninguna."));
            } else if (tieneTexto) {
                String t = texto(m, "texto");
                if (t == null || t.isBlank()) f.add(new Falta(ref, "mensaje", nombre(p) + "tiene el mensaje vacío."));
                else if (t.codePointCount(0, t.length()) > 1024) {
                    f.add(new Falta(ref, "mensaje", nombre(p) + "tiene un mensaje muy largo: el máximo es 1024 letras."));
                }
            } else {
                String t = texto(m, "plantilla");
                if (t == null || t.isBlank() || t.length() > 512) f.add(new Falta(ref, "mensaje", nombre(p) + "tiene mal el nombre de la plantilla."));
            }
        }
        String pres = p.has("presentacion") ? texto(p, "presentacion") : "BOTONES";
        if (!"BOTONES".equals(pres) && !"LISTA".equals(pres)) {
            f.add(new Falta(ref, "opciones", nombre(p) + "debe mostrar sus opciones como botones o como lista."));
        }
        JsonNode ops = p.get("opciones");
        if (ops == null || !ops.isArray()) {
            f.add(new Falta(ref, "opciones", nombre(p) + "no tiene la lista de opciones."));
        } else {
            if (ops.size() > 10) f.add(new Falta(ref, "opciones", nombre(p) + "tiene demasiadas opciones: el máximo es 10."));
            for (JsonNode o : ops) formaOpcion(o, ref, p, f);
        }
        JsonNode r = p.get("recordatorio");
        if (r != null && !r.isNull()) {
            if (!r.isObject()) {
                f.add(new Falta(ref, "recordatorio", nombre(p) + "tiene mal el recordatorio."));
            } else {
                sobrantes(r, Set.of("tras_horas", "plantilla"), ref, f);
                JsonNode h = r.get("tras_horas");
                if (h == null || !h.isInt() || h.asInt() < 2 || h.asInt() > 72) {
                    f.add(new Falta(ref, "recordatorio", nombre(p) + "debe recordar entre 2 y 72 horas después."));
                }
                String pl = texto(r, "plantilla");
                if (pl == null || pl.isBlank()) f.add(new Falta(ref, "recordatorio", nombre(p) + "necesita la plantilla del recordatorio."));
            }
        }
    }

    private void formaOpcion(JsonNode o, String ref, JsonNode paso, List<Falta> f) {
        if (!o.isObject()) {
            f.add(new Falta(ref, "opciones", nombre(paso) + "tiene una opción mal armada."));
            return;
        }
        sobrantes(o, Set.of("id", "texto", "accion"), ref, f);
        String id = texto(o, "id");
        if (id == null || !ID_OPCION.matcher(id).matches()) {
            f.add(new Falta(ref, "opciones", nombre(paso) + "tiene una opción sin identificador válido."));
        }
        String t = texto(o, "texto");
        if (t == null || t.isBlank() || t.codePointCount(0, t.length()) > 24) {
            f.add(new Falta(ref, "opciones", nombre(paso) + "tiene una opción con el texto vacío o de más de 24 letras."));
        }
        JsonNode a = o.get("accion");
        if (a == null || !a.isObject() || texto(a, "tipo") == null || !ACCIONES.contains(texto(a, "tipo"))) {
            f.add(new Falta(ref, "opciones", nombre(paso) + "tiene una opción \"" + (t == null ? "" : t) + "\" sin una acción válida."));
        } else {
            sobrantes(a, Set.of("tipo", "paso", "campo"), ref, f);
            if (a.has("campo") && (texto(a, "campo") == null || !CAMPOS.contains(texto(a, "campo")))) {
                f.add(new Falta(ref, "opciones", nombre(paso) + "tiene una opción que muestra un dato que no existe."));
            }
        }
    }

    // ------------------------------------------------------------------ completo (reglas y veracidad)

    /**
     * Todo lo que falta para publicar. Vacío = lista. {@code datos} puede ser {@code null} si la campaña no se
     * encuentra (solo se revisan las reglas de la propia conversación).
     */
    public List<Falta> completo(JsonNode d, String tipoDelFlujo, DatosDeCampana datos) {
        List<Falta> f = new ArrayList<>(forma(d, tipoDelFlujo));
        if (!f.isEmpty()) return f;
        String tipo = texto(d, "tipo");
        Set<String> estadosDelTipo = "PAGADO".equals(tipo) ? ESTADOS_PAGADO : ESTADOS_GRATUITO;
        Map<String, JsonNode> pasos = new LinkedHashMap<>();
        for (JsonNode p : d.get("pasos")) {
            String id = texto(p, "id");
            if (pasos.putIfAbsent(id, p) != null) {
                f.add(new Falta(id, "pasos", "Hay dos pasos con el mismo identificador (" + id + "): cada paso debe tener el suyo."));
            }
        }
        String inicio = texto(d, "inicio");
        if (!pasos.containsKey(inicio)) {
            f.add(new Falta(null, "inicio", "La conversación empieza en un paso que no existe (" + inicio + ")."));
        }
        for (JsonNode p : pasos.values()) {
            reglasDelPaso(p, tipo, estadosDelTipo, pasos, datos, f);
        }
        alcanzables(d, pasos, f);
        plantillasDelSeguimiento(d, f);
        // Sin `flujos` no se revisa nada: la definición se comporta exactamente como antes (spec 039, AC-03).
        ValidadorFlujos.completo(d, tipo, pasos.keySet(), estadosDelTipo, datos, plantillas, this, f);
        return f;
    }

    private void reglasDelPaso(JsonNode p, String tipo, Set<String> estadosDelTipo, Map<String, JsonNode> pasos,
                               DatosDeCampana datos, List<Falta> f) {
        String id = texto(p, "id"), estado = texto(p, "estado");
        String n = nombre(p);
        if (!estadosDelTipo.contains(estado)) {
            f.add(new Falta(id, "estado", n + "usa un estado (" + estado + ") que no corresponde a una conversación "
                    + tipo.toLowerCase(Locale.ROOT) + "."));
        }
        boolean porHecho = p.path("alcanza_por_hecho").asBoolean(false);
        if (ESTADOS_DE_HECHO.contains(estado) && !porHecho) {
            f.add(new Falta(id, "estado", n + "es un paso que solo se alcanza cuando el sistema confirma el hecho (el pago o la "
                    + "llegada). Márcalo así: no se puede llegar a él con un botón."));
        }
        // Botones y listas.
        String pres = p.has("presentacion") ? texto(p, "presentacion") : "BOTONES";
        JsonNode ops = p.get("opciones");
        if ("BOTONES".equals(pres)) {
            if (ops.size() > 3) {
                f.add(new Falta(id, "opciones", n + "tiene " + ops.size() + " botones y WhatsApp solo deja 3. Quita "
                        + (ops.size() - 3) + " o muéstralos como lista."));
            }
            for (JsonNode o : ops) {
                String t = texto(o, "texto");
                if (t.codePointCount(0, t.length()) > 20) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" con más de 20 letras (WhatsApp lo corta). Acórtalo."));
                }
            }
        }
        Set<String> vistas = new HashSet<>();
        for (JsonNode o : ops) {
            if (!vistas.add(texto(o, "id"))) {
                f.add(new Falta(id, "opciones", n + "tiene dos opciones con el mismo identificador (" + texto(o, "id") + ")."));
            }
        }
        // Acciones.
        for (JsonNode o : ops) accion(p, o, tipo, pasos, datos, f);
        // Mensaje.
        JsonNode m = p.get("mensaje");
        if (m.has("texto")) {
            String t = texto(m, "texto");
            marcadores(id, n, t, tipo, datos, f);
            if (datos != null) veracidad(id, n, t, datos, f);
        } else if (!plantillas.aprobada(texto(m, "plantilla"))) {
            f.add(new Falta(id, "mensaje", n + "usa la plantilla \"" + texto(m, "plantilla") + "\", que no existe o todavía no está "
                    + "aprobada por WhatsApp."));
        }
        JsonNode r = p.get("recordatorio");
        if (r != null && r.isObject() && !plantillas.aprobada(texto(r, "plantilla"))) {
            f.add(new Falta(id, "recordatorio", n + "recuerda con la plantilla \"" + texto(r, "plantilla") + "\", que no existe o no "
                    + "está aprobada: fuera de las 24 horas solo se puede escribir con una plantilla aprobada."));
        }
    }

    private void accion(JsonNode p, JsonNode o, String tipo, Map<String, JsonNode> pasos, DatosDeCampana datos, List<Falta> f) {
        String id = texto(p, "id"), n = nombre(p), t = texto(o, "texto");
        JsonNode a = o.get("accion");
        String ac = texto(a, "tipo");
        switch (ac) {
            case "IR_A_PASO" -> {
                String destino = texto(a, "paso");
                JsonNode d = destino == null ? null : pasos.get(destino);
                if (d == null) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" que lleva a un paso que no existe"
                            + (destino == null ? "" : " (" + destino + ")") + "."));
                } else if (d.path("alcanza_por_hecho").asBoolean(false) || ESTADOS_DE_HECHO.contains(texto(d, "estado"))) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" que lleva a \"" + texto(d, "titulo")
                            + "\", un paso que solo se alcanza cuando el sistema confirma el hecho. Cámbiale el destino."));
                }
            }
            case "DATO_EVENTO" -> {
                String campo = texto(a, "campo");
                if (campo == null) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" que debe mostrar un dato, pero no dice cuál."));
                } else if (datos != null && !hay(campo, datos)) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" que muestra " + dato(campo)
                            + ", pero la campaña no lo tiene escrito todavía."));
                }
            }
            case "INSCRIBIR" -> {
                if ("PAGADO".equals(tipo)) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" que inscribe directo, pero en un evento de pago "
                            + "la inscripción es pagando. Usa el enlace de pago."));
                }
            }
            case "ENLACE_PAGO" -> {
                if (!"PAGADO".equals(tipo)) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" con enlace de pago, pero este evento es gratuito."));
                } else if (datos != null && !datos.cobraElCrm()
                        && (datos.enlacePago() == null || datos.enlacePago().isBlank())) {
                    f.add(new Falta(id, "opciones", n + "tiene el botón \"" + t + "\" con enlace de pago, pero la campaña no tiene enlace de pago."));
                }
            }
            default -> { }
        }
    }

    void marcadores(String id, String n, String texto, String tipo, DatosDeCampana datos, List<Falta> f) {
        Matcher m = MARCADOR.matcher(texto);
        Set<String> usados = new LinkedHashSet<>();
        while (m.find()) {
            String nombre = m.group(1);
            if (!MARCADORES.contains(nombre)) {
                f.add(new Falta(id, "mensaje", n + "usa {{" + nombre + "}}, que no existe. Los datos que se pueden insertar son: "
                        + String.join(", ", MARCADORES.stream().sorted().map(x -> "{{" + x + "}}").toList()) + "."));
            } else {
                usados.add(nombre);
            }
        }
        // Una llave suelta ({fecha} o {{fecha}) se enviaría tal cual a la persona.
        String sinMarcadores = MARCADOR.matcher(texto).replaceAll("");
        if (LLAVES.matcher(sinMarcadores).find()) {
            f.add(new Falta(id, "mensaje", n + "tiene una llave { o } suelta: un dato se escribe con dos llaves de cada lado, por ejemplo {{fecha}}."));
        }
        if (usados.contains("enlace_pago") && !"PAGADO".equals(tipo)) {
            f.add(new Falta(id, "mensaje", n + "usa {{enlace_pago}}, pero este evento es gratuito."));
        }
        if (datos == null) return;
        for (String u : usados) {
            String problema = switch (u) {
                case "precio" -> datos.dePago() && datos.precio() != null ? null : "no tiene precio (la campaña es gratuita o no tiene precio escrito)";
                case "enlace_pago" -> datos.cobraElCrm()
                        ? "cobra con el CRM: cada persona recibe su propio código con el botón de pago, no un enlace fijo"
                        : datos.enlacePago() != null && !datos.enlacePago().isBlank() ? null : "no tiene enlace de pago";
                case "como_llegar" -> hay("como_llegar", datos) ? null : "no tiene escrito cómo llegar";
                case "quien_dirige" -> hay("quien_dirige", datos) ? null : "no tiene escrito quién dirige";
                case "lugar" -> datos.hayLugar() ? null : "no tiene lugar";
                case "enlace" -> datos.hayEnlace() ? null : "no tiene enlace de la sesión";
                case "fecha", "hora" -> datos.dias().isEmpty() ? "no tiene fechas" : null;
                default -> null;
            };
            if (problema != null) {
                f.add(new Falta(id, "mensaje", n + "usa {{" + u + "}}, pero la campaña " + problema + ". Complétalo en la campaña o quita ese dato."));
            }
        }
    }

    // ------------------------------------------------------------------ veracidad

    private void veracidad(String id, String n, String textoConMarcadores, DatosDeCampana datos, List<Falta> f) {
        String t = MARCADOR.matcher(textoConMarcadores).replaceAll(" ");
        // Fechas.
        Set<String> avisadas = new HashSet<>();
        for (int[] ymd : fechas(t)) {
            if (!avisadas.add(ymd[0] + "-" + ymd[1] + "-" + ymd[2])) continue;
            boolean coincide = datos.dias().stream().anyMatch(d -> d.fecha().getDayOfMonth() == ymd[2]
                    && d.fecha().getMonthValue() == ymd[1] && (ymd[0] == 0 || d.fecha().getYear() == ymd[0]));
            if (!coincide) {
                String escrita = ymd[2] + "/" + ymd[1] + (ymd[0] == 0 ? "" : "/" + ymd[0]);
                f.add(new Falta(id, "mensaje", n + "dice la fecha " + escrita + ", pero " + fechasDe(datos)
                        + " Escribe {{fecha}} y se corrige sola si la campaña cambia."));
            }
        }
        // Horas.
        Set<LocalTime> horasDeLaCampana = new HashSet<>();
        for (DatosDeCampana.Dia d : datos.dias()) {
            horasDeLaCampana.add(d.inicio());
            horasDeLaCampana.add(d.fin());
        }
        if (datos.horaRegistro() != null) horasDeLaCampana.add(datos.horaRegistro());
        Set<LocalTime> avisadasHoras = new HashSet<>();
        for (LocalTime h : horas(t)) {
            if (horasDeLaCampana.contains(h) || !avisadasHoras.add(h)) continue;
            f.add(new Falta(id, "mensaje", n + "dice la hora " + h.format(DateTimeFormatter.ofPattern("HH:mm")) + ", pero "
                    + (horasDeLaCampana.isEmpty() ? "la campaña no tiene horario escrito." : "la campaña tiene " + horasDe(datos) + ".")
                    + " Escribe {{hora}} y se corrige sola."));
        }
        // Montos.
        Set<BigDecimal> avisados = new HashSet<>();
        for (BigDecimal monto : montos(t)) {
            if (!avisados.add(monto)) continue;
            if (!datos.dePago() || datos.precio() == null) {
                f.add(new Falta(id, "mensaje", n + "menciona un monto (" + monto.toPlainString() + "), pero la campaña es gratuita o no tiene precio. "
                        + "Quítalo o cambia la campaña a de pago."));
            } else if (monto.compareTo(datos.precio()) != 0) {
                f.add(new Falta(id, "mensaje", n + "dice un monto de " + monto.toPlainString() + ", pero el precio de la campaña es "
                        + datos.precio().toPlainString() + " " + (datos.moneda() == null ? "PEN" : datos.moneda()) + ". Escribe {{precio}} y se corrige sola."));
            }
        }
        // Cupos.
        Matcher c = CUPOS.matcher(t);
        Set<Integer> avisadosCupos = new HashSet<>();
        while (c.find()) {
            int cupos = Integer.parseInt(c.group(1));
            if (!avisadosCupos.add(cupos)) continue;
            if (datos.cupos() == null) {
                f.add(new Falta(id, "mensaje", n + "dice \"" + c.group() + "\", pero la campaña no tiene cupos escritos. Quita ese número o escribe los cupos en la campaña."));
            } else if (datos.cupos() != cupos) {
                f.add(new Falta(id, "mensaje", n + "dice \"" + c.group() + "\", pero los cupos de la campaña son " + datos.cupos() + "."));
            }
        }
    }

    /** {año (0 si no lo escribió), mes, día} de cada fecha escrita a mano. */
    static List<int[]> fechas(String t) {
        List<int[]> r = new ArrayList<>();
        Matcher m = FECHA_LARGA.matcher(t);
        while (m.find()) {
            r.add(new int[] {m.group(3) == null ? 0 : Integer.parseInt(m.group(3)), mes(m.group(2)), Integer.parseInt(m.group(1))});
        }
        m = FECHA_ISO.matcher(t);
        while (m.find()) r.add(new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))});
        m = FECHA_BARRA.matcher(t);
        while (m.find()) {
            int dia = Integer.parseInt(m.group(1)), mes = Integer.parseInt(m.group(2));
            int anio = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            if (anio != 0 && anio < 100) anio += 2000;
            if (mes < 1 || mes > 12 || dia < 1 || dia > 31) continue;
            r.add(new int[] {anio, mes, dia});
        }
        return r;
    }

    static List<LocalTime> horas(String t) {
        List<LocalTime> r = new ArrayList<>();
        Matcher m = HORA_DOS_PUNTOS.matcher(t);
        while (m.find()) {
            int h = Integer.parseInt(m.group(1)), min = Integer.parseInt(m.group(2));
            h = ajustar(h, m.group(3));
            if (h > 23 || min > 59) continue;
            r.add(LocalTime.of(h, min));
        }
        m = HORA_AMPM.matcher(t);
        while (m.find()) {
            int h = ajustar(Integer.parseInt(m.group(1)), m.group(2));
            if (h < 0 || h > 23) continue;
            r.add(LocalTime.of(h, 0));
        }
        return r;
    }

    private static int ajustar(int hora, String meridiano) {
        if (meridiano == null) return hora;
        boolean pm = meridiano.equalsIgnoreCase("p");
        if (hora == 12) return pm ? 12 : 0;
        return pm ? hora + 12 : hora;
    }

    static List<BigDecimal> montos(String t) {
        List<BigDecimal> r = new ArrayList<>();
        for (Pattern p : List.of(MONTO_ANTES, MONTO_DESPUES)) {
            Matcher m = p.matcher(t);
            while (m.find()) {
                BigDecimal v = numero(m.group(1));
                if (v != null) r.add(v);
            }
        }
        return r;
    }

    /** «1.500,50», «1,500.50», «150» o «150,5» como número; {@code null} si no se entiende. */
    private static BigDecimal numero(String s) {
        try {
            int punto = s.lastIndexOf('.'), coma = s.lastIndexOf(',');
            int ultimo = Math.max(punto, coma);
            if (ultimo < 0) return new BigDecimal(s);
            String decimales = s.substring(ultimo + 1);
            if (decimales.length() == 3) return new BigDecimal(s.replace(".", "").replace(",", ""));
            String entera = s.substring(0, ultimo).replace(".", "").replace(",", "");
            return new BigDecimal(entera + "." + decimales);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int mes(String nombre) {
        String n = Normalizer.normalize(nombre.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return switch (n) {
            case "enero" -> 1; case "febrero" -> 2; case "marzo" -> 3; case "abril" -> 4; case "mayo" -> 5;
            case "junio" -> 6; case "julio" -> 7; case "agosto" -> 8; case "septiembre", "setiembre" -> 9;
            case "octubre" -> 10; case "noviembre" -> 11; default -> 12;
        };
    }

    private static final String[] NOMBRE_MES = {"", "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "septiembre", "octubre", "noviembre", "diciembre"};

    private static String fechasDe(DatosDeCampana datos) {
        if (datos.dias().isEmpty()) return "la campaña todavía no tiene fecha.";
        List<String> l = datos.dias().stream().map(d -> d.fecha().getDayOfMonth() + " de " + NOMBRE_MES[d.fecha().getMonthValue()]).toList();
        return "la campaña es " + (l.size() == 1 ? "el " : "los días ") + String.join(", ", l) + ".";
    }

    private static String horasDe(DatosDeCampana datos) {
        List<String> l = datos.dias().stream().map(d -> d.inicio().format(DateTimeFormatter.ofPattern("HH:mm")) + " a "
                + d.fin().format(DateTimeFormatter.ofPattern("HH:mm"))).distinct().toList();
        return "el horario " + String.join(" / ", l);
    }

    // ------------------------------------------------------------------ alcanzabilidad

    private void alcanzables(JsonNode d, Map<String, JsonNode> pasos, List<Falta> f) {
        Set<String> vistos = new HashSet<>();
        ArrayDeque<String> cola = new ArrayDeque<>();
        String inicio = texto(d, "inicio");
        if (pasos.containsKey(inicio)) cola.add(inicio);
        // Los pasos que se alcanzan por un hecho del CRM (inscripción, pago, llegada) también son de partida.
        pasos.forEach((id, p) -> { if (p.path("alcanza_por_hecho").asBoolean(false)) cola.add(id); });
        while (!cola.isEmpty()) {
            String id = cola.poll();
            if (!vistos.add(id)) continue;
            for (JsonNode o : pasos.get(id).get("opciones")) {
                JsonNode a = o.get("accion");
                if ("IR_A_PASO".equals(texto(a, "tipo")) && pasos.containsKey(texto(a, "paso"))) cola.add(texto(a, "paso"));
            }
        }
        pasos.forEach((id, p) -> {
            if (!vistos.contains(id)) {
                f.add(new Falta(id, "pasos", nombre(p) + "no se puede alcanzar: ningún botón lleva a él. Agrega un botón que apunte a este paso o quítalo."));
            }
        });
    }

    // ------------------------------------------------------------------ utilidades

    private static boolean hay(String campo, DatosDeCampana datos) {
        return switch (campo) {
            case "fecha", "hora" -> !datos.dias().isEmpty();
            case "lugar" -> datos.hayLugar();
            case "como_llegar" -> datos.comoLlegar() != null && !datos.comoLlegar().isBlank();
            case "precio" -> datos.dePago() && datos.precio() != null;
            case "quien_dirige" -> datos.quienDirige() != null && !datos.quienDirige().isBlank();
            default -> true;
        };
    }

    private static String dato(String campo) {
        return switch (campo) {
            case "fecha" -> "la fecha";
            case "hora" -> "la hora";
            case "lugar" -> "el lugar";
            case "como_llegar" -> "cómo llegar";
            case "precio" -> "el precio";
            default -> "quién dirige";
        };
    }

    private static void sobrantes(JsonNode o, Set<String> permitidos, String paso, List<Falta> f) {
        for (String k : o.propertyNames()) {
            if (!permitidos.contains(k)) f.add(new Falta(paso, "pasos", "Hay un dato que no corresponde (\"" + k + "\")."));
        }
    }

    private static String texto(JsonNode o, String campo) {
        JsonNode v = o == null ? null : o.get(campo);
        return v != null && v.isString() ? v.asString() : null;
    }

    /** «El paso "Bienvenida" » (con el espacio final), para empezar cada mensaje. */
    private static String nombre(JsonNode paso) {
        String t = texto(paso, "titulo");
        return "El paso \"" + (t == null || t.isBlank() ? texto(paso, "id") : t) + "\" ";
    }
}
