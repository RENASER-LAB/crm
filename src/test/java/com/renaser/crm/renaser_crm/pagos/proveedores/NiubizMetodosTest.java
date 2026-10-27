package com.renaser.crm.renaser_crm.pagos.proveedores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConCip;
import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConYape;
import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConYape.Motivo;
import com.renaser.crm.renaser_crm.pagos.aplicacion.PagoConYape.ResultadoYape;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.AvisoCrudo;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizProperties.Ambiente;

import tools.jackson.databind.json.JsonMapper;

/** Yape sin enlace y CIP de PagoEfectivo contra el Niubiz falso: éxito, rechazos, repetidos y avisos ajenos. */
class NiubizMetodosTest {

    private static final NiubizFalso NIUBIZ = new NiubizFalso();
    private static final String TOKEN_CIP = "token-secreto-del-aviso-cip";
    private static final Instant AHORA = Instant.parse("2026-10-27T15:00:00Z");

    private final MockEnvironment entorno = new MockEnvironment().withProperty("NIUBIZ_TEST_USUARIO", NiubizFalso.USUARIO)
            .withProperty("NIUBIZ_TEST_CLAVE", NiubizFalso.CLAVE).withProperty("NIUBIZ_TEST_MERCHANT_ID", NiubizFalso.MERCHANT)
            .withProperty("NIUBIZ_TEST_TOKEN_AVISO_CIP", TOKEN_CIP);
    private final CuentaCobro cuenta = CuentaCobro.nueva("NIUBIZ", "Niubiz", "NIUBIZ_TEST_CLAVE", null, AHORA,
            Set.of(MetodoPago.TARJETA, MetodoPago.YAPE, MetodoPago.CIP));
    private NiubizPasarela niubiz;

    @AfterAll
    static void cerrar() {
        NIUBIZ.close();
    }

    @BeforeEach
    void preparar() {
        NIUBIZ.reiniciar();
        niubiz = pasarela("https://comercio.prueba", "");
    }

    private NiubizPasarela pasarela(String urlComercio, String correoCip) {
        return pasarela(urlComercio, correoCip, "");
    }

    private NiubizPasarela pasarela(String urlComercio, String correoCip, String ruc) {
        NiubizProperties p = new NiubizProperties(true, Ambiente.SANDBOX, NIUBIZ.url(), NIUBIZ.url(),
                Duration.ofSeconds(1), Duration.ofSeconds(2), 2, Duration.ofMillis(5), Duration.ofMinutes(45), true,
                urlComercio, "Lima", "LIM", "PER", "15001", correoCip, ruc);
        return new NiubizPasarela(p, new ResolutorSecretos(entorno), JsonMapper.builder().build(), Clock.systemUTC(),
                ZoneId.of("America/Lima"), entorno);
    }

    private ResultadoYape yape(CodigoOrden codigo, int intento, String celular, String otp) {
        return ((PagoConYape) niubiz).pagar(new PagoConYape.SolicitudYape(codigo, Dinero.soles("30.00"), intento, cuenta,
                celular, otp));
    }

    // ------------------------------------------------------------------ Yape

    @Test
    void yapeConUnCodigoBuenoCobraYDevuelveElAvisoDePago() {
        CodigoOrden codigo = CodigoOrden.nuevo();

        ResultadoYape r = yape(codigo, 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO);

        assertThat(r).isInstanceOfSatisfying(ResultadoYape.Aprobado.class, a -> {
            assertThat(a.aviso().tipo()).isEqualTo(AvisoPago.Tipo.PAGADO);
            assertThat(a.aviso().importe()).isEqualTo(Dinero.soles("30.00"));
            assertThat(a.aviso().referenciaProveedor()).isEqualTo(codigo.valor());
            assertThat(a.aviso().medio()).isEqualTo("YAPE");
            assertThat(a.aviso().idAviso()).startsWith("YAPE:" + codigo.valor() + "-1:");
        });
        // El número de compra cabe en los 12 caracteres de Niubiz y es el mismo en los dos pasos.
        assertThat(NIUBIZ.cobrosYape()).containsOnlyKeys(codigo.valor() + "-1");
        assertThat(codigo.valor() + "-1").hasSizeLessThanOrEqualTo(12);
        assertThat(NIUBIZ.cuerposAutorizacion().getFirst()).contains("\"urlAddress\":\"https://comercio.prueba\"")
                .contains("\"serviceLocationCountryCode\":\"PER\"").contains("\"currency\":\"PEN\"");
    }

