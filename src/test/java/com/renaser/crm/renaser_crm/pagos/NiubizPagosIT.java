package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.TareasDePago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizFalso;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizPasarela;
import com.renaser.crm.renaser_crm.shared.dto.Estado;

/**
 * El recorrido completo con Niubiz (specs/022), contra un Niubiz falso sobre HTTP real y la misma entrada por la que
 * llegará el de verdad: enlace de pago, callback firmado, repetido, importe distinto, reconciliación, expiración, y que
 * un evento gratuito no toca la pasarela. Corre en H2, igual que el despliegue.
 */
@RecordApplicationEvents
@TestPropertySource(properties = "renaser.pagos.reconciliar-tras=0s")
class NiubizPagosIT extends PruebaDeIntegracion {

    private static final NiubizFalso NIUBIZ = new NiubizFalso();
    private static final String TELEFONO = "+51999777666";

    @DynamicPropertySource
    static void niubiz(DynamicPropertyRegistry registro) {
        registro.add("renaser.pagos.niubiz.habilitado", () -> "true");
        registro.add("renaser.pagos.niubiz.url-seguridad", NIUBIZ::url);
        registro.add("renaser.pagos.niubiz.url-ordenes", NIUBIZ::url);
        registro.add("NIUBIZ_IT_USUARIO", () -> NiubizFalso.USUARIO);
        registro.add("NIUBIZ_IT_CLAVE", () -> NiubizFalso.CLAVE);
        registro.add("NIUBIZ_IT_MERCHANT_ID", () -> NiubizFalso.MERCHANT);
        registro.add("NIUBIZ_IT_TOKEN_AVISO_CIP", () -> NiubizFalso.TOKEN_AVISO_CIP);
        registro.add("renaser.pagos.niubiz.url-comercio", () -> "https://comercio.prueba");
        registro.add("renaser.pagos.niubiz.correo-cip", () -> "pagos@comercio.prueba");
    }

    @AfterAll
    static void cerrar() {
        NIUBIZ.close();
    }

    @Autowired private SolicitarCobro solicitar;
    @Autowired private Cobros cobros;
    @Autowired private com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados confirmados;
    @Autowired private com.renaser.crm.renaser_crm.pagos.aplicacion.ElegirMetodoDePago elegir;
    @Autowired private CambiarCuentaActiva cuentas;
    @Autowired private OrdenesPago ordenes;
    @Autowired private TareasDePago tareas;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;
    @Autowired private ApplicationEvents publicados;

    private Campana campana;
    private CuentaCobro cuenta;

    @BeforeEach
    void eventoDePagoConNiubizActiva() {
        NIUBIZ.reiniciar();
        Evento evento = crearEvento("taller-cobrado", 15, 4);
        crearDiaFuturo(evento);
        campana = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Taller cobrado", "cobra"
                + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM' where id = ?")
                .params(new BigDecimal("30.00"), campana.getId()).update();
        cuenta = cuentas.activar("niubiz", "Niubiz de pruebas", "NIUBIZ_IT_CLAVE", "BCP 191-xxx", "prueba",
                Set.of(MetodoPago.TARJETA, MetodoPago.YAPE, MetodoPago.CIP));
    }

    @Test
    void laPersonaRecibeUnEnlaceYElCallbackFirmadoLaPagaEmiteLaEntradaYNoSeAplicaDosVeces() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        OrdenPago orden = solicitar.para(ana, campana.getId(), null).orden();
        String codigo = orden.codigo().valor();

        assertThat(orden.instruccion().tipo()).isEqualTo(Instruccion.Tipo.ENLACE);
        assertThat(orden.instruccion().textoParaPersona()).contains("S/ 30.00").contains("https://pagos.niubiz.test/l/");
        assertThat(orden.referenciaProveedor()).isEqualTo(codigo);
        assertThat(solicitar.para(ana, campana.getId(), null).orden().id()).isEqualTo(orden.id());
        assertThat(NIUBIZ.ordenesCreadas()).isEqualTo(1);
        // Una orden esperando el pago (en plazo) es «pago pendiente»: así sabe el bot que una captura es de un pago que espera.
        assertThat(confirmados.tienePagoPendiente(ana)).isTrue();

