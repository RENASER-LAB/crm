package com.renaser.crm.renaser_crm.interesados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.interesados.aplicacion.ProgramadorInteresados;
import com.renaser.crm.renaser_crm.conversationclient.InteresConversacion;
import com.renaser.crm.renaser_crm.shared.ConsentimientoLanding;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;

/**
 * Los interesados de la landing (specs/026) de punta a punta con la base real (H2), un reloj que se adelanta a mano y el
 * bot falso: guardar, esperar, juntar por número, el tope de 24 h, la baja, la inscripción y el reintento. Eventos de pago
 * y gratuitos.
 */
@Import(InteresadosLandingIT.Pruebas.class)
@TestPropertySource(properties = {"renaser.interesados.limite-ip=100000", "renaser.interesados.limite-celular=100000"})
class InteresadosLandingIT extends PruebaDeIntegracion {

    static final String ANA = "+51999000111";
    static final UUID KELIN = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    static class RelojMovil extends Clock {
        volatile Instant ahora = Instant.now();

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    @TestConfiguration
    static class Pruebas {
        @Bean @Primary RelojMovil relojMovil() { return new RelojMovil(); }
        @Bean @Primary InteresConversacion.Falsa botFalso() { return new InteresConversacion.Falsa(); }
    }

    @Autowired RelojMovil relojMovil;
    @Autowired InteresConversacion.Falsa bot;
    @Autowired ProgramadorInteresados programador;
    @Autowired ObjectMapper json;

    @BeforeEach
    void preparar() {
        relojMovil.ahora = Instant.now();
        bot.limpiar();
    }

    // ------------------------------------------------------------------ ayudas

    Evento evento(String slug, String precio, UUID numero) {
        Evento e = crearEvento(slug, 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "c-" + slug, JdbcFecha.de(relojMovil.ahora),
                JdbcFecha.de(relojMovil.ahora), precio == null ? "GRATIS" : "PAGO",
                precio == null ? null : new BigDecimal(precio), precio == null ? null : "PEN",
                precio == null ? null : "https://pago.prueba").update();
        if (numero != null) {
            jdbc.sql("insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden) values (?, ?, ?, ?, 0)")
                    .params(e.getId(), numero, "51969485100", "Kelin Merma").update();
        }
        return e;
    }

    Map<String, Object> cuerpo(String slug, String telefono, String etapa, String dia, Boolean aceptado, String clave) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eventoSlug", slug);
        m.put("nombre", "Ana Pérez");
        m.put("telefono", telefono);
        m.put("etapa", etapa);
        if (dia != null) m.put("dia", dia);
        if (aceptado != null) {
            m.put("consentimiento", Map.of("aceptado", aceptado, "textoVersion", ConsentimientoLanding.VERSION,
                    "textoAceptado", ConsentimientoLanding.TEXTO));
        }
        m.put("origen", Map.of("utm_source", "meta"));
        if (clave != null) m.put("clave", clave);
        return m;
    }

    String guardar(String slug, String telefono, String etapa, String dia) throws Exception {
        return guardar(cuerpo(slug, telefono, etapa, dia, true, null));
    }

