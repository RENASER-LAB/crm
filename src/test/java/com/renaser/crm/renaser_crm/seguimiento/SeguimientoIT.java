package com.renaser.crm.renaser_crm.seguimiento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.InteresConversacion;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.AnalizarInteresado;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.PedirAnalisis;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.ProcesarLecturas;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RecalcularPuntajes;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.ports.ConversacionDeInteresado;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;

/**
 * Calificación y Seguimiento de punta a punta en H2 (spec 031: SC-001 a SC-005): evento de pago y evento gratuito,
 * calificado, con borrador, aprobado y enviado por el número del evento; «ya pagué», «no me escriban», BAJA entre aprobar y
 * enviar, huella sin cambios, tope de gasto, y el aprendizaje. Reloj fijo, bot falso y conversación falsa.
 */
@Import(SeguimientoIT.Pruebas.class)
class SeguimientoIT extends PruebaDeIntegracion {

    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID NUMERO = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    static class RelojMovil extends Clock {
        volatile Instant ahora = Instant.now();

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    /** La conversación que «dice» cada teléfono, y cuántas veces se la pidieron. */
    static class ConversacionFalsa implements ConversacionDeInteresado {
        final Map<String, Hilo> hilos = new java.util.concurrent.ConcurrentHashMap<>();
        final AtomicInteger lecturas = new AtomicInteger();

        @Override
        public Optional<Hilo> de(String telefono, UUID cuentaId, int maximo) {
            lecturas.incrementAndGet();
            return Optional.ofNullable(hilos.get(telefono));
        }
    }

    /** Cuenta cuántas veces se llamó a la IA y delega en el falso. */
    static class AnalistaContado implements AnalistaDeSeguimiento {
        final AtomicInteger llamadas = new AtomicInteger();
        final AnalistaDeSeguimiento falso = new com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeSeguimiento();
        volatile boolean caido;

        @Override
        public Resultado leer(Peticion p) {
            llamadas.incrementAndGet();
            return caido ? Resultado.noDisponible("timeout") : falso.leer(p);
        }
    }

    @TestConfiguration
    static class Pruebas {
        @Bean @Primary RelojMovil relojMovil() { return new RelojMovil(); }
        @Bean @Primary InteresConversacion.Falsa botFalso() { return new InteresConversacion.Falsa(); }
        @Bean @Primary ConversacionFalsa conversacionFalsa() { return new ConversacionFalsa(); }
        @Bean @Primary AnalistaContado analistaContado() { return new AnalistaContado(); }
    }

    @Autowired RelojMovil relojMovil;
    @Autowired InteresConversacion.Falsa bot;
    @Autowired ConversacionFalsa conversacion;
    @Autowired AnalistaContado analista;
    @Autowired RecalcularPuntajes recalcular;
    @Autowired PedirAnalisis pedir;
    @Autowired ProcesarLecturas procesar;
    @Autowired AnalizarInteresado analizar;
    @Autowired RepositorioDeSeguimiento repositorio;

    @BeforeEach
    void preparar() {
        relojMovil.ahora = Instant.now();
        bot.limpiar();
        conversacion.hilos.clear();
        conversacion.lecturas.set(0);
        analista.llamadas.set(0);
        analista.caido = false;
    }

    // ------------------------------------------------------------------ ayudas

    Evento evento(String slug, String precio) {
        Evento e = crearEvento(slug, 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "c-" + slug, ts(relojMovil.ahora),
                ts(relojMovil.ahora), precio == null ? "GRATIS" : "PAGO", precio == null ? null : new BigDecimal(precio),
                precio == null ? null : "PEN", precio == null ? null : "https://pago.prueba").update();
        jdbc.sql("insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden) values (?, ?, ?, ?, 0)")
                .params(e.getId(), NUMERO, "51969485100", "Kelin Merma").update();
        return e;
    }

    static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    /** Un interesado al que se le ofreció hace {@code dias} días. Devuelve su id. */
    UUID interesado(Evento e, String telefono, String nombre, String etapa, String respuesta, long dias) {
        Instant hace = relojMovil.ahora.minus(Duration.ofDays(dias));
        UUID mensaje = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.interes_mensaje (id, telefono_normalizado, nombre, eventos, plantilla, solicitud, estado,
                  respuesta, intentos, debido_en, proximo_intento_en, creado_en, actualizado_en)
                values (?, ?, ?, '[]', 'interes_evento', '{}', 'ENVIADO', ?, 0, ?, ?, ?, ?)
                """).params(mensaje, telefono, nombre, respuesta, ts(hace), ts(hace), ts(hace), ts(hace)).update();
        UUID id = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.interesado_landing (id, telefono_normalizado, evento_id, nombre, etapa, clave,
                  campana_codigo, consentimiento_version, consentimiento_texto, consentimiento_en, estado,
                  ultima_actividad, interes_mensaje_id, creado_en, actualizado_en)
                values (?, ?, ?, ?, ?, 'k', ?, '2026-11-v1', 'Acepto recibir mensajes', ?, 'OFRECIDO', ?, ?, ?, ?)
                """).params(id, telefono, e.getId(), nombre, etapa, "c-" + e.getSlug(), ts(hace), ts(hace), mensaje, ts(hace),
                ts(hace)).update();
        return id;
    }

