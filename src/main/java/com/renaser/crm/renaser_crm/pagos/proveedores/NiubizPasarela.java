package com.renaser.crm.renaser_crm.pagos.proveedores;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConCip;
import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConYape;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizApi.Credenciales;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizApi.OrdenNiubiz;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Niubiz con <b>Pago Link Integrado</b> (specs/022): por cada orden del CRM se crea en Niubiz una orden de pago única
 * ({@code SINGLEPAY}) que devuelve un enlace; el bot se lo manda a la persona por WhatsApp y Niubiz avisa por
 * callback cuando se paga. El enlace sirve con la tarjeta del medio que Niubiz tenga afiliado al comercio.
 *
 * <p>Identificación: el {@code externalId} de Niubiz es el código de nuestra orden ({@code RN-XXXXXX}) y es también la
 * referencia del proveedor. Así crear dos veces es idempotente y la reconciliación consulta con lo que ya tiene.
 *
 * <p>Confianza: <b>nunca</b> se confirma un pago con solo lo que dice el callback. Además de la firma
 * {@code NBZ-Signature} (HMAC-SHA256 del cuerpo con la clave secreta; la doc no detalla el algoritmo, ver spec), el aviso
 * se contrasta consultando la orden en Niubiz con el token del comercio: solo si Niubiz dice {@code COMPLETED} y el
 * importe coincide, es un pago. El importe del aviso sale de esa consulta, no del cuerpo recibido.
 *
 * <p>Credenciales: la cuenta de cobro guarda <b>el nombre</b> de la variable con la clave, que debe terminar en
 * {@code _CLAVE} (por ejemplo {@code NIUBIZ_PRINCIPAL_CLAVE}); de ese prefijo salen {@code NIUBIZ_PRINCIPAL_USUARIO} y
 * {@code NIUBIZ_PRINCIPAL_MERCHANT_ID}. Si la firma del callback usa otra clave, va en {@code NIUBIZ_PRINCIPAL_CLAVE_FIRMA}.
 *
 * <p>Solo existe con {@code renaser.pagos.niubiz.habilitado=true}.
 */
@Component
@ConditionalOnProperty(name = "renaser.pagos.niubiz.habilitado", havingValue = "true")
public class NiubizPasarela implements ProveedorPago, PagoConCip, PagoConYape {

