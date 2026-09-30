package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Origen;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Fechas escritas a mano en la landing contra los días del evento (FR-010: funciona sin el agente).
 *
 * <p>Reconoce «Jueves 17», «JUE. 17», «Sábado 19 de septiembre de 2026», «19 de septiembre» y
 * «19/09». Por cada una comprueba:
 * <ul>
 *   <li><b>día de la semana</b> contra la fecha: bloqueante. Es el error del 26/09;</li>
 *   <li><b>fecha fuera del evento</b>: bloqueante si describe una sesión (lleva día de la semana
 *       o es una opción del selector), aviso si no («inscripciones hasta el 15»);</li>
 *   <li><b>año</b> distinto del evento, cuando la fecha lo lleva: bloqueante.</li>
 * </ul>
 *
 * <p>Sin mes escrito, vale el del día del evento con ese número; si ninguno lo tiene, el del
 * primer día. La hora y la sede no se miran aquí: tienen demasiadas formas y las revisa el agente.
 */
@Component
public class DetectorFechas implements DetectorIncongruencias {

    private static final Locale ES = Locale.forLanguageTag("es-PE");

    private static final Map<String, DayOfWeek> DIAS = new LinkedHashMap<>();
    private static final Map<String, Integer> MESES = new LinkedHashMap<>();

