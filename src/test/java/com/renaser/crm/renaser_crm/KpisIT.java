package com.renaser.crm.renaser_crm;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/**
 * KPIs de ventas y del bot: cada número contado a mano sobre filas sembradas directamente.
 *
 * <p>El rango es del 1 al 10 de septiembre en Lima. Hay filas justo fuera (agosto y el 11) y una a
 * las 23:30 del 10 en Lima —ya día 11 en UTC— para comprobar que el corte es el de Lima.
 */
class KpisIT extends PruebaDeIntegracion {

    private static final String URL = "/api/admin/kpis";
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    private Evento a;
    private Evento b;
    private DiaEvento diaA;
    private UUID precios;
    private UUID horario;

    @BeforeEach
    void sembrar() {
        a = crearEvento("dirige-tu-vida", 15, 4);
        b = crearEvento("otro-evento", 15, 4);
        diaA = crearDia(a, LocalDate.of(2026, 9, 20), LocalTime.of(9, 0), LocalTime.of(18, 0));
        precios = respuesta("Precios y pagos");
        horario = respuesta("Horario del evento");

        // ---- conversaciones y mensajes
        UUID c1 = conversacion("+51900000001", lima(2, 10, 0, 0));
        mensaje(c1, "ENTRANTE", "TEXTO", "hola", null, null, lima(2, 10, 0, 0));
        mensaje(c1, "SALIENTE", "INTERACTIVO", "¿En qué te ayudo?", null, "DELIVERED", lima(2, 10, 0, 30));
        mensaje(c1, "ENTRANTE", "BOTON", "Dirige tu vida", "bot:EVENTO:" + a.getId(), null, lima(2, 10, 1, 0));
        mensaje(c1, "ENTRANTE", "BOTON", "Inscribirme", "bot:INSCRIBIRME:" + a.getId(), null, lima(2, 10, 2, 0));

        UUID c2 = conversacion("+51900000002", lima(3, 9, 0, 0));
        mensaje(c2, "ENTRANTE", "TEXTO", "info", null, null, lima(3, 9, 0, 0));
        mensaje(c2, "SALIENTE", "TEXTO", "no salió", null, "FAILED", lima(3, 9, 0, 10));
        mensaje(c2, "SALIENTE", "TEXTO", "Hola", null, "DELIVERED", lima(3, 9, 1, 30));
        mensaje(c2, "ENTRANTE", "BOTON", "Hablar con alguien", "bot:HABLAR_CON_PERSONA", null, lima(3, 9, 2, 0));
        mensaje(c2, "ENTRANTE", "BOTON", "Hablar con alguien", "bot:HABLAR_CON_PERSONA", null, lima(3, 9, 2, 30));
        mensaje(c2, "ENTRANTE", "BOTON", "Precios", "bot:RESPUESTA:" + precios, null, lima(3, 9, 3, 0));

        UUID c3 = conversacion("+51900000003", lima(5, 12, 0, 0));
        mensaje(c3, "ENTRANTE", "TEXTO", "hola", null, null, lima(5, 12, 0, 0));
        mensaje(c3, "SALIENTE", "TEXTO", "Hola", null, "READ", lima(5, 12, 5, 0));
        mensaje(c3, "ENTRANTE", "BOTON", "Precios", "bot:RESPUESTA:" + precios, null, lima(5, 12, 6, 0));
        mensaje(c3, "ENTRANTE", "BOTON", "Horario", "bot:RESPUESTA:" + horario, null, lima(5, 12, 7, 0));
        mensaje(c3, "ENTRANTE", "BOTON", "Próximos eventos", "bot:PROXIMOS_EVENTOS", null, lima(5, 12, 8, 0));
        mensaje(c3, "ENTRANTE", "BOTON", "Otro evento", "bot:EVENTO:" + b.getId(), null, lima(5, 12, 9, 0));
        mensaje(c3, "ENTRANTE", "BOTON", "Vieja", "bot:RESPUESTA:" + UUID.randomUUID(), null, lima(5, 12, 10, 0));

        UUID c4 = conversacion("+51900000004", lima(5, 13, 0, 0));
        mensaje(c4, "ENTRANTE", "TEXTO", "¿precio?", null, null, lima(5, 13, 0, 0));

        // nacida en agosto, escribe dentro del rango: cuenta mensajes, no conversaciones
        UUID c5 = conversacion("+51900000005", Instant.parse("2026-08-20T15:00:00Z"));
        mensaje(c5, "ENTRANTE", "TEXTO", "otra vez yo", null, null, lima(6, 8, 0, 0));
        mensaje(c5, "ENTRANTE", "BOTON", "Próximos eventos", "bot:PROXIMOS_EVENTOS", null, lima(6, 8, 1, 0));

        UUID c6 = conversacion("+51900000006", lima(11, 10, 0, 0));
        mensaje(c6, "ENTRANTE", "TEXTO", "fuera", null, null, lima(11, 10, 0, 0));

        // 23:30 del 10 en Lima = 04:30 del 11 en UTC: dentro
        UUID c7 = conversacion("+51900000007", lima(10, 23, 30, 0));
        mensaje(c7, "ENTRANTE", "TEXTO", "tarde", null, null, lima(10, 23, 30, 0));

        // ---- asistentes
        UUID a1 = asistente(a, "+51900000001", "CONFIRMADO", lima(2, 10, 5, 0));
        consentimiento(a1, "WHATSAPP", lima(2, 10, 5, 0));
        escaneo(a1);
        UUID a2 = asistente(a, "+51900000020", "REGISTRADO", lima(4, 11, 0, 0));
        consentimiento(a2, "LANDING", lima(4, 11, 0, 0));
        escaneo(a2); // entró sin haber confirmado
        UUID a3 = asistente(a, "+51900000021", "CONFIRMADO", lima(6, 9, 0, 0));
        consentimiento(a3, "LANDING", lima(6, 9, 0, 0));
        UUID a4 = asistente(a, "+51900000022", "NO_SHOW", lima(6, 18, 0, 0));
        consentimiento(a4, "CTWA", lima(6, 18, 0, 0));
        UUID a5 = asistente(a, "+51900000023", "CONFIRMADO", Instant.parse("2026-08-25T15:00:00Z"));
        consentimiento(a5, "LANDING", Instant.parse("2026-08-25T15:00:00Z"));
        escaneo(a5);
        UUID a6 = asistente(b, "+51900000024", "REGISTRADO", lima(7, 9, 0, 0));
        consentimiento(a6, "WHATSAPP", lima(7, 9, 0, 0));
        UUID a7 = asistente(a, "+51900000025", "REGISTRADO", lima(10, 23, 0, 0));
        consentimiento(a7, "LANDING", lima(10, 23, 0, 0));
        consentimiento(a7, "WHATSAPP", lima(11, 9, 0, 0)); // reingreso: manda el primero

        // ---- inscripciones por WhatsApp a medias
        inscripcionChat("+51900000030", a, lima(8, 9, 0, 0));
        inscripcionChat("+51900000031", b, lima(9, 9, 0, 0));
        inscripcionChat("+51900000032", a, Instant.parse("2026-08-01T15:00:00Z"));

        // ---- envíos
        envio("+51900000002", null, "AGENTE", "DELIVERED", null, null, lima(3, 9, 1, 30));
        envio("+51900000003", null, "AGENTE", "READ", null, null, lima(5, 12, 5, 0));
        envio("+51900000004", null, "FALLBACK", "DELIVERED", null, null, lima(5, 13, 0, 5));
        envio("+51900000007", null, "FALLBACK", "RECHAZADO", "VENTANA_CERRADA", null, lima(10, 23, 30, 5));
        envio("+51900000001", null, "MENU", "SENT", null, null, lima(2, 10, 0, 30));
        envio("+51900000001", null, "INSCRIPCION", "DELIVERED", null, null, lima(2, 10, 3, 0));
        envio("+51900000033", null, "INSCRIPCION", "FAILED", "131026", null, lima(4, 9, 0, 0));
        envio("+51900000020", a2, "AGENDA", "DELIVERED", null, "confirmacion_registro", lima(4, 11, 1, 0));
        envio("+51900000021", a3, "AGENDA", "FAILED", "131049", "recordatorio_evento", lima(6, 10, 0, 0));
        envio("+51900000021", a3, "AGENDA", "RECHAZADO", "TOPE_DIARIO", "recordatorio_evento", lima(6, 11, 0, 0));
        envio("+51900000022", a4, "AGENDA", "SUPRIMIDO", "SUPRIMIDO", "recordatorio_evento", lima(7, 11, 0, 0));
        envio("+51900000024", a6, "AGENDA", "READ", null, "recordatorio_evento", lima(8, 11, 0, 0));
        envio("+51900000001", a1, "CONSOLA", "DELIVERED", null, null, lima(8, 12, 0, 0));
        envio("+51900000001", a1, "A_PEDIDO", "DIFERIDO", null, "entrada_qr", lima(9, 12, 0, 0));
        envio("+51900000002", null, "AGENTE", "DELIVERED", null, null, Instant.parse("2026-08-15T15:00:00Z"));
    }

