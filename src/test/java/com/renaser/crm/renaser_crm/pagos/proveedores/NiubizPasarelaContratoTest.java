package com.renaser.crm.renaser_crm.pagos.proveedores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.AvisoCrudo;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.CobroCreado;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.SolicitudCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizProperties.Ambiente;

import tools.jackson.databind.json.JsonMapper;

/**
 * Niubiz cumple el contrato de toda pasarela (el mismo del simulador) contra un Niubiz falso sobre HTTP real, y además
 * lo propio de esta pasarela: token reutilizado y renovado, reintentos acotados, firma, aviso repetido, importe distinto
 * y confirmación contra la consulta de la orden.
 */
class NiubizPasarelaContratoTest extends ContratoProveedorPagoTest {

    private static final NiubizFalso NIUBIZ = new NiubizFalso();
    private static final String CLAVE = NiubizFalso.CLAVE;

    private final MockEnvironment entorno = entorno();
    private NiubizPasarela niubiz;
    private final CuentaCobro cuenta = CuentaCobro.nueva(NiubizPasarela.CODIGO, "Niubiz de prueba",
            "NIUBIZ_TEST_CLAVE", null, AHORA);

    @AfterAll
    static void cerrar() {
        NIUBIZ.close();
    }

    @BeforeEach
    void pasarela() {
        niubiz = pasarela(true);
        NIUBIZ.fallar(0);
    }

    private static MockEnvironment entorno() {
        return new MockEnvironment().withProperty("NIUBIZ_TEST_USUARIO", NiubizFalso.USUARIO)
                .withProperty("NIUBIZ_TEST_CLAVE", CLAVE).withProperty("NIUBIZ_TEST_MERCHANT_ID", NiubizFalso.MERCHANT);
    }

    private NiubizPasarela pasarela(boolean exigirFirma) {
        NiubizProperties p = new NiubizProperties(true, Ambiente.SANDBOX, NIUBIZ.url(), NIUBIZ.url(),
                Duration.ofSeconds(1), Duration.ofSeconds(2), 2, Duration.ofMillis(5), Duration.ofMinutes(45),
                exigirFirma, "https://comercio.prueba", "Lima", "LIM", "PER", "15001", "", "");
        return new NiubizPasarela(p, new ResolutorSecretos(entorno), JsonMapper.builder().build(), Clock.systemUTC(),
                ZoneId.of("America/Lima"), entorno);
    }

    @Override
    protected ProveedorPago proveedor() {
        return niubiz;
    }

    @Override
    protected CuentaCobro cuenta() {
        return cuenta;
    }

    @Override
    protected AvisoCrudo avisoDePago(CobroCreado cobro, CodigoOrden codigo, Dinero importe) {
        NIUBIZ.pagar(cobro.referencia());
        return firmado(NIUBIZ.callbackDePago(cobro.referencia()));
    }

    @Override
    protected void pagarSinAviso(CobroCreado cobro, CodigoOrden codigo, Dinero importe) {
        NIUBIZ.pagar(cobro.referencia());
    }

    private static AvisoCrudo firmado(byte[] cuerpo) {
        return new AvisoCrudo(Map.of(NiubizPasarela.CABECERA_FIRMA, NiubizPasarela.firmar(cuerpo, CLAVE)), cuerpo);
    }

    private SolicitudCobro solicitud(CodigoOrden codigo, String monto) {
        return new SolicitudCobro(codigo, Dinero.soles(monto), AHORA.plus(Duration.ofHours(24)), cuenta);
    }

    // ------------------------------------------------------------------ crear el cobro