    String guardar(Map<String, Object> cuerpo) throws Exception {
        String r = mvc.perform(put("/api/interesados").contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", "203.0.113.7, 10.0.0.1").content(json.writeValueAsString(cuerpo)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return json.readTree(r).path("clave").asString();
    }

    void pasan(Duration d) {
        relojMovil.ahora = relojMovil.ahora.plus(d);
    }

    String estado(String telefono, Evento e) {
        return jdbc.sql("select estado from crm.interesado_landing where telefono_normalizado = ? and evento_id = ?")
                .params(telefono, e.getId()).query(String.class).single();
    }

    String dia(Evento e) {
        return dias.findByEventoIdOrderByFechaAsc(e.getId()).getFirst().getFecha().toString();
    }

    // ------------------------------------------------------------------ AC-01 y AC-02

    @Test
    void conLaCasillaGuardaDatosConConsentimientoOrigenEIpYAlElegirDiaPasaADia() throws Exception {
        Evento e = evento("taller-a", null, null);
        String clave = guardar("taller-a", ANA, "DATOS", null);

        var fila = jdbc.sql("select etapa, estado, consentimiento_version, consentimiento_ip, origen, utm_source from crm.interesado_landing")
                .query().singleRow();
        assertThat(fila).containsEntry("etapa", "DATOS").containsEntry("estado", "ESPERANDO")
                .containsEntry("consentimiento_version", "2026-11-v1").containsEntry("consentimiento_ip", "203.0.113.7")
                .containsEntry("origen", "LANDING").containsEntry("utm_source", "meta");

        assertThat(guardar(cuerpo("taller-a", ANA, "DIA", dia(e), true, clave))).isEqualTo(clave);
        assertThat(jdbc.sql("select etapa from crm.interesado_landing").query(String.class).single()).isEqualTo("DIA");
        // La etapa nunca baja.
        guardar(cuerpo("taller-a", ANA, "DATOS", null, true, clave));
        assertThat(jdbc.sql("select etapa from crm.interesado_landing").query(String.class).single()).isEqualTo("DIA");
        assertThat(jdbc.sql("select count(*) from crm.interesado_landing").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void sinCasillaOConCelularInvalidoOEventoDesconocidoNoSeGuardaNada() throws Exception {
        evento("taller-a", null, null);
        for (Boolean aceptado : new Boolean[] {null, false}) {
            mvc.perform(put("/api/interesados").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(cuerpo("taller-a", ANA, "DATOS", null, aceptado, null))))
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("consentimiento_requerido"));
        }
        mvc.perform(put("/api/interesados").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(cuerpo("taller-a", "12", "DATOS", null, true, null))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("telefono_invalido"));
        mvc.perform(put("/api/interesados").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(cuerpo("no-existe", ANA, "DATOS", null, true, null))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("evento_no_encontrado"));
        assertThat(jdbc.sql("select count(*) from crm.interesado_landing").query(Long.class).single()).isZero();
    }

    @Test
    void alDesmarcarLaCasillaTodoLoDeEsaVisitaQuedaRetiradoYNoSaleNada() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento b = evento("taller-b", "30.00", null);
        String clave = guardar("taller-a", ANA, "DIA", dia(a));
        guardar(cuerpo("taller-b", ANA, "DIA", dia(b), true, clave));
        mvc.perform(delete("/api/interesados/" + clave)).andExpect(status().isNoContent());
        assertThat(estado(ANA, a)).isEqualTo("RETIRADO");
        assertThat(estado(ANA, b)).isEqualTo("RETIRADO");
        // Una clave que no existe tampoco es un error.
        mvc.perform(delete("/api/interesados/" + UUID.randomUUID())).andExpect(status().isNoContent());

        pasan(Duration.ofMinutes(45));
        programador.revisar();
        assertThat(bot.llamadas()).isEmpty();
    }

    // ------------------------------------------------------------------ AC-03, AC-04

