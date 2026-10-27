package com.renaser.crm.renaser_crm.pagos.proveedores;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Una pasarela de mentira para probar el recorrido completo sin dinero real (specs/018). Se comporta como una de
 * verdad: firma sus avisos con HMAC-SHA256 y el secreto de la cuenta, guarda lo pagado para que la reconciliación
 * lo pueda consultar y no confirma nada que no venga firmado.
 *
 * <p>Solo existe con {@code renaser.pagos.simulador.habilitado=true}, y nunca con el perfil {@code prod}: si alguien
 * lo enciende ahí, la aplicación no arranca.
 */
@Component
@ConditionalOnProperty(name = "renaser.pagos.simulador.habilitado", havingValue = "true")
public class SimuladorPago implements ProveedorPago {

    public static final String CODIGO = "SIMULADOR";
    public static final String CABECERA_FIRMA = "x-simulador-firma";
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("dd/MM 'a las' HH:mm");

    private final ResolutorSecretos secretos;
    private final ObjectMapper json;
    private final ZoneId zona;
    /** referencia → lo que «pasó» en la pasarela simulada (para {@link #consultar}). */
    private final Map<String, AvisoPago> cobrados = new ConcurrentHashMap<>();
    /** referencia → cuándo vence el link o el CIP: pasado ese instante la pasarela rechaza el pago (specs/023). */
    private final Map<String, Instant> vencimientos = new ConcurrentHashMap<>();
    /** referencia → motivo de la devolución. Devolver dos veces la misma orden no devuelve dos veces. */
    private final Map<String, String> devueltos = new ConcurrentHashMap<>();

    /** La persona intentó pagar un link o un CIP que ya venció: la pasarela no lo cobra. */
    public static class EnlaceVencido extends RuntimeException {
        public EnlaceVencido(String referencia) {
            super("la pasarela simulada rechaza " + referencia + ": el link o el CIP ya venció");
        }
    }

    public SimuladorPago(ResolutorSecretos secretos, ObjectMapper json, ZoneId zona, Environment entorno) {
        if (Arrays.asList(entorno.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("El simulador de pagos no se enciende en producción");
        }
        this.secretos = secretos;
        this.json = json;
        this.zona = zona;
    }

    @Override
    public String codigo() {
        return CODIGO;
    }

    @Override
    public CobroCreado crearCobro(SolicitudCobro s) {
        String referencia = "SIM-" + s.codigo().valor();
        vencimientos.put(referencia, s.venceEn());
        String texto = "Para pagar " + monto(s.importe()) + " usa el código " + s.codigo().valor()
                + ". Vence el " + HORA.format(s.venceEn().atZone(zona)) + ".";
        return new CobroCreado(referencia, new Instruccion(Instruccion.Tipo.CODIGO, s.codigo().valor(), texto,
                s.venceEn()));
    }

    @Override
    public AvisoPago leerAviso(AvisoCrudo crudo, CuentaCobro cuenta) throws FirmaInvalida {
        String recibida = crudo.cabeceras().get(CABECERA_FIRMA);
        String esperada = firmar(crudo.cuerpo(), secretos.exigir(cuenta.referenciaCredenciales()));
        if (recibida == null || !MessageDigest.isEqual(recibida.getBytes(StandardCharsets.US_ASCII),
                esperada.getBytes(StandardCharsets.US_ASCII))) {
            throw new FirmaInvalida("firma del simulador ausente o distinta");
        }
        try {
            JsonNode n = json.readTree(crudo.cuerpo());
            AvisoPago.Tipo tipo = AvisoPago.Tipo.valueOf(n.path("tipo").asString());
            Dinero importe = n.hasNonNull("monto") ? Dinero.de(n.path("monto").asString(), n.path("moneda").asString()) : null;
            return new AvisoPago(n.path("id").asString(), n.path("referencia").asString(),
                    n.hasNonNull("codigo") ? n.path("codigo").asString() : null, tipo, importe,
                    n.hasNonNull("medio") ? n.path("medio").asString() : null,
                    n.hasNonNull("operacion") ? n.path("operacion").asString() : null,
                    Instant.parse(n.path("ocurridoEn").asString()));
        } catch (JacksonException | IllegalArgumentException | java.time.format.DateTimeParseException e) {
            throw new FirmaInvalida("aviso del simulador ilegible: " + e.getMessage());
        }
    }

    @Override
    public Optional<AvisoPago> consultar(String referencia, CuentaCobro cuenta) {
        return Optional.ofNullable(cobrados.get(referencia));
    }

    /**
     * Lo que haría la persona al pagar en la pasarela simulada: queda «cobrado» (lo ve {@link #consultar}) y se
     * devuelve el aviso firmado que la pasarela mandaría al webhook.
     */
    public AvisoCrudo simularPago(String referencia, String codigo, Dinero importe, String medio, CuentaCobro cuenta,
                                  Instant ahora) {
        Instant vence = vencimientos.get(referencia);
        if (vence != null && !ahora.isBefore(vence)) {
            throw new EnlaceVencido(referencia);
        }
        String operacion = "OP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        AvisoPago aviso = new AvisoPago("sim-" + UUID.randomUUID(), referencia, codigo, AvisoPago.Tipo.PAGADO, importe,
                medio, operacion, ahora);
        cobrados.put(referencia, aviso);
        return firmado(aviso, cuenta);
    }

    @Override
    public void devolver(OrdenPago orden, String motivo) {
        devueltos.putIfAbsent(orden.referenciaProveedor(), motivo);
    }

    /** Lo que la pasarela simulada devolvió: referencia → motivo. Para las pruebas. */
    public Map<String, String> devoluciones() {
        return Map.copyOf(devueltos);
    }

    /** Un reembolso de la pasarela simulada, firmado. */
    public AvisoCrudo simularReembolso(String referencia, CuentaCobro cuenta, Instant ahora) {
        AvisoPago aviso = new AvisoPago("sim-" + UUID.randomUUID(), referencia, null, AvisoPago.Tipo.REEMBOLSADO, null,
                null, null, ahora);
        cobrados.put(referencia, aviso);
        return firmado(aviso, cuenta);
    }

    private AvisoCrudo firmado(AvisoPago aviso, CuentaCobro cuenta) {
        var nodo = json.createObjectNode()
                .put("id", aviso.idAviso()).put("referencia", aviso.referenciaProveedor())
                .put("codigo", aviso.codigoOrden()).put("tipo", aviso.tipo().name())
                .put("medio", aviso.medio()).put("operacion", aviso.numeroOperacion())
                .put("ocurridoEn", aviso.ocurridoEn().toString());
        if (aviso.importe() != null) {
            nodo.put("monto", aviso.importe().monto().toPlainString())
                    .put("moneda", aviso.importe().moneda().getCurrencyCode());
        }
        byte[] cuerpo = json.writeValueAsBytes(nodo);
        return new AvisoCrudo(Map.of(CABECERA_FIRMA, firmar(cuerpo, secretos.exigir(cuenta.referenciaCredenciales()))),
                cuerpo);
    }

    static String firmar(byte[] cuerpo, String secreto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(cuerpo));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 no disponible", e);
        }
    }

    private static String monto(Dinero d) {
        return ("PEN".equals(d.moneda().getCurrencyCode()) ? "S/ " : d.moneda().getCurrencyCode() + " ")
                + d.monto().toPlainString();
    }
}