    static {
        DIAS.put("lunes", DayOfWeek.MONDAY);
        DIAS.put("lun", DayOfWeek.MONDAY);
        DIAS.put("martes", DayOfWeek.TUESDAY);
        DIAS.put("mar", DayOfWeek.TUESDAY);
        DIAS.put("miercoles", DayOfWeek.WEDNESDAY);
        DIAS.put("mie", DayOfWeek.WEDNESDAY);
        DIAS.put("jueves", DayOfWeek.THURSDAY);
        DIAS.put("jue", DayOfWeek.THURSDAY);
        DIAS.put("viernes", DayOfWeek.FRIDAY);
        DIAS.put("vie", DayOfWeek.FRIDAY);
        DIAS.put("sabado", DayOfWeek.SATURDAY);
        DIAS.put("sab", DayOfWeek.SATURDAY);
        DIAS.put("domingo", DayOfWeek.SUNDAY);
        DIAS.put("dom", DayOfWeek.SUNDAY);
        String[] meses = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
                "septiembre", "octubre", "noviembre", "diciembre"};
        for (int i = 0; i < meses.length; i++) {
            MESES.put(meses[i], i + 1);
            MESES.put(meses[i].substring(0, 3), i + 1);
        }
        MESES.put("setiembre", 9);
        MESES.put("set", 9);
        MESES.put("sept", 9);
    }

    private static final String DIA_SEMANA = "(?<ds>" + String.join("|", DIAS.keySet()) + ")\\.?,?";
    private static final String MES = "(?<mes>" + String.join("|", MESES.keySet()) + ")\\.?";
    private static final String ANIO = "(?:,?\\s+(?:de|del)?\\s*(?<anio>20\\d{2}))?";

    /** Con día de la semana: «jueves 17», «jue. 17 de septiembre de 2026». */
    private static final Pattern CON_DIA = Pattern.compile(
            "\\b" + DIA_SEMANA + "\\s+(?<n>\\d{1,2})\\b(?:\\s+(?:de\\s+)?" + MES + ANIO + ")?");
    /**
     * Sin día de la semana: «19 de septiembre», «19 de septiembre de 2026» y también sin «de», que
     * es como lo escriben los héroes de diseño: «16–19 SEPTIEMBRE», «19 SEP».
     */
    private static final Pattern CON_MES = Pattern.compile(
            "\\b(?<n>\\d{1,2})\\s+(?:de\\s+)?" + MES + ANIO + "\\b");
    /** Numérica: «19/09», «19/09/2026». */
    private static final Pattern NUMERICA = Pattern.compile(
            "\\b(?<n>\\d{1,2})/(?<m>\\d{1,2})(?:/(?<anio>20\\d{2}))?\\b");

    @Override
    public List<HallazgoPropuesto> detectar(LandingLeida landing, DatosEvento evento) {
        if (evento.dias().isEmpty()) {
            return List.of();
        }
        Map<String, HallazgoPropuesto> unicos = new LinkedHashMap<>();
        for (LandingLeida.Fragmento f : landing.fragmentos()) {
            boolean esOpcion = landing.opciones().contains(f.texto());
            for (Mencion m : menciones(f.texto())) {
                for (HallazgoPropuesto h : revisar(m, esOpcion, evento)) {
                    unicos.putIfAbsent(h.tipo() + "|" + h.fragmento(), h);
                }
            }
        }
        return List.copyOf(unicos.values());
    }

    /** Qué día del evento cae en cada opción del selector. Lo usa el mapeo sin IA. */
    public Optional<DatosEvento.Dia> diaDeOpcion(String opcion, DatosEvento evento) {
        return menciones(opcion).stream()
                .map(m -> fecha(m, evento))
                .flatMap(Optional::stream)
                .map(evento::dia)
                .flatMap(Optional::stream)
                .findFirst();
    }

    /** Los días del evento que menciona un texto, en orden y sin repetir. Lo usa el detector del día de campaña. */
    public List<DatosEvento.Dia> diasMencionados(String texto, DatosEvento evento) {
        if (evento.dias().isEmpty()) {
            return List.of();
        }
        return menciones(texto).stream()
                .map(m -> fecha(m, evento))
                .flatMap(Optional::stream)
                .map(evento::dia)
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    // ------------------------------------------------------------------ lectura

    /** Una fecha encontrada en el texto. {@code literal} es subcadena exacta del original. */
    record Mencion(String literal, DayOfWeek diaSemana, String palabraDia, int numero, Integer mes,
                   Integer anio) {
    }

    static List<Mencion> menciones(String original) {
        String plano = plano(original);
        List<Mencion> salida = new ArrayList<>();
        List<int[]> ocupados = new ArrayList<>();

        Matcher m = CON_DIA.matcher(plano);
        while (m.find()) {
            ocupados.add(new int[] {m.start(), m.end()});
            salida.add(new Mencion(original.substring(m.start(), m.end()), DIAS.get(m.group("ds")),
                    original.substring(m.start("ds"), m.end("ds")), Integer.parseInt(m.group("n")),
                    m.group("mes") == null ? null : MESES.get(m.group("mes")), entero(m.group("anio"))));
        }
        m = CON_MES.matcher(plano);
        while (m.find()) {
            if (!solapa(ocupados, m.start(), m.end())) {
                ocupados.add(new int[] {m.start(), m.end()});
                salida.add(new Mencion(original.substring(m.start(), m.end()), null, null,
                        Integer.parseInt(m.group("n")), MESES.get(m.group("mes")), entero(m.group("anio"))));
            }
        }
        m = NUMERICA.matcher(plano);
        while (m.find()) {
            int mes = Integer.parseInt(m.group("m"));
            if (!solapa(ocupados, m.start(), m.end()) && mes >= 1 && mes <= 12) {
                salida.add(new Mencion(original.substring(m.start(), m.end()), null, null,
                        Integer.parseInt(m.group("n")), mes, entero(m.group("anio"))));
            }
        }
        return salida;
    }

    /**
     * Minúsculas y sin tildes <b>carácter a carácter</b>: la longitud no cambia, así que las
     * posiciones de un match sirven para cortar el texto original y el fragmento es literal.
     */
    static String plano(String texto) {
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

    // ------------------------------------------------------------------ reglas

    private static List<HallazgoPropuesto> revisar(Mencion m, boolean esOpcion, DatosEvento evento) {
        int anioEvento = evento.dias().getFirst().fecha().getYear();
        if (m.anio() != null && m.anio() != anioEvento) {
            return List.of(new HallazgoPropuesto(Tipo.ANIO_INCORRECTO, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                    m.literal(), "El evento es en " + anioEvento,
                    m.literal().replace(String.valueOf(m.anio()), String.valueOf(anioEvento))));
        }

        Optional<LocalDate> fecha = fecha(m, evento);
        if (fecha.isEmpty()) {
            return List.of(new HallazgoPropuesto(Tipo.FECHA_FUERA_DEL_EVENTO, Severidad.BLOQUEANTE,
                    Origen.DETERMINISTA, m.literal(), "Esa fecha no existe en el calendario",
                    "Revisa el número del día o el mes"));
        }
        LocalDate f = fecha.get();
        List<HallazgoPropuesto> salida = new ArrayList<>();
        boolean describeSesion = esOpcion || m.diaSemana() != null;

        if (m.diaSemana() != null && f.getDayOfWeek() != m.diaSemana()) {
            salida.add(new HallazgoPropuesto(Tipo.DIA_SEMANA_INCORRECTO, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                    m.literal(), "El " + largo(f) + " es " + nombre(f.getDayOfWeek()),
                    sugerenciaDiaSemana(m, f, evento)));
        } else if (evento.dia(f).isEmpty() && mesSinDias(f, evento)) {
            // Un mes en el que el evento no tiene ningún día: casi siempre es la landing de otra
            // edición («16–19 SEPTIEMBRE» en un evento de octubre). Bloquea; si es a propósito
            // («inscripciones hasta el 30 de septiembre»), se descarta con motivo.
            salida.add(new HallazgoPropuesto(Tipo.MES_INCORRECTO, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                    m.literal(), "Los días del evento son " + diasDelEvento(evento),
                    "Usa las fechas del evento; si esta fecha es a propósito, descártalo con el motivo"));
        } else if (evento.dia(f).isEmpty()) {
            salida.add(new HallazgoPropuesto(Tipo.FECHA_FUERA_DEL_EVENTO,
                    describeSesion ? Severidad.BLOQUEANTE : Severidad.AVISO, Origen.DETERMINISTA,
                    m.literal(), "Los días del evento son " + diasDelEvento(evento),
                    describeSesion ? "Usa uno de los días del evento" : "Confirma que esta fecha es intencional"));
        }
        return salida;
    }

    /**
     * Si la fecha es del evento, el que sobra es el día de la semana: se cambia la palabra. Si no,
     * y algún día del evento cae en ese día de la semana, lo más probable es que el número esté mal.
     */
    private static String sugerenciaDiaSemana(Mencion m, LocalDate f, DatosEvento evento) {
        if (evento.dia(f).isPresent()) {
            return m.literal().replace(m.palabraDia(), conFormaDe(m.palabraDia(), f.getDayOfWeek()));
        }
        return evento.dias().stream()
                .filter(d -> d.fecha().getDayOfWeek() == m.diaSemana())
                .findFirst()
                .map(d -> m.literal().replaceFirst("\\b" + m.numero() + "\\b",
                        String.valueOf(d.fecha().getDayOfMonth())))
                .orElse(m.literal().replace(m.palabraDia(), conFormaDe(m.palabraDia(), f.getDayOfWeek())));
    }

    private static Optional<LocalDate> fecha(Mencion m, DatosEvento evento) {
        Integer mes = m.mes();
        Integer anio = m.anio();
        if (mes == null) {
            mes = evento.dias().stream().map(DatosEvento.Dia::fecha)
                    .filter(d -> d.getDayOfMonth() == m.numero())
                    .findFirst()
                    .orElse(evento.dias().getFirst().fecha())
                    .getMonthValue();
        }
        if (anio == null) {
            int mesFinal = mes;
            anio = evento.dias().stream().map(DatosEvento.Dia::fecha)
                    .filter(d -> d.getMonthValue() == mesFinal)
                    .findFirst()
                    .orElse(evento.dias().getFirst().fecha())
                    .getYear();
        }
        try {
            return Optional.of(LocalDate.of(anio, mes, m.numero()));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------ arreglar

    private static final String[] NOMBRES_MES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
            "agosto", "septiembre", "octubre", "noviembre", "diciembre"};

    /**
     * El mismo texto con otra fecha y en su mismo estilo, para el botón «Arreglar»: «Vie. 18» →
     * «Mié. 30», «Sábado 19 de septiembre» → «Miércoles 30 de septiembre», «19/09» → «30/09». Lo que
     * no es una fecha que este detector reconozca se devuelve tal cual.
     */
    public static String reescribir(String literal, LocalDate destino) {
        String plano = plano(literal);
        List<int[]> tramos = new ArrayList<>();
        List<String> textos = new ArrayList<>();
        Matcher m = CON_DIA.matcher(plano);
        if (!m.find()) {
            m = CON_MES.matcher(plano);
            if (!m.find()) {
                m = NUMERICA.matcher(plano);
                if (!m.find()) {
                    return literal;
                }
                cambiar(m, "m", literal, n -> conCeros(n, destino.getMonthValue()), tramos, textos);
            }
        }
        Matcher encontrado = m;
        if (grupo(encontrado, "ds")) {
            cambiar(encontrado, "ds", literal, p -> conFormaDe(p, destino.getDayOfWeek()), tramos, textos);
        }
        cambiar(encontrado, "n", literal, n -> conCeros(n, destino.getDayOfMonth()), tramos, textos);
        if (grupo(encontrado, "mes")) {
            cambiar(encontrado, "mes", literal, p -> mesConFormaDe(p, destino.getMonthValue()), tramos, textos);
        }
        if (grupo(encontrado, "anio")) {
            cambiar(encontrado, "anio", literal, a -> String.valueOf(destino.getYear()), tramos, textos);
        }
        // De atrás hacia adelante: así las posiciones de los tramos anteriores no se mueven.
        List<Integer> orden = new ArrayList<>();
        for (int i = 0; i < tramos.size(); i++) {
            orden.add(i);
        }
        orden.sort((a, b) -> tramos.get(b)[0] - tramos.get(a)[0]);
        StringBuilder salida = new StringBuilder(literal);
        for (int i : orden) {
            salida.replace(tramos.get(i)[0], tramos.get(i)[1], textos.get(i));
        }
        return salida.toString();
    }

    private static boolean grupo(Matcher m, String nombre) {
        try {
            return m.group(nombre) != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void cambiar(Matcher m, String grupo, String literal, java.util.function.UnaryOperator<String> nuevo,
                                List<int[]> tramos, List<String> textos) {
        if (m.group(grupo) == null) {
            return;
        }
        tramos.add(new int[] {m.start(grupo), m.end(grupo)});
        textos.add(nuevo.apply(literal.substring(m.start(grupo), m.end(grupo))));
    }

    /** «08» sigue teniendo dos cifras; «8», una. */
    private static String conCeros(String original, int valor) {
        return original.length() == 2 && original.startsWith("0") ? String.format("%02d", valor) : String.valueOf(valor);
    }

    /** «septiembre» → «octubre», «SEP» → «OCT», «setiembre» se queda en setiembre si sigue siendo el 9. */
    static String mesConFormaDe(String palabra, int mes) {
        String p = plano(palabra);
        String nuevo;
        if (mes == 9 && p.startsWith("set")) {
            nuevo = p.length() <= 4 ? p : "setiembre";
        } else if (mes == 9 && p.equals("sept")) {
            nuevo = "sept";
        } else {
            nuevo = p.length() <= 4 ? NOMBRES_MES[mes - 1].substring(0, 3) : NOMBRES_MES[mes - 1];
        }
        if (palabra.equals(palabra.toUpperCase(ES))) {
            return nuevo.toUpperCase(ES);
        }
        if (Character.isUpperCase(palabra.charAt(0))) {
            return Character.toUpperCase(nuevo.charAt(0)) + nuevo.substring(1);
        }
        return nuevo;
    }

    // ------------------------------------------------------------------ texto

    /** «JUE.» → «VIE.», «Jueves» → «Viernes», «jue» → «vie»: misma longitud y capitalización. */
    static String conFormaDe(String palabra, DayOfWeek dia) {
        boolean corto = plano(palabra).length() <= 3;
        String nuevo = (corto ? dia.getDisplayName(TextStyle.SHORT, ES) : dia.getDisplayName(TextStyle.FULL, ES))
                .replace(".", "");
        if (palabra.equals(palabra.toUpperCase(ES))) {
            return nuevo.toUpperCase(ES);
        }
        if (Character.isUpperCase(palabra.charAt(0))) {
            return Character.toUpperCase(nuevo.charAt(0)) + nuevo.substring(1);
        }
        return nuevo;
    }

    private static String nombre(DayOfWeek dia) {
        return dia.getDisplayName(TextStyle.FULL, ES);
    }

    private static String largo(LocalDate f) {
        return f.getDayOfMonth() + " de " + f.getMonth().getDisplayName(TextStyle.FULL, ES) + " de " + f.getYear();
    }

    private static String diasDelEvento(DatosEvento evento) {
        return String.join(", ", evento.dias().stream()
                .map(d -> nombre(d.fecha().getDayOfWeek()) + " " + largo(d.fecha()))
                .toList());
    }

    private static boolean mesSinDias(LocalDate f, DatosEvento evento) {
        return evento.dias().stream().noneMatch(d -> d.fecha().getYear() == f.getYear()
                && d.fecha().getMonth() == f.getMonth());
    }

    private static boolean solapa(List<int[]> ocupados, int inicio, int fin) {
        return ocupados.stream().anyMatch(o -> inicio < o[1] && fin > o[0]);
    }

    private static Integer entero(String s) {
        return s == null ? null : Integer.valueOf(s);
    }
}