    @Test
    void creaUnaOrdenSinglepayEnSolesConLaReferenciaYElVencimientoDeLasVeinticuatroHoras() {
        CodigoOrden codigo = CodigoOrden.nuevo();

        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));

        assertThat(cobro.referencia()).isEqualTo(codigo.valor());
        assertThat(cobro.instruccion().tipo()).isEqualTo(Instruccion.Tipo.ENLACE);
        assertThat(cobro.instruccion().valor()).startsWith("https://pagos.niubiz.test/l/");
        assertThat(cobro.instruccion().textoParaPersona()).contains("S/ 30.00").contains(cobro.instruccion().valor());
        assertThat(NIUBIZ.orden(codigo.valor()).amount()).isEqualByComparingTo("30.00");
        // 15:00 UTC del 26/10 + 24 h, en el formato que pide la doc de Niubiz.
        assertThat(NIUBIZ.orden(codigo.valor()).expirationDate()).isEqualTo("2026-10-27T15:00:00-0000");
    }

    @Test
    void pedirElMismoCobroDosVecesNoCreaDosOrdenesYDaElMismoEnlace() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        int antes = NIUBIZ.ordenesCreadas();

        CobroCreado uno = niubiz.crearCobro(solicitud(codigo, "30.00"));
        CobroCreado otro = niubiz.crearCobro(solicitud(codigo, "30.00"));

        assertThat(NIUBIZ.ordenesCreadas()).isEqualTo(antes + 1);
        assertThat(otro.instruccion().valor()).isEqualTo(uno.instruccion().valor());
    }

    @Test
    void soloCobraEnSoles() {
        SolicitudCobro dolares = new SolicitudCobro(CodigoOrden.nuevo(), Dinero.de("30.00", "USD"), AHORA.plusSeconds(60),
                cuenta);

        assertThatThrownBy(() -> niubiz.crearCobro(dolares)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ token, reintentos, credenciales

    @Test
    void elTokenSeReutilizaEntreLlamadas() {
        NiubizPasarela nueva = pasarela(true);
        int antes = NIUBIZ.tokensEmitidos();
        CodigoOrden codigo = CodigoOrden.nuevo();

        nueva.crearCobro(solicitud(codigo, "30.00"));
        nueva.consultar(codigo.valor(), cuenta);
        nueva.consultar(codigo.valor(), cuenta);

        assertThat(NIUBIZ.tokensEmitidos()).isEqualTo(antes + 1);
    }

    @Test
    void siElTokenSeInvalidaPideUnoNuevoUnaVezYSigue() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        niubiz.crearCobro(solicitud(codigo, "30.00"));
        int antes = NIUBIZ.tokensEmitidos();

        NIUBIZ.revocarToken();

        assertThat(niubiz.consultar(codigo.valor(), cuenta)).isEmpty();
        assertThat(NIUBIZ.tokensEmitidos()).isEqualTo(antes + 1);
    }

    @Test
    void unaCaidaPasajeraSeReintentaYUnaLargaSeRindeSinCobrarDeMas() {
        NIUBIZ.fallar(2);
        CodigoOrden codigo = CodigoOrden.nuevo();
        assertThat(niubiz.crearCobro(solicitud(codigo, "30.00")).referencia()).isEqualTo(codigo.valor());

        NIUBIZ.fallar(10);
        CodigoOrden otro = CodigoOrden.nuevo();
        int llamadas = NIUBIZ.llamadasCrear();
        assertThatThrownBy(() -> niubiz.crearCobro(solicitud(otro, "30.00")))
                .isInstanceOf(NiubizApi.PasarelaNoResponde.class);
        // La primera + 2 reintentos, ni una más.
        assertThat(NIUBIZ.llamadasCrear() - llamadas).isEqualTo(3);
        assertThat(NIUBIZ.orden(otro.valor())).isNull();
    }

    @Test
    void credencialesEquivocadasFallanSinReintentar() {
        MockEnvironment mala = new MockEnvironment().withProperty("NIUBIZ_TEST_USUARIO", NiubizFalso.USUARIO)
                .withProperty("NIUBIZ_TEST_CLAVE", "otra").withProperty("NIUBIZ_TEST_MERCHANT_ID", NiubizFalso.MERCHANT);
        NiubizProperties p = new NiubizProperties(true, Ambiente.SANDBOX, NIUBIZ.url(), NIUBIZ.url(),
                Duration.ofSeconds(1), Duration.ofSeconds(2), 2, Duration.ofMillis(5), Duration.ofMinutes(45), true, "https://comercio.prueba", "Lima", "LIM", "PER", "15001", "", "");
        NiubizPasarela conMalaClave = new NiubizPasarela(p, new ResolutorSecretos(mala), JsonMapper.builder().build(),
                Clock.systemUTC(), ZoneId.of("America/Lima"), mala);
        int antes = NIUBIZ.llamadasCrear();

        assertThatThrownBy(() -> conMalaClave.crearCobro(solicitud(CodigoOrden.nuevo(), "30.00")))
                .isInstanceOf(NiubizApi.PasarelaRechaza.class);
        assertThat(NIUBIZ.llamadasCrear()).isEqualTo(antes);
    }

    @Test
    void laCuentaTieneQueGuardarElNombreDeLaClaveConSufijo() {
        CuentaCobro mal = CuentaCobro.nueva(NiubizPasarela.CODIGO, "Mal", "NIUBIZ_TEST_SECRETO", null, AHORA);

        assertThatThrownBy(() -> niubiz.consultar("RN-ABCDEF", mal)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("_CLAVE");
    }

    @Test
    void enSandboxConElPerfilProdNoArranca() {
        MockEnvironment prod = entorno();
        prod.setActiveProfiles("prod");
        NiubizProperties p = new NiubizProperties(true, Ambiente.SANDBOX, "", "", Duration.ofSeconds(1),
                Duration.ofSeconds(1), 0, Duration.ZERO, Duration.ofMinutes(1), true, "https://comercio.prueba", "Lima", "LIM", "PER", "15001", "", "");

        assertThatThrownBy(() -> new NiubizPasarela(p, new ResolutorSecretos(prod), JsonMapper.builder().build(),
                Clock.systemUTC(), ZoneId.of("America/Lima"), prod)).isInstanceOf(IllegalStateException.class);
    }

    // ------------------------------------------------------------------ avisos

    @Test
    void unAvisoConFirmaDeOtraClaveSeRechazaYNoPagaNada() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        NIUBIZ.pagar(cobro.referencia());
        byte[] cuerpo = NIUBIZ.callbackDePago(cobro.referencia());

        assertThatThrownBy(() -> niubiz.leerAviso(new AvisoCrudo(
                Map.of(NiubizPasarela.CABECERA_FIRMA, NiubizPasarela.firmar(cuerpo, "clave-ajena")), cuerpo), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void elMismoAvisoRepetidoTraeElMismoIdParaQueElNucleoLoReconozca() throws Exception {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        AvisoCrudo crudo = avisoDePago(cobro, codigo, Dinero.soles("30.00"));

        AvisoPago primero = niubiz.leerAviso(crudo, cuenta);
        AvisoPago segundo = niubiz.leerAviso(crudo, cuenta);

        assertThat(segundo.idAviso()).isEqualTo(primero.idAviso());
        // Y es el mismo que ve la reconciliación, así no se aplica dos veces.
        assertThat(niubiz.consultar(cobro.referencia(), cuenta)).hasValueSatisfying(
                c -> assertThat(c.idAviso()).isEqualTo(primero.idAviso()));
    }

    @Test
    void siNiubizTieneOtroImporteQueNosotrosElAvisoLoLleva() throws Exception {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        NIUBIZ.cambiarMonto(cobro.referencia(), "25.00");
        NIUBIZ.pagar(cobro.referencia());

        AvisoPago aviso = niubiz.leerAviso(firmado(NIUBIZ.callbackDePago(cobro.referencia())), cuenta);

        // El importe sale de Niubiz; el núcleo lo compara con la orden y la deja MONTO_DISTINTO para revisar.
        assertThat(aviso.importe()).isEqualTo(Dinero.soles("25.00"));
    }

    @Test
    void unCallbackQueDiceUnImporteQueNiubizNoTieneSeRechazaAunqueVengaFirmado() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        NIUBIZ.pagar(cobro.referencia());
        byte[] mentiroso = new String(NIUBIZ.callbackDePago(cobro.referencia())).replace("\"amount\":30.00",
                "\"amount\":1.00").getBytes();

        assertThatThrownBy(() -> niubiz.leerAviso(firmado(mentiroso), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void unCallbackDePagoQueNiubizNoConfirmaSeRechaza() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        // Nadie pagó en Niubiz: la orden sigue PENDING aunque el callback diga COMPLETED.
        byte[] sinPago = new String(NIUBIZ.callbackDePago(cobro.referencia())).getBytes();

        assertThatThrownBy(() -> niubiz.leerAviso(firmado(sinPago), cuenta))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class).hasMessageContaining("no confirma");
    }

    @Test
    void sinExigirFirmaIgualSeConfirmaConNiubizYUnaOrdenSinPagoNoPasa() throws Exception {
        NiubizPasarela sinFirma = pasarela(false);
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = sinFirma.crearCobro(solicitud(codigo, "30.00"));
        byte[] cuerpo = NIUBIZ.callbackDePago(cobro.referencia());
        AvisoCrudo sinCabecera = new AvisoCrudo(Map.of(), cuerpo);

        assertThatThrownBy(() -> sinFirma.leerAviso(sinCabecera, cuenta)).isInstanceOf(ProveedorPago.FirmaInvalida.class);
        NIUBIZ.pagar(cobro.referencia());
        assertThat(sinFirma.leerAviso(sinCabecera, cuenta).tipo()).isEqualTo(AvisoPago.Tipo.PAGADO);
    }

    @Test
    void elAvisoDeExpiracionEsAutenticoPeroNoCambiaNada() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = niubiz.crearCobro(solicitud(codigo, "30.00"));
        NIUBIZ.expirar(cobro.referencia());

        assertThatThrownBy(() -> niubiz.leerAviso(firmado(NIUBIZ.callbackDeExpiracion(cobro.referencia())), cuenta))
                .isInstanceOf(ProveedorPago.SinEfecto.class);
        assertThat(niubiz.consultar(cobro.referencia(), cuenta)).isEmpty();
    }

    @Test
    void consultarUnaOrdenQueNiubizNoConoceEsVacio() {
        assertThat(niubiz.consultar("RN-ZZZZZZ", cuenta)).isEmpty();
    }
}
