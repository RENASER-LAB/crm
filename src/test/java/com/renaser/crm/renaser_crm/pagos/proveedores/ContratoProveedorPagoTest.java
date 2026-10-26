package com.renaser.crm.renaser_crm.pagos.proveedores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.AvisoCrudo;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.CobroCreado;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.SolicitudCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;

/**
 * Lo que <b>toda</b> pasarela tiene que cumplir para enchufarse al núcleo (sustitución de Liskov). Un adaptador nuevo
 * (Niubiz, BCP, Culqi, Izipay) extiende esta clase, implementa los cuatro métodos de abajo con su sandbox o sus
 * fixtures y, si pasa, se puede usar en lugar de cualquier otro.
 */
abstract class ContratoProveedorPagoTest {

    protected static final Instant AHORA = Instant.parse("2026-10-26T15:00:00Z");

    protected abstract ProveedorPago proveedor();

    protected abstract CuentaCobro cuenta();

    /** El aviso firmado que mandaría la pasarela cuando la persona paga ese cobro con ese importe. */
    protected abstract AvisoCrudo avisoDePago(CobroCreado cobro, CodigoOrden codigo, Dinero importe);

    /** Deja ese cobro como pagado en la pasarela, sin que llegue el aviso (para la reconciliación). */
    protected abstract void pagarSinAviso(CobroCreado cobro, CodigoOrden codigo, Dinero importe);

    private SolicitudCobro solicitud(CodigoOrden codigo) {
        return new SolicitudCobro(codigo, Dinero.soles("30.00"), AHORA.plus(Duration.ofHours(24)), cuenta());
    }

    @Test
    void tieneUnCodigoEnMayusculas() {
        assertThat(proveedor().codigo()).isNotBlank().isUpperCase();
    }

    @Test
    void crearUnCobroDevuelveUnaReferenciaYLaInstruccionConMontoYVencimiento() {
        SolicitudCobro s = solicitud(CodigoOrden.nuevo());

        CobroCreado cobro = proveedor().crearCobro(s);

        assertThat(cobro.referencia()).isNotBlank();
        assertThat(cobro.instruccion().venceEn()).isEqualTo(s.venceEn());
        assertThat(cobro.instruccion().valor()).isNotBlank();
        assertThat(cobro.instruccion().textoParaPersona()).contains("30.00");
    }

    @Test
    void crearElMismoCobroDosVecesDaLaMismaReferencia() {
        SolicitudCobro s = solicitud(CodigoOrden.nuevo());

        assertThat(proveedor().crearCobro(s).referencia()).isEqualTo(proveedor().crearCobro(s).referencia());
    }

    @Test
    void unAvisoFirmadoSeTraduceAlFormatoDelNucleo() throws Exception {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = proveedor().crearCobro(solicitud(codigo));

        AvisoPago aviso = proveedor().leerAviso(avisoDePago(cobro, codigo, Dinero.soles("30.00")), cuenta());

        assertThat(aviso.tipo()).isEqualTo(AvisoPago.Tipo.PAGADO);
        assertThat(aviso.importe()).isEqualTo(Dinero.soles("30.00"));
        assertThat(aviso.referenciaProveedor()).isEqualTo(cobro.referencia());
        assertThat(aviso.idAviso()).isNotBlank();
    }

    @Test
    void unAvisoAlteradoONoFirmadoSeRechaza() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = proveedor().crearCobro(solicitud(codigo));
        AvisoCrudo bueno = avisoDePago(cobro, codigo, Dinero.soles("30.00"));
        byte[] alterado = new String(bueno.cuerpo()).replace("30.00", "3.00").getBytes();
        Map<String, String> sinFirma = new HashMap<>(bueno.cabeceras());
        sinFirma.replaceAll((k, v) -> "");

        assertThatThrownBy(() -> proveedor().leerAviso(new AvisoCrudo(bueno.cabeceras(), alterado), cuenta()))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
        assertThatThrownBy(() -> proveedor().leerAviso(new AvisoCrudo(sinFirma, bueno.cuerpo()), cuenta()))
                .isInstanceOf(ProveedorPago.FirmaInvalida.class);
    }

    @Test
    void consultarDiceSiSePagoAunqueElAvisoNoLlegue() {
        CodigoOrden codigo = CodigoOrden.nuevo();
        CobroCreado cobro = proveedor().crearCobro(solicitud(codigo));
        assertThat(proveedor().consultar(cobro.referencia(), cuenta())).isEmpty();

        pagarSinAviso(cobro, codigo, Dinero.soles("30.00"));

        assertThat(proveedor().consultar(cobro.referencia(), cuenta()))
                .hasValueSatisfying(a -> {
                    assertThat(a.tipo()).isEqualTo(AvisoPago.Tipo.PAGADO);
                    assertThat(a.importe()).isEqualTo(Dinero.soles("30.00"));
                });
    }
}
