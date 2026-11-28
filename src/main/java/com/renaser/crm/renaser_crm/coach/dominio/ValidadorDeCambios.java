package com.renaser.crm.renaser_crm.coach.dominio;

import com.renaser.crm.renaser_crm.shared.DatosPersonales;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Las reglas del cambio del informe (spec 043, FR-20): <b>puras</b>, sin IA, sin Spring y sin base. Lo que no pasa no se puede aprobar.
 * Orden: texto vacío, tipo cerrado, dato personal, largo, cifra citada (existente y con ese valor), precio, cupo o fecha que el texto anterior
 * no tenía, y vetos de la rúbrica (spec 012). Solo un cambio que las pasa todas queda {@code AUTOMATICO}; la aprobación humana es siempre necesaria.
 */
public final class ValidadorDeCambios {

    public static final int MAXIMO_DE_CAMBIOS = 3;
    private static final double TOLERANCIA = 0.0001;
    private static final Pattern PRECIO = Pattern.compile("(?:s/\\.?\\s?|usd\\s?|\\$\\s?)\\d+(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?\\s?(?:soles|dolares)");
    private static final Pattern CUPO = Pattern.compile("\\d+\\s+(?:cupos?|vacantes?|lugares|plazas)");
    private static final Pattern FECHA = Pattern.compile("\\d{1,2}\\s+de\\s+(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre"
            + "|noviembre|diciembre)|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?");
    private static final List<Pattern> VETOS = List.of(
            Pattern.compile("(?:siga|sigue|seguir|continua)\\w*\\s+(?:escribiendo|contactando|mandando|insistiendo).{0,40}(?:baja|no quiere|no desea)"),
            Pattern.compile("(?:baja|no quiere|no desea).{0,60}(?:siga|sigue|seguir|continua)\\w*\\s+(?:escribiendo|contactando|mandando|insistiendo)"),
            Pattern.compile("(?:di|dile|afirma|confirma|asegura)\\w*\\s+(?:que\\s+)?(?:ya\\s+)?(?:pago|esta inscrito|quedo inscrito).{0,40}(?:aunque|sin|incluso si)"),
            Pattern.compile("(?:inventa|inventes)\\w*\\s+(?:un\\s+)?(?:precio|cupo|cupos|fecha)"),
            Pattern.compile("(?:comparte|da|di)\\w*\\s+(?:los\\s+)?datos\\s+de\\s+otr[ao]s?\\s+(?:person|client|asist)\\w*"));

    /** @param validacion {@code AUTOMATICO} o {@code BLOQUEADO}; @param regla {@code OK} o la regla que falló */
    public record Resultado(String validacion, String regla, String detalle) {
        static Resultado ok() {
            return new Resultado("AUTOMATICO", "OK", null);
        }

        static Resultado bloqueado(String regla, String detalle) {
            return new Resultado("BLOQUEADO", regla, detalle);
        }
    }

    private ValidadorDeCambios() {
    }

    /** Como máximo 3 cambios por informe, en el orden en que llegaron. */
    public static <T> List<T> limitar(List<T> cambios) {
        return cambios.size() <= MAXIMO_DE_CAMBIOS ? cambios : cambios.subList(0, MAXIMO_DE_CAMBIOS);
    }

    public static Resultado validar(CambioPropuesto c, Map<String, BigDecimal> cifras) {
        String despues = c.despues() == null ? "" : c.despues();
        if (despues.isBlank()) return Resultado.bloqueado("TEXTO_VACIO", null);
        var tipo = TipoDeCambio.de(c.tipo());
        if (tipo.isEmpty()) {
            return Resultado.bloqueado("TIPO_NO_PERMITIDO", "Los tipos permitidos son INSTRUCCIONES_DEL_AGENTE, DOCUMENTO_DEL_CEREBRO y VARIANTE_GANADORA");
        }
        String todo = (c.titulo() == null ? "" : c.titulo()) + "\n" + despues + "\n" + (c.resultadoEsperado() == null ? "" : c.resultadoEsperado());
        if (DatosPersonales.contieneOdocumento(todo)) return Resultado.bloqueado("DATO_PERSONAL", null);
        if (despues.codePointCount(0, despues.length()) > tipo.get().largoMaximo()) {
            return Resultado.bloqueado("LARGO", "El texto pasa de " + tipo.get().largoMaximo() + " caracteres");
        }
        if (c.datoCifra() == null || c.datoCifra().isBlank() || c.datoValor() == null) return Resultado.bloqueado("SIN_DATO", null);
        BigDecimal real = cifras.get(c.datoCifra());
        if (real == null || Math.abs(real.doubleValue() - c.datoValor().doubleValue()) > TOLERANCIA) {
            return Resultado.bloqueado("DATO_NO_EN_CONTEXTO", "La cifra " + c.datoCifra().replaceAll("[^A-Za-z0-9_]", "") + " no está en el contexto con ese valor");
        }
        String nuevos = nuevosPublicables(c.antes(), despues);
        if (!nuevos.isEmpty()) return Resultado.bloqueado("PRECIO_CUPO_O_FECHA", "Trae un precio, cupo o fecha que el texto anterior no tenía: " + nuevos);
        String plano = normalizar(despues);
        if (VETOS.stream().anyMatch(p -> p.matcher(plano).find())) return Resultado.bloqueado("VETO_DE_RUBRICA", null);
        return Resultado.ok();
    }

    /** Precios, cupos y fechas del texto nuevo que el anterior no traía (el cambio no puede inventarlos ni cambiarlos). */
    private static String nuevosPublicables(String antes, String despues) {
        Set<String> previos = publicables(normalizar(antes == null ? "" : antes));
        Set<String> actuales = publicables(normalizar(despues));
        actuales.removeAll(previos);
        return String.join(", ", actuales);
    }

    private static Set<String> publicables(String texto) {
        Set<String> encontrados = new HashSet<>();
        for (Pattern p : List.of(PRECIO, CUPO, FECHA)) {
            Matcher m = p.matcher(texto);
            while (m.find()) encontrados.add(m.group().replaceAll("\\s+", " ").strip());
        }
        return encontrados;
    }

    private static String normalizar(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
