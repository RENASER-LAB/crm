package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.aplicacion.TareasDePago;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.SimuladorPago;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/**
 * Criterios de aceptación del núcleo de pagos (specs/018) con el simulador, la base real y la misma entrada HTTP que
 * usará una pasarela: orden, instrucción, webhook firmado, repetidos, importe distinto, reconciliación, vencimiento,
 * cambio de cuenta, reembolso, y que una campaña gratuita o con enlace de afuera no pasa por aquí.
 */
@RecordApplicationEvents
@TestPropertySource(properties = "renaser.pagos.reconciliar-tras=0s")
class NucleoPagosIT extends PruebaDeIntegracion {

    private static final String SECRETO = "renaser.pagos.secreto-simulador-prueba";
    private static final String TELEFONO = "+51999777666";

    @Autowired private SolicitarCobro solicitar;
    @Autowired private CambiarCuentaActiva cuentas;
    @Autowired private OrdenesPago ordenes;
    @Autowired private TareasDePago tareas;
    @Autowired private SimuladorPago simulador;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;
    @Autowired private PagosConfirmados pagos;
    @Autowired private ApplicationEvents publicados;

    private Evento evento;
    private Campana campana;
    private CuentaCobro cuenta;

    @BeforeEach
    void eventoConCampanaQueCobraElCrm() {
        evento = crearEvento("taller-cobrado", 15, 4);
        crearDiaFuturo(evento);
        campana = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Taller cobrado", "cobra"
                + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        cobrarConElCrm(campana, "30.00");
        cuenta = cuentas.activar("simulador", "Cuenta simulada A", SECRETO, "BCP 191-xxx", "prueba");
    }

    // ------------------------------------------------------------------ AC-01, AC-02

