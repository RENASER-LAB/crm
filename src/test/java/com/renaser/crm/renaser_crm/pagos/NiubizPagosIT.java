package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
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
    }

    @AfterAll
    static void cerrar() {
        NIUBIZ.close();
    }

    @Autowired private SolicitarCobro solicitar;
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
        cuenta = cuentas.activar("niubiz", "Niubiz de pruebas", "NIUBIZ_IT_CLAVE", "BCP 191-xxx", "prueba");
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

        NIUBIZ.pagar(codigo);
        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));
        callback(NIUBIZ.callbackDePago(codigo), true).andExpect(status().isOk()).andExpect(content().string("REPETIDO"));

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(asistentes.findById(ana).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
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
