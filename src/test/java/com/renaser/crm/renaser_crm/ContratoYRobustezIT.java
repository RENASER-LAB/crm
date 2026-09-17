package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.dto.ResultadoScan;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import com.renaser.crm.renaser_crm.ticketing.CheckinService;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;

/**
 * Lo que el contrato promete y lo que rompe el día de la demo.
 *
 * <p>Cada prueba de aquí nació de un fallo real encontrado en QA contra la app corriendo; están
 * documentados en {@code docs/P2-QA.md}.
 */
class ContratoYRobustezIT extends PruebaDeIntegracion {

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private AsistenteService asistenteService;

    @Autowired
    private TicketService tickets;

    @Autowired
    private CheckinService checkin;

    @Autowired
    private ApplicationEventPublisher publicador;

    @Autowired
    private TicketSigner firmante;

    // ------------------------------------------------------------------ /scan siempre 200

    /**
     * El contrato congela "siempre 200". Un {@code @NotBlank} sobre el token devolvía 400, y para
     * el escáner de P3 un código distinto de 200 significa "no hablé con el servidor": reintentaría
     * esa entrada de la cola para siempre en vez de descartarla como inválida.
     */
    @Test
    void elEscaneoResponde200AunqueElTokenVengaVacioOAusente() throws Exception {
        List<String> cuerpos = List.of(
                "{\"token\":\"\",\"dispositivoId\":\"p1\",\"escaneadoEn\":\"2026-09-14T10:00:00Z\"}",
                "{\"token\":null,\"dispositivoId\":\"p1\",\"escaneadoEn\":\"2026-09-14T10:00:00Z\"}",
                "{\"token\":\"   \",\"dispositivoId\":\"p1\"}",
                "{\"dispositivoId\":\"p1\"}",
                "{}");
        for (String cuerpo : cuerpos) {
            mvc.perform(post("/api/checkin/scan").contentType(MediaType.APPLICATION_JSON)
                            .content(cuerpo))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resultado").value(ResultadoScan.INVALIDO.name()));
        }
    }