    @Test
    void unCodigoIncorrectoSeRechazaConUnTextoClaroYSePuedeProbarOtro() {
        CodigoOrden codigo = CodigoOrden.nuevo();

        ResultadoYape r = yape(codigo, 1, NiubizFalso.CELULAR, NiubizFalso.OTP_MALO);

        assertThat(r).isInstanceOfSatisfying(ResultadoYape.Rechazado.class, x -> {
            assertThat(x.motivo()).isEqualTo(Motivo.CODIGO);
            assertThat(x.texto()).contains("código de Yape").doesNotContain(NiubizFalso.OTP_MALO);
        });
        assertThat(NIUBIZ.llamadasAutorizacion()).isZero();
        assertThat(yape(codigo, 2, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO)).isInstanceOf(ResultadoYape.Aprobado.class);
    }

    @Test
    void unaCuentaDeYapeQueNoPuedePagarNoPideOtroCodigo() {
        assertThat(yape(CodigoOrden.nuevo(), 1, NiubizFalso.CELULAR, NiubizFalso.OTP_CUENTA_INACTIVA))
                .isInstanceOfSatisfying(ResultadoYape.Rechazado.class, x -> assertThat(x.motivo()).isEqualTo(Motivo.CUENTA));
        assertThat(yape(CodigoOrden.nuevo(), 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BLOQUEADO))
                .isInstanceOfSatisfying(ResultadoYape.Rechazado.class, x -> assertThat(x.texto()).contains("bloque"));
    }

    @Test
    void unCelularOUnCodigoMalEscritosNiSiquieraLlegaAlaPasarela() {
        assertThat(yape(CodigoOrden.nuevo(), 1, "12345", NiubizFalso.OTP_BUENO)).isInstanceOf(ResultadoYape.Rechazado.class);
        assertThat(yape(CodigoOrden.nuevo(), 1, NiubizFalso.CELULAR, "12ab56")).isInstanceOf(ResultadoYape.Rechazado.class);
        assertThat(NIUBIZ.llamadasYape()).isZero();
    }

    @Test
    void repetirElMismoIntentoNoCobraDeNuevo() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        yape(codigo, 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO);

        ResultadoYape otra = yape(codigo, 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO);