    @Test
    @DisplayName("todos los eventos: embudo, bot, canal y serie, cada número a mano")
    void todosLosEventos() throws Exception {
        pedir(null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rango.desde").value("2026-09-01"))
                .andExpect(jsonPath("$.rango.hasta").value("2026-09-10"))
                .andExpect(jsonPath("$.rango.zona").value("America/Lima"))
                // embudo
                .andExpect(jsonPath("$.embudo.conversacionesIniciadas").value(5))
                .andExpect(jsonPath("$.embudo.interesados").value(6))
                .andExpect(jsonPath("$.embudo.inscritos").value(6))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal.length()").value(3))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[0].clave").value("LANDING"))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[0].cantidad").value(3))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[1].clave").value("WHATSAPP"))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[1].cantidad").value(2))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[2].clave").value("CTWA"))
                .andExpect(jsonPath("$.embudo.confirmados").value(3))
                .andExpect(jsonPath("$.embudo.asistieron").value(2))
                // bot
                .andExpect(jsonPath("$.bot.mensajesEntrantes").value(17))
                .andExpect(jsonPath("$.bot.entrantesTexto").value(6))
                .andExpect(jsonPath("$.bot.entrantesBoton").value(11))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen.length()").value(6))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[0].clave").value("AGENDA"))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[0].cantidad").value(2))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[1].clave").value("AGENTE"))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[1].cantidad").value(2))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[5].clave").value("MENU"))
                .andExpect(jsonPath("$.bot.respuestasPorOrigen[5].cantidad").value(1))
                .andExpect(jsonPath("$.bot.respuestasDelBot").value(5))
                .andExpect(jsonPath("$.bot.fallbacks").value(2))
                .andExpect(jsonPath("$.bot.pidieronPersona").value(1))
                .andExpect(jsonPath("$.bot.primeraRespuestaMedianaSeg").value(90))
                .andExpect(jsonPath("$.bot.conversacionesConRespuesta").value(3))
                .andExpect(jsonPath("$.bot.topMenu.length()").value(5))
                .andExpect(jsonPath("$.bot.topMenu[0].id").value("bot:HABLAR_CON_PERSONA"))
                .andExpect(jsonPath("$.bot.topMenu[0].titulo").value("Hablar con alguien"))
                .andExpect(jsonPath("$.bot.topMenu[0].veces").value(2))
                .andExpect(jsonPath("$.bot.topMenu[1].titulo").value("Próximos eventos"))
                .andExpect(jsonPath("$.bot.topMenu[1].veces").value(2))
                .andExpect(jsonPath("$.bot.topMenu[2].titulo").value("Dirige tu vida"))
                .andExpect(jsonPath("$.bot.topMenu[2].veces").value(1))
                .andExpect(jsonPath("$.bot.topRespuestas.length()").value(3))
                .andExpect(jsonPath("$.bot.topRespuestas[0].id").value(precios.toString()))
                .andExpect(jsonPath("$.bot.topRespuestas[0].titulo").value("Precios y pagos"))
                .andExpect(jsonPath("$.bot.topRespuestas[0].veces").value(2))
                .andExpect(jsonPath("$.bot.topRespuestas[1].titulo").value("Horario del evento"))
                .andExpect(jsonPath("$.bot.topRespuestas[2].titulo").value("Vieja"))
                .andExpect(jsonPath("$.bot.inscripcionesEmpezadas").value(5))
                .andExpect(jsonPath("$.bot.inscripcionesTerminadas").value(2))
                // canal
                .andExpect(jsonPath("$.canal.total").value(14))
                .andExpect(jsonPath("$.canal.porEstado.length()").value(7))
                .andExpect(jsonPath("$.canal.porEstado[0].clave").value("DELIVERED"))
                .andExpect(jsonPath("$.canal.porEstado[0].cantidad").value(5))
                .andExpect(jsonPath("$.canal.porEstado[1].clave").value("FAILED"))
                .andExpect(jsonPath("$.canal.porEstado[1].cantidad").value(2))
                .andExpect(jsonPath("$.canal.porEstado[2].clave").value("READ"))
                .andExpect(jsonPath("$.canal.porEstado[3].clave").value("RECHAZADO"))
                .andExpect(jsonPath("$.canal.porEstado[3].cantidad").value(2))
                .andExpect(jsonPath("$.canal.topMotivosRechazo.length()").value(3))
                .andExpect(jsonPath("$.canal.topMotivosRechazo[0].clave").value("SUPRIMIDO"))
                .andExpect(jsonPath("$.canal.topMotivosRechazo[1].clave").value("TOPE_DIARIO"))
                .andExpect(jsonPath("$.canal.topMotivosRechazo[2].clave").value("VENTANA_CERRADA"))
                .andExpect(jsonPath("$.canal.plantillasConFallos.length()").value(1))
                .andExpect(jsonPath("$.canal.plantillasConFallos[0].plantilla").value("recordatorio_evento"))
                .andExpect(jsonPath("$.canal.plantillasConFallos[0].fallos").value(3))
                .andExpect(jsonPath("$.canal.plantillasConFallos[0].total").value(4))
                // serie
                .andExpect(jsonPath("$.serie.length()").value(10))
                .andExpect(jsonPath("$.serie[0].fecha").value("2026-09-01"))
                .andExpect(jsonPath("$.serie[0].inscritos").value(0))
                .andExpect(jsonPath("$.serie[1].conversaciones").value(1))
                .andExpect(jsonPath("$.serie[1].inscritos").value(1))
                .andExpect(jsonPath("$.serie[4].conversaciones").value(2))
                .andExpect(jsonPath("$.serie[5].inscritos").value(2))
                .andExpect(jsonPath("$.serie[6].inscritos").value(1))
                .andExpect(jsonPath("$.serie[9].fecha").value("2026-09-10"))
                .andExpect(jsonPath("$.serie[9].inscritos").value(1))
                .andExpect(jsonPath("$.serie[9].conversaciones").value(1));
    }

    @Test
    @DisplayName("un evento: el embudo y el canal son suyos; las conversaciones nuevas siguen siendo de todos")
    void unEvento() throws Exception {
        pedir(a.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rango.eventoId").value(a.getId().toString()))
                .andExpect(jsonPath("$.embudo.conversacionesIniciadas").value(5))
                .andExpect(jsonPath("$.embudo.interesados").value(2))
                .andExpect(jsonPath("$.embudo.inscritos").value(5))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[0].clave").value("LANDING"))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[0].cantidad").value(3))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[1].clave").value("CTWA"))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[1].cantidad").value(1))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[2].clave").value("WHATSAPP"))
                .andExpect(jsonPath("$.embudo.inscritosPorCanal[2].cantidad").value(1))
                .andExpect(jsonPath("$.embudo.confirmados").value(3))
                .andExpect(jsonPath("$.embudo.asistieron").value(2))
                .andExpect(jsonPath("$.bot.inscripcionesEmpezadas").value(2))
                .andExpect(jsonPath("$.bot.inscripcionesTerminadas").value(1))
                .andExpect(jsonPath("$.bot.mensajesEntrantes").value(17))
                .andExpect(jsonPath("$.canal.total").value(6))
                .andExpect(jsonPath("$.canal.porEstado[0].clave").value("DELIVERED"))
                .andExpect(jsonPath("$.canal.porEstado[0].cantidad").value(2))
                .andExpect(jsonPath("$.canal.porEstado.length()").value(5))
                .andExpect(jsonPath("$.canal.plantillasConFallos[0].fallos").value(3))
                .andExpect(jsonPath("$.canal.plantillasConFallos[0].total").value(3))
                .andExpect(jsonPath("$.serie[1].inscritos").value(1))
                .andExpect(jsonPath("$.serie[6].inscritos").value(0));
    }

    @Test
    @DisplayName("sin fechas: los últimos 30 días con hoy; fechas al revés o evento inexistente se rechazan")
    void rangoPorDefectoYErrores() throws Exception {
        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rango.hasta").value(hoy.toString()))
                .andExpect(jsonPath("$.rango.desde").value(hoy.minusDays(29).toString()))
                .andExpect(jsonPath("$.serie.length()").value(30));

        mvc.perform(get(URL).param("desde", "2026-09-10").param("hasta", "2026-09-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("posterior")));
        mvc.perform(get(URL).param("eventoId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ siembra

    private ResultActions pedir(UUID evento) throws Exception {
        var peticion = get(URL).param("desde", "2026-09-01").param("hasta", "2026-09-10");
        if (evento != null) {
            peticion.param("eventoId", evento.toString());
        }
        return mvc.perform(peticion);
    }

    private static Instant lima(int dia, int hora, int minuto, int segundo) {
        return LocalDateTime.of(2026, 9, dia, hora, minuto, segundo).atZone(LIMA).toInstant();
    }

    private UUID conversacion(String telefono, Instant creada) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, creado_en, actualizado_en) values (?, ?, ?, ?)")
                .param(id).param(telefono).param(Timestamp.from(creada)).param(Timestamp.from(creada)).update();
        return id;
    }

    private void mensaje(UUID conversacion, String direccion, String tipo, String texto, String botonId,
                         String estado, Instant en) {
        jdbc.sql("insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, boton_id, estado, creado_en)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(conversacion).param(direccion).param(tipo).param(texto)
                .param(botonId).param(estado).param(Timestamp.from(en)).update();
    }

    private UUID asistente(Evento evento, String telefono, String estado, Instant creado) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?, ?, ?)")
                .param(id).param(evento.getId()).param("Persona " + telefono).param(telefono).param(estado)
                .param(Timestamp.from(creado)).param(Timestamp.from(creado)).update();
        return id;
    }

    private void consentimiento(UUID asistente, String canal, Instant en) {
        jdbc.sql("insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado, canal_origen, otorgado_en)"
                        + " values (?, ?, true, 'v1', 'Acepto', ?, ?)")
                .param(UUID.randomUUID()).param(asistente).param(canal).param(Timestamp.from(en)).update();
    }

    private void escaneo(UUID asistente) {
        UUID ticket = UUID.randomUUID();
        Instant ahora = reloj.instant();
        jdbc.sql("insert into crm.ticket_checkin (id, asistente_id, dia_evento_id, token, emitido_en, expira_en)"
                        + " values (?, ?, ?, ?, ?, ?)")
                .param(ticket).param(asistente).param(diaA.getId()).param("tok-" + ticket)
                .param(Timestamp.from(ahora)).param(Timestamp.from(ahora.plusSeconds(86_400))).update();
        jdbc.sql("insert into crm.escaneo (id, ticket_id, asistente_id, dia_evento_id, escaneado_en, registrado_en, modo)"
                        + " values (?, ?, ?, ?, ?, ?, 'QR')")
                .param(UUID.randomUUID()).param(ticket).param(asistente).param(diaA.getId())
                .param(Timestamp.from(ahora)).param(Timestamp.from(ahora)).update();
    }

    private void inscripcionChat(String telefono, Evento evento, Instant en) {
        jdbc.sql("insert into crm.inscripcion_chat (telefono_normalizado, evento_id, paso, actualizado_en) values (?, ?, 'NOMBRE', ?)")
                .param(telefono).param(evento.getId()).param(Timestamp.from(en)).update();
    }

    private void envio(String telefono, UUID asistente, String origen, String estado, String motivo,
                       String plantilla, Instant en) {
        jdbc.sql("insert into crm.whatsapp_outbox (id, telefono_normalizado, plantilla, tipo, estado, origen, motivo,"
                        + " asistente_id, creado_en) values (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(telefono).param(plantilla).param(plantilla == null ? "TEXTO" : "PLANTILLA")
                .param(estado).param(origen).param(motivo).param(asistente).param(Timestamp.from(en)).update();
    }

    private UUID respuesta(String titulo) {
        UUID id = UUID.randomUUID();
        Instant ahora = reloj.instant();
        jdbc.sql("insert into crm.bot_respuesta (id, titulo, disparadores, texto, botones, activo, orden, creado_en, actualizado_en)"
                        + " values (?, ?, '[]', 'texto', '[]', true, 0, ?, ?)")
                .param(id).param(titulo).param(Timestamp.from(ahora)).param(Timestamp.from(ahora)).update();
        return id;
    }
}