    @Test
    void unEventoDePagoEnDatosSinRegistrarseEnElPlazoRecibeLaPlantillaDeLaLista() throws Exception {
        Evento e = evento("taller-pago", "30.00", null);
        guardar("taller-pago", ANA, "DATOS", null);

        pasan(Duration.ofMinutes(29));
        programador.revisar();
        assertThat(bot.llamadas()).isEmpty();

        pasan(Duration.ofMinutes(2));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(1);
        InteresAlBot.Solicitud s = bot.llamadas().getFirst();
        assertThat(s.cuentaId()).isNull();
        assertThat(s.interlocutor()).isEqualTo("51999000111");
        assertThat(s.plantilla().nombre()).isEqualTo("interes_evento");
        assertThat(s.plantilla().variables()).containsEntry("1", "Ana").containsEntry("2", "Evento taller-pago");
        assertThat(s.eventos()).singleElement().satisfies(x -> {
            assertThat(x.precio()).isEqualTo("S/ 30.00");
            assertThat(x.campanaCodigo()).isEqualTo("c-taller-pago");
            assertThat(x.etapa()).isEqualTo("DATOS");
        });
        assertThat(s.consentimiento().version()).isEqualTo("2026-11-v1");
        assertThat(s.consentimiento().texto()).isEqualTo(ConsentimientoLanding.TEXTO);
        assertThat(s.consentimiento().origen()).isEqualTo("LANDING");
        assertThat(java.time.OffsetDateTime.parse(s.consentimiento().aceptadoEn()).toInstant()).isBeforeOrEqualTo(relojMovil.ahora);
        assertThat(s.interesMensajeId().version()).isEqualTo(7);
        assertThat(estado(ANA, e)).isEqualTo("OFRECIDO");
        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("ENVIADO");
        // Nada de esto lleva el celular en claro a la auditoría.
        assertThat(jdbc.sql("select count(*) from crm.auditoria where detalle like '%999000111%' or clave like '%999000111%'")
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion like 'INTERESADO_%'").query(Long.class).single())
                .isGreaterThanOrEqualTo(3);
    }

    @Test
    void unEventoGratuitoEnDiaRecibeLaPlantillaDelDiaSinPrecio() throws Exception {
        Evento e = evento("taller-gratis", null, null);
        guardar("taller-gratis", ANA, "DIA", dia(e));
        pasan(Duration.ofMinutes(31));
        programador.revisar();

        InteresAlBot.Solicitud s = bot.llamadas().getFirst();
        assertThat(s.plantilla().nombre()).isEqualTo("interes_evento_dia");
        assertThat(s.plantilla().variables().get("3")).matches("[a-záéíóú]{3} \\d\\d/\\d\\d 18:00");
        assertThat(s.eventos().getFirst().precio()).isNull();
        assertThat(s.textoNormal()).startsWith("Hola Ana 👋 Vimos que elegiste *Evento taller-gratis* (");
    }

    // ------------------------------------------------------------------ AC-05, AC-06, AC-07, AC-08

    @Test
    void dosEventosDelMismoNumeroVanEnUnSoloMensajeConPagoYGratisJuntos() throws Exception {
        Evento a = evento("taller-a", "30.00", null);
        Evento b = evento("taller-b", null, null);
        guardar("taller-a", ANA, "DIA", dia(a));
        guardar("taller-b", ANA, "DIA", dia(b));
        pasan(Duration.ofMinutes(31));
        programador.revisar();

        assertThat(bot.llamadas()).hasSize(1);
        InteresAlBot.Solicitud s = bot.llamadas().getFirst();
        assertThat(s.plantilla().nombre()).isEqualTo("interes_evento");
        assertThat(s.plantilla().variables().get("2")).isEqualTo("Evento taller-a o Evento taller-b");
        assertThat(s.eventos()).extracting(InteresAlBot.EventoOfrecido::precio).containsExactly("S/ 30.00", null);
        assertThat(estado(ANA, a)).isEqualTo("OFRECIDO");
        assertThat(estado(ANA, b)).isEqualTo("OFRECIDO");
    }

    @Test
    void unEventoDeRenaserYOtroDeKelinSalenPorSuPropioNumeroConSoloSuEvento() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento k = evento("taller-k", null, KELIN);
        guardar("taller-a", ANA, "DATOS", null);
        guardar("taller-k", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(31));
        programador.revisar();

        assertThat(bot.llamadas()).hasSize(2);
        assertThat(bot.llamadas()).extracting(InteresAlBot.Solicitud::cuentaId).containsExactlyInAnyOrder(null, KELIN);
        bot.llamadas().forEach(s -> assertThat(s.eventos()).hasSize(1));
        assertThat(bot.llamadas().stream().filter(s -> KELIN.equals(s.cuentaId())).findFirst().orElseThrow().eventos()
                .getFirst().eventoId()).isEqualTo(k.getId());
        assertThat(estado(ANA, a)).isEqualTo("OFRECIDO");
    }

