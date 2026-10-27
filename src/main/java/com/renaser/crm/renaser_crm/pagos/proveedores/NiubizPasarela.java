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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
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
public class NiubizPasarela implements ProveedorPago {

    public static final String CODIGO = "NIUBIZ";
    public static final String CABECERA_FIRMA = "nbz-signature";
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
        if (propiedades.exigirFirma()) {
            verificarFirma(crudo, claveDeFirma(cuenta, c));
        }
        JsonNode n;
        try {
            n = json.readTree(crudo.cuerpo());
        } catch (JacksonException e) {
            throw new FirmaInvalida("aviso de Niubiz ilegible");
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
            confirmado = avisoDe(c, externalId);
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

    @Override
    public Optional<AvisoPago> consultar(String referencia, CuentaCobro cuenta) {
        return avisoDe(credenciales(cuenta), referencia);
    }

    /** El aviso de pago de esa orden si Niubiz la tiene {@code COMPLETED}; vacío si sigue pendiente, vencida o anulada. */
    private Optional<AvisoPago> avisoDe(Credenciales c, String externalId) {
        return api.consultar(c, externalId).filter(OrdenNiubiz::completada).map(o -> {
            if (o.amount() == null) {
                throw new NiubizApi.PasarelaRechaza("Niubiz dio la orden " + externalId + " sin importe");
            }
            return new AvisoPago(o.orderId() + ":COMPLETED", externalId, externalId, AvisoPago.Tipo.PAGADO,
                    new Dinero(o.amount(), java.util.Currency.getInstance(o.currency())), "NIUBIZ",
                    o.orderId(), reloj.instant());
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
