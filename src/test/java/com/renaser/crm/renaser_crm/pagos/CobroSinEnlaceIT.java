package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;

/**
 * Cobro de quien se inscribe en un evento de pago sin enlace de campaña (specs/021): si todas las campañas que cobran
 * con el CRM ofrecen lo mismo recibe su código; con ofertas distintas no se adivina y puede elegir una; y un evento
 * gratuito no cobra nada. Sin tocar el resto del núcleo de pagos (ver {@code NucleoPagosIT}).
 */
class CobroSinEnlaceIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999777555";

    @Autowired private Cobros cobros;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;
    @Autowired private CambiarCuentaActiva cuentas;

    private Evento evento;

    @BeforeEach
    void eventoDeVariosDias() {
        evento = crearEvento("encuentro-diario", 15, 4);
        crearDiaFuturo(evento);
        cuentas.activar("simulador", "Cuenta simulada", "renaser.pagos.secreto-simulador-prueba", "BCP 191-xxx",
                "prueba");
    }

    @Test
    void conVariasCampanasDelMismoPrecioRecibeSuCodigoDePagoSinEnlace() throws Exception {
        cobradaPorElCrm("ig", "30.00");
        cobradaPorElCrm("fb", "30.00");
        UUID ana = inscritaDePago();

        Cobros.InstruccionDePago instruccion = cobros.instruccionPara(ana);

        assertThat(instruccion.lista()).isTrue();
        assertThat(instruccion.monto()).isEqualByComparingTo("30.00");
        assertThat(instruccion.texto()).contains("S/ 30.00").contains(instruccion.codigo());
    }

    @Test
    void conOfertasDistintasNoSeAdivinaYLaPersonaElige() throws Exception {
        Campana barata = cobradaPorElCrm("basica", "30.00");
        Campana cara = cobradaPorElCrm("completa", "50.00");
        UUID ana = inscritaDePago();

        assertThat(cobros.instruccionPara(ana).estado()).isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name());

        Cobros.InstruccionDePago elegida = cobros.instruccionPara(ana, cara.getId());
        assertThat(elegida.lista()).isTrue();
        assertThat(elegida.monto()).isEqualByComparingTo("50.00");
        assertThat(barata.getId()).isNotEqualTo(cara.getId());
    }

    @Test
    void unaOfertaDeOtroEventoNoSePuedeElegir() throws Exception {
        cobradaPorElCrm("basica", "30.00");
        cobradaPorElCrm("completa", "50.00");
        UUID ana = inscritaDePago();
        Evento otro = crearEvento("otro-evento", 15, 4);
        Campana ajena = campanas.save(new Campana(UUID.randomUUID(), otro.getId(), null, "Ajena", "ajena", null,
                "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 99.00, moneda = 'PEN', modo_cobro = 'CRM' where id = ?")
                .param(ajena.getId()).update();

        assertThat(cobros.instruccionPara(ana, ajena.getId()).estado())
                .isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name());
    }

    @Test
    void unEventoGratuitoNoCobraNada() throws Exception {
        campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Gratuita", "gratis", null, "prueba",
                reloj.instant()));
        UUID ana = inscritaDePago();

        assertThat(cobros.instruccionPara(ana).estado()).isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name());
        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isZero();
    }

    private Campana cobradaPorElCrm(String codigo, String precio) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Oferta " + codigo,
                codigo + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM' where id = ?")
                .params(new BigDecimal(precio), c.getId()).update();
        return c;
    }

    private UUID inscritaDePago() throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"encuentro-diario","nombre":"Ana Quispe","telefono":"%s","requierePago":true,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(TELEFONO)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
    }
}
