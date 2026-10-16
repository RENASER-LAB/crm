package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.util.Locale;
import java.util.Set;

/**
 * Qué hace una cuenta con un mensaje directo y de qué campaña es lo que ofrece (specs/016-proposito-por-cuenta).
 *
 * <p>Es el espejo, en Java, del {@code ResolutorDeFlujo} del portero ({@code portero/dominio/proposito.py}). Los dos
 * pasan los mismos casos de {@code specs/016-proposito-por-cuenta/contracts/resolucion-casos.json}: si uno cambia,
 * el otro tiene que cambiar igual. El CRM lo usa para el simulador y para los avisos del editor; el portero, para
 * actuar. <b>Falla seguro</b>: ante un tipo desconocido, una cuenta no válida o un {@code EVENTO} sin campaña, el
 * flujo es {@code NINGUNO} (el bot no se llama).
 */
public final class ResolucionDeFlujo {

    public static final String NINGUNO = "NINGUNO";
    public static final String EVENTO = "EVENTO";
    public static final String GENERICO = "GENERICO";
    public static final String SOLO_ENLACE = "SOLO_ENLACE";
    public static final String HUMANO = "HUMANO";
    public static final Set<String> TIPOS = Set.of(NINGUNO, EVENTO, GENERICO, SOLO_ENLACE, HUMANO);

    public static final String MODO_CUENTA = "CUENTA";
    public static final String MODO_EXPLICITA = "EXPLICITA";
    public static final String MODO_NINGUNA = "NINGUNA";

    public static final String DE_REGLA = "REGLA";
    public static final String DE_CUENTA = "CUENTA";
    public static final String DE_NINGUNA = "NINGUNA";

    private ResolucionDeFlujo() {
    }

    /** El propósito de la cuenta tal como el catálogo lo publica. {@code campana} es el código, o null. */
    public record CuentaProposito(String tipo, boolean valido, String campana) {
    }

    /** La campaña de una regla: su modo y, si es explícita, el código. */
    public record ReglaCampana(String modo, String campana) {
    }

    /** La campaña que se ofrece y de dónde sale ({@code REGLA} o {@code CUENTA}). */
    public record Campana(String codigo, String origen) {
    }

    /** Lo que se hace: el tipo, la campaña (o null) y de dónde sale. */
    public record Flujo(String tipo, String campana, String origen) {
    }

    private static String tipoDe(CuentaProposito c) {
        if (c == null || c.tipo() == null) return NINGUNO;
        String t = c.tipo().strip().toUpperCase(Locale.ROOT);
        return TIPOS.contains(t) ? t : NINGUNO;
    }

    private static String limpio(String codigo) {
        return codigo == null || codigo.isBlank() ? null : codigo.strip();
    }

    /** La campaña propia de la cuenta: solo cuando es válida y su propósito la usa (EVENTO o SOLO_ENLACE). */
    static String campanaDeCuenta(CuentaProposito c) {
        if (c == null || !c.valido()) return null;
        String t = tipoDe(c);
        return EVENTO.equals(t) || SOLO_ENLACE.equals(t) ? limpio(c.campana()) : null;
    }

    /** La campaña con que actúa una regla en esta cuenta; null si ninguna. */
    public static Campana campanaEfectiva(ReglaCampana regla, CuentaProposito cuenta) {
        if (regla == null || regla.modo() == null) return null;
        switch (regla.modo()) {
            case MODO_CUENTA: {
                String c = campanaDeCuenta(cuenta);
                return c == null ? null : new Campana(c, DE_CUENTA);
            }
            case MODO_EXPLICITA: {
                String c = limpio(regla.campana());
                return c == null ? null : new Campana(c, DE_REGLA);
            }
            default:
                return null;
        }
    }

    /** Qué hace la cuenta con un mensaje directo que ninguna regla atendió. */
    public static Flujo flujoDeCuenta(CuentaProposito cuenta) {
        String tipo = tipoDe(cuenta);
        if (cuenta == null || !cuenta.valido() || NINGUNO.equals(tipo)) return new Flujo(NINGUNO, null, DE_NINGUNA);
        String campana = campanaDeCuenta(cuenta);
        if (EVENTO.equals(tipo) && campana == null) return new Flujo(NINGUNO, null, DE_NINGUNA);
        return new Flujo(tipo, campana, DE_CUENTA);
    }

    /**
     * Qué hace la cuenta cuando una regla ganó pero no define el flujo (solo etiqueta): si la regla trae campaña, esa
     * campaña manda y, salvo en {@code HUMANO} y {@code SOLO_ENLACE}, la conversación sigue como {@code EVENTO};
     * si no la trae, sigue el propósito de la cuenta.
     */
    public static Flujo flujoTrasRegla(ReglaCampana regla, CuentaProposito cuenta) {
        Flujo deCuenta = flujoDeCuenta(cuenta);
        Campana efectiva = campanaEfectiva(regla, cuenta);
        if (efectiva == null) return deCuenta;
        if (HUMANO.equals(deCuenta.tipo()) || SOLO_ENLACE.equals(deCuenta.tipo())) {
            return new Flujo(deCuenta.tipo(), efectiva.codigo(), efectiva.origen());
        }
        return new Flujo(EVENTO, efectiva.codigo(), efectiva.origen());
    }
}
