package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorFechas;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.LandingLeida;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * La revisión determinista del texto de una versión del flyer (specs/003, T025), sin IA: lo que no
 * cuadra con los días que anuncia el flyer bloquea la versión hasta que alguien lo descarte con
 * motivo. Todo es {@code BLOQUEANTE} y {@code DETERMINISTA}, con el campo donde está, el fragmento
 * literal y lo que dice la campaña.
 *
 * <ul>
 *   <li><b>Fechas</b>: con {@link DetectorFechas}, el mismo de las landings, contra los días
 *   anunciados: día de la semana, mes y año equivocados, y fechas fuera.</li>
 *   <li><b>Horas</b>: «5:00 p. m.», «7 pm», «17:00» que no son el inicio ni el fin de ningún día
 *   anunciado. Una duración («2 horas») no es una hora.</li>
 *   <li><b>Sedes</b>: cualquier sede registrada en el CRM, de este u otro evento, que aparezca y no
 *   sea de los días anunciados.</li>
 *   <li><b>Contactos</b>: teléfonos, enlaces, correos, @usuarios y «QR». Para actuar está el botón.
 *   «Escríbenos por WhatsApp», sin el número, sí puede ir.</li>
 * </ul>
 *
 * <p>Lo correcto no se marca: un pie que repite «sábado 26» no bloquea (entrevista de T025).
 */
@Component
public class RevisionFlyer {

    /** Lo que no cuadra, en qué campo y qué dice la campaña. Siempre bloqueante y determinista. */
    public record Encontrado(Hallazgo.Tipo tipo, String campo, String fragmento, String esperado) {
    }

    private static final DetectorFechas FECHAS = new DetectorFechas();

    private static final Pattern HORA_CON_MARCA = Pattern.compile(
            "(?<![\\d:.])(?<h>\\d{1,2})(?:[:.](?<m>\\d{2}))?\\s*(?<marca>a\\.?\\s?m\\.?|p\\.?\\s?m\\.?)(?![a-z])");
    private static final Pattern HORA_CON_MINUTOS = Pattern.compile("(?<![\\d:.])(?<h>\\d{1,2}):(?<m>\\d{2})(?![\\d])");

    private static final Pattern TELEFONO = Pattern.compile("(?<![\\w])\\+?\\d[\\d\\s\\-().]{5,}\\d(?![\\w])");
    private static final Pattern CORREO = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern USUARIO = Pattern.compile("(?<![\\w.@])@[a-z0-9_.]{2,}");
    private static final Pattern ENLACE = Pattern.compile(
            "(?:https?://\\S+|www\\.\\S+|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|pe|org|net|io|ly|me|info|edu|gob|link|app|co|lat)(?:\\.[a-z]{2})?(?:/\\S*)?\\b)");
    private static final Pattern QR = Pattern.compile("\\bqr\\b");

    private static final String ESPERADO_CONTACTO =
            "La imagen no lleva teléfonos, enlaces, correos, @usuarios ni QR: para actuar está el botón";

    private final JdbcClient jdbc;

