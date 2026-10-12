package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer.Falla;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Los ajustes de la maquetación de un formato: valida, normaliza y compara el JSON de
 * {@code flyer_maquetacion.bloques} (specs/005, research R1, data-model.md, T015).
 *
 * <ul>
 *   <li><b>Solo lo cambiado</b>: cada clave es un bloque de {@link #BLOQUES} y cada campo que falta
 *   sale del diseño.</li>
 *   <li><b>Todo a la vez</b>: si algo falla, {@link ContenidoFlyer.Invalido} trae cada fallo con su
 *   campo ({@code bloques.titular.escala}, {@code fondo}…), que da 422, como el contenido.</li>
 *   <li><b>Normalizado</b>: un bloque sin campos se quita, las claves van ordenadas, los colores en
 *   minúsculas y los números enteros sin decimales. Así la misma maquetación da siempre la misma
 *   {@link Maquetado#huella()}, y un guardado repetido no sube la revisión ni deja rastro (FR-126).</li>
 * </ul>
 */
public final class AjustesDeBloque {

    /** Los ids estables de R1, iguales en los cuatro diseños, en orden de lectura: el del detalle de la auditoría. */
    public static final List<String> BLOQUES = List.of("antetitulo", "titular", "bajada", "pregunta", "etiquetas",
            "puntos", "boton", "pie", "nota", "datos", "marca", "ponente", "programa", "tarjeta", "foto");
    public static final String FOTO = "foto";
    /** 16 KB del JSON de los bloques tal como llega. */
    public static final int MAX_BYTES = 16 * 1024;
    public static final double COORDENADA_MIN = -2160;
    public static final double COORDENADA_MAX = 3840;
    public static final double ESCALA_MIN = 0.2;
    public static final double ESCALA_MAX = 5;
    public static final double TAMANO_MIN = 40;
    public static final double TAMANO_MAX = 3840;
    public static final int COLORES_MAX = 4;

    /** Las letras que ya carga la consola (research R10). */
    public enum Letra { GEIST, INSTRUMENT_SERIF, PLAYFAIR }

    private static final Set<String> CAMPOS = Set.of("x", "y", "escala", "ancho", "alto", "colores", "letra");
    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNodeFactory NODOS = JsonNodeFactory.instance;

    /** Lo cambiado de un bloque; {@code null}, lo que sale del diseño. */
    public record Ajuste(Double x, Double y, Double escala, Double ancho, Double alto, List<String> colores,
                         Letra letra) {

        boolean vacio() {
            return x == null && y == null && escala == null && ancho == null && alto == null && colores == null
                    && letra == null;
        }
    }

    /**
     * Una maquetación normalizada: los bloques por id, el fondo, el JSON que se guarda y su huella.
     * Sin ningún bloque ni fondo, es la del diseño.
     */
    public record Maquetado(Map<String, Ajuste> bloques, String fondo, String json, String huella) {

        public boolean vacio() {
            return bloques.isEmpty() && fondo == null;
        }
    }

    /** La del diseño: sin bloques ni fondo. Es la que tiene una fila creada por una descarga. */
    public static final Maquetado DEL_DISENO = normalizado(new TreeMap<>(), null);

    private AjustesDeBloque() {
    }

    /**
     * Valida y normaliza lo que llega de la consola.
     *
     * @param bloques el objeto JSON de los bloques; {@code {}} restablece el formato
     * @param fondo   {@code #rrggbb}, o {@code null} para el del diseño
     * @throws ContenidoFlyer.Invalido 422 con cada campo que falla
     */
    public static Maquetado validar(JsonNode bloques, String fondo) {
        List<Falla> fallas = new ArrayList<>();
        if (bloques == null || bloques.isNull() || bloques.isMissingNode()) {
            throw new ContenidoFlyer.Invalido(List.of(new Falla("bloques", "Faltan los bloques: {} restablece el formato.")));
        }
        if (!bloques.isObject()) {
            throw new ContenidoFlyer.Invalido(List.of(new Falla("bloques", "Los bloques van en un objeto, uno por bloque cambiado.")));
        }
        int bytes = JSON.writeValueAsString(bloques).getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_BYTES) {
            throw new ContenidoFlyer.Invalido(List.of(new Falla("bloques",
                    "La maquetación admite hasta " + MAX_BYTES / 1024 + " KB (tiene " + bytes + " bytes).")));
        }

        TreeMap<String, Ajuste> ajustes = new TreeMap<>();
        for (Map.Entry<String, JsonNode> e : bloques.properties()) {
            String id = e.getKey();
            String campo = "bloques." + id;
            if (!BLOQUES.contains(id)) {
                fallas.add(new Falla(campo, "«" + id + "» no es un bloque del flyer."));
                continue;
            }
            JsonNode valor = e.getValue();
            if (valor == null || valor.isNull()) {
                // Lo mismo que no traerlo: el bloque vuelve a su sitio del diseño.
                continue;
            }
            if (!valor.isObject()) {
                fallas.add(new Falla(campo, "El ajuste de «" + id + "» va en un objeto."));
                continue;
            }
            Ajuste a = ajuste(fallas, id, campo, valor);
            if (a != null && !a.vacio()) {
                ajustes.put(id, a);
            }
        }
        String color = null;
        if (fondo != null) {
            if (COLOR.matcher(fondo).matches()) {
                color = fondo.toLowerCase(Locale.ROOT);
            } else {
                fallas.add(new Falla("fondo", "El fondo es un color #RRGGBB (llegó «" + fondo + "»)."));
            }
        }
        if (!fallas.isEmpty()) {
            throw new ContenidoFlyer.Invalido(fallas);
        }
        return normalizado(ajustes, color);
    }

    /**
     * Lee lo que ya está guardado, para compararlo con lo nuevo. Pasó por {@link #validar} al
     * guardarse, así que vuelve a pasar sin fallos.
     */
    public static Maquetado leer(String bloques, String fondo) {
        try {
            return validar(JSON.readTree(bloques == null || bloques.isBlank() ? "{}" : bloques), fondo);
        } catch (JacksonException e) {
            throw new IllegalStateException("La maquetación guardada no es un JSON válido", e);
        }
    }

    /**
     * Qué cambió en cada bloque, frente a la fila anterior, para el detalle de la auditoría:
     * {@code titular (sitio, escala)}, {@code boton (color)}, en el orden de {@link #BLOQUES}, y
     * {@code fondo} al final si cambió. Vacío si no cambió nada.
     */
    public static List<String> cambiados(Maquetado antes, Maquetado despues) {
        List<String> partes = new ArrayList<>();
        for (String id : BLOQUES) {
            Ajuste a = antes.bloques().get(id);
            Ajuste d = despues.bloques().get(id);
            if (Objects.equals(a, d)) {
                continue;
            }
            Ajuste uno = a == null ? new Ajuste(null, null, null, null, null, null, null) : a;
            Ajuste otro = d == null ? new Ajuste(null, null, null, null, null, null, null) : d;
            Set<String> que = new LinkedHashSet<>();
            if (!Objects.equals(uno.x(), otro.x()) || !Objects.equals(uno.y(), otro.y())) {
                que.add("sitio");
            }
            if (!Objects.equals(uno.escala(), otro.escala())) {
                que.add("escala");
            }
            if (!Objects.equals(uno.ancho(), otro.ancho()) || !Objects.equals(uno.alto(), otro.alto())) {
                que.add("tamaño");
            }
            if (!Objects.equals(uno.colores(), otro.colores())) {
                que.add("color");
            }
            if (!Objects.equals(uno.letra(), otro.letra())) {
                que.add("letra");
            }
            partes.add(id + " (" + String.join(", ", que) + ")");
        }
        if (!Objects.equals(antes.fondo(), despues.fondo())) {
            partes.add("fondo");
        }
        return partes;
    }

    private static Ajuste ajuste(List<Falla> fallas, String id, String campo, JsonNode valor) {
        boolean esFoto = FOTO.equals(id);
        int antes = fallas.size();
        for (String nombre : valor.propertyNames()) {
            if (!CAMPOS.contains(nombre)) {
                fallas.add(new Falla(campo + "." + nombre, "«" + nombre + "» no es un ajuste de bloque: x, y, escala, "
                        + "ancho, alto, colores o letra."));
            }
        }
        Double x = numero(fallas, campo, valor, "x", COORDENADA_MIN, COORDENADA_MAX);
        Double y = numero(fallas, campo, valor, "y", COORDENADA_MIN, COORDENADA_MAX);
        Double escala = numero(fallas, campo, valor, "escala", ESCALA_MIN, ESCALA_MAX);
        Double ancho = numero(fallas, campo, valor, "ancho", TAMANO_MIN, TAMANO_MAX);
        Double alto = numero(fallas, campo, valor, "alto", TAMANO_MIN, TAMANO_MAX);
        if (esFoto && escala != null) {
            fallas.add(new Falla(campo + ".escala", "La foto cambia de tamaño con ancho y alto, no con escala."));
        }
        if (!esFoto && (ancho != null || alto != null)) {
            fallas.add(new Falla(campo + "." + (ancho != null ? "ancho" : "alto"),
                    "Solo la foto tiene ancho y alto; «" + id + "» cambia de tamaño con escala."));
        }
        List<String> colores = colores(fallas, campo, valor.get("colores"));
        Letra letra = letra(fallas, campo, valor.get("letra"));
        if (esFoto && letra != null) {
            fallas.add(new Falla(campo + ".letra", "La foto no tiene letra."));
        }
        return fallas.size() > antes ? null : new Ajuste(x, y, escala, ancho, alto, colores, letra);
    }

    private static Double numero(List<Falla> fallas, String campo, JsonNode bloque, String nombre, double min,
                                 double max) {
        JsonNode n = bloque.get(nombre);
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isNumber()) {
            fallas.add(new Falla(campo + "." + nombre, nombre + " es un número."));
            return null;
        }
        double v = n.doubleValue();
        if (!Double.isFinite(v) || v < min || v > max) {
            fallas.add(new Falla(campo + "." + nombre, nombre + " va de " + texto(min) + " a " + texto(max)
                    + " (llegó " + texto(v) + ")."));
            return null;
        }
        // −0 es 0: la misma posición tiene que dar la misma huella.
        return v == 0 ? 0.0 : v;
    }

    private static List<String> colores(List<Falla> fallas, String campo, JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (!n.isArray() || n.isEmpty() || n.size() > COLORES_MAX) {
            fallas.add(new Falla(campo + ".colores", "Los colores son una lista de 1 a " + COLORES_MAX + "."));
            return null;
        }
        List<String> lista = new ArrayList<>();
        int i = 0;
        for (JsonNode c : n.values()) {
            if (c.isString() && COLOR.matcher(c.stringValue()).matches()) {
                lista.add(c.stringValue().toLowerCase(Locale.ROOT));
            } else {
                fallas.add(new Falla(campo + ".colores[" + i + "]", "Cada color es #RRGGBB (llegó «"
                        + (c.isString() ? c.stringValue() : c.toString()) + "»)."));
            }
            i++;
        }
        return List.copyOf(lista);
    }

    private static Letra letra(List<Falla> fallas, String campo, JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (n.isString()) {
            for (Letra l : Letra.values()) {
                if (l.name().equals(n.stringValue())) {
                    return l;
                }
            }
        }
        fallas.add(new Falla(campo + ".letra", "La letra es GEIST, INSTRUMENT_SERIF o PLAYFAIR."));
        return null;
    }

    /** Las claves ordenadas, los enteros sin decimales y el fondo, todo en la huella. */
    private static Maquetado normalizado(TreeMap<String, Ajuste> ajustes, String fondo) {
        ObjectNode raiz = NODOS.objectNode();
        ajustes.forEach((id, a) -> {
            ObjectNode b = raiz.putObject(id);
            // En orden alfabético: alto, ancho, colores, escala, letra, x, y.
            numero(b, "alto", a.alto());
            numero(b, "ancho", a.ancho());
            if (a.colores() != null) {
                a.colores().forEach(b.putArray("colores")::add);
            }
            numero(b, "escala", a.escala());
            if (a.letra() != null) {
                b.put("letra", a.letra().name());
            }
            numero(b, "x", a.x());
            numero(b, "y", a.y());
        });
        String json = JSON.writeValueAsString(raiz);
        String huella = HuellaEvento.sha256((json + "\nfondo=" + Objects.toString(fondo, ""))
                .getBytes(StandardCharsets.UTF_8));
        return new Maquetado(java.util.Collections.unmodifiableMap(ajustes), fondo, json, huella);
    }

    private static void numero(ObjectNode b, String nombre, Double v) {
        if (v == null) {
            return;
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            b.put(nombre, v.longValue());
        } else {
            b.put(nombre, v);
        }
    }

    private static String texto(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v).replace('.', ',');
    }
}
