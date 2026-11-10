package com.renaser.crm.renaser_crm.agentes.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * El Validador (spec 028, regla 4): reglas <b>puras</b>, sin IA, sin Spring y sin base, que deciden si el texto del analista
 * se puede dar por bueno. Lo que se salta una regla queda {@code BLOQUEADO} o en {@code REVISION}; solo un texto que
 * las pasa todas queda {@code AUTOMATICO}.
 *
 * <p>Reglas, de la más grave a la menos:
 * <ol>
 *   <li>{@link Regla#DATO_PERSONAL}: teléfonos (9 dígitos o más seguidos) y correos. Nunca se copian al detalle.</li>
 *   <li>{@link Regla#INGRESOS_EN_GRATUITO}: un evento gratuito no habla de ingresos, soles ni recaudación.</li>
 *   <li>{@link Regla#CIFRA_NO_CALCULADA}: <b>cada número</b> del texto existe en las cifras o el desglose del contexto.
 *       Tolera «12 %», «12%», «S/ 1 200.00», «1,200» y «1.200». Ignora las fechas del período, los números de lista
 *       («1.»), el año del período y lo que forma parte del nombre del alcance.</li>
 *   <li>{@link Regla#LARGO_EXCEDIDO}: 1200 caracteres como máximo (revisión).</li>
 *   <li>{@link Regla#FUERA_DE_ALCANCE}: nombra el alcance y la semana de la tarea (revisión).</li>
 *   <li>{@link Regla#FALTA_INGRESOS}: el evento de pago habla de ingresos (revisión).</li>
 * </ol>
 */
public final class Validador {

    public static final int LARGO_MAXIMO = 1200;

    private static final String[] MESES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "setiembre", "octubre", "noviembre", "diciembre"};
    private static final String MES = "(enero|febrero|marzo|abril|mayo|junio|julio|agosto|se[pt]iembre|octubre|noviembre|diciembre)";

    private static final Pattern CORREO = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern POSIBLE_TELEFONO = Pattern.compile("\\+?\\d(?:[ .-]?\\d){8,}");
    private static final Pattern INGRESOS = Pattern.compile(
            "\\bingresos\\b|\\brecaud\\w*|\\bfactur\\w*|\\bsoles\\b|\\bganancias?\\b|\\bcobrad\\w*|\\bmonto\\b|(?<![a-z])s/");
    private static final Pattern MARCA_DE_LISTA = Pattern.compile("(?m)^[ \\t]*(?:[-*][ \\t]+)?\\d{1,2}[.)][ \\t]+");
    private static final Pattern FECHA_ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern FECHA_RANGO = Pattern.compile(
            "\\b(\\d{1,2})\\s+(?:al|a|y|-|–)\\s+(\\d{1,2})\\s+de\\s+" + MES + "(?:\\s+(?:de|del)\\s+(\\d{4}))?\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FECHA_CON_MES = Pattern.compile(
            "\\b(\\d{1,2})\\s+de\\s+" + MES + "(?:\\s+(?:de|del)\\s+(\\d{4}))?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FECHA_BARRA = Pattern.compile("\\b(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?\\b");
    private static final Pattern NUMERO = Pattern.compile(
            "\\d{1,3}(?:[ \\u00a0]\\d{3})+(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)*");

    /**
     * Lo que se sabe de la tarea y de su contexto.
     *
     * @param nombre   el nombre del alcance (evento, proyecto o cuenta)
     * @param desde    primer día del período, fecha de Lima
     * @param hasta    último día del período, fecha de Lima
     * @param numeros  todos los números del contexto: cifras y filas del desglose
     */
    public record Alcance(String nombre, LocalDate desde, LocalDate hasta, Acceso acceso, Collection<BigDecimal> numeros) {
        public Alcance {
            numeros = List.copyOf(numeros);
        }
    }

    public Validacion validar(String texto, Alcance alcance) {
        if (texto == null || texto.isBlank()) {
            return new Validacion(ResultadoValidacion.BLOQUEADO, Regla.TEXTO_VACIO, null);
        }
        Set<Regla> falladas = new LinkedHashSet<>();
        String detalle = null;
        String detalleCifra = null;

        if (tieneDatoPersonal(texto)) {
            falladas.add(Regla.DATO_PERSONAL);
        }
        String normalizado = normalizar(texto);
        if (alcance.acceso() == Acceso.GRATIS && INGRESOS.matcher(normalizado).find()) {
            falladas.add(Regla.INGRESOS_EN_GRATUITO);
        }
        Revision revision = revisarNumeros(texto, alcance);
        if (!revision.sobrantes().isEmpty()) {
            falladas.add(Regla.CIFRA_NO_CALCULADA);
            detalleCifra = "Números sin cifra en el contexto: " + String.join(", ", revision.sobrantes());
        }
        if (texto.length() > LARGO_MAXIMO) {
            falladas.add(Regla.LARGO_EXCEDIDO);
            detalle = texto.length() + " caracteres; el máximo es " + LARGO_MAXIMO;
        }
        boolean nombraAlcance = normalizado.contains(normalizar(alcance.nombre()));
        boolean nombraSemana = revision.mencionaPeriodo() || normalizado.contains("semana");
        if (!nombraAlcance || !nombraSemana) {
            falladas.add(Regla.FUERA_DE_ALCANCE);
        }
        if (alcance.acceso() == Acceso.PAGO && !normalizado.contains("ingreso")) {
            falladas.add(Regla.FALTA_INGRESOS);
        }

        Regla decisiva = falladas.stream()
                .filter(r -> r.resultado() == ResultadoValidacion.BLOQUEADO).findFirst()
                .or(() -> falladas.stream().findFirst()).orElse(null);
        if (decisiva == null) {
            return Validacion.ok();
        }
        String det = switch (decisiva) {
            case CIFRA_NO_CALCULADA -> detalleCifra;
            case LARGO_EXCEDIDO -> detalle;
            default -> null;
        };
        return new Validacion(decisiva.resultado(), decisiva, det);
    }

    /** Los números de un texto que no están en el contexto (misma lectura que {@link #validar}); lo usa el validador de propuestas. */
    public List<String> numerosSobrantes(String texto, Alcance alcance) {
        return revisarNumeros(texto, alcance).sobrantes();
    }

    // ----------------------------------------------------------------- datos personales

    public static boolean tieneDatoPersonal(String texto) {
        if (CORREO.matcher(texto).find()) {
            return true;
        }
        Matcher m = POSIBLE_TELEFONO.matcher(texto);
        while (m.find()) {
            long digitos = m.group().chars().filter(Character::isDigit).count();
            // Una fecha ISO («2026-11-02») tiene 8 dígitos y no llega; un número de teléfono tiene 9 o más.
            if (digitos >= 9) {
                return true;
            }
        }
        return false;
    }

    // ----------------------------------------------------------------- cifras

    private record Revision(List<String> sobrantes, boolean mencionaPeriodo) {
    }

    private Revision revisarNumeros(String texto, Alcance a) {
        String t = texto;
        if (a.nombre() != null && !a.nombre().isBlank()) {
            t = Pattern.compile(Pattern.quote(a.nombre().strip()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                    .matcher(t).replaceAll(" ");
        }
        t = MARCA_DE_LISTA.matcher(t).replaceAll("");
        boolean[] periodo = {false};
        t = quitarFechas(t, FECHA_ISO, m -> fechaDelPeriodo(a, m.group(1), m.group(2), m.group(3)), periodo);
        t = quitarFechas(t, FECHA_RANGO, m -> rangoDelPeriodo(a, m), periodo);
        t = quitarFechas(t, FECHA_CON_MES, m -> fechaDelPeriodo(a, m.group(3), mes(m.group(2)), m.group(1)), periodo);
        t = quitarFechas(t, FECHA_BARRA, m -> fechaDelPeriodo(a, m.group(3), m.group(2), m.group(1)), periodo);

        List<String> sobrantes = new ArrayList<>();
        Matcher m = NUMERO.matcher(t);
        while (m.find()) {
            String token = m.group();
            if (esAnioDelPeriodo(token, a) || existe(token, a.numeros())) {
                continue;
            }
            if (token.matches(".*[ \\u00a0].*") && partesExisten(token, a)) {
                continue;
            }
            sobrantes.add(token.strip());
        }
        return new Revision(sobrantes, periodo[0]);
    }

    private static boolean partesExisten(String token, Alcance a) {
        for (String parte : token.split("[ \\u00a0]+")) {
            if (!esAnioDelPeriodo(parte, a) && !existe(parte, a.numeros())) {
                return false;
            }
        }
        return true;
    }

    private static boolean esAnioDelPeriodo(String token, Alcance a) {
        return token.matches("\\d{4}") && (Integer.parseInt(token) == a.desde().getYear()
                || Integer.parseInt(token) == a.hasta().getYear());
    }

    /** Quita del texto las fechas que caen en el período; deja las demás (sus números se revisan como cifras). */
    private static String quitarFechas(String texto, Pattern patron, Function<Matcher, Boolean> dentro,
                                       boolean[] periodo) {
        Matcher m = patron.matcher(texto);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            boolean es = dentro.apply(m);
            periodo[0] |= es;
            m.appendReplacement(sb, es ? " " : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean rangoDelPeriodo(Alcance a, Matcher m) {
        String mes = mes(m.group(3));
        return fechaDelPeriodo(a, m.group(4), mes, m.group(1)) && fechaDelPeriodo(a, m.group(4), mes, m.group(2));
    }

    private static String mes(String nombre) {
        String n = normalizar(nombre).replace("septiembre", "setiembre");
        for (int i = 0; i < MESES.length; i++) {
            if (MESES[i].equals(n)) {
                return String.valueOf(i + 1);
            }
        }
        return "0";
    }

    /** {@code anio} puede ser nulo o de dos cifras: entonces se prueba con el año en que empieza y en que termina el período. */
    private static boolean fechaDelPeriodo(Alcance a, String anio, String mes, String dia) {
        try {
            int m = Integer.parseInt(mes);
            int d = Integer.parseInt(dia);
            List<Integer> anios = new ArrayList<>();
            if (anio != null) {
                int y = Integer.parseInt(anio);
                anios.add(y < 100 ? 2000 + y : y);
            } else {
                anios.add(a.desde().getYear());
                anios.add(a.hasta().getYear());
            }
            for (int y : anios) {
                LocalDate f = LocalDate.of(y, m, d);
                if (!f.isBefore(a.desde()) && !f.isAfter(a.hasta())) {
                    return true;
                }
            }
            return false;
        } catch (NumberFormatException | DateTimeException e) {
            return false;
        }
    }

    /** ¿Existe el número (en cualquiera de sus lecturas) entre los del contexto, con o sin redondeo? */
    private static boolean existe(String token, Collection<BigDecimal> permitidos) {
        for (BigDecimal lectura : lecturas(token)) {
            for (BigDecimal permitido : permitidos) {
                if (permitido.compareTo(lectura) == 0) {
                    return true;
                }
                int escala = Math.max(lectura.scale(), 0);
                if (permitido.scale() > escala && (permitido.setScale(escala, RoundingMode.HALF_UP).compareTo(lectura) == 0
                        || permitido.setScale(escala, RoundingMode.DOWN).compareTo(lectura) == 0)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Un «1,200» puede ser mil doscientos o uno coma dos: se prueban las dos lecturas. */
    static List<BigDecimal> lecturas(String token) {
        String limpio = token.replaceAll("[ \\u00a0]", "");
        List<String> candidatos = new ArrayList<>();
        boolean coma = limpio.contains(",");
        boolean punto = limpio.contains(".");
        if (coma && punto) {
            boolean decimalEsComa = limpio.lastIndexOf(',') > limpio.lastIndexOf('.');
            candidatos.add(decimalEsComa ? limpio.replace(".", "").replace(',', '.') : limpio.replace(",", ""));
        } else if (coma || punto) {
            char sep = coma ? ',' : '.';
            String s = String.valueOf(sep);
            long veces = limpio.chars().filter(c -> c == sep).count();
            if (veces == 1) {
                candidatos.add(limpio.replace(sep, '.'));
                if (limpio.matches("\\d{1,3}" + Pattern.quote(s) + "\\d{3}")) {
                    candidatos.add(limpio.replace(s, ""));
                }
            } else if (limpio.matches("\\d{1,3}(" + Pattern.quote(s) + "\\d{3})+")) {
                candidatos.add(limpio.replace(s, ""));
            }
        } else {
            candidatos.add(limpio);
        }
        List<BigDecimal> lecturas = new ArrayList<>();
        for (String c : candidatos) {
            try {
                lecturas.add(new BigDecimal(c));
            } catch (NumberFormatException e) {
                // Un token raro (por ejemplo «1,2,3»): no tiene lectura y por eso se reporta como sobrante.
            }
        }
        return lecturas;
    }

    private static String normalizar(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