    @Test
    void inscritaEnUnoYAMediasEnOtroElMensajeSoloNombraAlOtro() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento b = evento("taller-b", "30.00", null);
        guardar("taller-a", ANA, "DATOS", null);
        guardar("taller-b", ANA, "DATOS", null);
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Ana', ?, 'REGISTRADO', ?, ?)").params(UUID.randomUUID(), a.getId(), ANA,
                JdbcFecha.de(relojMovil.ahora), JdbcFecha.de(relojMovil.ahora)).update();
        pasan(Duration.ofMinutes(31));
        programador.revisar();

        assertThat(bot.llamadas()).hasSize(1);
        assertThat(bot.llamadas().getFirst().eventos()).extracting(InteresAlBot.EventoOfrecido::eventoId)
                .containsExactly(b.getId());
        assertThat(estado(ANA, a)).isEqualTo("INSCRITO");
    }

    @Test
    void siSeRegistraPorLaLandingAntesDelPlazoNoSeLeEnviaNada() throws Exception {
        Evento e = evento("taller-a", null, null);
        guardar("taller-a", ANA, "DIA", dia(e));
        Map<String, Object> intake = new LinkedHashMap<>();
        intake.put("eventoSlug", "taller-a");
        intake.put("nombre", "Ana Pérez");
        intake.put("telefono", ANA);
        intake.put("dias", List.of(dia(e)));
        intake.put("consentimiento", Map.of("aceptado", true, "textoVersion", ConsentimientoLanding.VERSION,
                "textoAceptado", ConsentimientoLanding.TEXTO, "canalOrigen", "LANDING"));
        intake.put("origen", Map.of("utm_source", "meta"));
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(intake)))
                .andExpect(status().isCreated());
        // El oyente corre al confirmarse la inscripción, antes de que el programador mire.
        assertThat(estado(ANA, e)).isEqualTo("INSCRITO");

        pasan(Duration.ofMinutes(45));
        programador.revisar();
        assertThat(bot.llamadas()).isEmpty();
        assertThat(jdbc.sql("select count(*) from crm.interes_mensaje").query(Long.class).single()).isZero();
    }

    // ------------------------------------------------------------------ AC-09, AC-10

    @Test
    void sigueLlenandoFormulariosElPlazoSeReiniciaYTodoSeDecideJuntoAlFinal() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento b = evento("taller-b", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(20));
        guardar("taller-b", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(20)); // 40 min del primero, 20 del último
        programador.revisar();
        assertThat(bot.llamadas()).isEmpty();

        pasan(Duration.ofMinutes(11));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(bot.llamadas().getFirst().eventos()).hasSize(2);
        assertThat(estado(ANA, a)).isEqualTo("OFRECIDO");
    }

    @Test
    void conBajaNoSeEnviaNadaYLosInteresadosQuedanSuprimidos() throws Exception {
        Evento e = evento("taller-a", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'BAJA', 'test', ?)")
                .params(UUID.randomUUID(), ANA, JdbcFecha.de(relojMovil.ahora)).update();
        pasan(Duration.ofMinutes(31));
        programador.revisar();

        assertThat(bot.llamadas()).isEmpty();
        assertThat(estado(ANA, e)).isEqualTo("SUPRIMIDO");
    }

    // ------------------------------------------------------------------ AC-13

    @Test
    void comoMuchoUnMensajePorNumeroCada24HYNuncaDosVecesElMismoEvento() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento b = evento("taller-b", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(1);

        guardar("taller-b", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(1); // el tope de 24 h lo retiene
        assertThat(estado(ANA, b)).isEqualTo("ESPERANDO");

        pasan(Duration.ofHours(24));
        // Llena otra vez el primero: sigue ofrecido y no vuelve a salir.
        guardar("taller-a", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(2);
        assertThat(bot.llamadas().get(1).eventos()).extracting(InteresAlBot.EventoOfrecido::eventoId).containsExactly(b.getId());
        assertThat(estado(ANA, a)).isEqualTo("OFRECIDO");
    }

    // ------------------------------------------------------------------ reintento y respuestas del bot

    @Test
    void siElBotNoContestaSeReintentaHastaDosHorasYDespuesVence() throws Exception {
        Evento e = evento("taller-a", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        bot.fallarCon(new InteresAlBot.NoDisponible("caído"));
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("PENDIENTE");
        assertThat(estado(ANA, e)).isEqualTo("ESPERANDO");

        pasan(Duration.ofMinutes(20));
        bot.fallarCon(null);
        programador.revisar(); // el bot volvió dentro de las 2 horas: sale con el mismo id
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("ENVIADO");
        assertThat(estado(ANA, e)).isEqualTo("OFRECIDO");
    }

    @Test
    void pasadasDosHorasSinBotLoPendienteVence() throws Exception {
        Evento e = evento("taller-a", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        bot.fallarCon(new InteresAlBot.NoDisponible("caído"));
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        pasan(Duration.ofHours(2).plusMinutes(1));
        programador.revisar();

        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("VENCIDO");
        assertThat(estado(ANA, e)).isEqualTo("VENCIDO");
    }

    @Test
    void siYaConversaSeDescartaYSiFaltaLaPlantillaQuedaElMotivoSinCambiarDeNumero() throws Exception {
        Evento a = evento("taller-a", null, null);
        Evento k = evento("taller-k", null, KELIN);
        guardar("taller-a", ANA, "DATOS", null);
        guardar("taller-k", ANA, "DATOS", null);
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.OMITIDO_YA_CONVERSA, "en_recorrido", null));
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(estado(ANA, a)).isEqualTo("DESCARTADO");

        bot.limpiar();
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.RECHAZADO, "plantilla_no_aprobada", null));
        Evento c = evento("taller-c", null, null);
        guardar("taller-c", "+51999000222", "DATOS", null);
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(estado("+51999000222", c)).isEqualTo("VENCIDO");
        assertThat(jdbc.sql("select motivo from crm.interesado_landing where telefono_normalizado = '+51999000222'")
                .query(String.class).single()).isEqualTo("rechazado:plantilla_no_aprobada");
        assertThat(jdbc.sql("select estado from crm.interesado_landing where evento_id = ?").param(k.getId())
                .query(String.class).single()).isEqualTo("DESCARTADO");
    }

    @Test
    void fueraDeHorarioSeReprogramaConElMismoIdYNoVenceALasDosHoras() throws Exception {
        Evento e = evento("taller-a", null, null);
        guardar("taller-a", ANA, "DATOS", null);
        pasan(Duration.ofMinutes(31));
        Instant vuelve = relojMovil.ahora.plus(Duration.ofHours(10));
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.RECHAZADO, "calendario_fuera_de_horario", null, vuelve));
        programador.revisar();
        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("PENDIENTE");
        assertThat(estado(ANA, e)).isEqualTo("ESPERANDO");

        // Pasadas más de 2 horas desde la hora prevista original, pero antes de retry_after: sigue pendiente y no llama.
        pasan(Duration.ofHours(3));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(jdbc.sql("select estado from crm.interes_mensaje").query(String.class).single()).isEqualTo("PENDIENTE");

        // Llega retry_after: sale con el mismo id.
        bot.limpiarRespuestas();
        pasan(Duration.ofHours(8));
        programador.revisar();
        assertThat(bot.llamadas()).hasSize(2);
        assertThat(bot.llamadas().get(1).interesMensajeId()).isEqualTo(bot.llamadas().get(0).interesMensajeId());
        assertThat(estado(ANA, e)).isEqualTo("OFRECIDO");
    }

    @Test
    void cambiarDeCelularMientrasEscribeRetiraLoDelNumeroAnterior() throws Exception {
        Evento e = evento("taller-a", null, null);
        String clave = guardar("taller-a", ANA, "DATOS", null);
        guardar(cuerpo("taller-a", "+51999000333", "DATOS", null, true, clave));
        assertThat(estado(ANA, e)).isEqualTo("RETIRADO");
        assertThat(estado("+51999000333", e)).isEqualTo("ESPERANDO");
        pasan(Duration.ofMinutes(31));
        programador.revisar();
        assertThat(bot.llamadas()).singleElement().extracting(InteresAlBot.Solicitud::interlocutor).isEqualTo("51999000333");
    }

    /** Hibernate y JdbcClient piden OffsetDateTime para timestamptz. */
    static final class JdbcFecha {
        static java.time.OffsetDateTime de(Instant i) { return i.atOffset(ZoneOffset.UTC); }
    }
}
