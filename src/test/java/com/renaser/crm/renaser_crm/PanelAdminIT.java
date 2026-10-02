package com.renaser.crm.renaser_crm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code /api/admin/panel/*} (specs/004-rediseno-panel-crm, contracts/openapi-crm.yaml).
 *
 * <p>Los IT usan el reloj real, así que las filas se siembran relativas a hoy en Lima: «hace 6
 * días a las 00:05» cae dentro de la semana y «hace 7 días a las 23:55» fuera, aunque en UTC ese
 * instante ya sea el día siguiente.
 */
class PanelAdminIT extends PruebaDeIntegracion {

    private static final String INDICADORES = "/api/admin/panel/indicadores";
    private static final String SIN_EVENTO = "00000000-0000-0000-0000-000000000000";

    @Test
    @DisplayName("canales: con el proveedor de pruebas, WhatsApp sale «en prueba» y el resto «Próximamente»")
    void canales() throws Exception {
        mvc.perform(get("/api/admin/panel/canales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canales.length()").value(5))
                .andExpect(jsonPath("$.canales[0].canal").value("WHATSAPP"))
                .andExpect(jsonPath("$.canales[0].estado").value("PRUEBA"))
                .andExpect(jsonPath("$.canales[1].canal").value("FACEBOOK"))
                .andExpect(jsonPath("$.canales[1].estado").value("PROXIMAMENTE"))
                .andExpect(jsonPath("$.canales[4].canal").value("LLAMADAS"))
                .andExpect(jsonPath("$.canales[4].estado").value("PROXIMAMENTE"));
    }

    // ---- indicadores (T018)

    @Test
    @DisplayName("indicadores: con la base vacía todo es 0, sin variación y sin evento")
    void indicadoresBaseVacia() throws Exception {
        LocalDate hoy = hoy();
        mvc.perform(get(INDICADORES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value(hoy.minusDays(6).toString()))
                .andExpect(jsonPath("$.hasta").value(hoy.toString()))
                .andExpect(jsonPath("$.indicadores.length()").value(4))
                .andExpect(jsonPath("$.indicadores[0].clave").value("LEADS_NUEVOS"))
                .andExpect(jsonPath("$.indicadores[0].valor").value(0))
                .andExpect(jsonPath("$.indicadores[0].anterior").value(0))
                // anterior en 0: nada de un 0 % falso
                .andExpect(jsonPath("$.indicadores[0].variacion").doesNotExist())
                .andExpect(jsonPath("$.indicadores[1].clave").value("NECESITAN_PERSONA"))
                .andExpect(jsonPath("$.indicadores[1].valor").value(0))
                .andExpect(jsonPath("$.indicadores[2].clave").value("INSCRITOS"))
                .andExpect(jsonPath("$.indicadores[2].valor").value(0))
                .andExpect(jsonPath("$.indicadores[3].clave").value("ASISTENCIA_ULTIMO_EVENTO"))
                .andExpect(jsonPath("$.indicadores[3].valor").value(0))
                .andExpect(jsonPath("$.indicadores[3].eventoId").doesNotExist())
                .andExpect(jsonPath("$.indicadores[3].total").doesNotExist());
    }

    @Test
    @DisplayName("indicadores: leads por primer contacto, inscritos, los que esperan a una persona y la asistencia del último evento empezado")
    void indicadoresSemana() throws Exception {
        Evento enCurso = crearEvento("ayer", 15, 4);
        DiaEvento diaEnCurso = crearDia(enCurso, hoy().minusDays(1), LocalTime.of(9, 0), LocalTime.of(18, 0));
        Evento viejo = crearEvento("viejo", 15, 4);
        crearDia(viejo, hoy().minusDays(20), LocalTime.of(9, 0), LocalTime.of(18, 0));
        Evento futuro = crearEvento("futuro", 15, 4);
        crearDia(futuro, hoy().plusDays(3), LocalTime.of(9, 0), LocalTime.of(18, 0));

        // Leads de esta semana: 3
        UUID c1 = conversacion("+51900000001", lima(1, 10, 0), Instant.now().minusSeconds(3_600));
        mensaje(c1, "ENTRANTE", "¿precio?", Instant.now().minusSeconds(3_600)); // espera a una persona
        interesado("+51900000002", lima(6, 0, 5));                              // justo dentro
        UUID a2 = asistente(enCurso, "+51900000002", lima(5, 9, 0));            // el mismo teléfono: un lead
        conversacion("+51900000006", lima(0, 8, 0), null);
        // Leads de la semana anterior: 2
        conversacion("+51900000003", lima(7, 23, 55), null);                    // justo fuera
        interesado("+51900000005", lima(10, 12, 0));
        asistente(viejo, "+51900000005", lima(9, 12, 0));
        // Conocido desde hace un mes: se inscribe esta semana, pero no es un lead nuevo
        conversacion("+51900000004", lima(30, 12, 0), null);
        asistente(enCurso, "+51900000004", lima(2, 18, 0));             // registrado, no vino

        escaneo(a2, diaEnCurso);
        escaneo(a2, diaEnCurso); // dos veces la misma persona: cuenta una
        asistente(futuro, "+51900000007", lima(40, 9, 0));

        mvc.perform(get(INDICADORES).param("periodo", "SEMANA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indicadores[0].clave").value("LEADS_NUEVOS"))
                .andExpect(jsonPath("$.indicadores[0].valor").value(3))
                .andExpect(jsonPath("$.indicadores[0].anterior").value(2))
                .andExpect(jsonPath("$.indicadores[0].variacion").value(50.0))
                .andExpect(jsonPath("$.indicadores[1].valor").value(1))
                .andExpect(jsonPath("$.indicadores[1].anterior").doesNotExist())
                .andExpect(jsonPath("$.indicadores[2].clave").value("INSCRITOS"))
                .andExpect(jsonPath("$.indicadores[2].valor").value(2))
                .andExpect(jsonPath("$.indicadores[2].anterior").value(1))
                .andExpect(jsonPath("$.indicadores[2].variacion").value(100.0))
                .andExpect(jsonPath("$.indicadores[3].valor").value(1))
                .andExpect(jsonPath("$.indicadores[3].total").value(2))
                .andExpect(jsonPath("$.indicadores[3].eventoId").value(enCurso.getId().toString()))
                .andExpect(jsonPath("$.indicadores[3].evento").value(enCurso.getNombre()))
                .andExpect(jsonPath("$.indicadores[3].anterior").doesNotExist())
                .andExpect(jsonPath("$.indicadores[3].variacion").doesNotExist());
    }

    @Test
    @DisplayName("indicadores: MES abarca 30 días y compara con los 30 anteriores")
    void indicadoresMes() throws Exception {
        conversacion("+51900000011", lima(20, 10, 0), null);
        conversacion("+51900000012", lima(2, 10, 0), null);
        conversacion("+51900000013", lima(45, 10, 0), null);

        mvc.perform(get(INDICADORES).param("periodo", "SEMANA"))
                .andExpect(jsonPath("$.indicadores[0].valor").value(1));
        mvc.perform(get(INDICADORES).param("periodo", "MES"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value(hoy().minusDays(29).toString()))
                .andExpect(jsonPath("$.indicadores[0].valor").value(2))
                .andExpect(jsonPath("$.indicadores[0].anterior").value(1))
                .andExpect(jsonPath("$.indicadores[0].variacion").value(100.0));
    }

    @Test
    @DisplayName("indicadores: un periodo desconocido es un 400")
    void periodoDesconocido() throws Exception {
        mvc.perform(get(INDICADORES).param("periodo", "ANIO")).andExpect(status().isBadRequest());
    }

    // ---- siembra

    private LocalDate hoy() {
        return LocalDate.now(reloj.withZone(zona));
    }

    /** Hace {@code dias} días, a esa hora de Lima. */
    private Instant lima(int dias, int hora, int minuto) {
        return hoy().minusDays(dias).atTime(hora, minuto).atZone(zona).toInstant();
    }

    private UUID conversacion(String telefono, Instant creada, Instant ultimoEntrante) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, ultimo_entrante_en, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?)")
                .param(id).param(telefono).param(ultimoEntrante == null ? null : Timestamp.from(ultimoEntrante))
                .param(Timestamp.from(creada)).param(Timestamp.from(creada)).update();
        return id;
    }

