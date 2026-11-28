package com.renaser.crm.renaser_crm.pagos;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;

/**
 * Lo común de las pruebas de «Validar pago» (spec 042, R22): un evento de pago con 2 cupos, la cuenta simulada y un bot de capturas falso
 * (el bot de verdad lo prueba su propio carril; aquí interesa lo que hace el CRM con órdenes, cupos y entrada).
 */
@TestPropertySource(properties = "renaser.pagos.reconciliar-tras=0s")
abstract class CapturaDePagoBase extends PruebaDeIntegracion {

    static final String SECRETO = "renaser.pagos.secreto-simulador-prueba";

    @MockitoBean protected CapturasDelBot bot;
    @MockitoBean private MensajeriaSaliente mensajeria;

    @Autowired protected SolicitarCobro solicitar;
    @Autowired protected CambiarCuentaActiva cuentas;
    @Autowired protected OrdenesPago ordenes;
    @Autowired protected CampanaRepository campanas;
    @Autowired protected AsistenteRepository asistentes;

    protected Evento evento;
    protected Campana campana;
    protected CuentaCobro cuenta;
    private int telefonos;

    @BeforeEach
    void eventoDePagoConDosCupos() {
        evento = crearEvento("taller-cobrado", 15, 4);
        crearDiaFuturo(evento);
        campana = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Taller cobrado",
                "cobra" + UUID.randomUUID().toString().substring(0, 4), null, "prueba", reloj.instant()));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM', cupos = 2 where id = ?")
                .params(new BigDecimal("30.00"), campana.getId()).update();
        cuenta = cuentas.activar("simulador", "Cuenta simulada A", SECRETO, "BCP 191-xxx", "prueba");
    }

    /** Una persona inscrita en un evento de pago, sin pagar. */
    protected UUID inscrita() throws Exception {
        String telefono = "+5199977%04d".formatted(++telefonos);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"taller-cobrado","nombre":"Ana Quispe","telefono":"%s","requierePago":true,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(telefono)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(telefono).getFirst().getId();
    }

    protected OrdenPago ordenPendiente(UUID persona) {
        return solicitar.para(persona, campana.getId(), null).orden();
    }

    /** El bot tiene esa captura esperando a una persona del equipo. */
    protected UUID capturaPendiente(UUID persona, UUID campanaId) {
        UUID id = UUID.randomUUID();
        given(bot.obtener(id)).willReturn(Optional.of(new Captura(id, persona, campanaId, CapturasDelBot.Estado.PENDIENTE,
                Instant.now(), true)));
        return id;
    }

    protected long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistente).query(Long.class).single();
    }

    protected OrdenPago recargada(OrdenPago orden) {
        return ordenes.porCodigo(orden.codigo().valor()).orElseThrow();
    }

    protected void botNoRespondeNada() {
        given(bot.pendientes()).willReturn(java.util.List.of());
        given(bot.archivo(any())).willReturn(Optional.empty());
    }
}
