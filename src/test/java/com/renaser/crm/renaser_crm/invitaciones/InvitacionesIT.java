package com.renaser.crm.renaser_crm.invitaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.invitaciones.aplicacion.EnviarInvitaciones;
import com.renaser.crm.renaser_crm.conversationclient.InteresConversacion;
import com.renaser.crm.renaser_crm.shared.ports.ContactosDelBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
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
import org.springframework.test.context.TestPropertySource;

/**
 * Las invitaciones a un evento (specs/034) de punta a punta con la base real (H2) y el bot falso: el público, el envío por
 * tandas, lo que contesta el bot, el doble clic y los eventos de pago y gratuitos (AC-01, AC-03 lado CRM, AC-04, AC-06, AC-07).
 */
@Import(InvitacionesIT.Pruebas.class)
@TestPropertySource(properties = "renaser.invitaciones.habilitado=false")
class InvitacionesIT extends PruebaDeIntegracion {

    static final UUID NUMERO_2 = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    /** Los contactos del bot: por número (clave nula = el principal). */
    static class ContactosFalsos implements ContactosDelBot {
        final Map<UUID, List<Contacto>> porCuenta = new HashMap<>();
        volatile boolean caido;

        void poner(UUID cuenta, Contacto... contactos) {
            porCuenta.put(cuenta, new ArrayList<>(List.of(contactos)));
        }

        @Override
        public List<Contacto> deLaCuenta(UUID cuentaId) {
            if (caido) {
                throw new NoDisponible("caído");
            }
            return porCuenta.getOrDefault(cuentaId, List.of());
        }
    }

    @TestConfiguration
    static class Pruebas {
        @Bean @Primary ContactosFalsos contactosFalsos() { return new ContactosFalsos(); }
        @Bean @Primary InteresConversacion.Falsa botFalso() { return new InteresConversacion.Falsa(); }
    }

    @Autowired ContactosFalsos contactos;
    @Autowired InteresConversacion.Falsa bot;
    @Autowired EnviarInvitaciones enviar;

    @BeforeEach
    void preparar() {
        contactos.porCuenta.clear();
        contactos.caido = false;
        bot.limpiar();
    }

    // ------------------------------------------------------------------ ayudas

    Evento evento(String slug, String precio, UUID numero) {
        Evento e = crearEvento(slug, 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "c" + slug.hashCode() % 10000000, ahora, ahora,
                precio == null ? "GRATIS" : "PAGO", precio == null ? null : new BigDecimal(precio),
                precio == null ? null : "PEN", precio == null ? null : "https://pago.prueba").update();
        if (numero != null) {
            jdbc.sql("insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden) values (?, ?, ?, ?, 0)")
                    .params(e.getId(), numero, "51969485100", "Kelin Merma").update();
        }
        return e;
    }

    static ContactosDelBot.Contacto c(String tel, String nombre) {
        return new ContactosDelBot.Contacto(tel, nombre);
    }

    void inscribir(Evento e, String tel, String estado) {
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Persona', ?, ?, ?, ?)").params(UUID.randomUUID(), e.getId(), tel, estado, ahora, ahora).update();
    }

    String ruta(Evento e) {
        return "/api/admin/eventos/" + e.getId() + "/invitaciones";
    }

    long filas(String where) {
        return jdbc.sql("select count(*) from crm.invitacion where " + where).query(Long.class).single();
    }

    // ------------------------------------------------------------------ AC-01 y AC-07

    @Test
    void ac01_tresEscribieronUnaInscritaYOtraConBajaSoloUnaPuedeRecibirla() throws Exception {
        Evento e = evento("taller-gratis", null, null);
        contactos.poner(null, c("+51911111111", "Ana Pérez"), c("+51922222222", "Beto"), c("+51933333333", "Carla"));
        inscribir(e, "+51922222222", "REGISTRADO");
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51933333333', 'BAJA', 'prueba', ?)")
                .params(UUID.randomUUID(), Timestamp.from(Instant.now())).update();

        mvc.perform(get(ruta(e))).andExpect(status().isOk())
                .andExpect(jsonPath("$.puedeInvitar").value(true))
                .andExpect(jsonPath("$.razon").doesNotExist())
                .andExpect(jsonPath("$.publico").value(1))
                .andExpect(jsonPath("$.previa").value(org.hamcrest.Matchers.startsWith("Hola Ana 👋")))
                .andExpect(jsonPath("$.resumen.enviadas").value(0))
                .andExpect(jsonPath("$.resumen.pendientes").value(0));
    }

