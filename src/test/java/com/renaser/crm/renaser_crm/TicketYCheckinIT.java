package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.RenaserProperties;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.dto.ResultadoScan;
import com.renaser.crm.renaser_crm.shared.ports.TicketClaims;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import com.renaser.crm.renaser_crm.ticketing.Ed25519TicketSigner;
import com.renaser.crm.renaser_crm.ticketing.ResultadoCheckin;
import com.renaser.crm.renaser_crm.ticketing.CheckinService;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;

/** Token Ed25519, escaneo, reemisión y check-in manual. */
class TicketYCheckinIT extends PruebaDeIntegracion {

    @Autowired
    private TicketSigner firmante;

    @Autowired
    private TicketService tickets;

    @Autowired
    private CheckinService checkin;

    @Autowired
    private AsistenteRepository asistentes;

    @Test
    void firmaYVerificaElFormatoDelContrato() {
        UUID asistente = UUID.randomUUID();
        UUID dia = UUID.randomUUID();
        Instant exp = Instant.now().plus(2, ChronoUnit.HOURS);

        String token = firmante.sign(asistente, dia, exp);

        assertThat(token).contains(".");
        Optional<TicketClaims> claims = firmante.verify(token);
        assertThat(claims).isPresent();
        assertThat(claims.get().v()).isEqualTo(1);
        assertThat(claims.get().asistenteId()).isEqualTo(asistente);
        assertThat(claims.get().diaEventoId()).isEqualTo(dia);
        assertThat(claims.get().exp().getEpochSecond()).isEqualTo(exp.getEpochSecond());
    }

    @Test
    void elTokenNoLlevaNombreNiTelefono() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "Ana Quispe", "+51999888777");

        TicketCheckin ticket = tickets.emitir(ana.getId(), dia.getId());
        String payload = new String(Base64.getUrlDecoder()
                .decode(ticket.getToken().split("\\.")[0]), StandardCharsets.UTF_8);

        assertThat(payload).doesNotContain("Ana", "Quispe", "999888777", "+51");
        assertThat(payload).isEqualTo("{\"v\":1,\"t\":\"" + ticket.getId() + "\",\"a\":\""
                + ana.getId() + "\",\"d\":\"" + dia.getId() + "\",\"e\":"
                + ticket.getExpiraEn().getEpochSecond() + "}");
    }

    @Test
    void unTokenVencidoNoEntra() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "Ana Quispe", "+51999888777");

        String vencido = firmante.sign(UUID.randomUUID(), ana.getId(), dia.getId(),
                Instant.now().minus(1, ChronoUnit.HOURS));

        assertThat(checkin.escanear(vencido, "puerta-1", Instant.now()).resultado())
                .isEqualTo(ResultadoScan.VENCIDO);
    }

    @Test
    void unTokenDeOtraClaveNoEntra() {
        MockEnvironment entorno = new MockEnvironment();
        entorno.setActiveProfiles("test");
        TicketSigner impostor = new Ed25519TicketSigner(
                new RenaserProperties("America/Lima", null,
                        new RenaserProperties.Ticket(null, null, "target/test-keys/impostor.json"),
                        null),
                entorno);

        String token = impostor.sign(UUID.randomUUID(), UUID.randomUUID(),
                Instant.now().plus(1, ChronoUnit.HOURS));

        assertThat(firmante.verify(token)).isEmpty();
        assertThat(checkin.escanear(token, "puerta-1", Instant.now()).resultado())
                .isEqualTo(ResultadoScan.INVALIDO);
    }

    @Test
    void elSegundoEscaneoDelMismoTicketDiceCuandoEntro() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "Ana Quispe", "+51999888777");
        TicketCheckin ticket = tickets.emitir(ana.getId(), dia.getId());

        ResultadoCheckin primero = checkin.escanear(ticket.getToken(), "puerta-1", Instant.now());
        assertThat(primero.resultado()).isEqualTo(ResultadoScan.VALIDO);
        assertThat(primero.nombre()).isEqualTo("Ana Quispe");

        ResultadoCheckin segundo = checkin.escanear(ticket.getToken(), "puerta-2", Instant.now());
        assertThat(segundo.resultado()).isEqualTo(ResultadoScan.YA_ESCANEADO);
        assertThat(segundo.primerEscaneo()).isNotNull();

        assertThat(asistentes.findById(ana.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.ASISTIO);
    }

    @Test
    void reenviarQrInvalidaElTokenAnterior() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "Ana Quispe", "+51999888777");
        inscribir(ana, dia);

        TicketCheckin viejo = tickets.emitir(ana.getId(), dia.getId());

        mvc.perform(post("/api/asistentes/" + ana.getId() + "/reenviar-qr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diaEventoId\":\"" + dia.getId() + "\"}"))
                .andExpect(status().isAccepted());

        assertThat(checkin.escanear(viejo.getToken(), "puerta-1", Instant.now()).resultado())
                .isEqualTo(ResultadoScan.INVALIDO);
    }

    @Test
    void elEscaneoSiempreResponde200() throws Exception {
        mvc.perform(post("/api/checkin/scan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"basura.basura\",\"dispositivoId\":\"puerta-1\","
                                + "\"escaneadoEn\":\"2026-09-14T10:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("INVALIDO"));
    }

    @Test
    void elCheckinManualExigeMotivoYStaff() throws Exception {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = registrar(evento, "Ana Quispe", "+51999888777");

        mvc.perform(post("/api/checkin/manual").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"asistenteId":"%s","diaEventoId":"%s","motivo":"x",
                                 "staffUsuario":"staff-1"}""".formatted(ana.getId(), dia.getId())))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/checkin/manual").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"asistenteId":"%s","diaEventoId":"%s",
                                 "motivo":"Olvido el celular en casa","staffUsuario":"staff-1"}"""
                                .formatted(ana.getId(), dia.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado").value("VALIDO"));

        assertThat(asistentes.findById(ana.getId()).orElseThrow().getEstado())
                .isEqualTo(Estado.ASISTIO);
    }

    @Test
    void publicaLaClavePublicaParaElEscaner() throws Exception {
        mvc.perform(get("/api/checkin/clave-publica"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alg").value("Ed25519"))
                .andExpect(jsonPath("$.publicKey").isNotEmpty());
    }

    private Asistente registrar(Evento evento, String nombre, String telefono) {
        return asistentes.save(Asistente.registrar(evento.getId(), nombre, telefono, null,
                reloj.instant()));
    }

    private void inscribir(Asistente asistente, DiaEvento dia) {
        jdbc.sql("insert into crm.inscripcion_dia (id, asistente_id, dia_evento_id, creado_en)"
                        + " values (?, ?, ?, ?)")
                .params(UUID.randomUUID(), asistente.getId(), dia.getId(), java.sql.Timestamp.from(reloj.instant()))
                .update();
    }
}