    public RevisionFlyer(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Revisa el texto contra los días anunciados y las sedes que hoy tiene registradas el CRM. */
    public List<Encontrado> revisar(ContenidoFlyer contenido, List<DatosEvento.Dia> diasAnunciados, ZoneId zona) {
        return revisar(contenido, diasAnunciados, zona, sedesConocidas());
    }

    /** Todas las sedes del CRM: las de cada día y las de cada evento (entrevista de T025). */
    List<String> sedesConocidas() {
        return jdbc.sql("""
                select sede from crm.dia_evento where sede is not null
                union
                select sede from crm.evento where sede is not null""").query(String.class).list();
    }

    /** El cálculo, sin base de datos. */
    static List<Encontrado> revisar(ContenidoFlyer c, List<DatosEvento.Dia> dias, ZoneId zona,
                                    Collection<String> sedesConocidas) {
        Map<String, Encontrado> unicos = new LinkedHashMap<>();
        // DetectorFechas toma el mes y el año por defecto del primer día: van ordenados.
        dias = dias.stream().sorted(java.util.Comparator.comparing(DatosEvento.Dia::fecha)).toList();
        DatosEvento anunciados = new DatosEvento(null, null, null, null, null, zona, dias);
        Set<String> sedesSuyas = new LinkedHashSet<>();
        for (DatosEvento.Dia d : dias) {
            if (d.sede() != null && !d.sede().isBlank()) {
                sedesSuyas.add(d.sede().strip());
            }
        }
        for (Map.Entry<String, String> campo : campos(c).entrySet()) {
            String nombre = campo.getKey();
            String texto = campo.getValue();
            if (!dias.isEmpty()) {
                LandingLeida soloEste = new LandingLeida(List.of(new LandingLeida.Fragmento(nombre, texto)), List.of(), null);
                for (HallazgoPropuesto h : FECHAS.detectar(soloEste, anunciados)) {
                    agregar(unicos, new Encontrado(h.tipo(), nombre, h.fragmento(), h.esperado()));
                }
                horas(nombre, texto, dias).forEach(e -> agregar(unicos, e));
            }
            sedes(nombre, texto, sedesSuyas, sedesConocidas).forEach(e -> agregar(unicos, e));
            contactos(nombre, texto).forEach(e -> agregar(unicos, e));
        }
        return List.copyOf(unicos.values());
    }

    /** Cada campo con su nombre, en el orden del flyer: los mismos nombres que usa {@link ContenidoFlyer.Falla}. */
    private static Map<String, String> campos(ContenidoFlyer c) {
        Map<String, String> campos = new LinkedHashMap<>();
        poner(campos, "antetitulo", c.antetitulo());
        poner(campos, "titular", c.titular());
        poner(campos, "titularAcento", c.titularAcento());
        poner(campos, "bajada", c.bajada());
        poner(campos, "pregunta", c.pregunta());
        if (c.etiquetas() != null) {
            for (int i = 0; i < c.etiquetas().size(); i++) {
                poner(campos, "etiquetas[" + i + "]", c.etiquetas().get(i));
            }
        }
        if (c.puntos() != null) {
            for (int i = 0; i < c.puntos().size(); i++) {
                poner(campos, "puntos[" + i + "]", c.puntos().get(i));
            }
        }
        poner(campos, "accion", c.accion());
        poner(campos, "pie", c.pie());
        poner(campos, "notaMargen", c.notaMargen());
        return campos;
    }

    private static void poner(Map<String, String> campos, String nombre, String texto) {
        if (texto != null && !texto.isBlank()) {
            campos.put(nombre, texto);
        }
    }

    private static void agregar(Map<String, Encontrado> unicos, Encontrado e) {
        unicos.putIfAbsent(e.tipo() + "|" + e.campo() + "|" + e.fragmento(), e);
    }

    // ------------------------------------------------------------------ horas

    private static List<Encontrado> horas(String campo, String texto, List<DatosEvento.Dia> dias) {
        Set<LocalTime> validas = new LinkedHashSet<>();
        for (DatosEvento.Dia d : dias) {
            validas.add(d.inicio());
            if (d.fin() != null) {
                validas.add(d.fin());
            }
        }
        String plano = plano(texto);
        List<int[]> ocupados = new ArrayList<>();
        List<Encontrado> salida = new ArrayList<>();
        Matcher m = HORA_CON_MARCA.matcher(plano);
        while (m.find()) {
            ocupados.add(new int[] {m.start(), m.end()});
            int h = Integer.parseInt(m.group("h"));
            int min = m.group("m") == null ? 0 : Integer.parseInt(m.group("m"));
            if (h < 1 || h > 12 || min > 59) {
                continue;
            }
            boolean pm = m.group("marca").startsWith("p");
            LocalTime hora = LocalTime.of(h % 12 + (pm ? 12 : 0), min);
            if (!validas.contains(hora)) {
                salida.add(horaDistinta(campo, texto.substring(m.start(), m.end()), dias));
            }
        }
        m = HORA_CON_MINUTOS.matcher(plano);
        while (m.find()) {
            if (solapa(ocupados, m.start(), m.end())) {
                continue;
            }
            int h = Integer.parseInt(m.group("h"));
            int min = Integer.parseInt(m.group("m"));
            if (h > 23 || min > 59) {
                continue;
            }
            // Sin «a. m.» ni «p. m.», «5:00» puede ser de la mañana o de la tarde: vale si alguna cuadra.
            boolean cuadra = validas.contains(LocalTime.of(h, min)) || (h < 12 && validas.contains(LocalTime.of(h + 12, min)));
            if (!cuadra) {
                salida.add(horaDistinta(campo, texto.substring(m.start(), m.end()), dias));
            }
        }
        return salida;
    }

    private static Encontrado horaDistinta(String campo, String fragmento, List<DatosEvento.Dia> dias) {
        List<String> inicios = dias.stream().map(DatosEvento.Dia::inicio).distinct().map(FormatoParaPersonas::hora).toList();
        return new Encontrado(Hallazgo.Tipo.HORA_DISTINTA, campo, fragmento, "La sesión empieza a las " + String.join(" o ", inicios));
    }

    // ------------------------------------------------------------------ sedes

    private static List<Encontrado> sedes(String campo, String texto, Set<String> suyas, Collection<String> conocidas) {
        String plano = plano(texto);
        List<String> suyasPlanas = suyas.stream().map(RevisionFlyer::plano).toList();
        List<Encontrado> salida = new ArrayList<>();
        for (String sede : new LinkedHashSet<>(conocidas)) {
            if (sede == null || sede.isBlank()) {
                continue;
            }
            String sedePlana = plano(sede.strip());
            // Un nombre muy corto («Sede») daría falsos positivos, y una sede contenida en una de las
            // anunciadas («Auditorio» en «Auditorio Central») no es otra sede.
            if (sedePlana.length() < 5 || suyasPlanas.stream().anyMatch(s -> s.contains(sedePlana))) {
                continue;
            }
            Matcher m = Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(sedePlana) + "(?![\\p{L}\\d])").matcher(plano);
            if (m.find()) {
                salida.add(new Encontrado(Hallazgo.Tipo.SEDE_DISTINTA, campo, texto.substring(m.start(), m.end()),
                        suyas.isEmpty() ? "La campaña no tiene sede" : "La sede es " + String.join(" o ", suyas)));
            }
        }
        return salida;
    }

