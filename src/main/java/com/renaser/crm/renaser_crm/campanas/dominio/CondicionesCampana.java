package com.renaser.crm.renaser_crm.campanas.dominio;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Cuándo, dónde y cuánto de una campaña, más allá de sus fechas y su sede (V37, specs/011 data-model.md).
 * Se escriben una vez, en la campaña, y de aquí los leen sus landings, su flyer y el bot.
 *
 * <p>Las reglas son las de la base ({@code ck_campana_*}), dichas antes y en llano, una por campo: así el
 * error llega junto al campo y no como una violación de la base. Las claves de {@link #errores()} son los
 * nombres de los campos del contrato ({@code DatosCampana}).
 *
 * @param cupos       {@code null} = sin límite
 * @param quienDirige solo si cambia para esta campaña; {@code null} = el del evento
 * @param horaRegistro {@code null} = 30 minutos antes del inicio
 */
public record CondicionesCampana(String ciudad, Integer cupos, Modalidad modalidad, Acceso acceso, BigDecimal precio,
                                 String moneda, String enlacePago, String comoLlegar, String quienDirige,
                                 LocalTime horaRegistro, ModoCobro modoCobro) {

    /** Sin decir cómo se cobra: con un enlace de afuera, como antes de V45. */
    public CondicionesCampana(String ciudad, Integer cupos, Modalidad modalidad, Acceso acceso, BigDecimal precio,
                              String moneda, String enlacePago, String comoLlegar, String quienDirige,
                              LocalTime horaRegistro) {
        this(ciudad, cupos, modalidad, acceso, precio, moneda, enlacePago, comoLlegar, quienDirige, horaRegistro, null);
    }

    public enum Modalidad { PRESENCIAL, VIRTUAL, MIXTA }

    public enum Acceso { GRATIS, PAGO }

    /** Cómo se cobra una campaña de pago (V45): con un enlace de afuera (Hotmart u otro) o con el CRM (specs/018). */
    public enum ModoCobro { ENLACE_EXTERNO, CRM }

    public static final int CIUDAD_MAX = 80;
    public static final int CUPOS_MAX = 100_000;
    public static final int COMO_LLEGAR_MAX = 1000;
    public static final int QUIEN_DIRIGE_MIN = 2;
    public static final int QUIEN_DIRIGE_MAX = 120;
    /** numeric(10,2). */
    static final BigDecimal PRECIO_MAX = new BigDecimal("99999999.99");
    public static final String MONEDA_POR_DEFECTO = "PEN";

    /** Lo de siempre: presencial, gratis y sin límite de cupos. */
    public static CondicionesCampana porDefecto() {
        return new CondicionesCampana(null, null, Modalidad.PRESENCIAL, Acceso.GRATIS, null, null, null, null, null,
                null, ModoCobro.ENLACE_EXTERNO);
    }

    /**
     * Sin espacios de sobra, con los valores por defecto donde no se dijo nada, y una campaña gratis sin
     * precio ni enlace de pago (aunque la consola los mande de un cambio a medias). Una de pago sin moneda
     * queda en soles.
     */
    public CondicionesCampana normalizada() {
        Acceso a = acceso == null ? Acceso.GRATIS : acceso;
        boolean pago = a == Acceso.PAGO;
        String m = vacioANulo(moneda);
        // Cobrando con el CRM, cada persona recibe su orden: un enlace fijo no se usa y no se guarda.
        ModoCobro modo = pago && modoCobro == ModoCobro.CRM ? ModoCobro.CRM : ModoCobro.ENLACE_EXTERNO;
        return new CondicionesCampana(vacioANulo(ciudad), cupos, modalidad == null ? Modalidad.PRESENCIAL : modalidad, a,
                pago ? precio : null,
                pago ? (m == null ? MONEDA_POR_DEFECTO : m.toUpperCase(Locale.ROOT)) : null,
                pago && modo == ModoCobro.ENLACE_EXTERNO ? vacioANulo(enlacePago) : null,
                vacioANulo(comoLlegar), vacioANulo(quienDirige), horaRegistro, modo);
    }

    /** Lo que no vale, por campo y en llano. Vacío si todo vale. Se llama sobre la {@link #normalizada()}. */
    public Map<String, String> errores() {
        Map<String, String> errores = new LinkedHashMap<>();
        if (ciudad != null && ciudad.length() > CIUDAD_MAX) {
            errores.put("ciudad", "La ciudad va hasta " + CIUDAD_MAX + " caracteres.");
        }
        if (cupos != null && (cupos < 1 || cupos > CUPOS_MAX)) {
            errores.put("cupos", "Los cupos van de 1 a 100 000. Déjalo vacío si no hay límite.");
        }
        if (acceso == Acceso.PAGO) {
            if (precio == null || precio.signum() <= 0) {
                errores.put("precio", "Escribe cuánto paga cada persona: una campaña de pago necesita su precio.");
            } else if (precio.compareTo(PRECIO_MAX) > 0 || precio.scale() > 2) {
                errores.put("precio", "El precio va con hasta dos decimales, por ejemplo 150 o 149.90.");
            }
            if (modoCobro == ModoCobro.CRM) {
                // Sin enlace: la orden de cada persona la crea el CRM.
            } else if (enlacePago == null) {
                errores.put("enlacePago", "Pega el enlace donde se paga (Hotmart u otro): sin él nadie puede inscribirse.");
            } else if (!enlacePago.toLowerCase(Locale.ROOT).startsWith("https://")) {
                errores.put("enlacePago", "El enlace de pago tiene que empezar por https://");
            }
            if (moneda != null && !moneda.matches("[A-Z]{3}")) {
                errores.put("moneda", "La moneda va en tres letras, por ejemplo PEN o USD.");
            }
        }
        if (comoLlegar != null && comoLlegar.length() > COMO_LLEGAR_MAX) {
            errores.put("comoLlegar", "«Cómo llegar» va hasta " + COMO_LLEGAR_MAX + " caracteres.");
        }
        if (quienDirige != null
                && (quienDirige.length() < QUIEN_DIRIGE_MIN || quienDirige.length() > QUIEN_DIRIGE_MAX)) {
            errores.put("quienDirige", "Quién dirige va de " + QUIEN_DIRIGE_MIN + " a " + QUIEN_DIRIGE_MAX
                    + " caracteres.");
        }
        return errores;
    }

    public boolean dePago() {
        return acceso == Acceso.PAGO;
    }

    static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip().replaceAll("[ \\t]+", " ");
    }
}