    void dice(String telefono, boolean ventana, String... entrantes) {
        List<AnalistaDeSeguimiento.Mensaje> m = new ArrayList<>();
        m.add(new AnalistaDeSeguimiento.Mensaje("SALIENTE", "Hola, ¿te interesa el taller?"));
        for (String t : entrantes) {
            m.add(new AnalistaDeSeguimiento.Mensaje("ENTRANTE", t));
        }
        conversacion.hilos.put(telefono, new ConversacionDeInteresado.Hilo(m, ventana));
    }

    void leer(UUID id) {
        pedir.recalcular(id, null, "prueba");
        assertThat(procesar.procesarSiguiente()).isTrue();
    }

    String detalle(UUID id) throws Exception {
        return mvc.perform(get("/api/admin/seguimiento/" + id)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
    }

    String estadoDelCaso(UUID id) {
        return jdbc.sql("select estado from crm.seguimiento_caso where interesado_id = ?").param(id).query(String.class).single();
    }

    UUID pagoPendiente(Evento e, String telefono) {
        UUID asistente = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Ana', ?, 'REGISTRADO', ?, ?)").params(asistente, e.getId(), telefono,
                ts(relojMovil.ahora), ts(relojMovil.ahora)).update();
        UUID cuenta = UUID.randomUUID();
        jdbc.sql("insert into crm.cuenta_cobro (id, proveedor, alias, referencia_credenciales, vigente_desde, unica_activa)"
                + " values (?, 'SIMULADOR', 'Cuenta de prueba', 'SECRETO', ?, 1)").params(cuenta, ts(relojMovil.ahora)).update();
        UUID campana = jdbc.sql("select id from crm.campana where evento_id = ?").param(e.getId()).query(UUID.class).single();
        jdbc.sql("""
                insert into crm.orden_pago (id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor, monto,
                  moneda, estado, clave_idempotencia, creada_en, vence_en, actualizada_en, pendiente_clave)
                values (?, ?, ?, ?, ?, ?, 'SIMULADOR', 30.00, 'PEN', 'PENDIENTE', ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), "O-" + asistente.toString().substring(0, 8), asistente, campana, e.getId(), cuenta,
                "k-" + asistente, ts(relojMovil.ahora), ts(relojMovil.ahora.plus(Duration.ofDays(2))), ts(relojMovil.ahora),
                asistente + ":" + campana).update();
        jdbc.sql("update crm.interesado_landing set estado = 'INSCRITO' where telefono_normalizado = ? and evento_id = ?")
                .params(telefono, e.getId()).update();
        return asistente;
    }

    // ------------------------------------------------------------------ pruebas

    @Test
    @DisplayName("SC-001: la lista se ordena igual con los mismos datos y cada puntaje trae su desglose")
    void listaDeterminista() throws Exception {
        Evento pago = evento("taller-pago", "30.00");
        UUID alto = interesado(pago, "+51999000111", "Ana Pérez", "DIA", "SI", 5);
        UUID bajo = interesado(pago, "+51999000222", "Luis Gómez", "DATOS", null, 5);
        recalcular.todos();

        String r1 = mvc.perform(get("/api/admin/seguimiento").param("marcaId", PARAISO.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].id").value(alto.toString()))
                .andExpect(jsonPath("$.items[0].puntaje.base").value(50))
                .andExpect(jsonPath("$.items[0].puntaje.desglose.length()").value(7))
                .andExpect(jsonPath("$.items[1].id").value(bajo.toString()))
                .andExpect(jsonPath("$.items[1].puntaje.base").value(0))
                .andReturn().getResponse().getContentAsString();
        recalcular.todos();
        String r2 = mvc.perform(get("/api/admin/seguimiento").param("marcaId", PARAISO.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(r2).isEqualTo(r1);
    }

    @Test
    @DisplayName("D-09: quien recibió el mensaje único hace 2 días todavía no entra; hace 4 sí")
    void soloTrasTresDias() throws Exception {
        Evento e = evento("taller-d09", null);
        UUID reciente = interesado(e, "+51999000111", "Ana", "DIA", null, 2);
        UUID viejo = interesado(e, "+51999000222", "Luis", "DIA", null, 4);
        recalcular.todos();
        assertThat(repositorio.puntaje(reciente)).isEmpty();
        assertThat(repositorio.puntaje(viejo)).isPresent();
    }

    @Test
    @DisplayName("FR-004: BAJA o supresión global nunca se califica ni se lista")
    void bajaNoSeLista() throws Exception {
        Evento e = evento("taller-baja", null);
        UUID ana = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        UUID luis = interesado(e, "+51999000222", "Luis", "DIA", "SI", 5);
        recalcular.todos();
        mvc.perform(get("/api/admin/seguimiento").param("marcaId", PARAISO.toString())).andExpect(jsonPath("$.total").value(2));
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'baja', 'prueba', ?)")
                .params(UUID.randomUUID(), "+51999000222", ts(relojMovil.ahora)).update();
        mvc.perform(get("/api/admin/seguimiento").param("marcaId", PARAISO.toString()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(ana.toString()));
        assertThat(luis).isNotNull();
    }

    @Test
    @DisplayName("SC-005 (pago): calificado, borrador, aprobado y enviado por el número del evento")
    void flujoDeEventoDePago() throws Exception {
        Evento e = evento("taller-pago2", "30.00");
        UUID id = interesado(e, "+51999000111", "Ana Pérez", "DIA", "SI", 5);
        dice("+51999000111", true, "Hola, cuánto cuesta y cuándo es?");
        recalcular.todos();
        leer(id);

        String caso = detalle(id);
        assertThat(caso).contains("\"estado\":\"BORRADOR\"").contains("duda_precio")
                .contains("cuánto cuesta").contains("\"modalidad\":\"TEXTO\"");

        mvc.perform(post("/api/admin/seguimiento/" + id + "/tomar").header("X-Operador", "Rosa")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tomadoPor").value("Rosa"));
        mvc.perform(post("/api/admin/seguimiento/" + id + "/tomar").header("X-Operador", "Juan"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("caso_tomado_por_otra_persona"));

        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").header("X-Operador", "Rosa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"Hola Ana, ¿te cuento cómo inscribirte?\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("ENVIADO"));

        assertThat(bot.llamadas()).hasSize(1);
        InteresAlBot.Solicitud s = bot.llamadas().getFirst();
        assertThat(s.cuentaId()).isEqualTo(NUMERO);
        assertThat(s.interlocutor()).isEqualTo("51999000111");
        assertThat(s.textoNormal()).isEqualTo("Hola Ana, ¿te cuento cómo inscribirte?");
        assertThat(s.plantilla().nombre()).isEqualTo("seguimiento_interes");
        assertThat(s.eventos().getFirst().precio()).isEqualTo("S/ 30.00");
        // Ya enviado: no se vuelve a enviar.
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").header("X-Operador", "Rosa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"otra vez\"}")).andExpect(status().isConflict());
        assertThat(bot.llamadas()).hasSize(1);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'SEGUIMIENTO_ENVIO'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("SC-005 (gratuito): también calificado, con borrador, aprobado y enviado; otro caso descartado")
    void flujoDeEventoGratuito() throws Exception {
        Evento e = evento("taller-gratis", null);
        UUID a = interesado(e, "+51999000111", "Ana", "DATOS", null, 5);
        UUID b = interesado(e, "+51999000222", "Luis", "DATOS", null, 5);
        dice("+51999000111", true, "Dónde es el taller?");
        dice("+51999000222", true, "Gracias");
        recalcular.todos();
        leer(a);
        leer(b);
        assertThat(estadoDelCaso(a)).isEqualTo("BORRADOR");

        mvc.perform(post("/api/admin/seguimiento/" + a + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana, es en Arequipa. ¿Te separo un cupo?\"}")).andExpect(status().isOk());
        assertThat(bot.llamadas().getFirst().eventos().getFirst().precio()).isNull();
        mvc.perform(post("/api/admin/seguimiento/" + b + "/descartar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"No responde\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("DESCARTADO"));
        assertThat(estadoDelCaso(b)).isEqualTo("DESCARTADO");
        assertThat(bot.llamadas()).hasSize(1);
    }

    @Test
    @DisplayName("D-04: «ya pagué» con el pago pendiente: texto amable fijo, sin oferta, y verificar pago")
    void yaPague() throws Exception {
        Evento e = evento("taller-ya-pague", "30.00");
        UUID id = interesado(e, "+51999000111", "Ana Pérez", "DIA", "SI", 5);
        pagoPendiente(e, "+51999000111");
        dice("+51999000111", true, "Hola, ya pagué por Yape ayer");
        recalcular.todos();
        assertThat(repositorio.puntaje(id).orElseThrow().base()).isGreaterThanOrEqualTo(60); // DIA 20 + SÍ 30 + pago 10
        leer(id);
        String caso = detalle(id);
        assertThat(caso).contains("\"verificarPago\":true")
                .contains("¡Gracias, Ana! Estamos validando tu pago y te confirmamos apenas se refleje.");
        assertThat(estadoDelCaso(id)).isEqualTo("BORRADOR");
    }

    @Test
    @DisplayName("D-04: «no me escriban» deja el caso BLOQUEADO y no se puede aprobar")
    void noMeEscriban() throws Exception {
        Evento e = evento("taller-no", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "No me escriban más por favor");
        recalcular.todos();
        leer(id);
        assertThat(estadoDelCaso(id)).isEqualTo("BLOQUEADO");
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("caso_bloqueado"));
        assertThat(bot.llamadas()).isEmpty();
        // Decisión del 11/11/2026: una frase inequívoca registra la BAJA por el mecanismo de consentimiento, sin IA.
        assertThat(jdbc.sql("select count(*) from crm.supresion_global where telefono_normalizado = ?")
                .param("+51999000111").query(Long.class).single()).isEqualTo(1);
        assertThat(analista.llamadas.get()).isZero();
        assertThat(detalle(id)).contains("BAJA_AUTOMATICA");
    }

    @Test
    @DisplayName("lo dudoso («no me escriban más tarde») bloquea el caso pero NO da de baja")
    void noMeEscribanMasTarde() throws Exception {
        Evento e = evento("taller-tarde", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "No me escriban más tarde, ahora estoy ocupado");
        recalcular.todos();
        leer(id);
        assertThat(estadoDelCaso(id)).isEqualTo("BLOQUEADO");
        assertThat(jdbc.sql("select count(*) from crm.supresion_global").query(Long.class).single()).isZero();
        assertThat(analista.llamadas.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("«ya pagué» pasadas las 24 h: no se envía nada, sin borrador, y queda verificar pago")
    void yaPagueFueraDeVentana() throws Exception {
        Evento e = evento("taller-ya-pague-24", "30.00");
        UUID id = interesado(e, "+51999000111", "Ana Pérez", "DIA", "SI", 5);
        pagoPendiente(e, "+51999000111");
        dice("+51999000111", false, "Hola, ya pagué por Yape ayer");
        recalcular.todos();
        leer(id);
        String caso = detalle(id);
        assertThat(caso).contains("\"verificarPago\":true").contains("YA_PAGO_FUERA_DE_VENTANA").doesNotContain("\"borrador\"");
        assertThat(estadoDelCaso(id)).isEqualTo("SIN_ANALISIS");
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola\"}")).andExpect(status().isConflict());
        assertThat(bot.llamadas()).isEmpty();
    }

    @Test
    @DisplayName("candado: dos aprobaciones a la vez del mismo caso, solo una pasa")
    void candadoDeEnvio() throws Exception {
        Evento e = evento("taller-candado", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        leer(id);
        Instant ahora = relojMovil.ahora;
        assertThat(repositorio.reclamarEnvio(id, ahora, ahora.minusSeconds(300))).isTrue();
        assertThat(repositorio.reclamarEnvio(id, ahora, ahora.minusSeconds(300))).isFalse();
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("envio_en_curso"));
        assertThat(bot.llamadas()).isEmpty();
        // Un envío «en curso» viejo se da por caído y se puede reintentar; el candado se suelta al terminar.
        relojMovil.ahora = ahora.plus(Duration.ofMinutes(10));
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana\"}")).andExpect(status().isOk());
        assertThat(bot.llamadas()).hasSize(1);
    }

    UUID tareaDeAgentePendiente() {
        UUID id = UUID.randomUUID();
        Timestamp t = ts(relojMovil.ahora);
        jdbc.sql("insert into crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, intentos, regenerar,"
                + " creada_en, actualizada_en) values (?, 'PROYECTO', 'MARCA', ?, ?, ?, 'PENDIENTE', 0, false, ?, ?)")
                .params(id, PARAISO, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8), t, t).update();
        return id;
    }

    @Test
    @DisplayName("D-15: una tarea de agentes pendiente sale antes que el Seguimiento; sin ellas, sale el Seguimiento")
    void lasTareasDeAgentesVanPrimero() throws Exception {
        Evento e = evento("taller-prioridad", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        pedir.recalcular(id, null, "Rosa");
        UUID tarea = tareaDeAgentePendiente();

        assertThat(procesar.procesarSiguiente()).isFalse(); // cede el turno
        assertThat(analista.llamadas.get()).isZero();
        assertThat(repositorio.analisisPedidos(10)).containsExactly(id);

        // La cola de agentes la atiende: sale de PENDIENTE y recién entonces le toca al Seguimiento.
        jdbc.sql("update crm.agente_tarea set estado = 'LISTA' where id = ?").param(tarea).update();
        assertThat(procesar.procesarSiguiente()).isTrue();
        assertThat(analista.llamadas.get()).isEqualTo(1);
        assertThat(repositorio.analisisPedidos(10)).isEmpty();
    }

    @Test
    @DisplayName("D-15: entre los de Seguimiento, «Analizar» va antes que la lectura diaria")
    void analizarVaAntesQueLaDiaria() throws Exception {
        Evento e = evento("taller-orden", null);
        UUID diaria = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        UUID otraDiaria = interesado(e, "+51999000222", "Luis", "DIA", "SI", 5);
        UUID manual = interesado(e, "+51999000333", "Eva", "DATOS", null, 5);
        recalcular.todos();
        pedir.lecturaDiaria(10);                       // las tres quedan pedidas por la diaria
        assertThat(repositorio.analisisPedidos(10)).hasSize(3);
        relojMovil.ahora = relojMovil.ahora.plusSeconds(60);
        pedir.recalcular(manual, null, "Rosa");        // «Recalcular» la sube a manual, aunque la diaria la pidió antes
        assertThat(repositorio.analisisPedidos(1)).containsExactly(manual);
        assertThat(repositorio.analisisPedidos(10)).startsWith(manual);
        assertThat(repositorio.analisisPedidos(10)).containsExactlyInAnyOrder(manual, diaria, otraDiaria);
        // Al procesarla, la manual sale de la cola y vuelve la diaria más antigua.
        dice("+51999000333", true, "Dónde es?");
        procesar.procesarSiguiente();
        assertThat(repositorio.analisisPedidos(10)).doesNotContain(manual).hasSize(2);
    }

    @Test
    @DisplayName("la lista ordena por el puntaje total acotado a 0-100")
    void totalAcotado() throws Exception {
        Evento e = evento("taller-total", null);
        UUID alto = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        UUID otro = interesado(e, "+51999000222", "Luis", "DIA", null, 5);
        recalcular.todos();
        jdbc.sql("update crm.seguimiento_puntaje set puntaje_base = 100, ajuste_ia = 10 where interesado_id = ?").param(alto).update();
        mvc.perform(get("/api/admin/seguimiento").param("marcaId", PARAISO.toString()))
                .andExpect(jsonPath("$.items[0].id").value(alto.toString()))
                .andExpect(jsonPath("$.items[0].puntaje.total").value(100));
        assertThat(otro).isNotNull();
    }

    @Test
    @DisplayName("FR-013: BAJA entre aprobar y enviar no envía y bloquea el caso")
    void bajaEntreAprobarYEnviar() throws Exception {
        Evento e = evento("taller-baja2", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        leer(id);
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'baja', 'prueba', ?)")
                .params(UUID.randomUUID(), "+51999000111", ts(relojMovil.ahora)).update();
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("caso_bloqueado"));
        assertThat(bot.llamadas()).isEmpty();
        assertThat(estadoDelCaso(id)).isEqualTo("BLOQUEADO");
    }

    @Test
    @DisplayName("D-05: pasadas las 24 h sin plantilla aprobada no se envía")
    void sinPlantilla() throws Exception {
        Evento e = evento("taller-24h", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        leer(id);
        dice("+51999000111", false, "Cuánto cuesta?");
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana\"}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plantilla_no_aprobada"));
        assertThat(bot.llamadas()).isEmpty();
    }

    @Test
    @DisplayName("el bot caído da 503 bot_no_disponible y el caso sigue con borrador")
    void botCaido() throws Exception {
        Evento e = evento("taller-caido", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        leer(id);
        bot.fallarCon(new InteresAlBot.NoDisponible("sin red"));
        mvc.perform(post("/api/admin/seguimiento/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"Hola Ana\"}")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
        assertThat(estadoDelCaso(id)).isEqualTo("BORRADOR");
    }

    @Test
    @DisplayName("T005: misma huella no llama a la IA; un comentario sí; la IA caída deja el puntaje base")
    void huellaYCaida() throws Exception {
        Evento e = evento("taller-huella", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        leer(id);
        assertThat(analista.llamadas.get()).isEqualTo(1);
        leer(id);
        assertThat(analista.llamadas.get()).isEqualTo(1); // la huella no cambió: no se llama a la IA

        // SC-004: recalcular con comentario vuelve a llamar, no duplica filas y deja el comentario.
        relojMovil.ahora = relojMovil.ahora.plusSeconds(5);
        pedir.recalcular(id, "Es alumna antigua, escríbele con cariño", "Rosa");
        procesar.procesarSiguiente();
        assertThat(analista.llamadas.get()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.seguimiento_caso").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.seguimiento_puntaje").query(Long.class).single()).isEqualTo(1);
        assertThat(repositorio.comentarios(id)).extracting(RepositorioDeSeguimiento.Comentario::texto)
                .containsExactly("Es alumna antigua, escríbele con cariño");

        // FR-007: si la IA no responde queda el puntaje base y todo sigue igual.
        analista.caido = true;
        dice("+51999000111", true, "Cuánto cuesta?", "Y dónde es?");
        leer(id);
        assertThat(repositorio.puntaje(id).orElseThrow().base()).isEqualTo(50);
        assertThat(detalle(id)).contains("IA_NO_DISPONIBLE");
    }

    @Test
    @DisplayName("FR-016: pasado el tope de gasto la lectura se pausa y el puntaje base sigue")
    void topeDeGasto() throws Exception {
        Evento e = evento("taller-tope", null);
        UUID id = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        dice("+51999000111", true, "Cuánto cuesta?");
        recalcular.todos();
        repositorio.guardarCostoDeLectura(id, "CLAVE_API", "m", 1, 1, new BigDecimal("25"), "AUTOMATICO", "OK", relojMovil.ahora);
        assertThat(analizar.analizar(id)).isEqualTo(AnalizarInteresado.Resultado.PAUSADO_POR_TOPE);
        assertThat(analista.llamadas.get()).isZero();
    }

    @Test
    @DisplayName("D-06: la lectura diaria pide solo a los de mayor puntaje por marca")
    void lecturaDiaria() throws Exception {
        Evento e = evento("taller-diaria", null);
        for (int i = 0; i < 3; i++) {
            interesado(e, "+5199900011" + i, "Persona " + i, i == 0 ? "DIA" : "DATOS", null, 5);
        }
        recalcular.todos();
        assertThat(pedir.lecturaDiaria(2)).isEqualTo(2);
        assertThat(repositorio.analisisPedidos(10)).hasSize(2);
    }

    @Test
    @DisplayName("FR-017: se anota el resultado real y el reporte muestra el acierto por rango")
    void aprendizaje() throws Exception {
        Evento e = evento("taller-aprende", null);
        UUID ana = interesado(e, "+51999000111", "Ana", "DIA", "SI", 5);
        UUID luis = interesado(e, "+51999000222", "Luis", "DATOS", null, 5);
        recalcular.todos();
        jdbc.sql("update crm.interesado_landing set estado = 'INSCRITO' where id = ?").param(ana).update();
        assertThat(repositorio.registrarResultados(relojMovil.ahora)).isEqualTo(1);
        mvc.perform(get("/api/admin/seguimiento/acierto").param("marcaId", PARAISO.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.rangos.length()").value(4))
                .andExpect(jsonPath("$.rangos[2].calificados").value(1))
                .andExpect(jsonPath("$.rangos[2].inscritos").value(1))
                .andExpect(jsonPath("$.rangos[0].calificados").value(1))
                .andExpect(jsonPath("$.rangos[0].inscritos").value(0));
        assertThat(luis).isNotNull();
    }
}