    @Test
    void laOrdenNacePendienteConElPrecioYVenceEn24HorasYPedirlaOtraVezDaLaMisma() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);

        SolicitarCobro.Resultado primera = solicitar.para(ana, campana.getId(), null);
        SolicitarCobro.Resultado segunda = solicitar.para(ana, campana.getId(), null);

        assertThat(primera.estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        OrdenPago orden = primera.orden();
        assertThat(orden.estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(orden.importe()).isEqualTo(Dinero.soles("30.00"));
        assertThat(orden.cuentaCobroId()).isEqualTo(cuenta.id());
        assertThat(Duration.between(orden.creadaEn(), orden.venceEn())).isEqualTo(Duration.ofHours(24));
        assertThat(orden.instruccion().tipo()).isEqualTo(Instruccion.Tipo.CODIGO);
        assertThat(orden.instruccion().textoParaPersona()).contains("S/ 30.00").contains(orden.codigo().valor());
        assertThat(segunda.orden().id()).isEqualTo(orden.id());
        assertThat(segunda.orden().codigo()).isEqualTo(orden.codigo());
        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ AC-03, AC-04, AC-05

    @Test
    void elPagoFirmadoLaPagaEntregaLaEntradaYConfirmaUnaSolaVez() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        OrdenPago orden = solicitar.para(ana, campana.getId(), null).orden();
        ProveedorPago.AvisoCrudo aviso = simulador.simularPago(orden.referenciaProveedor(), orden.codigo().valor(),
                orden.importe(), "YAPE", cuenta, reloj.instant());

        webhook(aviso).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));
        webhook(aviso).andExpect(status().isOk()).andExpect(content().string("REPETIDO"));

        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(asistentes.findById(ana).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(publicados.stream(PagoConfirmado.class)).hasSize(1);
        assertThat(pagos.hechoDePago(ana)).contains(true);
    }

    @Test
    void unAvisoSinFirmaValidaNoSeGuardaNiPaga() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        OrdenPago orden = solicitar.para(ana, campana.getId(), null).orden();
        ProveedorPago.AvisoCrudo bueno = simulador.simularPago(orden.referenciaProveedor(), orden.codigo().valor(),
                orden.importe(), "YAPE", cuenta, reloj.instant());

        mvc.perform(post("/webhooks/pagos/simulador/" + cuenta.id()).header(SimuladorPago.CABECERA_FIRMA, "falsa")
                        .contentType(MediaType.APPLICATION_JSON).content(bueno.cuerpo()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/pagos/simulador/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content(bueno.cuerpo()))
                .andExpect(status().isNotFound());

        assertThat(jdbc.sql("select count(*) from crm.aviso_pago").query(Long.class).single()).isZero();
        assertThat(entradas(ana)).isZero();
    }

    // ------------------------------------------------------------------ AC-06

    @Test
    void unPagoConOtroImporteNoPagaYQuedaParaRevisar() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        simuladorPaga(codigo, "{\"monto\":\"29.00\"}").andExpect(content().string("PROCESADO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(entradas(ana)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_MONTO_DISTINTO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ AC-07

    @Test
    void siElAvisoSePierdeLaReconciliacionLoAplica() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();

        simuladorPaga(codigo, "{\"conAviso\":false}").andExpect(content().string("COBRADO_SIN_AVISO"));
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PENDIENTE);

        assertThat(tareas.reconciliar()).isEqualTo(1);
        assertThat(tareas.reconciliar()).isZero();

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(entradas(ana)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ AC-08

    @Test
    void lasOrdenesVencenALas24HorasYUnPagoTardioSeRespeta() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        OrdenPago orden = solicitar.para(ana, campana.getId(), null).orden();
        // Creada hace 25 h: su plazo de 24 h ya pasó.
        jdbc.sql("update crm.orden_pago set creada_en = ?, vence_en = ? where id = ?")
                .params(Timestamp.from(reloj.instant().minus(Duration.ofHours(25))),
                        Timestamp.from(reloj.instant().minus(Duration.ofHours(1))), orden.id()).update();

        assertThat(tareas.vencer()).isEqualTo(1);
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.VENCIDA);

        // Pide pagar otra vez: le toca una orden nueva, con otro código.
        OrdenPago otra = solicitar.para(ana, campana.getId(), null).orden();
        assertThat(otra.id()).isNotEqualTo(orden.id());

        // Pero la vieja se pagó igual (tarde): el dinero entró y se respeta.
        simuladorPaga(orden.codigo().valor(), null).andExpect(content().string("PROCESADO"));
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(publicados.stream(PagoConfirmado.class)).singleElement().extracting(PagoConfirmado::tarde)
                .isEqualTo(true);
        assertThat(entradas(ana)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ AC-09

    @Test
    void alCambiarLaCuentaLoPendienteSigueConLaSuyaYLoNuevoUsaLaNueva() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        OrdenPago conA = solicitar.para(ana, campana.getId(), null).orden();

        CuentaCobro b = cuentas.activar("SIMULADOR", "Cuenta simulada B", SECRETO, "Interbank 200-xxx", "prueba");
        UUID luis = inscritaDePago("+51999777555");
        OrdenPago conB = solicitar.para(luis, campana.getId(), null).orden();

        assertThat(conA.cuentaCobroId()).isEqualTo(cuenta.id());
        assertThat(conB.cuentaCobroId()).isEqualTo(b.id());
        mvc.perform(get("/api/admin/cobros"))
                .andExpect(jsonPath("$.cuentas[0].alias").value("Cuenta simulada B"))
                .andExpect(jsonPath("$.cuentas[0].activa").value(true))
                .andExpect(jsonPath("$.cuentas[1].activa").value(false))
                .andExpect(jsonPath("$.cuentas[1].vigenteHasta").isNotEmpty());

        // El aviso de la orden vieja se verifica con su cuenta (A), que sigue recibiendo.
        simuladorPaga(conA.codigo().valor(), null).andExpect(content().string("PROCESADO"));
        assertThat(ordenes.porCodigo(conA.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
    }

    // ------------------------------------------------------------------ AC-13

    @Test
    void elReembolsoQuitaLaEntradaYCancela() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        String codigo = solicitar.para(ana, campana.getId(), null).orden().codigo().valor();
        simuladorPaga(codigo, null);

        mvc.perform(post("/api/admin/simulador-pagos/" + codigo + "/reembolsar")).andExpect(content().string("PROCESADO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        assertThat(asistentes.findById(ana).orElseThrow().getEstado()).isEqualTo(Estado.CANCELADO);
        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(ana).query(Long.class).single()).isZero();
        assertThat(pagos.hechoDePago(ana)).contains(false);
        assertThat(publicados.stream(PagoAnulado.class)).hasSize(1);
    }

    // ------------------------------------------------------------------ el equipo, desde la consola

    @Test
    void elEquipoGeneraElCodigoDeUnaPersonaYVeSuHistorialSinDuplicarOrdenes() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        String cuerpo = "{\"asistenteId\":\"" + ana + "\"}";

        String codigo = com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/admin/cobros/ordenes")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LISTA"))
                .andExpect(jsonPath("$.texto").value(org.hamcrest.Matchers.containsString("S/ 30.00")))
                .andReturn().getResponse().getContentAsString(), "$.codigo");
        mvc.perform(post("/api/admin/cobros/ordenes").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(jsonPath("$.codigo").value(codigo));

        mvc.perform(get("/api/admin/cobros/ordenes").param("asistenteId", ana.toString()))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].codigo").value(codigo))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[0].monto").value("30.00"));
    }

    // ------------------------------------------------------------------ lo que no cobra el CRM

    @Test
    void unaCampanaGratuitaOConEnlaceDeAfueraNoCreaOrdenes() throws Exception {
        UUID ana = inscritaDePago(TELEFONO);
        Campana gratis = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Gratis", "gratis"
                + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        Campana hotmart = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Con Hotmart", "hotm"
                + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 30.00, moneda = 'PEN', enlace_pago = 'https://pay.hotmart.com/x'"
                + " where id = ?").param(hotmart.getId()).update();

        assertThat(solicitar.para(ana, gratis.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM);
        assertThat(solicitar.para(ana, hotmart.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM);
        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isZero();
    }

    @Test
    void sinCuentaActivaNoSeCobraYLoDice() throws Exception {
        jdbc.sql("update crm.cuenta_cobro set vigente_hasta = ?, unica_activa = null")
                .param(Timestamp.from(Instant.now())).update();
        UUID ana = inscritaDePago(TELEFONO);

        assertThat(solicitar.para(ana, campana.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUENTA);
    }

    // ------------------------------------------------------------------ utilidades

    private void cobrarConElCrm(Campana c, String precio) {
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM' where id = ?")
                .params(new BigDecimal(precio), c.getId()).update();
    }

    private UUID inscritaDePago(String telefono) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"taller-cobrado","nombre":"Ana Quispe","telefono":"%s","requierePago":true,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(telefono)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tickets.length()").value(0));
        Asistente a = asistentes.findByTelefonoNormalizado(telefono).getFirst();
        assertThat(a.isRequierePago()).isTrue();
        return a.getId();
    }

    private org.springframework.test.web.servlet.ResultActions webhook(ProveedorPago.AvisoCrudo aviso) throws Exception {
        MockHttpServletRequestBuilder r = post("/webhooks/pagos/simulador/" + cuenta.id())
                .contentType(MediaType.APPLICATION_JSON).content(aviso.cuerpo());
        aviso.cabeceras().forEach(r::header);
        return mvc.perform(r);
    }

    private org.springframework.test.web.servlet.ResultActions simuladorPaga(String codigo, String cuerpo) throws Exception {
        MockHttpServletRequestBuilder r = post("/api/admin/simulador-pagos/" + codigo + "/pagar");
        if (cuerpo != null) {
            r.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        }
        return mvc.perform(r).andExpect(status().isOk());
    }

    private long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistente).query(Long.class).single();
    }
}