    private void mensaje(UUID conversacion, String direccion, String texto, Instant en) {
        jdbc.sql("insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, creado_en)"
                        + " values (?, ?, ?, 'TEXTO', ?, ?)")
                .param(UUID.randomUUID()).param(conversacion).param(direccion).param(texto)
                .param(Timestamp.from(en)).update();
    }

    private void interesado(String telefono, Instant primerContacto) {
        jdbc.sql("insert into crm.interesado (id, telefono_normalizado, evento_clave, origen, temperatura,"
                        + " primer_contacto, ultimo_contacto) values (?, ?, ?, 'MENU', 'FRIO', ?, ?)")
                .param(UUID.randomUUID()).param(telefono).param(UUID.fromString(SIN_EVENTO))
                .param(Timestamp.from(primerContacto)).param(Timestamp.from(primerContacto)).update();
    }

    private UUID asistente(Evento evento, String telefono, Instant creado) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, 'REGISTRADO', ?, ?)")
                .param(id).param(evento.getId()).param("Persona " + telefono).param(telefono)
                .param(Timestamp.from(creado)).param(Timestamp.from(creado)).update();
        return id;
    }

    private void escaneo(UUID asistente, DiaEvento dia) {
        UUID ticket = UUID.randomUUID();
        Instant ahora = reloj.instant();
        jdbc.sql("insert into crm.ticket_checkin (id, asistente_id, dia_evento_id, token, emitido_en, expira_en)"
                        + " values (?, ?, ?, ?, ?, ?)")
                .param(ticket).param(asistente).param(dia.getId()).param("tok-" + ticket)
                .param(Timestamp.from(ahora)).param(Timestamp.from(ahora.plusSeconds(86_400))).update();
        jdbc.sql("insert into crm.escaneo (id, ticket_id, asistente_id, dia_evento_id, escaneado_en, registrado_en, modo)"
                        + " values (?, ?, ?, ?, ?, ?, 'QR')")
                .param(UUID.randomUUID()).param(ticket).param(asistente).param(dia.getId())
                .param(Timestamp.from(ahora)).param(Timestamp.from(ahora)).update();
    }
}