    @Test
    void ac01_unaBajaDeAsistenteEnOtroEventoTambienQuedaFuera() throws Exception {
        Evento otro = evento("otro", null, null);
        Evento e = evento("taller-baja", null, null);
        contactos.poner(null, c("+51911111111", "Ana"));
        inscribir(otro, "+51911111111", "BAJA");
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.publico").value(0)).andExpect(jsonPath("$.puedeInvitar").value(false));
    }

    @Test
    void sinNadieElMensajeDiceElPorQueYUsaUnNombreDeEjemplo() throws Exception {
        Evento e = evento("vacio", null, null);
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.puedeInvitar").value(false))
                .andExpect(jsonPath("$.razon").value("Nadie nuevo le escribió a este número"))
                .andExpect(jsonPath("$.previa").value(org.hamcrest.Matchers.startsWith("Hola Ana 👋")));
    }

    @Test
    void ac07_sinCampanaActivaElBotonQuedaDeshabilitadoConSuRazon() throws Exception {
        Evento e = crearEvento("sin-campana", 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        contactos.poner(null, c("+51911111111", "Ana"));
        mvc.perform(get(ruta(e))).andExpect(status().isOk())
                .andExpect(jsonPath("$.puedeInvitar").value(false))
                .andExpect(jsonPath("$.razon").value("El evento no tiene una campaña activa"))
                .andExpect(jsonPath("$.publico").value(0));
        mvc.perform(post(ruta(e))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("sin_campana_activa"))
                .andExpect(jsonPath("$.message").value("El evento no tiene una campaña activa"));
        assertThat(filas("1 = 1")).isZero();
    }

    @Test
    void sinDiaPorDelanteTampocoSePuedeInvitar() throws Exception {
        Evento e = evento("sin-dia", null, null);
        jdbc.sql("delete from crm.dia_evento where evento_id = ?").param(e.getId()).update();
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.puedeInvitar").value(false))
                .andExpect(jsonPath("$.razon").value("El evento no tiene un día por delante"));
    }

    @Test
    void siElBotNoContestaLaPantallaLoDiceYNoSeEncolaNada() throws Exception {
        Evento e = evento("bot-caido", null, null);
        contactos.poner(null, c("+51911111111", "Ana"));
        contactos.caido = true;
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.puedeInvitar").value(false))
                .andExpect(jsonPath("$.razon").value(org.hamcrest.Matchers.startsWith("No pudimos consultar")));
        mvc.perform(post(ruta(e))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
        assertThat(filas("1 = 1")).isZero();
    }

    // ------------------------------------------------------------------ AC-04, AC-06: envío (pago y gratis)

    @Test
    void ac04_ac06_eventoDePagoEnviaUnaVezAunqueSePresioneDosVecesYLlevaElPrecio() throws Exception {
        Evento e = evento("taller-pago", "30", null);
        contactos.poner(null, c("+51911111111", "Ana Pérez"));

        mvc.perform(post(ruta(e))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.publico").value(0))
                .andExpect(jsonPath("$.puedeInvitar").value(false))
                .andExpect(jsonPath("$.razon").value("Se está enviando la invitación"))
                .andExpect(jsonPath("$.resumen.pendientes").value(1));
        // Segundo clic: nada nuevo.
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted()).andExpect(jsonPath("$.resumen.pendientes").value(1));
        assertThat(filas("1 = 1")).isEqualTo(1);

        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);
        assertThat(enviar.enviar(Instant.now())).isZero();
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        assertThat(enviar.enviar(Instant.now())).isZero();

        assertThat(bot.llamadas()).hasSize(1);
        InteresAlBot.Solicitud s = bot.llamadas().getFirst();
        UUID id = jdbc.sql("select id from crm.invitacion").query(UUID.class).single();
        assertThat(s.interesMensajeId()).isEqualTo(id);
        assertThat(s.interlocutor()).isEqualTo("51911111111");
        assertThat(s.cuentaId()).isNull();
        assertThat(s.nombre()).isEqualTo("Ana Pérez");
        assertThat(s.eventos()).hasSize(1);
        InteresAlBot.EventoOfrecido o = s.eventos().getFirst();
        assertThat(o.eventoId()).isEqualTo(e.getId());
        assertThat(o.campanaCodigo()).startsWith("c");
        assertThat(o.etapa()).isEqualTo("DATOS");
        assertThat(o.precio()).isEqualTo("S/ 30.00");
        assertThat(o.dia()).matches("[a-záé]{3} \\d{2}/\\d{2} 18:00");
        assertThat(s.plantilla().nombre()).isEqualTo("invitacion_evento");
        assertThat(s.plantilla().idioma()).isEqualTo("es");
        assertThat(s.plantilla().variables()).containsEntry("1", "Ana").containsEntry("2", "Evento taller-pago")
                .containsEntry("3", o.dia());
        assertThat(s.textoNormal()).startsWith("Hola Ana 👋\n\nTe invitamos a *Evento taller-pago*, el ");
        assertThat(s.consentimiento().origen()).isEqualTo("ESCRIBIO_AL_NUMERO");
        assertThat(s.consentimiento().version()).isEqualTo("invitacion-v1");
        assertThat(s.consentimiento().texto()).isEqualTo(
                "Escribió al número de WhatsApp de la marca; invitación a un evento (regla del 23/11/2026)");
        assertThat(java.time.OffsetDateTime.parse(s.consentimiento().aceptadoEn())).isNotNull();

        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.resumen.enviadas").value(1))
                .andExpect(jsonPath("$.resumen.pendientes").value(0));
    }

    @Test
    void ac06_eventoGratuitoNoLlevaPrecio() throws Exception {
        Evento e = evento("taller-libre", null, null);
        contactos.poner(null, c("+51911111111", "Ana"));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        enviar.enviar(Instant.now());
        assertThat(bot.llamadas().getFirst().eventos().getFirst().precio()).isNull();
        assertThat(filas("estado = 'ENVIADA'")).isEqualTo(1);
    }

    @Test
    void sinNombreLaVariableNoVaVacia() throws Exception {
        Evento e = evento("sin-nombre", null, null);
        contactos.poner(null, c("+51911111111", ""));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        enviar.enviar(Instant.now());
        assertThat(bot.llamadas().getFirst().plantilla().variables().get("1")).isNotBlank();
        assertThat(bot.llamadas().getFirst().nombre()).isNotBlank();
    }

    @Test
    void salenVeintePorTandaYElRestoEnLaSiguiente() throws Exception {
        Evento e = evento("muchos", null, null);
        List<ContactosDelBot.Contacto> lista = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            lista.add(c("+5191100%04d".formatted(i), "Persona " + i));
        }
        contactos.poner(null, lista.toArray(ContactosDelBot.Contacto[]::new));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted()).andExpect(jsonPath("$.resumen.pendientes").value(25));
        assertThat(enviar.enviar(Instant.now())).isEqualTo(20);
        assertThat(enviar.enviar(Instant.now())).isEqualTo(5);
        assertThat(enviar.enviar(Instant.now())).isZero();
        assertThat(bot.llamadas()).hasSize(25);
    }

    @Test
    void cadaPersonaSaleDelNumeroAlQueEscribio() throws Exception {
        Evento e = evento("dos-numeros", null, NUMERO_2);
        contactos.poner(NUMERO_2, c("+51911111111", "Ana"));
        contactos.poner(null, c("+51922222222", "Principal no cuenta"));
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.publico").value(1)).andExpect(jsonPath("$.numero").value("51969485100"));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        enviar.enviar(Instant.now());
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(bot.llamadas().getFirst().cuentaId()).isEqualTo(NUMERO_2);
    }

    // ------------------------------------------------------------------ lo que contesta el bot (AC-03 lado CRM)

    UUID encolarUna(String slug) throws Exception {
        Evento e = evento(slug, null, null);
        contactos.poner(null, c("+51911111111", "Ana"));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        return e.getId();
    }

    @Test
    void ac03_nuncaEscribioQuedaNoEnviadaConSuMotivoYNoSeReintenta() throws Exception {
        UUID evento = encolarUna("nunca");
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.RECHAZADO, "nunca_escribio", null));
        enviar.enviar(Instant.now());
        assertThat(jdbc.sql("select estado || '/' || resultado || '/' || motivo from crm.invitacion").query(String.class).single())
                .isEqualTo("NO_ENVIADA/RECHAZADO/nunca_escribio");
        assertThat(enviar.enviar(Instant.now())).isZero();
        mvc.perform(get("/api/admin/eventos/" + evento + "/invitaciones")).andExpect(jsonPath("$.resumen.fuera").value(1));
    }

    @Test
    void yaConversaYSuprimidoSeCuentanAparte() throws Exception {
        Evento e = evento("aparte", null, null);
        contactos.poner(null, c("+51911111111", "Ana"), c("+51922222222", "Beto"));
        mvc.perform(post(ruta(e))).andExpect(status().isAccepted());
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.OMITIDO_YA_CONVERSA, "con_equipo", null));
        enviar.enviar(Instant.now());
        mvc.perform(get(ruta(e))).andExpect(jsonPath("$.resumen.yaConversaban").value(2)).andExpect(jsonPath("$.resumen.fuera").value(0));

        Evento f = evento("suprimidos", null, null);
        contactos.poner(null, c("+51933333333", "Carla"));
        mvc.perform(post(ruta(f))).andExpect(status().isAccepted());
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.SUPRIMIDO, "baja", null));
        enviar.enviar(Instant.now());
        mvc.perform(get(ruta(f))).andExpect(jsonPath("$.resumen.fuera").value(1)).andExpect(jsonPath("$.resumen.yaConversaban").value(0));
    }

    @Test
    void unRechazoPorCalendarioSeReintentaEnLaFechaDelBot() throws Exception {
        encolarUna("calendario");
        Instant vuelve = Instant.now().plus(3, ChronoUnit.HOURS);
        bot.responderCon(new InteresAlBot.Respuesta(InteresAlBot.Resultado.RECHAZADO, "calendario_horario", null, vuelve));
        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);
        assertThat(jdbc.sql("select estado from crm.invitacion").query(String.class).single()).isEqualTo("PENDIENTE");
        // Antes de la fecha no se vuelve a pedir; pasada, sí, con el mismo id.
        assertThat(enviar.enviar(Instant.now())).isZero();
        bot.limpiarRespuestas();
        assertThat(enviar.enviar(vuelve.plusSeconds(1))).isEqualTo(1);
        assertThat(bot.llamadas()).hasSize(2);
        assertThat(bot.llamadas().get(1).interesMensajeId()).isEqualTo(bot.llamadas().get(0).interesMensajeId());
        // El bot guarda la huella del cuerpo con esa clave: un reintento distinto (p. ej. otro aceptado_en) le da 409.
        assertThat(bot.llamadas().get(1)).isEqualTo(bot.llamadas().get(0));
        assertThat(jdbc.sql("select estado from crm.invitacion").query(String.class).single()).isEqualTo("ENVIADA");
    }

    @Test
    void siElBotNoContestaSigueDisponibleConLaMismaClave() throws Exception {
        encolarUna("caido");
        bot.fallarCon(new InteresAlBot.NoDisponible("caído"));
        assertThat(enviar.enviar(Instant.now())).isZero();
        assertThat(jdbc.sql("select estado from crm.invitacion").query(String.class).single()).isEqualTo("PENDIENTE");
        bot.fallarCon(null);
        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(jdbc.sql("select estado from crm.invitacion").query(String.class).single()).isEqualTo("ENVIADA");
    }

    @Test
    void unErrorInesperadoNoTapaLaTanda() throws Exception {
        encolarUna("rara");
        bot.fallarCon(new IllegalStateException("respuesta rara"));
        assertThat(enviar.enviar(Instant.now())).isZero();
        assertThat(jdbc.sql("select estado || '/' || motivo from crm.invitacion").query(String.class).single())
                .isEqualTo("PENDIENTE/error_interno");
        // Espera su turno y no vuelve a elegirse en la vuelta siguiente.
        bot.fallarCon(null);
        assertThat(enviar.enviar(Instant.now().plusSeconds(60))).isZero();
        assertThat(enviar.enviar(Instant.now().plus(16, ChronoUnit.MINUTES))).isEqualTo(1);
    }

    @Test
    void quienSeInscribeAntesDeQueSalgaNoRecibeLaInvitacion() throws Exception {
        UUID evento = encolarUna("se-inscribe");
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Ana', '+51911111111', 'REGISTRADO', ?, ?)")
                .params(UUID.randomUUID(), evento, Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
        assertThat(enviar.enviar(Instant.now())).isZero();
        assertThat(bot.llamadas()).isEmpty();
        assertThat(jdbc.sql("select motivo from crm.invitacion").query(String.class).single()).isEqualTo("ya_inscrita");
    }
}
