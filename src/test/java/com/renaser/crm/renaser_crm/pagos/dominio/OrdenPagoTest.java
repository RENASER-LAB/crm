package com.renaser.crm.renaser_crm.pagos.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** Las reglas del cobro, sin Spring ni base: importe exacto, plazo de 24 h, pago tardío y reembolso. */
class OrdenPagoTest {

    private static final Instant T0 = Instant.parse("2026-10-26T15:00:00Z");
    private static final Duration UN_DIA = Duration.ofHours(24);

    private final CuentaCobro cuenta = CuentaCobro.nueva("SIMULADOR", "Cuenta de prueba", "PAGOS_SIMULADOR_SECRETO",
            null, T0.minusSeconds(3600));

    @Test
    void nacePendienteConLaCuentaActivaYVenceEn24Horas() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(orden.cuentaCobroId()).isEqualTo(cuenta.id());
        assertThat(orden.proveedor()).isEqualTo("SIMULADOR");
        assertThat(orden.venceEn()).isEqualTo(T0.plus(UN_DIA));
        assertThat(orden.codigo().valor()).matches("RN-[2-9A-HJKMNP-Z]{6}");
        assertThat(orden.vigente(T0.plus(Duration.ofHours(23)))).isTrue();
        assertThat(orden.vigente(T0.plus(UN_DIA))).isFalse();
    }

    @Test
    void conUnaCuentaRetiradaNoSeCobra() {
        CuentaCobro retirada = cuenta.retirada(T0);

        assertThatThrownBy(() -> OrdenPago.nueva(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), retirada,
                Dinero.soles("30"), "clave", null, T0, UN_DIA)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void alElegirOtraOfertaLaOrdenDejaDeEstarVivaPeroUnPagoPrevioSeReconoce() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.dejarDeEstarViva()).isTrue();
        assertThat(orden.estado()).isEqualTo(EstadoOrden.VENCIDA);
        assertThat(orden.vigente(T0)).isFalse();
        assertThat(orden.dejarDeEstarViva()).isFalse();
        // Quien ya había pagado con ese código no pierde su dinero.
        assertThat(orden.aplicar(pago("30"))).isEqualTo(ResultadoAviso.PAGADA_TARDE);
    }

    @Test
    void elPagoConElMismoImporteLaPaga() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.aplicar(pago("30"))).isEqualTo(ResultadoAviso.PAGADA);
        assertThat(orden.estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(orden.pagadaEn()).isEqualTo(T0.plusSeconds(60));
        assertThat(orden.medio()).isEqualTo("YAPE");
        assertThat(orden.numeroOperacion()).isEqualTo("OP-1");
    }

    @Test
    void unImporteDistintoNoPagaYLoDice() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.aplicar(pago("29.00"))).isEqualTo(ResultadoAviso.MONTO_DISTINTO);
        assertThat(orden.aplicar(new AvisoPago("a", "ref", null, AvisoPago.Tipo.PAGADO, Dinero.de("30.00", "USD"),
                "YAPE", null, T0))).isEqualTo(ResultadoAviso.MONTO_DISTINTO);
        assertThat(orden.estado()).isEqualTo(EstadoOrden.PENDIENTE);
    }

    @Test
    void elMismoPagoDosVecesNoCambiaNada() {
        OrdenPago orden = orden("30.00");
        orden.aplicar(pago("30"));

        assertThat(orden.aplicar(pago("30"))).isEqualTo(ResultadoAviso.YA_ESTABA);
    }

    @Test
    void vencidaYLuegoPagadaSeRespetaComoTardia() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.vencer(T0.plus(UN_DIA).minusSeconds(1))).isFalse();
        assertThat(orden.vencer(T0.plus(UN_DIA))).isTrue();
        assertThat(orden.estado()).isEqualTo(EstadoOrden.VENCIDA);
        assertThat(orden.aplicar(pago("30"))).isEqualTo(ResultadoAviso.PAGADA_TARDE);
        assertThat(orden.estado()).isEqualTo(EstadoOrden.PAGADA);
    }

    @Test
    void soloSeReembolsaLoPagado() {
        OrdenPago pendiente = orden("30.00");
        assertThat(pendiente.aplicar(aviso(AvisoPago.Tipo.REEMBOLSADO))).isEqualTo(ResultadoAviso.TRANSICION_INVALIDA);

        OrdenPago pagada = orden("30.00");
        pagada.aplicar(pago("30"));
        assertThat(pagada.aplicar(aviso(AvisoPago.Tipo.REEMBOLSADO))).isEqualTo(ResultadoAviso.REEMBOLSADA);
        assertThat(pagada.estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        // Reembolsada no vuelve a pagarse con un aviso viejo.
        assertThat(pagada.aplicar(pago("30"))).isEqualTo(ResultadoAviso.TRANSICION_INVALIDA);
    }

    @Test
    void anularUnaPendienteLaCierra() {
        OrdenPago orden = orden("30.00");

        assertThat(orden.aplicar(aviso(AvisoPago.Tipo.ANULADO))).isEqualTo(ResultadoAviso.ANULADA);
        assertThat(orden.vencer(T0.plus(UN_DIA))).isFalse();
    }

    @Test
    void laInstruccionSoloSeRegistraMientrasEstaPendiente() {
        OrdenPago orden = orden("30.00");
        Instruccion codigo = new Instruccion(Instruccion.Tipo.CODIGO, "123456", "Paga con el código 123456",
                orden.venceEn());

        orden.registrarCobro("ref-1", codigo);
        assertThat(orden.referenciaProveedor()).isEqualTo("ref-1");
        assertThat(orden.instruccion()).isEqualTo(codigo);

        orden.aplicar(pago("30"));
        assertThatThrownBy(() -> orden.registrarCobro("ref-2", codigo)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void losDatosFiscalesSeValidan() {
        assertThat(new DatosFiscales(DatosFiscales.TipoDocumento.DNI, " 45678912 ", null).numero()).isEqualTo("45678912");
        assertThat(new DatosFiscales(DatosFiscales.TipoDocumento.RUC, "20123456789", "Renaser SAC").esFactura()).isTrue();
        assertThatThrownBy(() -> new DatosFiscales(DatosFiscales.TipoDocumento.DNI, "1234", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DatosFiscales(DatosFiscales.TipoDocumento.RUC, "20123456789", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private OrdenPago orden(String monto) {
        return OrdenPago.nueva(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), cuenta, Dinero.soles(monto),
                "clave", null, T0, UN_DIA);
    }

    private static AvisoPago pago(String monto) {
        return new AvisoPago("aviso-" + monto, "ref", null, AvisoPago.Tipo.PAGADO, Dinero.soles(monto), "YAPE", "OP-1",
                T0.plusSeconds(60));
    }

    private static AvisoPago aviso(AvisoPago.Tipo tipo) {
        return new AvisoPago("aviso-" + tipo, "ref", null, tipo, null, null, null, T0.plusSeconds(120));
    }
}
