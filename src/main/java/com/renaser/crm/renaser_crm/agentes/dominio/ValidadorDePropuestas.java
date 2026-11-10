package com.renaser.crm.renaser_crm.agentes.dominio;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Las reglas del Validador para las propuestas de mejora (spec 032, FR-005): <b>puras</b>, sin IA, sin Spring y sin base.
 *
 * <ol>
 *   <li>{@link Regla#DATO_PERSONAL}: teléfonos o correos en el texto (bloquea).</li>
 *   <li>{@link Regla#TIPO_NO_PERMITIDO}: el tipo no es de {@link TipoDePropuesta} (bloquea).</li>
 *   <li>{@link Regla#SIN_DATO}: no trae el dato que la respalda (bloquea).</li>
 *   <li>{@link Regla#DATO_NO_EN_CONTEXTO}: la cifra del dato no existe en el contexto o su valor no es el que el CRM
 *       calculó (bloquea).</li>
 *   <li>{@link Regla#CIFRA_NO_CALCULADA}: el texto trae un número que no está en el contexto (bloquea).</li>
 *   <li>{@link Regla#POCA_EVIDENCIA}: la muestra es menor al mínimo (revisión).</li>
 *   <li>{@link Regla#IMPLICA_ACCION_DE_PERSONA}: implica gastar, publicar o cambiar precios (revisión: la ejecuta una
 *       persona; la bandeja nunca ejecuta nada sola).</li>
 * </ol>
 * Solo una propuesta que las pasa todas queda {@code AUTOMATICO}.
 */
public final class ValidadorDePropuestas {

    private static final double TOLERANCIA = 0.0001;
    private static final Pattern ACCION_DE_PERSONA = Pattern.compile(
            "\\bgast\\w*|\\binvert\\w*|\\binversi\\w*|\\bpresupuesto|\\bpublic\\w*|\\bprecio\\w*|\\bdescuento\\w*|\\btarifa\\w*"
                    + "|\\bcobr\\w*|\\banunci\\w*|\\bpromocion\\w*");
    private static final String VISITAS = "visitasLanding";
    private static final String REGISTROS = "registros";

    private final Validador validador = new Validador();

    /** Lo que propone la IA, tal cual llega (nada está garantizado todavía). */
    public record Borrador(String tipo, String cambio, String datoCifra, BigDecimal datoValor, String cifraObjetivo,
                           String resultadoEsperado) {
    }

    /** @param pocaEvidencia la muestra del contexto es menor al mínimo (se muestra aparte de la regla decisiva) */
    public record Dictamen(Validacion validacion, boolean pocaEvidencia) {
    }

    /**
     * @param cifras   las cifras del contexto, tal como las calculó el CRM
     * @param alcance  la marca y la semana, y todos los números del contexto, para revisar los números del texto
     */
    public Dictamen validar(Borrador b, Map<String, BigDecimal> cifras, Validador.Alcance alcance,
                            CriteriosDeEvidencia criterios) {
        boolean poca = !criterios.muestraSuficiente(cifras.get(VISITAS), cifras.get(REGISTROS));
        String texto = ((b.cambio() == null ? "" : b.cambio()) + "\n" + (b.resultadoEsperado() == null ? "" : b.resultadoEsperado())).strip();

        if (texto.isBlank()) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.TEXTO_VACIO, null), poca);
        }
        if (Validador.tieneDatoPersonal(texto)) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.DATO_PERSONAL, null), poca);
        }
        if (TipoDePropuesta.de(b.tipo()).isEmpty()) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.TIPO_NO_PERMITIDO,
                    "Los tipos permitidos son CUENTA_O_DIA, MENSAJE_O_LANDING y RECUPERAR_INTERESADOS"), poca);
        }
        if (b.datoCifra() == null || b.datoCifra().isBlank() || b.datoValor() == null) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.SIN_DATO, null), poca);
        }
        BigDecimal real = cifras.get(b.datoCifra());
        if (real == null || Math.abs(real.doubleValue() - b.datoValor().doubleValue()) > TOLERANCIA) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.DATO_NO_EN_CONTEXTO,
                    "La cifra " + limpio(b.datoCifra()) + " no está en el contexto con ese valor"), poca);
        }
        if (b.cifraObjetivo() != null && !b.cifraObjetivo().isBlank() && !cifras.containsKey(b.cifraObjetivo())) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.DATO_NO_EN_CONTEXTO,
                    "La cifra objetivo " + limpio(b.cifraObjetivo()) + " no está en el contexto"), poca);
        }
        var sobrantes = validador.numerosSobrantes(texto, alcance);
        if (!sobrantes.isEmpty()) {
            return new Dictamen(new Validacion(ResultadoValidacion.BLOQUEADO, Regla.CIFRA_NO_CALCULADA,
                    "Números sin cifra en el contexto: " + String.join(", ", sobrantes)), poca);
        }

        Set<Regla> revision = new LinkedHashSet<>();
        if (poca) {
            revision.add(Regla.POCA_EVIDENCIA);
        }
        if (ACCION_DE_PERSONA.matcher(normalizar(texto)).find()) {
            revision.add(Regla.IMPLICA_ACCION_DE_PERSONA);
        }
        if (revision.isEmpty()) {
            return new Dictamen(Validacion.ok(), false);
        }
        Regla decisiva = revision.iterator().next();
        return new Dictamen(new Validacion(ResultadoValidacion.REVISION, decisiva, null), poca);
    }

    /** El nombre de una cifra ya revisado: solo letras y dígitos, para que el detalle nunca lleve un texto largo. */
    private static String limpio(String nombre) {
        String s = nombre.replaceAll("[^A-Za-z0-9_]", "");
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private static String normalizar(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
