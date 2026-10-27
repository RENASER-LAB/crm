package com.renaser.crm.renaser_crm.cupos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.Cobros;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizFalso;
import com.renaser.crm.renaser_crm.pagos.proveedores.NiubizPasarela;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Los cruces de los cupos (specs/023) con Niubiz (specs/022) contra el Niubiz falso por HTTP real: el mismo pago por dos
 * caminos, un resultado incierto de Yape, un pago que llega sin cupo, CIP que amplía la reserva una sola vez, y los avisos de
 * Niubiz con moneda rara o con una cuenta que no existe.
 */
@TestPropertySource(properties = "renaser.pagos.reconciliar-tras=0s")
class CuposConNiubizIT extends PruebaDeIntegracion {

    private static final NiubizFalso NIUBIZ = new NiubizFalso();
    private static final String CELULAR = NiubizFalso.CELULAR;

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
        registro.add("renaser.pagos.niubiz.ruc", () -> "20123456789");
    }

    @AfterAll
    static void cerrar() {
        NIUBIZ.close();
    }

    @MockitoBean private MensajeriaSaliente mensajeria;

    @Autowired private SolicitarCobro solicitar;
    @Autowired private Cobros cobros;
    @Autowired private Cupos cupos;
    @Autowired private CambiarCuentaActiva cuentas;
    @Autowired private OrdenesPago ordenes;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;

    private Evento evento;
    private CuentaCobro cuenta;
    private int telefonos;

    @BeforeEach
    void preparar() {
        NIUBIZ.reiniciar();
        reset(mensajeria);
        given(mensajeria.enviar(any())).willReturn(new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.x", null, null));
        evento = crearEvento("taller-niubiz-cupos", 15, 6);
        crearDiaFuturo(evento);
        cuenta = cuentas.activar("niubiz", "Niubiz de pruebas", "NIUBIZ_IT_CLAVE", "BCP 191-xxx", "prueba",
                Set.of(MetodoPago.TARJETA, MetodoPago.YAPE, MetodoPago.CIP));
    }

    // ------------------------------------------------------------------ M1: el mismo pago por dos caminos

    @Test
    void siPagaConYapeYDespuesPorElLinkElSegundoCobroSeDevuelveYQuedaAuditado() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        OrdenPago orden = solicitar.para(ana, c.getId(), null).orden();
        String codigo = orden.codigo().valor();
        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO).estado()).isEqualTo("PAGADO");

        // Después paga también el link que ya tenía.
        NIUBIZ.pagar(codigo);
        callback(NIUBIZ.callbackDePago(codigo)).andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_DUPLICADO'").query(Long.class).single())
                .isEqualTo(1);
        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(ordenes.porCodigo(codigo).orElseThrow().medio()).isEqualTo("YAPE");
        assertThat(jdbc.sql("select estado || '/' || motivo from crm.devolucion where orden_id = ?").param(orden.id())
                .query(String.class).single()).isEqualTo("HECHA/PAGO_DUPLICADO");
        assertThat(NIUBIZ.devoluciones()).as("se devolvió el cobro de la tarjeta").hasSize(1);
        assertThat(NIUBIZ.reversas()).as("el de Yape, el primero, no se toca").isEmpty();
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(textosA(ana)).anyMatch(t -> t.contains("pagaste dos veces") && t.contains("Tu entrada sigue vigente"));
    }

    // ------------------------------------------------------------------ M2: Yape incierto

    @Test
    void trasUnResultadoInciertoDeYapeNoSeAdmiteOtroIntentoYLaReversaUsaLaCompraQueCobro() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        OrdenPago orden = solicitar.para(ana, c.getId(), null).orden();

        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_SIN_RESPUESTA).estado())
                .isEqualTo("EN_REVISION");
        int llamadas = NIUBIZ.llamadasYape();
        var otra = cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO);

        assertThat(otra.estado()).isEqualTo("EN_REVISION");
        assertThat(otra.texto()).contains("No pagues otra vez");
        assertThat(NIUBIZ.llamadasYape()).as("no se vuelve a llamar a Yape").isEqualTo(llamadas);
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().yapeEstado()).isEqualTo("INCIERTO");
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().yapeCompra()).isEqualTo(orden.codigo().valor() + "-1");
    }

    @Test
    void dosIntentosDeYapeSimultaneosDeLaMismaOrdenCobranUnaSolaVez() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        solicitar.para(ana, c.getId(), null);

        var hilos = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a = hilos.submit(() -> cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO));
            var b = hilos.submit(() -> cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO));
            a.get();
            b.get();
        } finally {
            hilos.shutdownNow();
        }

        assertThat(NIUBIZ.llamadasAutorizacion()).as("se cobró una sola vez").isEqualTo(1);
        assertThat(entradas(ana)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ M3: Yape cobra y ya no hay cupo

    @Test
    void siYapeCobraSinCupoSeDevuelveYElBotRecibeElMismoNoHayAforoSinRevisionNiEquipo() throws Exception {
        Campana c = campana("Taller", 1);
        UUID ana = inscrita(true);
        UUID bea = inscrita(true);
        OrdenPago orden = solicitar.para(ana, c.getId(), null).orden();
        // El cupo de Ana venció y lo tomó Bea, pero la orden de Ana sigue vigente (diferencia de reloj con la pasarela).
        jdbc.sql("update crm.cupo set vence_en = ? where asistente_id = ?")
                .params(Timestamp.from(Instant.now().minusSeconds(5)), ana).update();
        assertThat(solicitar.para(bea, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);

        var r = cobros.elegirMetodo(ana, null, MetodoPago.YAPE, CELULAR, NiubizFalso.OTP_BUENO);

        assertThat(r.estado()).isEqualTo("SIN_CUPO");
        assertThat(r.sinAforo()).isNotNull();
        assertThat(r.sinAforo().campana()).isEqualTo("Taller");
        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        assertThat(NIUBIZ.reversas()).containsKey(orden.codigo().valor() + "-1");
        assertThat(entradas(ana)).isZero();
        assertThat(cupos.filaDeEspera(c.getId())).first().isEqualTo(ana);
    }

    // ------------------------------------------------------------------ M6: CIP amplía una sola vez, y después de crearse

    @Test
    void elegirCipVariasVecesAmpliaLaReservaUnaSolaVez() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        solicitar.para(ana, c.getId(), null);
        Instant antes = venceDelCupo(ana);

        assertThat(cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null).estado()).isEqualTo("LISTA");
        Instant conCip = venceDelCupo(ana);
        assertThat(Duration.between(antes, conCip)).isGreaterThan(Duration.ofMinutes(40));

        cobros.elegirMetodo(ana, null, MetodoPago.TARJETA, null, null);
        cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);
        cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);

        assertThat(venceDelCupo(ana)).as("pedir el CIP otra vez no extiende nada").isEqualTo(conCip);
    }

    @Test
    void siNiubizFallaAlCrearElCipNoSeAmpliaLaReserva() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        solicitar.para(ana, c.getId(), null);
        Instant antes = venceDelCupo(ana);

        NIUBIZ.fallar(10);
        var r = cobros.elegirMetodo(ana, null, MetodoPago.CIP, null, null);
        NIUBIZ.fallar(0);

        assertThat(r.estado()).isNotEqualTo("LISTA");
        assertThat(venceDelCupo(ana)).isEqualTo(antes);
    }

    // ------------------------------------------------------------------ B7 y B4

    @Test
    void unaMonedaInesperadaEnLaConsultaDeNiubizNoDaErrorSinoRevisionAuditada() throws Exception {
        Campana c = campana("Taller", 2);
        UUID ana = inscrita(true);
        String codigo = solicitar.para(ana, c.getId(), null).orden().codigo().valor();
        NIUBIZ.pagar(codigo);
        NIUBIZ.monedaDeConsulta("ZZZ");

        callback(NIUBIZ.callbackDePago(codigo)).andExpect(status().isOk());

        assertThat(ordenes.porCodigo(codigo).orElseThrow().estado()).isNotEqualTo(EstadoOrden.PAGADA);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_MONTO_DISTINTO'").query(Long.class).single())
                .isEqualTo(1);
        assertThat(entradas(ana)).isZero();
    }

    @Test
    void elAvisoDeCipConUnaCuentaQueNoExisteSeContestaIgualQueConUnTokenMalo() throws Exception {
        mvc.perform(post("/webhooks/pagos/niubiz/" + UUID.randomUUID() + "/" + NiubizFalso.TOKEN_AVISO_CIP)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"operationNumber\":\"1\",\"cip\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id() + "/token-falso")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"operationNumber\":\"1\",\"cip\":1}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ M8: la landing no es una puerta lateral

    @Test
    void laInscripcionGratuitaPorLaLandingTambienOcupaCupoYLaQueLlegaLlenaEspera() throws Exception {
        Campana c = campanaGratuita("Gratis", 1);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(intake("+51999666001", false)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.tickets.length()").value(1));
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(intake("+51999666002", false)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.tickets.length()").value(0));

        UUID segunda = asistentes.findByTelefonoNormalizado("+51999666002").getFirst().getId();
        assertThat(cupos.resumen(c.getId(), Instant.now()).ocupados()).isEqualTo(1);
        assertThat(cupos.filaDeEspera(c.getId())).containsExactly(segunda);
    }

    // ------------------------------------------------------------------ ayudas

    private Campana campana(String nombre, Integer cuposTotales) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, nombre,
                "c" + UUID.randomUUID().toString().substring(0, 6), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM', cupos = ? where id = ?")
                .params(new BigDecimal("30.00"), cuposTotales, c.getId()).update();
        return c;
    }

    private Campana campanaGratuita(String nombre, Integer cuposTotales) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, nombre,
                "g" + UUID.randomUUID().toString().substring(0, 6), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set cupos = ? where id = ?").params(cuposTotales, c.getId()).update();
        return c;
    }

    private String intake(String telefono, boolean dePago) {
        return """
                {"eventoSlug":"taller-niubiz-cupos","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                .formatted(telefono, dePago);
    }

    private UUID inscrita(boolean dePago) throws Exception {
        String telefono = "+5199955%04d".formatted(++telefonos);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(intake(telefono, dePago)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(telefono).getFirst().getId();
    }

    private org.springframework.test.web.servlet.ResultActions callback(byte[] cuerpo) throws Exception {
        return mvc.perform(post("/webhooks/pagos/niubiz/" + cuenta.id()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo).header("NBZ-Signature", NiubizPasarela.firmar(cuerpo, NiubizFalso.CLAVE)));
    }

    private Instant venceDelCupo(UUID asistente) {
        return jdbc.sql("select vence_en from crm.cupo where asistente_id = ?").param(asistente)
                .query((rs, n) -> rs.getTimestamp(1).toInstant()).single();
    }

    private long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistente).query(Long.class).single();
    }

    private List<String> textosA(UUID asistente) {
        var captor = org.mockito.ArgumentCaptor.forClass(PeticionEnvio.class);
        org.mockito.Mockito.verify(mensajeria, org.mockito.Mockito.atLeast(0)).enviar(captor.capture());
        return captor.getAllValues().stream().filter(e -> e.asistenteId().equals(asistente))
                .map(PeticionEnvio::texto).toList();
    }
}