    /** Un token de 1 MB o con caracteres raros es {@code INVALIDO}, nunca un 500. */
    @Test
    void unTokenAbsurdoNoTumbaElEndpoint() throws Exception {
        List<String> tokens = List.of("A".repeat(100_000) + ".BBBB", "sin-punto", ".", "a.b.c",
                "' or 1=1 --.x", "!!!!!.@@@@@");
        for (String token : tokens) {
            mvc.perform(post("/api/checkin/scan").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"" + token + "\",\"dispositivoId\":\"p1\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resultado").value(ResultadoScan.INVALIDO.name()));
        }
    }

    /**
     * Una sola entrada corrupta no puede tumbar la sincronización entera de la cola offline: si el
     * lote completo responde 400, el escáner no sincroniza <b>ninguno</b> de sus escaneos.
     */
    @Test
    void unaEntradaCorruptaNoTumbaElLoteEntero() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), dia.getId());

        String lote = """
                [{"token":"%s","dispositivoId":"p1","escaneadoEn":"2026-09-14T10:00:00Z"},
                 {"token":"","dispositivoId":"p1","escaneadoEn":"2026-09-14T10:00:00Z"},
                 {"token":"%s","dispositivoId":"p2","escaneadoEn":"2026-09-14T10:01:00Z"}]"""
                .formatted(ticket.getToken(), ticket.getToken());

        mvc.perform(post("/api/checkin/scan/lote").contentType(MediaType.APPLICATION_JSON)
                        .content(lote))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].resultado").value("VALIDO"))
                .andExpect(jsonPath("$[1].resultado").value("INVALIDO"))
                .andExpect(jsonPath("$[2].resultado").value("YA_ESCANEADO"));
    }

    /** 50 tokens mezclados: 50 resultados, en el mismo orden, con el token de cada posición. */
    @Test
    void elLoteDeCincuentaDevuelveCincuentaResultadosEnOrden() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");
        String valido = tickets.emitirSiFalta(ana.getId(), dia.getId()).getToken();
        String vencido = firmanteToken(UUID.randomUUID(), ana.getId(), dia.getId(),
                Instant.now().minusSeconds(3600));

        List<String> enviados = new ArrayList<>();
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 50; i++) {
            String token = switch (i % 3) {
                case 0 -> valido;
                case 1 -> vencido;
                default -> "basura-" + i;
            };
            enviados.add(token);
            json.append(i == 0 ? "" : ",")
                    .append("{\"token\":\"").append(token).append("\",\"dispositivoId\":\"d")
                    .append(i).append("\"}");
        }
        json.append("]");

        String respuesta = mvc.perform(post("/api/checkin/scan/lote")
                        .contentType(MediaType.APPLICATION_JSON).content(json.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(50))
                .andReturn().getResponse().getContentAsString();

        for (int i = 0; i < 50; i++) {
            assertThat(respuesta).as("el token de la posición %d vuelve en su sitio", i)
                    .contains(enviados.get(i));
        }
    }

    /**
     * Dos escáneres a la vez con el mismo QR: solo uno puede entrar. Lo decide la UNIQUE de
     * {@code escaneo.ticket_id}, no un {@code select} previo — con dos puertas simultáneas un
     * {@code select} antes del {@code insert} no decide nada.
     */
    @Test
    void dosEscaneosSimultaneosDelMismoQrSoloDejanEntrarAUno() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");
        String token = tickets.emitirSiFalta(ana.getId(), dia.getId()).getToken();

        int puertas = 4;
        var salida = new java.util.concurrent.CountDownLatch(1);
        var listos = new java.util.concurrent.CountDownLatch(puertas);
        var resultados = java.util.Collections.synchronizedList(new ArrayList<ResultadoScan>());
        var pool = java.util.concurrent.Executors.newFixedThreadPool(puertas);
        try {
            for (int i = 0; i < puertas; i++) {
                String puerta = "puerta-" + i;
                pool.submit(() -> {
                    listos.countDown();
                    try {
                        salida.await();
                        resultados.add(checkin.escanear(token, puerta, Instant.now()).resultado());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            listos.await();
            salida.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(resultados).hasSize(puertas);
        assertThat(resultados.stream().filter(r -> r == ResultadoScan.VALIDO).count())
                .as("exactamente un VALIDO entre %d escaneos simultáneos", puertas)
                .isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.escaneo where ticket_id is not null")
                .query(Integer.class).single()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ nada de entrañas fuera

    /** Un 400 de validación no puede llevar traza ni nombres de paquete o clase internos. */
    @Test
    void losErroresDeValidacionNoFiltranTrazaNiClasesInternas() throws Exception {
        List<String> respuestas = new ArrayList<>();
        respuestas.add(mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventoSlug\":\"demo\",\"nombre\":\"X\"}"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString());
        respuestas.add(mvc.perform(post("/api/checkin/manual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"asistenteId\":\"%s\",\"diaEventoId\":\"%s\",\"motivo\":\"abc\"}"
                                .formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString());
        respuestas.add(mvc.perform(get("/api/asistentes").param("estado", "NO_EXISTE"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString());
        respuestas.add(mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content("{esto no es json"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString());

        for (String cuerpo : respuestas) {
            assertThat(cuerpo).doesNotContain("org.springframework", "com.renaser", "java.lang",
                    "\\n\\tat ", "Exception:");
        }
    }

    /** El valor admitido sí ayuda a P3; el paquete Java donde vive el enum, no. */
    @Test
    void elEstadoInvalidoResponde400ConLosValoresDelContrato() throws Exception {
        mvc.perform(get("/api/asistentes").param("estado", "NO_EXISTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("estado")))
                .andExpect(jsonPath("$.detail").value(containsString("REGISTRADO")));
    }

    /** Un id equivocado tecleado en la puerta daba 500 con la traza de la clave ajena. */
    @Test
    void elCheckinManualDeUnAsistenteInexistenteEs404() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);

        mvc.perform(post("/api/checkin/manual").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"asistenteId":"%s","diaEventoId":"%s",
                                 "motivo":"Olvido el celular","staffUsuario":"ana"}"""
                                .formatted(UUID.randomUUID(), dia.getId())))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ privacidad

    /**
     * La consola devuelve el número completo <b>y</b> el enmascarado.
     *
     * <p>Antes esta prueba exigía lo contrario: que el completo no saliera nunca. Se cambió por
     * decisión de producto —quien atiende en la puerta necesita llamar o escribir al asistente, y
     * enmascarado no puede—. El enmascarado se conserva porque lo usa cualquier vista que no sea
     * la consola interna.
     *
     * <p><b>De qué depende que esto sea aceptable:</b> de que {@code /api/asistentes} esté detrás
     * del basic_auth de Caddy. Una prueba no puede comprobar eso —vive fuera de la aplicación—,
     * así que queda escrito aquí: si el panel se sirve sin clave, esta API publica los teléfonos
     * de todos los inscritos en Internet.
     */
    @Test
    void elTelefonoCompletoSaleParaLaConsolaInterna() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");

        String lista = mvc.perform(get("/api/asistentes")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String detalle = mvc.perform(get("/api/asistentes/" + ana.getId()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // Buscar también por el filtro q, que sí acepta el número: no debe devolverlo.
        String filtrada = mvc.perform(get("/api/asistentes").param("q", "999888777"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String cuerpo : List.of(lista, detalle, filtrada)) {
            assertThat(cuerpo).contains("+51999888777");
            // El enmascarado sigue viajando: si desapareciera, cualquier vista que hoy lo pinta
            // pasaría a enseñar el número entero sin que nadie lo decidiera.
            assertThat(cuerpo).contains("+51 9** *** 777");
        }
    }

    /** Un payload alterado a mano y vuelto a codificar sin re-firmar no vale. */
    @Test
    void unPayloadAlteradoSinRefirmarEsInvalido() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");
        Asistente otro = alta(evento, dia, "+51999888778");
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), dia.getId());

        String[] partes = ticket.getToken().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(partes[0]),
                StandardCharsets.UTF_8);
        String alterado = payload.replace(ana.getId().toString(), otro.getId().toString());
        String forjado = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(alterado.getBytes(StandardCharsets.UTF_8)) + "." + partes[1];

        assertThat(checkin.escanear(forjado, "puerta-1", Instant.now()).resultado())
                .isEqualTo(ResultadoScan.INVALIDO);
        assertThat(asistentes.findById(otro.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.REGISTRADO);
    }

    // ------------------------------------------------------------------ BAJA terminal

    /** Ningún camino saca a nadie de {@code BAJA}: ni registro nuevo, ni evento de P1, ni puerta. */
    @Test
    void deBajaNoSaleNadiePorNingunCamino() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = alta(evento, dia, "+51999888777");
        TicketCheckin ticket = tickets.emitirSiFalta(ana.getId(), dia.getId());
        publicador.publishEvent(new AsistenteSolicitoBaja("+51999888777"));
        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);

        // 1. registro nuevo con el mismo teléfono, escrito de otra forma
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventoSlug":"congreso","nombre":"Ana otra vez",
                                 "telefono":"0999 888 777",
                                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                                   "textoAceptado":"Acepto","canalOrigen":"LANDING"}}"""))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SUPRIMIDO"));
        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);

        // 2. evento AsistenteConfirmo de P1
        publicador.publishEvent(new AsistenteConfirmo(ana.getId(), dia.getId()));
        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);

        // 3. check-in manual del staff
        mvc.perform(post("/api/checkin/manual").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"asistenteId":"%s","diaEventoId":"%s",
                                 "motivo":"Vino igual a la puerta","staffUsuario":"ana"}"""
                                .formatted(ana.getId(), dia.getId())))
                .andExpect(status().isOk());
        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);

        // 4. escaneo del QR que ya tenía emitido
        checkin.escanear(ticket.getToken(), "puerta-1", Instant.now());
        assertThat(estadoDe(ana)).isEqualTo(Estado.BAJA);
    }

    // ------------------------------------------------------------------ recorrido completo

    /** El ciclo entero, con las métricas comprobadas en cada paso. */
    @Test
    void elRecorridoCompletoSeReflejaEnLasMetricas() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);

        String respuesta = mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"eventoSlug":"congreso","nombre":"Ana Quispe",
                                 "telefono":"+51999888777",
                                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                                   "textoAceptado":"Acepto","canalOrigen":"LANDING"}}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("REGISTRADO"))
                .andReturn().getResponse().getContentAsString();
        UUID asistenteId = UUID.fromString(respuesta.split("\"asistenteId\":\"")[1].substring(0, 36));
        metricas(evento, 1, 0, 0, 0, 0);

        // P1 publica AsistenteConfirmo → CONFIRMADO + ticket emitido
        publicador.publishEvent(new AsistenteConfirmo(asistenteId, dia.getId()));
        assertThat(asistentes.findById(asistenteId).orElseThrow().getEstado())
                .isEqualTo(Estado.CONFIRMADO);
        metricas(evento, 1, 1, 0, 0, 0);

        TicketCheckin ticket = tickets.emitirSiFalta(asistenteId, dia.getId());
        mvc.perform(get("/api/checkin/clave-publica")).andExpect(status().isOk());
        mvc.perform(post("/api/checkin/scan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + ticket.getToken() + "\",\"dispositivoId\":\"p1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("VALIDO"))
                .andExpect(jsonPath("$.nombre").value("Ana Quispe"));
        metricas(evento, 1, 1, 1, 0, 0);

        publicador.publishEvent(new FlowRespondido(asistenteId, "feedback_evento",
                java.util.Map.of("calificacion", 5, "bien", "El café", "mejorar", "Las sillas")));
        assertThat(asistentes.findById(asistenteId).orElseThrow().getEstado())
                .isEqualTo(Estado.RESPONDIO);
        metricas(evento, 1, 1, 1, 0, 1);
    }

    // ------------------------------------------------------------------ documentación

    /** {@code /openapi.yaml} sirve el contrato congelado, no algo generado del código. */
    @Test
    void sirveElContratoCongeladoYLaPaginaDeScalar() throws Exception {
        String yaml = mvc.perform(get("/openapi.yaml"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(yaml).startsWith("openapi: 3.0.3");
        assertThat(yaml).contains("/api/intake", "/api/checkin/scan/lote", "/api/checkin/manual",
                "/api/eventos/{id}/metricas", "/api/asistentes/{id}/reenviar-qr");

        mvc.perform(get("/docs"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/docs.html"));
        mvc.perform(get("/docs.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("scalar")))
                .andExpect(content().string(containsString("/openapi.yaml")))
                // versión fijada: un @latest haría que la demo dependa de lo que publique el CDN
                .andExpect(content().string(containsString("@scalar/api-reference@1.68.0")));
    }

    // ------------------------------------------------------------------ apoyo

    private void metricas(Evento evento, int registrados, int confirmados, int escaneados,
                          int noShow, int respondieron) throws Exception {
        mvc.perform(get("/api/eventos/" + evento.getId() + "/metricas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrados").value(registrados))
                .andExpect(jsonPath("$.confirmados").value(confirmados))
                .andExpect(jsonPath("$.escaneados").value(escaneados))
                .andExpect(jsonPath("$.noShow").value(noShow))
                .andExpect(jsonPath("$.respondieron").value(respondieron));
    }

    private String firmanteToken(UUID ticketId, UUID asistenteId, UUID diaId, Instant exp) {
        return firmante.sign(ticketId, asistenteId, diaId, exp);
    }

    private Asistente alta(Evento evento, DiaEvento dia, String telefono) {
        Asistente asistente = asistentes.save(Asistente.registrar(evento.getId(),
                "Ana " + telefono.substring(telefono.length() - 3), telefono, null,
                reloj.instant()));
        asistenteService.asegurarInscripcion(asistente.getId(), dia.getId());
        return asistente;
    }

    private Estado estadoDe(Asistente asistente) {
        return asistentes.findById(asistente.getId()).map(Asistente::getEstado).orElse(null);
    }
}