        assertThat(otra).isInstanceOf(ResultadoYape.Rechazado.class);
        assertThat(NIUBIZ.cobrosYape()).hasSize(1);
    }

    @Test
    void siNiubizNoRespondeNoSeSabeSiCobroYNoSeRepiteSolo() {
        ResultadoYape r = yape(CodigoOrden.nuevo(), 1, NiubizFalso.CELULAR, NiubizFalso.OTP_SIN_RESPUESTA);

        assertThat(r).isInstanceOfSatisfying(ResultadoYape.Incierto.class,
                i -> assertThat(i.texto()).contains("No pagues otra vez"));
        assertThat(NIUBIZ.llamadasYape()).isEqualTo(1);
    }

    @Test
    void siLaAutorizacionNoApruebaNoSeCobra() {
        NIUBIZ.rechazarLaAutorizacion(true);

        assertThat(yape(CodigoOrden.nuevo(), 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO))
                .isInstanceOf(ResultadoYape.Rechazado.class);
        assertThat(NIUBIZ.cobrosYape()).isEmpty();
    }

    @Test
    void sinLaDireccionDelComercioYapeNoSeOfreceNiSeLlamaALaPasarela() {
        NiubizPasarela sin = pasarela("", "");

        ResultadoYape r = sin.pagar(new PagoConYape.SolicitudYape(CodigoOrden.nuevo(), Dinero.soles("30.00"), 1, cuenta,
                NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO));

        assertThat(r).isInstanceOfSatisfying(ResultadoYape.Rechazado.class, x -> assertThat(x.motivo()).isEqualTo(Motivo.NO_DISPONIBLE));
        assertThat(NIUBIZ.llamadasYape()).isZero();
    }

    @Test
    void elCodigoDeYapeNoApareceEnLaRepresentacionDeTextoDeLaSolicitud() {
        var s = new PagoConYape.SolicitudYape(CodigoOrden.nuevo(), Dinero.soles("30.00"), 1, cuenta, NiubizFalso.CELULAR,
                NiubizFalso.OTP_BUENO);

        assertThat(s.toString()).doesNotContain(NiubizFalso.OTP_BUENO).doesNotContain(NiubizFalso.CELULAR);
    }

    @Test
    void siLaReservaVenceEntreValidarYAutorizarNoSeCobraNada() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        var solicitud = new PagoConYape.SolicitudYape(codigo, Dinero.soles("30.00"), 1, cuenta, NiubizFalso.CELULAR,
                NiubizFalso.OTP_BUENO, () -> false);

        ResultadoYape r = ((PagoConYape) niubiz).pagar(solicitud);

        assertThat(r).isInstanceOfSatisfying(ResultadoYape.Rechazado.class, x -> {
            assertThat(x.motivo()).isEqualTo(Motivo.SIN_CUPO);
            assertThat(x.texto()).contains("cupo").contains("no se te cobró nada");
        });
        assertThat(NIUBIZ.llamadasAutorizacion()).isZero();
        assertThat(NIUBIZ.cobrosYape()).isEmpty();
    }

    // ------------------------------------------------------------------ devolver

    private OrdenPago pagada(String medio, String numeroOperacion, boolean conIntentoYape) {
        OrdenPago orden = OrdenPago.nueva(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                cuenta, Dinero.soles("30.00"), "k" + System.nanoTime(), null, AHORA, Duration.ofHours(24));
        if (conIntentoYape) {
            orden.contarIntentoYape();
        }
        orden.aplicar(new AvisoPago("a" + System.nanoTime(), orden.codigo().valor(), orden.codigo().valor(),
                AvisoPago.Tipo.PAGADO, Dinero.soles("30.00"), medio, numeroOperacion,
                Instant.parse("2026-10-27T15:00:00Z")));
        return orden;
    }

    @Test
    void unPagoDeYapeSeDevuelveConLaReversaDeNiubiz() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        assertThat(yape(codigo, 1, NiubizFalso.CELULAR, NiubizFalso.OTP_BUENO)).isInstanceOf(ResultadoYape.Aprobado.class);
        assertThat(NIUBIZ.cobrosYape()).containsKey(codigo.valor() + "-1");

        niubiz.devolver(pagadaConCodigo(codigo, "YAPE", "990000000001", true), cuenta, "Sin cupo");

        assertThat(NIUBIZ.reversas()).containsKey(codigo.valor() + "-1");
        assertThat(NIUBIZ.cobrosYape()).isEmpty();
    }

    private OrdenPago pagadaConCodigo(CodigoOrden codigo, String medio, String operacion, boolean yape) {
        var o = new OrdenPago(java.util.UUID.randomUUID(), codigo, java.util.UUID.randomUUID(), java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), cuenta.id(), "NIUBIZ",
                Dinero.soles("30.00"), "k3", AHORA, AHORA.plus(Duration.ofHours(24)), null,
                com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden.PAGADA, codigo.valor(), null,
                Instant.parse("2026-10-27T15:00:00Z"), medio, operacion, yape ? MetodoPago.YAPE : null, null, null,
                yape ? 1 : 0);
        return o;
    }

    @Test
    void unPagoConTarjetaSeDevuelveConLaApiDeDevolucionesYConElRuc() {
        NiubizPasarela conRuc = pasarela("https://comercio.prueba", "", "20123456789");
        OrdenPago orden = pagada("NIUBIZ", NiubizFalso.TRANSACCION_TARJETA, false);

        conRuc.devolver(orden, cuenta, "Sin cupo");

        assertThat(NIUBIZ.devoluciones()).containsKey(NiubizFalso.TRANSACCION_TARJETA);
        assertThat(NIUBIZ.devoluciones().get(NiubizFalso.TRANSACCION_TARJETA)).contains("\"ruc\":\"20123456789\"")
                .contains("\"amount\":30.00").contains(orden.codigo().valor() + "-D");
    }

    @Test
    void lasDevolucionesSinApiDocumentadaOSinDatosFallanConUnMensajeClaro() {
        NiubizPasarela conRuc = pasarela("https://comercio.prueba", "", "20123456789");

        assertThatThrownBy(() -> conRuc.devolver(pagada("PAGOEFECTIVO", "2556869", false), cuenta, "x"))
                .isInstanceOf(ProveedorPago.DevolucionNoDisponible.class).hasMessageContaining("PagoEfectivo");
        assertThatThrownBy(() -> conRuc.devolver(pagada("NIUBIZ", "000000000001", false), cuenta, "x"))
                .isInstanceOf(ProveedorPago.DevolucionNoDisponible.class).hasMessageContaining("transactionId");
        assertThatThrownBy(() -> niubiz.devolver(pagada("NIUBIZ", NiubizFalso.TRANSACCION_TARJETA, false), cuenta, "x"))
                .isInstanceOf(ProveedorPago.DevolucionNoDisponible.class).hasMessageContaining("ruc");
    }

    // ------------------------------------------------------------------ CIP

    private PagoConCip.CipCreado cip(CodigoOrden codigo, String correo) {
        return ((PagoConCip) niubiz).crearCip(new PagoConCip.SolicitudCip(codigo, Dinero.soles("30.00"),
                AHORA.plus(Duration.ofHours(24)), cuenta, "Ana Quispe", correo));
    }

    @Test
    void elCipSeCreaConElMontoYElCodigoDeLaOrdenYLaInstruccionEsCorta() {
        CodigoOrden codigo = CodigoOrden.nuevo();

        PagoConCip.CipCreado creado = cip(codigo, "ana@ejemplo.pe");

        assertThat(creado.cip()).isEqualTo(NIUBIZ.cipDe(codigo.valor()));
        assertThat(creado.instruccion().tipo()).isEqualTo(Instruccion.Tipo.CODIGO);
        assertThat(creado.instruccion().textoParaPersona()).contains("S/ 30.00").contains("Pago de servicios")
                .contains("PagoEfectivo").contains(creado.cip()).doesNotContain("http");
        // PagoEfectivo lo vence el 28/10 a las 23:59 (hora de Lima), pero la orden vence antes: vale el de la orden.
        assertThat(creado.instruccion().venceEn()).isEqualTo(AHORA.plus(Duration.ofHours(24)));
        assertThat(NIUBIZ.cuerposCip().getFirst()).contains("\"amount\":\"30.00\"").contains(codigo.valor());
    }

    @Test
    void pedirElMismoCipDosVecesDaElMismoNumero() {
        CodigoOrden codigo = CodigoOrden.nuevo();

        assertThat(cip(codigo, "ana@ejemplo.pe").cip()).isEqualTo(cip(codigo, "ana@ejemplo.pe").cip());
        assertThat(NIUBIZ.cipsCreados()).isEqualTo(1);
    }

    @Test
    void sinCorreoDeLaPersonaUsaElDeRespaldoYSinNingunoNoSeCrea() {
        assertThatThrownBy(() -> cip(CodigoOrden.nuevo(), null)).isInstanceOf(NiubizApi.PasarelaRechaza.class);

        niubiz = pasarela("https://comercio.prueba", "pagos@comercio.prueba");
        assertThat(cip(CodigoOrden.nuevo(), null).cip()).isNotBlank();
        assertThat(NIUBIZ.cuerposCip().getLast()).contains("pagos@comercio.prueba");
    }

    private AvisoCrudo avisoCip(String cuerpo, String token) {
        Map<String, String> cab = token == null ? Map.of() : Map.of(NiubizPasarela.CABECERA_TOKEN_RUTA, token);
        return new AvisoCrudo(cab, cuerpo.getBytes(StandardCharsets.UTF_8));
    }

    private static final String PAGADO = "{\"operationNumber\":\"2020111101\",\"cip\":2556869,\"status\":\"Paid\",\"amount\":30.00}";

    @Test
    void elAvisoPagadoDelCipConTokenValidoSeTraduceAUnPago() throws Exception {
        AvisoPago aviso = niubiz.leerAviso(avisoCip(PAGADO, TOKEN_CIP), cuenta);

        assertThat(aviso.tipo()).isEqualTo(AvisoPago.Tipo.PAGADO);
        assertThat(aviso.referenciaProveedor()).isEqualTo("2556869");
        assertThat(aviso.importe()).isEqualTo(Dinero.soles("30.00"));
        assertThat(aviso.idAviso()).isEqualTo("CIP:2556869:PAID");
        assertThat(niubiz.leerAviso(avisoCip(PAGADO, TOKEN_CIP), cuenta).idAviso()).isEqualTo(aviso.idAviso());
    }

    @Test
    void unAvisoDeCipSinTokenOConTokenAjenoSeRechaza() {
        assertThatThrownBy(() -> niubiz.leerAviso(avisoCip(PAGADO, null), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
        assertThatThrownBy(() -> niubiz.leerAviso(avisoCip(PAGADO, "otro-token"), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void sinTokenConfiguradoNingunAvisoDeCipSeAcepta() {
        MockEnvironment sinToken = new MockEnvironment().withProperty("NIUBIZ_TEST_USUARIO", NiubizFalso.USUARIO)
                .withProperty("NIUBIZ_TEST_CLAVE", NiubizFalso.CLAVE).withProperty("NIUBIZ_TEST_MERCHANT_ID", NiubizFalso.MERCHANT);
        NiubizProperties p = new NiubizProperties(true, Ambiente.SANDBOX, NIUBIZ.url(), NIUBIZ.url(), Duration.ofSeconds(1),
                Duration.ofSeconds(1), 0, Duration.ZERO, Duration.ofMinutes(1), true, "x", "Lima", "LIM", "PER", "15001", "", "");
        NiubizPasarela sin = new NiubizPasarela(p, new ResolutorSecretos(sinToken), JsonMapper.builder().build(),
                Clock.systemUTC(), ZoneId.of("America/Lima"), sinToken);

        assertThatThrownBy(() -> sin.leerAviso(avisoCip(PAGADO, TOKEN_CIP), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void elAvisoExpiradoEsAutenticoPeroNoCambiaNada() {
        String expirado = "{\"operationNumber\":\"2020111101\",\"cip\":2556869,\"status\":\"Expired\",\"amount\":30.00}";

        assertThatThrownBy(() -> niubiz.leerAviso(avisoCip(expirado, TOKEN_CIP), cuenta))
                .isInstanceOf(ProveedorPago.SinEfecto.class);
    }

    @Test
    void unAvisoIncompletoOIlegibleSeRechaza() {
        assertThatThrownBy(() -> niubiz.leerAviso(avisoCip("{\"cip\":1,\"status\":\"Paid\"}", TOKEN_CIP), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
        assertThatThrownBy(() -> niubiz.leerAviso(avisoCip("{\"cip\":1,\"status\":\"Paid\",\"amount\":12.345}", TOKEN_CIP), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void elAvisoLlevaElImporteQueDiceNiubizParaQueElNucleoLoCompare() throws Exception {
        AvisoPago aviso = niubiz.leerAviso(avisoCip(PAGADO.replace("30.00", "25.00"), TOKEN_CIP), cuenta);

        assertThat(aviso.importe()).isEqualTo(Dinero.soles("25.00"));
    }

    @org.junit.jupiter.api.Test
    void elNombreDelCipEsUnaSolaPalabraSinTildes() {
        // Lo que acepta el sandbox de PagoEfectivo (27/10/2026): «Ana» sí; «Ana Maria» y «José» no.
        assertThat(NiubizPasarela.nombreParaCip("María José Pérez")).isEqualTo("Maria");
        assertThat(NiubizPasarela.nombreParaCip("  Ñuñez ")).isEqualTo("Nunez");
        assertThat(NiubizPasarela.nombreParaCip("O'Brien")).isEqualTo("OBrien");
        assertThat(NiubizPasarela.nombreParaCip("123")).isEqualTo("Participante");
        assertThat(NiubizPasarela.nombreParaCip(null)).isEqualTo("Participante");
    }
}
