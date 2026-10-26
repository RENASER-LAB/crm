package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.EntradaSinPagoException;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;
import com.renaser.crm.renaser_crm.ticketing.TicketService;

/** {@code POST /webhooks/hotmart} de punta a punta: registro, pago, repetidos, reembolso y casos sin datos. */
@RecordApplicationEvents
class PagoHotmartIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";
    private static final long T0 = 1_791_900_000_000L;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private CompraHotmartRepository compras;

    @Autowired
    private ProductoHotmartRepository productos;

    @Autowired
    private ApplicationEvents publicados;

    @Autowired
    private AsistenteService estados;

    @Autowired
    private TicketService entradas;

    @Test
    void quienSeRegistroYPagaRecibeSuEntradaUnaSolaVez() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        crearDiaFuturo(evento);

        // En un evento de pago el registro no trae entrada (contrato: requierePago).
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro("alto-rendimiento")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tickets.length()").value(0));
        assertThat(tickets()).isZero();

        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP1", "alto-rendimiento", "999888777", "ana@example.com"), "PROCESADO");

        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();
        assertThat(tickets()).isEqualTo(1);
        assertThat(publicados.stream(TicketEmitido.class)).hasSize(1);
        CompraHotmart compra = compras.findByTransaccion("HP1").orElseThrow();
        assertThat(compra.getEstado()).isEqualTo(EstadoCompra.APROBADA);
        assertThat(compra.getAsistenteId()).isEqualTo(ana.getId());
        assertThat(compra.getEventoId()).isEqualTo(evento.getId());
        assertThat(compra.getMoneda()).isEqualTo("PEN");

        // El mismo aviso otra vez (Hotmart reintenta) y luego el COMPLETE: no hay entrada nueva.
        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP1", "alto-rendimiento", "999888777", "ana@example.com"), "REPETIDO");
        enviar(aviso("aviso-2", "PURCHASE_COMPLETE", T0 + 1000, "HP1", "alto-rendimiento", "999888777", "ana@example.com"), "PROCESADO");
        assertThat(tickets()).isEqualTo(1);
        assertThat(asistentes.findAll()).hasSize(1);
        assertThat(publicados.stream(AsistenteConfirmado.class)).hasSize(1);
    }

    @Test
    void sinPagoNoHayEntradaNiConfirmacionPeroLaPersonaQuedaGuardada() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro("alto-rendimiento")))
                .andExpect(status().isCreated());
        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();

        // Queda como interesada: registrada, con la marca de pago, pero sin entrada ni confirmación.
        assertThat(ana.getEstado()).isEqualTo(Estado.REGISTRADO);
        assertThat(ana.isRequierePago()).isTrue();
        assertThat(estados.confirmar(ana.getId(), null, "prueba", "BOTON_CONFIRMO").rechazo())
                .isEqualTo(AsistenteService.PAGO_PENDIENTE);
        assertThatThrownBy(() -> entradas.emitirSiFalta(ana.getId(), dia.getId()))
                .isInstanceOf(EntradaSinPagoException.class);
        assertThat(tickets()).isZero();

        // Con el pago, la misma persona recibe su entrada.
        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP8", "alto-rendimiento", "999888777", null), "PROCESADO");
        assertThat(tickets()).isEqualTo(1);
    }

    @Test
    void trasElReembolsoNoSePuedeReemitirLaEntrada() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP9", "alto-rendimiento", "999888777", null), "PROCESADO");
        enviar(aviso("aviso-2", "PURCHASE_REFUNDED", T0 + 5000, "HP9", "alto-rendimiento", "999888777", null), "PROCESADO");
        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();

        assertThatThrownBy(() -> entradas.reemitir(ana.getId(), dia.getId()))
                .isInstanceOf(EntradaSinPagoException.class);
    }

    @Test
    void pagarConfirmaYProgramaRecordatoriosUbicacionYEncuesta() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(registro("alto-rendimiento")))
                .andExpect(status().isCreated());
        assertThat(publicados.stream(AsistenteConfirmado.class)).isEmpty();

        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP7", "alto-rendimiento", "999888777", null), "PROCESADO");

        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();
        assertThat(ana.getEstado()).isEqualTo(Estado.CONFIRMADO);
        // AsistenteConfirmado con sus días es lo que hace que la agenda programe recordatorios, ubicación y
        // encuesta (AgendaServiceTest). Aquí no se ven en envio_programado: en el perfil de prueba el contexto de
        // mensajería es el registro en memoria de devsupport, que no conoce a quien entró por el intake.
        assertThat(publicados.stream(AsistenteConfirmado.class)).singleElement()
                .satisfies(c -> assertThat(c.diaEventoIds()).containsExactly(dia.getId()));
    }

    @Test
    void quienPagaSinRegistrarseQuedaInscritoSinConsentimiento() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        crearDiaFuturo(evento);

        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP2", "alto-rendimiento", "999888777", "ana@example.com"), "PROCESADO");

        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();
        assertThat(ana.getEventoId()).isEqualTo(evento.getId());
        assertThat(ana.getNombre()).isEqualTo("Ana Quispe");
        // Comprar no autoriza mensajes: sin fila de consentimiento, el gate no le escribe.
        assertThat(consentimientos.findAll()).isEmpty();
        assertThat(publicados.stream(AsistenteRegistrado.class)).singleElement()
                .extracting(AsistenteRegistrado::enElChat).isEqualTo(true);
        assertThat(tickets()).isEqualTo(1);
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'ASISTENTE_REGISTRADO'")
                .query(String.class).single()).contains("HOTMART").contains("\"consentimiento\":false");
    }

    @Test
    void elReembolsoCancelaYAnulaLaEntrada() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        crearDiaFuturo(evento);
        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP3", "alto-rendimiento", "999888777", null), "PROCESADO");

        // Un aviso más viejo que el aprobado llega tarde: no cambia nada.
        enviar(aviso("aviso-0", "PURCHASE_CANCELED", T0 - 5000, "HP3", "alto-rendimiento", "999888777", null), "IGNORADO");
        assertThat(compras.findByTransaccion("HP3").orElseThrow().getEstado()).isEqualTo(EstadoCompra.APROBADA);

        enviar(aviso("aviso-2", "PURCHASE_REFUNDED", T0 + 5000, "HP3", "alto-rendimiento", "999888777", null), "PROCESADO");

        Asistente ana = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst();
        assertThat(ana.getEstado()).isEqualTo(Estado.CANCELADO);
        assertThat(compras.findByTransaccion("HP3").orElseThrow().getEstado()).isEqualTo(EstadoCompra.REEMBOLSADA);
        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where invalidado_en is null")
                .query(Long.class).single()).isZero();
    }

    @Test
    void sinSrcUsaElProductoYSinEventoQuedaAnotada() throws Exception {
        Evento evento = crearEvento("alto-rendimiento", 15, 4);
        crearDiaFuturo(evento);

        // Producto que no está asociado: la compra queda guardada, sin evento ni entrada.
        enviar(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP4", null, "999888777", null), "PROCESADO");
        assertThat(compras.findByTransaccion("HP4").orElseThrow().getEventoId()).isNull();
        assertThat(asistentes.findAll()).isEmpty();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'COMPRA_HOTMART_SIN_EVENTO'")
                .query(Long.class).single()).isEqualTo(1);

        // Con el producto asociado al evento, otra compra sin src sí entra.
        productos.save(new ProductoHotmart("4512345", evento.getId(), Instant.now()));
        enviar(aviso("aviso-2", "PURCHASE_APPROVED", T0, "HP5", null, "988777666", null), "PROCESADO");
        assertThat(compras.findByTransaccion("HP5").orElseThrow().getEventoId()).isEqualTo(evento.getId());
        assertThat(tickets()).isEqualTo(1);
    }

    @Test
    void sinTokenNoEntraNada() throws Exception {
        mvc.perform(post("/webhooks/hotmart").contentType(MediaType.APPLICATION_JSON)
                        .content(aviso("aviso-1", "PURCHASE_APPROVED", T0, "HP6", "x", "999888777", null)))
                .andExpect(status().isUnauthorized());
        assertThat(compras.findAll()).isEmpty();
    }

    private void enviar(String cuerpo, String resultado) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk())
                .andExpect(content().string(resultado));
    }

    private long tickets() {
        return jdbc.sql("select count(*) from crm.ticket_checkin").query(Long.class).single();
    }


    private static String registro(String slug) {
        return """
                {"eventoSlug":"%s","nombre":"Ana Quispe","telefono":"%s","email":"ana@example.com",
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"},
                 "requierePago":true}""".formatted(slug, TELEFONO);
    }

    private static String aviso(String id, String evento, long creado, String transaccion, String src,
                                String telefono, String email) {
        return """
                {"id":"%s","creation_date":%d,"event":"%s","version":"2.0.0",
                 "data":{"product":{"id":4512345,"name":"Sistema de Alto Rendimiento"},
                   "buyer":{"email":%s,"name":"Ana Quispe","checkout_phone":"%s","checkout_phone_code":"51"},
                   "purchase":{"transaction":"%s","status":"APPROVED",
                     "price":{"value":150.0,"currency_value":"PEN"},"offer":{"code":"gen1"},
                     "origin":{%s"sck":"landing_facebook_oct"}}}}"""
                .formatted(id, creado, evento, email == null ? "null" : "\"" + email + "\"", telefono, transaccion,
                        src == null ? "" : "\"src\":\"" + src + "\",");
    }
}