    public static final String CODIGO = "NIUBIZ";
    public static final String CABECERA_FIRMA = "nbz-signature";
    /** El token secreto de la ruta del aviso de PagoEfectivo; el controlador lo entrega al adaptador con este nombre. */
    public static final String CABECERA_TOKEN_RUTA = "x-token-ruta";
    private static final Pattern CELULAR = Pattern.compile("9\\d{8}");
    private static final Pattern CODIGO_YAPE = Pattern.compile("\\d{6}");
    private static final DateTimeFormatter VENCE_CIP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static final String SUFIJO_CLAVE = "_CLAVE";
    private static final Logger log = LoggerFactory.getLogger(NiubizPasarela.class);
    /** Formato de la doc: {@code 2021-03-01T23:45:00-0000} (GMT). */
    private static final DateTimeFormatter VENCIMIENTO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'-0000'")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM 'a las' HH:mm");

    private final NiubizProperties propiedades;
    private final ResolutorSecretos secretos;
    private final ObjectMapper json;
    private final NiubizApi api;
    private final Clock reloj;
    private final ZoneId zona;

    public NiubizPasarela(NiubizProperties propiedades, ResolutorSecretos secretos, ObjectMapper json, Clock reloj,
                          ZoneId zona, Environment entorno) {
        if (Arrays.asList(entorno.getActiveProfiles()).contains("prod")
                && propiedades.ambiente() != NiubizProperties.Ambiente.PRODUCCION) {
            throw new IllegalStateException("Niubiz en SANDBOX no se enciende en producción: "
                    + "pon renaser.pagos.niubiz.ambiente=PRODUCCION");
        }
        this.propiedades = propiedades;
        this.secretos = secretos;
        this.json = json;
        this.reloj = reloj;
        this.zona = zona;
        this.api = new NiubizApi(propiedades, json, reloj);
    }

    @Override
    public String codigo() {
        return CODIGO;
    }

    @Override
    public CobroCreado crearCobro(SolicitudCobro s) {
        if (!Dinero.SOLES.equals(s.importe().moneda())) {
            // La doc de la API de órdenes no manda moneda: la fija el código de comercio. Los nuestros son en soles.
            throw new IllegalArgumentException("Niubiz cobra aquí solo en soles, no en " + s.importe().moneda());
        }
        String externalId = s.codigo().valor();
        OrdenNiubiz orden = api.crear(credenciales(s.cuenta()), externalId, "Entrada RENASER " + externalId,
                VENCIMIENTO.format(s.venceEn().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)), s.importe().monto());
        String texto = "Para pagar S/ " + s.importe().monto().toPlainString() + " entra a este enlace:\n" + orden.link()
                + "\nVence el " + HORA.format(s.venceEn().atZone(zona)) + ".";
        return new CobroCreado(externalId, new Instruccion(Instruccion.Tipo.ENLACE, orden.link(), texto, s.venceEn()));
    }

    @Override
    public AvisoPago leerAviso(AvisoCrudo crudo, CuentaCobro cuenta) throws FirmaInvalida, SinEfecto {
        Credenciales c = credenciales(cuenta);
        JsonNode n;
        try {
            n = json.readTree(crudo.cuerpo());
        } catch (JacksonException e) {
            throw new FirmaInvalida("aviso de Niubiz ilegible");
        }
        if (n.has("cip") && !n.has("statusOrder")) {
            return leerAvisoCip(crudo, n, c);
        }
        if (propiedades.exigirFirma()) {
            verificarFirma(crudo, claveDeFirma(cuenta, c));
        }
        String externalId = n.hasNonNull("externalId") ? n.path("externalId").asString() : null;
        if (externalId == null || externalId.isBlank()) {
            throw new FirmaInvalida("aviso de Niubiz sin externalId");
        }
        String estado = n.path("statusOrder").asString("");
        if (!"COMPLETED".equals(estado)) {
            throw new SinEfecto("aviso " + (estado.isBlank() ? "sin statusOrder" : estado) + " de " + externalId);
        }
        // Confirmación host a host: lo que dice el callback no basta.
        Optional<AvisoPago> confirmado;
        try {
            confirmado = avisoDe(c, externalId, n.hasNonNull("transactionId") ? n.path("transactionId").asString() : null);
        } catch (NiubizApi.PasarelaNoResponde | NiubizApi.PasarelaRechaza e) {
            // Sin poder confirmar no se acepta: Niubiz reintenta y, si no, la reconciliación lo ve.
            throw new FirmaInvalida("no se pudo confirmar con Niubiz: " + e.getMessage());
        }
        AvisoPago aviso = confirmado.orElseThrow(() -> new FirmaInvalida(
                "Niubiz no confirma el pago de " + externalId));
        if (n.hasNonNull("amount")
                && n.path("amount").decimalValue().compareTo(aviso.importe().monto()) != 0) {
            throw new FirmaInvalida("el importe del aviso no coincide con el de Niubiz para " + externalId);
        }
        return aviso;
    }

    /**
     * El aviso de PagoEfectivo ({@code operationNumber, cip, status, amount}). La doc no documenta firma ni una API para
     * consultar un CIP, así que la autenticidad es el <b>token secreto de la ruta</b> del webhook (variable
     * {@code <PREFIJO>_TOKEN_AVISO_CIP}); sin él configurado no se acepta ninguno. El importe y el CIP se contrastan con
     * la orden en el núcleo: un CIP que no es de ninguna orden no paga nada y un importe distinto queda para revisar.
     */
    private AvisoPago leerAvisoCip(AvisoCrudo crudo, JsonNode n, Credenciales c) throws FirmaInvalida, SinEfecto {
        String esperado = secretos.valor(c.prefijo() + "_TOKEN_AVISO_CIP").orElseThrow(
                () -> new FirmaInvalida("el aviso de PagoEfectivo no tiene token configurado"));
        String recibido = crudo.cabeceras().get(CABECERA_TOKEN_RUTA);
        if (recibido == null || !MessageDigest.isEqual(recibido.getBytes(StandardCharsets.UTF_8),
                esperado.getBytes(StandardCharsets.UTF_8))) {
            throw new FirmaInvalida("token de la ruta ausente o distinto en el aviso de PagoEfectivo");
        }
        String cip = n.path("cip").asString("");
        String estado = n.path("status").asString("");
        if (cip.isBlank() || !n.hasNonNull("amount")) {
            throw new FirmaInvalida("aviso de PagoEfectivo incompleto");
        }
        if (!"Paid".equalsIgnoreCase(estado)) {
            throw new SinEfecto("CIP " + cip + " " + (estado.isBlank() ? "sin estado" : estado));
        }
        Dinero importe;
        try {
            importe = new Dinero(n.path("amount").decimalValue(), Dinero.SOLES);
        } catch (IllegalArgumentException e) {
            throw new FirmaInvalida("importe ilegible en el aviso de PagoEfectivo");
        }
        return new AvisoPago("CIP:" + cip + ":PAID", cip, null, AvisoPago.Tipo.PAGADO, importe, "PAGOEFECTIVO",
                n.hasNonNull("operationNumber") ? n.path("operationNumber").asString() : cip, reloj.instant());
    }

    @Override
    public CipCreado crearCip(SolicitudCip s) {
        if (!Dinero.SOLES.equals(s.importe().moneda())) {
            throw new IllegalArgumentException("PagoEfectivo cobra aquí solo en soles, no en " + s.importe().moneda());
        }
        Credenciales c = credenciales(s.cuenta());
        String correo = s.correo() == null || s.correo().isBlank() ? propiedades.correoCip() : s.correo();
        if (correo == null || correo.isBlank()) {
            throw new NiubizApi.PasarelaRechaza("PagoEfectivo pide un correo y la persona no dejó uno "
                    + "(configura renaser.pagos.niubiz.correo-cip)");
        }
        NiubizApi.CipNiubiz creado = api.crearCip(c, s.codigo().valor(), s.importe().monto(), nombreParaCip(s.nombre()),
                correo);
        // Vence con la orden. La doc no deja pedirle a PagoEfectivo un vencimiento: si el CIP vence antes, vale ese.
        Instant deLaPasarela = venceDelCip(creado.expiryDate());
        Instant vence = deLaPasarela.isBefore(s.venceEn()) ? deLaPasarela : s.venceEn();
        String texto = "Para pagar S/ " + s.importe().monto().toPlainString() + " desde tu banco o un agente, "
                + "de cualquier banco:\nPago de servicios → PagoEfectivo → ingresa el código " + creado.cip()
                + "\nVence el " + HORA.format(vence.atZone(zona)) + ".";
        return new CipCreado(creado.cip(), new Instruccion(Instruccion.Tipo.CODIGO, creado.cip(), texto, vence));
    }

    private Instant venceDelCip(String expiryDate) {
        try {
            return java.time.LocalDateTime.parse(expiryDate, VENCE_CIP).atZone(zona).toInstant();
        } catch (RuntimeException sinFecha) {
            return reloj.instant().plus(java.time.Duration.ofHours(24));
        }
    }

    /**
     * El primer nombre, sin tildes ni espacios: el sandbox de PagoEfectivo rechaza «Ana Maria» y «José» con «First
     * Name is not valid» y acepta «Ana» o «Nunez» (probado el 27/10/2026).
     */
    static String nombreParaCip(String nombre) {
        String primero = nombre == null ? "" : nombre.strip().split("\\s+")[0];
        String limpio = java.text.Normalizer.normalize(primero, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("[^A-Za-z]", "");
        return limpio.isBlank() ? "Participante" : limpio.length() > 50 ? limpio.substring(0, 50) : limpio;
    }

    @Override
    public ResultadoYape pagar(SolicitudYape s) {
        if (!Dinero.SOLES.equals(s.importe().moneda())) {
            throw new IllegalArgumentException("Yape cobra solo en soles, no en " + s.importe().moneda());
        }
        if (!CELULAR.matcher(s.celular()).matches() || !CODIGO_YAPE.matcher(s.codigoAprobacion()).matches()) {
            return new ResultadoYape.Rechazado("Revisa tu celular de Yape (9 dígitos) y el código de 6 dígitos "
                    + "que te da la app.", Motivo.CODIGO);
        }
        if (propiedades.urlComercio().isBlank()) {
            log.error("pagos.niubiz.yape_sin_url_comercio falta renaser.pagos.niubiz.url-comercio");
            return new ResultadoYape.Rechazado(YAPE_NO_DISPONIBLE, Motivo.NO_DISPONIBLE);
        }
        Credenciales c = credenciales(s.cuenta()).paraYape(secretos);
        String compra = s.codigo().valor() + "-" + s.intento();
        String monto = s.importe().monto().toPlainString();
        try {
            NiubizApi.RespuestaYape y = api.yape(c, compra, s.importe().monto(), "PEN", s.celular(), s.codigoAprobacion());
            if (!y.aceptado()) {
                return rechazoYape(y.codigoAccion(), y.duplicado());
            }
            if (!s.sigueVigente().getAsBoolean()) {
                // La reserva venció mientras validábamos el código: no se autoriza, no se cobra nada.
                log.info("pagos.niubiz.yape_sin_cupo orden={}", s.codigo());
                return new ResultadoYape.Rechazado("Ya no hay cupo o tu reserva venció, y no se te cobró nada.",
                        Motivo.SIN_CUPO);
            }
            NiubizApi.Autorizacion a = api.autorizarYape(c, y.token(), compra, s.importe().monto(), "PEN");
            if (!a.autorizada()) {
                log.info("pagos.niubiz.yape_no_autorizado orden={} accion={}", s.codigo(), a.codigoAccion());
                return new ResultadoYape.Rechazado("Yape no aprobó el pago. Genera un código nuevo en tu app e "
                        + "inténtalo otra vez, o elige otra forma de pago.", Motivo.CODIGO);
            }
            Dinero cobrado = a.importe() == null ? s.importe() : new Dinero(a.importe(), Dinero.SOLES);
            log.info("pagos.niubiz.yape_aprobado orden={} importe={}", s.codigo(), monto);
            return new ResultadoYape.Aprobado(new AvisoPago("YAPE:" + compra + ":" + a.transaccion(), s.codigo().valor(),
                    s.codigo().valor(), AvisoPago.Tipo.PAGADO, cobrado, "YAPE", a.transaccion(), fechaDeNiubiz(a.fecha())));
        } catch (NiubizApi.PasarelaNoResponde e) {
            // No sabemos si Niubiz alcanzó a cobrar: no se repite solo (podría cobrar dos veces).
            log.error("pagos.niubiz.yape_incierto orden={} intento={} causa={}", s.codigo(), s.intento(), e.getMessage());
            return new ResultadoYape.Incierto("No pudimos confirmar tu pago de Yape. No pagues otra vez: una persona "
                    + "del equipo lo revisa y te avisa por aquí.");
        } catch (NiubizApi.PasarelaRechaza e) {
            log.warn("pagos.niubiz.yape_rechazado orden={} causa={}", s.codigo(), e.getMessage());
            return new ResultadoYape.Rechazado(YAPE_NO_DISPONIBLE, Motivo.NO_DISPONIBLE);
        }
    }

    /** {@code yyMMddHHmmSS} de Niubiz (se asume hora de Lima); si no viene o no se entiende, la de este reloj. */
    private Instant fechaDeNiubiz(String texto) {
        try {
            return java.time.LocalDateTime.parse(texto, FECHA_NIUBIZ).atZone(zona).toInstant();
        } catch (RuntimeException sinFecha) {
            return reloj.instant();
        }
    }

    private static final DateTimeFormatter FECHA_NIUBIZ = DateTimeFormatter.ofPattern("yyMMddHHmmss");
    private static final String YAPE_NO_DISPONIBLE = "Yape no está disponible en este momento. Elige otra forma de pago.";

    /** Los textos por código de acción de Yape (tabla de «Códigos de Acción» de la doc). Nunca repiten lo que escribió la persona. */
    private static ResultadoYape rechazoYape(String accion, boolean duplicado) {
        if (duplicado) {
            return new ResultadoYape.Rechazado("Ese intento ya se estaba procesando. Espera un momento e inténtalo "
                    + "otra vez con un código nuevo.", Motivo.CODIGO);
        }
        return switch (accion) {
            case "410", "416", "417", "418" -> new ResultadoYape.Rechazado("El código de Yape no es correcto o ya venció. "
                    + "Genera uno nuevo en tu app e inténtalo otra vez.", Motivo.CODIGO);
            case "402" -> new ResultadoYape.Rechazado("Revisa que tu celular de Yape y el código estén bien escritos.",
                    Motivo.CODIGO);
            case "414" -> new ResultadoYape.Rechazado("Tu código de Yape se bloqueó por varios intentos. Espera unos "
                    + "minutos, genera uno nuevo e inténtalo otra vez.", Motivo.CODIGO);
            case "411", "412", "415" -> new ResultadoYape.Rechazado("Tu cuenta de Yape no puede hacer este pago. "
                    + "Elige otra forma de pago.", Motivo.CUENTA);
            case "413" -> new ResultadoYape.Rechazado("Superaste tu límite diario de Yape. Elige otra forma de pago o "
                    + "inténtalo mañana.", Motivo.CUENTA);
            case "403" -> new ResultadoYape.Rechazado(YAPE_NO_DISPONIBLE, Motivo.NO_DISPONIBLE);
            case "503", "504", "511", "599", "666" -> new ResultadoYape.Rechazado("Yape no respondió. Inténtalo otra vez "
                    + "en un momento.", Motivo.CODIGO);
            default -> new ResultadoYape.Rechazado("Yape no aprobó el pago. Genera un código nuevo e inténtalo otra "
                    + "vez, o elige otra forma de pago.", Motivo.CODIGO);
        };
    }

    /**
     * Devoluciones, según lo documentado por Niubiz: Yape se reversa con la API de Reversa (purchaseNumber = código de la
     * orden y el intento que cobró, más la fecha de la transacción); una tarjeta pagada por el enlace se devuelve con la API
     * de Devoluciones (solo Visa y Mastercard, ya abonada, con el transactionId del callback y el RUC); el CIP de
     * PagoEfectivo no tiene API de devolución documentada.
     */
    @Override
    public void devolver(OrdenPago orden, CuentaCobro cuenta, String motivo) {
        Credenciales c = credenciales(cuenta);
        String razon = motivo == null || motivo.isBlank() ? "Devolución" : motivo.strip();
        razon = razon.length() > 100 ? razon.substring(0, 100) : razon;
        try {
            switch (orden.medio() == null ? "" : orden.medio()) {
                case "YAPE" -> api.reversar(c.paraYape(secretos),
                        orden.yapeCompra() != null ? orden.yapeCompra() : orden.codigo().valor() + "-" + orden.intentosYape(),
                        FECHA_NIUBIZ.format(orden.pagadaEn().atZone(zona)));
                case "PAGOEFECTIVO" -> throw new DevolucionNoDisponible("Niubiz no documenta una API para devolver un "
                        + "pago de PagoEfectivo (CIP): devuélvelo desde el panel de Niubiz o con tu ejecutivo. Orden "
                        + orden.codigo());
                default -> {
                    if (propiedades.ruc().isBlank()) {
                        throw new DevolucionNoDisponible("Falta renaser.pagos.niubiz.ruc, que la API de Devoluciones exige");
                    }
                    String transaccion = orden.numeroOperacion();
                    if (transaccion == null || !transaccion.matches("\\d{15}")) {
                        throw new DevolucionNoDisponible("La orden " + orden.codigo() + " no guardó el transactionId de la "
                                + "tarjeta (se pagó sin callback): devuélvelo desde el panel de Niubiz");
                    }
                    api.devolver(c, transaccion, propiedades.ruc(), razon, orden.codigo().valor() + "-D",
                            orden.importe().monto());
                }
            }
        } catch (NiubizApi.PasarelaNoResponde | NiubizApi.PasarelaRechaza e) {
            throw new IllegalStateException("Niubiz no devolvió la orden " + orden.codigo() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<AvisoPago> consultar(String referencia, CuentaCobro cuenta) {
        return avisoDe(credenciales(cuenta), referencia);
    }

    /** El aviso de pago de esa orden si Niubiz la tiene {@code COMPLETED}; vacío si sigue pendiente, vencida o anulada. */
    private Optional<AvisoPago> avisoDe(Credenciales c, String externalId) {
        return avisoDe(c, externalId, null);
    }

    /** @param transaccion el {@code transactionId} del callback, que la consulta no trae y la devolución necesita */
    private Optional<AvisoPago> avisoDe(Credenciales c, String externalId, String transaccion) {
        return api.consultar(c, externalId).filter(OrdenNiubiz::completada).map(o -> {
            if (o.amount() == null) {
                throw new NiubizApi.PasarelaRechaza("Niubiz dio la orden " + externalId + " sin importe");
            }
            // Una moneda que no entendemos no tumba el aviso con un 500: se le pone la moneda «XXX» (sin moneda), que nunca
            // coincide con la de la orden, así que el pago queda en revisión (MONTO_DISTINTO) y auditado.
            Dinero importe;
            try {
                importe = new Dinero(o.amount(), java.util.Currency.getInstance(o.currency()));
            } catch (RuntimeException monedaRara) {
                log.warn("pagos.niubiz.moneda_inesperada orden={} moneda={}", externalId, o.currency());
                importe = new Dinero(o.amount(), java.util.Currency.getInstance("XXX"));
            }
            return new AvisoPago(o.orderId() + ":COMPLETED", externalId, externalId, AvisoPago.Tipo.PAGADO, importe,
                    "NIUBIZ", transaccion != null ? transaccion : o.orderId(), reloj.instant());
        });
    }

    // ------------------------------------------------------------------ credenciales y firma

    private Credenciales credenciales(CuentaCobro cuenta) {
        String nombre = cuenta.referenciaCredenciales();
        if (!nombre.endsWith(SUFIJO_CLAVE)) {
            throw new IllegalStateException("La cuenta Niubiz debe guardar el nombre de la variable de la clave, que termina en "
                    + SUFIJO_CLAVE + " (por ejemplo NIUBIZ_PRINCIPAL_CLAVE); tiene " + nombre);
        }
        String prefijo = nombre.substring(0, nombre.length() - SUFIJO_CLAVE.length());
        return new Credenciales(prefijo, secretos.exigir(prefijo + "_USUARIO"), secretos.exigir(nombre),
                secretos.exigir(prefijo + "_MERCHANT_ID"));
    }

    private String claveDeFirma(CuentaCobro cuenta, Credenciales c) {
        return secretos.valor(c.prefijo() + "_CLAVE_FIRMA").orElse(c.claveSecreta());
    }

    private static void verificarFirma(AvisoCrudo crudo, String clave) throws FirmaInvalida {
        String recibida = crudo.cabeceras().get(CABECERA_FIRMA);
        if (recibida == null || recibida.isBlank()) {
            throw new FirmaInvalida("falta NBZ-Signature");
        }
        byte[] esperada = hmac(crudo.cuerpo(), clave);
        byte[] dada = recibida.strip().getBytes(StandardCharsets.US_ASCII);
        boolean hex = MessageDigest.isEqual(dada, HexFormat.of().formatHex(esperada).getBytes(StandardCharsets.US_ASCII));
        boolean b64 = MessageDigest.isEqual(dada, Base64.getEncoder().encodeToString(esperada).getBytes(StandardCharsets.US_ASCII));
        if (!hex && !b64) {
            log.warn("pagos.niubiz.firma_distinta");
            throw new FirmaInvalida("NBZ-Signature distinta");
        }
    }

    static byte[] hmac(byte[] cuerpo, String clave) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(cuerpo);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 no disponible", e);
        }
    }

    /** Para pruebas y la herramienta manual: la firma que Niubiz pondría (según el supuesto de la spec). */
    public static String firmar(byte[] cuerpo, String clave) {
        return HexFormat.of().formatHex(hmac(cuerpo, clave));
    }

    /** Instante en que se vence el enlace, como lo manda a Niubiz (útil para los tests). */
    static String vencimiento(Instant venceEn) {
        return VENCIMIENTO.format(venceEn.truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }
}