        NIUBIZ.pagar(codigo);
        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));
        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(status().isOk()).andExpect(content().string("REPETIDO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(asistentes.findById(ana).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
        assertThat(confirmados.tienePagoPendiente(ana)).isFalse();
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(publicados.stream(PagoConfirmado.class)).hasSize(1);
    }

    @Test
    void unCallbackSinFirmaOConFirmaFalsaNoGuardaNadaAunqueNiubizYaCobro() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        NIUBIZ.pagar(codigo);
        byte[] cuerpo = NIUBIZ.callbackDePago(codigo);

        mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id()).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id()).header("NBZ-Signature", "falsa")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isUnauthorized());

        assertThat(jdbc.sql("select count(*) from crm.aviso_pago").query(Long.class).single()).isZero();
        assertThat(entradas(ana)).isZero();
    }

    @Test
    void unPagoConOtroImporteEnNiubizNoPagaYQuedaParaRevisar() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        NIUBIZ.cambiarMonto(codigo, "29.00");
        NIUBIZ.pagar(codigo);

        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(entradas(ana)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_MONTO_DISTINTO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void siElCallbackSePierdeLaReconciliacionConsultaANiubizYLaPaga() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        assertThat(tareas.reconciliar()).isZero();

        NIUBIZ.pagar(codigo);
        assertThat(tareas.reconciliar()).isEqualTo(1);
        assertThat(tareas.reconciliar()).isZero();

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(entradas(ana)).isEqualTo(1);
        // Si el callback llega tarde, ya estaba aplicado: no duplica.
        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(content().string("REPETIDO"));
        assertThat(entradas(ana)).isEqualTo(1);
    }

    @Test
    void elAvisoDeExpiracionSeContestaBienPeroNoSeGuardaNiCambiaLaOrden() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        NIUBIZ.expirar(codigo);

        callback(NIUBIZ.callbackDeExpiracion(codigo), true).andExpect(status().isOk())
                .andExpect(content().string("IGNORADO"));

        assertThat(jdbc.sql("select count(*) from crm.aviso_pago").query(Long.class).single()).isZero();
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
    }

    @Test
    void unEventoGratuitoNoTocaLaPasarela() throws Exception {
        Evento gratis = crearEvento("taller-gratis", 15, 4);
        crearDiaFuturo(gratis);
        Campana campanaGratis = campanas.save(new Campana(UUID.randomUUID(), gratis.getId(), null, "Taller gratis",
                "gratis" + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        UUID luis = inscrita("taller-gratis", "+51999777555", false);
        int tokens = NIUBIZ.tokensEmitidos();
        int creadas = NIUBIZ.llamadasCrear();

        assertThat(solicitar.para(luis, campanaGratis.getId(), null).estado())
                .isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM);

        assertThat(NIUBIZ.llamadasCrear()).isEqualTo(creadas);
        assertThat(NIUBIZ.tokensEmitidos()).isEqualTo(tokens);
        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isZero();
        assertThat(entradas(luis)).isEqualTo(1);
    }

    @Test
    void siNiubizNoRespondeLaOrdenNoSeCreaYElBotPuedeReintentar() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        NIUBIZ.fallar(10);

        SolicitarCobro.Resultado caida = solicitar.para(ana, campana.getId(), null);
        assertThat(caida.estado()).isEqualTo(SolicitarCobro.Estado.PROVEEDOR_NO_RESPONDE);

        NIUBIZ.fallar(0);
        SolicitarCobro.Resultado recuperada = solicitar.para(ana, campana.getId(), null);
        assertThat(recuperada.estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        assertThat(recuperada.orden().id()).isEqualTo(caida.orden().id());
        assertThat(NIUBIZ.ordenesCreadas()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ métodos de pago (specs/022)

    private static final String CELULAR = NiubizFalso.CELULAR;

    @Test
    void conVariosMetodosActivosElCobroLosListaYSinEllosSigueComoSiempre() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);

        assertThat(cobros.instruccionPara(ana).metodos()).containsExactly("TARJETA", "YAPE", "CIP");

        cuentas.activar("niubiz", "Solo tarjeta", "NIUBIZ_IT_CLAVE", null, "prueba");
        UUID luis = inscrita("taller-cobrado", "+51999777555", true);
        assertThat(cobros.instruccionPara(luis).metodos()).isEmpty();
        assertThat(cobros.elegirMetodo(luis, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO).estado())
                .isEqualTo("METODO_NO_DISPONIBLE");
        assertThat(NIUBIZ.llamadasYape()).isZero();
    }

    @Test
    void yapeConUnCodigoBuenoPagaDeInmediatoEmiteLaEntradaYNoCobraDosVeces() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        var r = cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO);

        assertThat(r.estado()).isEqualTo("PAGADO");
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(ordenes.porCodigo(codigo).orElseThrow().medio()).isEqualTo("YAPE");
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(publicados.stream(PagoConfirmado.class)).hasSize(1);
        assertThat(NIUBIZ.cobrosYape()).containsOnlyKeys(codigo + "-1");

        // Pedirlo otra vez (un reintento del bot) no cobra de nuevo ni duplica la entrada.
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO).estado()).isEqualTo("PAGADO");
        assertThat(NIUBIZ.llamadasAutorizacion()).isEqualTo(1);
        assertThat(entradas(ana)).isEqualTo(1);
    }

    @Test
    void yapeConUnCodigoMaloSePuedeReintentarYConElBuenoPagaSinGuardarNingunCodigo() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        var malo = cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_MALO);
        assertThat(malo.estado()).isEqualTo("RECHAZADO");
        assertThat(malo.puedeReintentar()).isTrue();
        assertThat(malo.texto()).contains("código de Yape");
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(entradas(ana)).isZero();

        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO).estado()).isEqualTo("PAGADO");
        assertThat(ordenes.porCodigo(codigo).orElseThrow().intentosYape()).isEqualTo(2);
        // Ni el código ni el celular de Yape quedan en ninguna tabla del CRM.
        assertThat(tablasQueContienen(NiubizFalso.OTP_BUENO)).isEmpty();
        assertThat(tablasQueContienen(CELULAR)).isEmpty();
    }

    @Test
    void yapeTieneUnTopeDeIntentosPorOrden() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        for (int i = 1; i <= 4; i++) {
            assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_MALO).estado())
                    .isEqualTo("RECHAZADO");
        }
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_MALO).estado())
                .isEqualTo("INTENTOS_AGOTADOS");
        int llamadas = NIUBIZ.llamadasYape();
        // Con el tope alcanzado ni un código bueno se prueba: la persona elige otra forma de pago.
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO).estado())
                .isEqualTo("INTENTOS_AGOTADOS");
        assertThat(NIUBIZ.llamadasYape()).isEqualTo(llamadas);
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
    }

    @Test
    void siYapeNoRespondeLaOrdenNoSePagaYQuedaParaRevisarSinReintentarSola() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        var r = cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_SIN_RESPUESTA);

        assertThat(r.estado()).isEqualTo("EN_REVISION");
        assertThat(r.texto()).contains("No pagues otra vez");
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(NIUBIZ.llamadasYape()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_YAPE_INCIERTO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void cipSePideUnaSolaVezYSuAvisoFirmadoConTokenPagaLaOrden() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        var r = cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);
        assertThat(r.estado()).isEqualTo("LISTA");
        String cip = NIUBIZ.cipDe(codigo);
        assertThat(r.texto()).contains(cip).contains("PagoEfectivo");
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null).texto()).isEqualTo(r.texto());
        assertThat(NIUBIZ.cipsCreados()).isEqualTo(1);
        // Volver a la tarjeta sigue dando el enlace.
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.TARJETA, null, null).texto()).contains("https://pagos.niubiz.test/l/");

        String paid = "{\"operationNumber\":\"" + codigo + "\",\"cip\":" + cip + ",\"status\":\"Paid\",\"amount\":30.00}";
        avisoCip(paid, NiubizFalso.TOKEN_AVISO_CIP).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));
        avisoCip(paid, NiubizFalso.TOKEN_AVISO_CIP).andExpect(status().isOk()).andExpect(content().string("REPETIDO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(ordenes.porCodigo(codigo).orElseThrow().medio()).isEqualTo("PAGOEFECTIVO");
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(publicados.stream(PagoConfirmado.class)).hasSize(1);
    }

    @Test
    void unAvisoDeCipSinTokenConTokenAjenoOParaUnCipAjenoNoPagaNada() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);
        String cip = NIUBIZ.cipDe(codigo);
        String paid = "{\"operationNumber\":\"1\",\"cip\":" + cip + ",\"status\":\"Paid\",\"amount\":30.00}";

        avisoCip(paid, "token-falso").andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id()).contentType(MediaType.APPLICATION_JSON).content(paid))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("select count(*) from crm.aviso_pago").query(Long.class).single()).isZero();

        String ajeno = paid.replace(cip, "999000111");
        avisoCip(ajeno, NiubizFalso.TOKEN_AVISO_CIP).andExpect(status().isOk()).andExpect(content().string("SIN_ORDEN"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(entradas(ana)).isZero();
    }

    @Test
    void unCipPagadoPorOtroImporteQuedaParaRevisarYUnoExpiradoSeIgnora() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);
        String cip = NIUBIZ.cipDe(codigo);

        avisoCip("{\"operationNumber\":\"1\",\"cip\":" + cip + ",\"status\":\"Expired\",\"amount\":30.00}",
                NiubizFalso.TOKEN_AVISO_CIP).andExpect(status().isOk()).andExpect(content().string("IGNORADO"));
        assertThat(jdbc.sql("select count(*) from crm.aviso_pago").query(Long.class).single()).isZero();

        avisoCip("{\"operationNumber\":\"1\",\"cip\":" + cip + ",\"status\":\"Paid\",\"amount\":29.00}",
                NiubizFalso.TOKEN_AVISO_CIP).andExpect(status().isOk());
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(entradas(ana)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_MONTO_DISTINTO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void unEventoGratuitoNoOfreceMetodosNiTocaLaPasarela() throws Exception {
        Evento gratis = crearEvento("taller-gratis", 15, 4);
        crearDiaFuturo(gratis);
        campanas.save(new Campana(UUID.randomUUID(), gratis.getId(), null, "Taller gratis",
                "gratis" + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        UUID luis = inscrita("taller-gratis", "+51999777555", false);

        for (MetodoPago m : MetodoPago.values()) {
            assertThat(cobros.elegirMetodo(luis, null, m, CELULAR, NiubizFalso.OTP_BUENO).estado()).isEqualTo("NO_COBRA_EL_CRM");
        }
        assertThat(NIUBIZ.llamadasYape() + NIUBIZ.llamadasCrear() + NIUBIZ.tokensEmitidos() + NIUBIZ.cipsCreados()).isZero();
        assertThat(entradas(luis)).isEqualTo(1);
    }

    @Test
    void conLaReservaVencidaNoSeCobraConYapeNiSeDaCipNiLinkYNoSeLlamaAYape() throws Exception {
        UUID ana = inscrita("taller-cobrado", TELEFONO, true);
        OrdenPago orden = solicitar.para(ana, campana.getId(), null).orden();
        // La reserva venció (la 023 hará vencer la orden): su plazo ya pasó aunque siga PENDIENTE.
        jdbc.sql("update crm.orden_pago set creada_en = ?, vence_en = ? where codigo = ?")
                .params(java.sql.Timestamp.from(reloj.instant().minusSeconds(7200)),
                        java.sql.Timestamp.from(reloj.instant().minusSeconds(60)), orden.codigo().valor()).update();

        var yape = elegir.yape(orden.id(), CELULAR, NiubizFalso.OTP_BUENO);
        assertThat(yape.estado().name()).isEqualTo("SIN_CUPO");
        assertThat(yape.texto()).contains("cupo").contains("no se te cobró nada");
        assertThat(elegir.cip(orden.id(), "Ana", null).estado().name()).isEqualTo("SIN_CUPO");
        assertThat(elegir.tarjeta(orden.id()).estado().name()).isEqualTo("SIN_CUPO");

        assertThat(NIUBIZ.llamadasYape()).isZero();
        assertThat(NIUBIZ.llamadasAutorizacion()).isZero();
        assertThat(NIUBIZ.cipsCreados()).isZero();
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isNotEqualTo(EstadoOrden.PAGADA);
        assertThat(confirmados.tienePagoPendiente(ana)).isFalse(); // la reserva venció: ya no espera el pago
        assertThat(entradas(ana)).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions avisoCip(String cuerpo, String token) throws Exception {
        return mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id() + "/" + token)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    /** Las tablas del esquema del CRM que tienen ese texto en alguna columna (para probar que un secreto no se guardó). */
    private java.util.List<String> tablasQueContienen(String texto) throws Exception {
        java.util.List<String> halladas = new java.util.ArrayList<>();
        var origen = jdbc.sql("select table_name, column_name from information_schema.columns "
                + "where lower(table_schema) = 'crm' and lower(data_type) in ('character varying','text','character','json','jsonb')")
                .query((rs, n) -> new String[] {rs.getString(1), rs.getString(2)}).list();
        String corto = texto.endsWith("|") ? texto.substring(0, texto.length() - 1) : texto;
        for (String[] tc : origen) {
            long n = jdbc.sql("select count(*) from crm." + tc[0] + " where cast(" + tc[1] + " as varchar) like ?")
                    .param("%" + corto + "%").query(Long.class).single();
            if (n > 0) {
                halladas.add(tc[0] + "." + tc[1]);
            }
        }
        return halladas;
    }

    // ------------------------------------------------------------------ utilidades

    private org.springframework.test.web.servlet.ResultActions callback(byte[] cuerpo, boolean firmado) throws Exception {
        var r = post("/webhooks/pagos/niubiz/" + cuenta.id()).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (firmado) {
            r.header("NBZ-Signature", NiubizPasarela.firmar(cuerpo, NiubizFalso.CLAVE));
        }
        return mvc.perform(r);
    }

    private UUID inscrita(String slug, String telefono, boolean requierePago) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"%s","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(slug, telefono, requierePago)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tickets.length()").value(requierePago ? 0 : 1));
        Asistente a = asistentes.findByTelefonoNormalizado(telefono).getFirst();
        return a.getId();
    }

    private long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistente).query(Long.class).single();
    }
}