    // ------------------------------------------------------------------ contactos

    /** Teléfonos, enlaces, correos, @usuarios y QR de un texto que se pinta en la imagen (FR-029). */
    static List<Encontrado> contactos(String campo, String texto) {
        String plano = plano(texto);
        List<Encontrado> salida = new ArrayList<>();
        List<int[]> ocupados = new ArrayList<>();
        for (Pattern p : List.of(CORREO, ENLACE, USUARIO, TELEFONO, QR)) {
            Matcher m = p.matcher(plano);
            while (m.find()) {
                if (solapa(ocupados, m.start(), m.end())) {
                    continue;
                }
                String literal = texto.substring(m.start(), m.end()).strip();
                if (p == TELEFONO && literal.replaceAll("\\D", "").length() < 7) {
                    continue;
                }
                ocupados.add(new int[] {m.start(), m.end()});
                salida.add(new Encontrado(Hallazgo.Tipo.CONTACTO_EN_IMAGEN, campo, literal, ESPERADO_CONTACTO));
            }
        }
        return salida;
    }

    // ------------------------------------------------------------------ texto

    private static boolean solapa(List<int[]> ocupados, int inicio, int fin) {
        return ocupados.stream().anyMatch(o -> inicio < o[1] && fin > o[0]);
    }

    /** Minúsculas y sin tildes carácter a carácter: las posiciones sirven para cortar el original. */
    private static String plano(String texto) {
        StringBuilder sb = new StringBuilder(texto.length());
        for (char c : texto.toCharArray()) {
            sb.append(switch (Character.toLowerCase(c)) {
                case 'á', 'à', 'ä' -> 'a';
                case 'é', 'è', 'ë' -> 'e';
                case 'í', 'ì', 'ï' -> 'i';
                case 'ó', 'ò', 'ö' -> 'o';
                case 'ú', 'ù', 'ü' -> 'u';
                default -> Character.toLowerCase(c);
            });
        }
        return sb.toString();
    }
}
