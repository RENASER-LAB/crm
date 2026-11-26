package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EmbudoCampanas;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec 043, C-10 (FR-28, FR-29, FR-32, FR-33): <b>prueba literal de R28</b>. Se siembra una campaña con casos conocidos y se compara el tablero con el
 * conteo hecho a mano: 20 leads, 14 respondieron, 6 calientes, 3 VIP, 5 confirmados, 4 asistieron, 2 citas, 4 ventas (órdenes pagadas y etapa Cliente, sin contar dos veces al 1 ni al 11) y un gasto de S/ 400 (costo por
 * venta S/ 100). En gratuito, VIP y ventas son 0 y el costo dice «sin ventas». Las filas por anuncio suman el total salvo quien llegó por dos anuncios.
 */
class TableroIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    @Autowired ObjectMapper json;
    @Autowired EmbudoCampanas embudo;

    Evento evento;
    UUID campana, anuncioA, anuncioB;
    UUID agenda;
    final Timestamp ahora = Timestamp.from(Instant.now());

    static String tel(int i) {
        return "+5190000%04d".formatted(i);
    }

    void sembrar(boolean pago) {
        evento = crearEvento("tablero-" + (pago ? "pago" : "gratis"), 60, 10);
        campana = Uuid7.nuevo();
        anuncioA = Uuid7.nuevo();
        anuncioB = Uuid7.nuevo();
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en) values (?, ?, 'Campaña de prueba', 'tablero1', 'ACTIVA', 'x', ?, ?)")
                .params(campana, evento.getId(), ahora, ahora).update();
        for (var v : new Object[][]{{anuncioA, "Anuncio A", "tabanu1a"}, {anuncioB, "Anuncio B", "tabanu1b"}}) {
            jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en) values (?, ?, ?, ?, 'ACTIVA', 'x', ?, ?)")
                    .params(v[0], campana, v[1], v[2], ahora, ahora).update();
        }
        agenda = Uuid7.nuevo();
        jdbc.sql("insert into crm.agenda (id, marca_id, evento_id, nombre, responsable, duracion_min, zona, anticipacion_horas, dias_adelante, aviso_largo_min,"
                + " aviso_corto_min, frases, plantillas, textos, creada_en, actualizada_en) values (?, ?, ?, 'Citas', 'Kelin', 30, 'America/Lima', 0, 14, 1440, 60, ?, '{}', '{}', ?, ?)")
                .params(agenda, MARCA, evento.getId(), new String[0], ahora, ahora).update();
        // 20 leads: 1-10 por el anuncio A (landing), 11-20 por el B (bot); el 10 también llegó por el B (cuenta una vez en la campaña)
        for (int i = 1; i <= 20; i++) {
            UUID asistente = asistente(i, i == 1 || i == 2 || i == 3 || i == 12 || i == 13 ? "CONFIRMADO" : "REGISTRADO");
            if (i <= 10) atribucion(asistente, anuncioA);
            else bot(i, anuncioB);
        }
        atribucion(asistenteDe(10), anuncioB);
        for (int i = 1; i <= 14; i++) entrante(i);                       // 14 respondieron
        for (int i = 1; i <= 6; i++) temperatura(i, "CALIENTE");        // 6 calientes
        temperatura(7, "FRIO");
        escaneo(asistenteDe(1)); escaneo(asistenteDe(2)); escaneo(asistenteDe(3)); escaneo(asistenteDe(4));  // 4 asistieron
        cita(1); cita(11);                                              // 2 citas
        if (pago) {
            for (int i : new int[]{1, 2, 11}) orden(asistenteDe(i), "30.00");   // 3 VIP
            cliente(1); cliente(11); cliente(5);                        // Cliente: el 5 sin orden; el 1 y el 11 también pagaron
            // ventas = {1, 2, 11} pagadas + {5} Cliente = 4
        }
    }

    UUID asistente(int i, String estado) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'N', ?, ?, ?, ?)")
                .params(id, evento.getId(), tel(i), estado, ahora, ahora).update();
        return id;
    }

    UUID asistenteDe(int i) {
        return jdbc.sql("select id from crm.asistente where telefono_normalizado = ? and evento_id = ?").params(tel(i), evento.getId()).query(UUID.class).single();
    }

    void atribucion(UUID asistente, UUID variante) {
        jdbc.sql("insert into crm.campana_atribucion (id, asistente_id, campana_id, variante_id, canal, primera, desde_archivada, creado_en) values (?, ?, ?, ?, 'LANDING', true, false, ?)")
                .params(Uuid7.nuevo(), asistente, campana, variante, ahora).update();
    }

    void bot(int i, UUID variante) {
        jdbc.sql("insert into crm.bot_recorrido (id, telefono_normalizado, evento_id, paso, creado_en, campana_id, variante_id) values (?, ?, ?, 'CAMPANA_ENTRADA', ?, ?, ?)")
                .params(Uuid7.nuevo(), tel(i), evento.getId(), ahora, campana, variante).update();
    }

    void entrante(int i) {
        UUID conv = jdbc.sql("select id from crm.conversacion where telefono_normalizado = ?").param(tel(i)).query(UUID.class).optional().orElse(null);
        if (conv == null) {
            conv = Uuid7.nuevo();
            jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, creado_en, actualizado_en) values (?, ?, ?, ?)").params(conv, tel(i), ahora, ahora).update();
        }
        jdbc.sql("insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, creado_en) values (?, ?, 'ENTRANTE', 'TEXTO', 'hola', ?)")
                .params(Uuid7.nuevo(), conv, ahora).update();
    }

    void temperatura(int i, String t) {
        jdbc.sql("insert into crm.lead_calificacion (marca_id, telefono_normalizado, temperatura, origen, actualizada_en) values (?, ?, ?, 'PANEL', ?)")
                .params(MARCA, tel(i), t, ahora).update();
    }

    void escaneo(UUID asistente) {
        UUID dia = jdbc.sql("select id from crm.dia_evento where evento_id = ?").param(evento.getId()).query(UUID.class).optional().orElseGet(() -> crearDiaFuturo(evento).getId());
        UUID ticket = Uuid7.nuevo();
        jdbc.sql("insert into crm.ticket_checkin (id, asistente_id, dia_evento_id, token, emitido_en, expira_en) values (?, ?, ?, ?, ?, ?)")
                .params(ticket, asistente, dia, "t-" + ticket, ahora, ahora).update();
        jdbc.sql("insert into crm.escaneo (id, ticket_id, asistente_id, dia_evento_id, escaneado_en, registrado_en, modo) values (?, ?, ?, ?, ?, ?, 'QR')")
                .params(Uuid7.nuevo(), ticket, asistente, dia, ahora, ahora).update();
    }

    void cita(int i) {
        jdbc.sql("insert into crm.cita (id, agenda_id, telefono_normalizado, inicio, fin, estado, origen, creada_en, actualizada_en) values (?, ?, ?, ?, ?, 'AGENDADA', 'PANEL', ?, ?)")
                .params(Uuid7.nuevo(), agenda, tel(i), ahora, ahora, ahora, ahora).update();
    }

    void orden(UUID asistente, String monto) {
        UUID cuenta = Uuid7.nuevo();
        jdbc.sql("insert into crm.cuenta_cobro (id, proveedor, alias, referencia_credenciales, vigente_desde, vigente_hasta) values (?, 'SIMULADOR', 'cc', 'X', ?, ?)").params(cuenta, ahora, ahora).update();
        jdbc.sql("insert into crm.orden_pago (id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor, monto, moneda, estado, clave_idempotencia,"
                + " creada_en, vence_en, pagada_en, actualizada_en) values (?, ?, ?, ?, ?, ?, 'MANUAL', ?, 'PEN', 'PAGADA', ?, ?, ?, ?, ?)")
                .params(Uuid7.nuevo(), "C" + UUID.randomUUID().toString().substring(0, 8), asistente, campana, evento.getId(), cuenta, new java.math.BigDecimal(monto),
                        "k" + UUID.randomUUID(), ahora, ahora, ahora, ahora).update();
    }

    void cliente(int i) {
        jdbc.sql("insert into crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, autor, creado_en) values (?, ?, 'CLIENTE', 'x', ?)")
                .params(tel(i), evento.getId(), ahora).update();
    }

    void gasto(String cuerpo) throws Exception {
        mvc.perform(put("/api/admin/tablero/gasto").contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isNoContent());
    }

    JsonNode tablero() throws Exception {
        LocalDate hoy = LocalDate.now(zona);
        return json.readTree(mvc.perform(get("/api/admin/tablero").param("marcaId", MARCA.toString()).param("desde", hoy.minusDays(1).toString())
                .param("hasta", hoy.plusDays(1).toString())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("evento de PAGO: las 9 cifras son exactamente las del conteo manual y el costo por venta es S/ 100,00; por anuncio, las filas cuadran")
    void conteoManualDePago() throws Exception {
        sembrar(true);
        gasto("{\"campanaId\":\"" + campana + "\",\"varianteId\":null,\"dia\":\"" + LocalDate.now(zona) + "\",\"monto\":400.00}");
        JsonNode c = tablero().path("campanas").get(0);
        assertThat(c.path("leads").asInt()).isEqualTo(20);
        assertThat(c.path("respuesta").asInt()).isEqualTo(14);
        assertThat(c.path("respuestaPct").asDouble()).isEqualTo(70.0);
        assertThat(c.path("calientes").asInt()).isEqualTo(6);
        assertThat(c.path("vip").asInt()).isEqualTo(3);
        assertThat(c.path("confirmados").asInt()).isEqualTo(5);
        assertThat(c.path("asistentes").asInt()).isEqualTo(4);
        assertThat(c.path("citas").asInt()).isEqualTo(2);
        assertThat(c.path("ventas").asInt()).isEqualTo(4);
        assertThat(c.path("ingresos").decimalValue()).isEqualByComparingTo("90.00");
        assertThat(c.path("gasto").decimalValue()).isEqualByComparingTo("400.00");
        assertThat(c.path("costoPorVenta").decimalValue()).isEqualByComparingTo("100.00");

        // por anuncio: el A tiene 10 y el B 11 (el 10 llegó por los dos): suman 21 y la campaña cuenta 20
        JsonNode a = c.path("anuncios").get(0), b = c.path("anuncios").get(1);
        assertThat(a.path("leads").asInt() + b.path("leads").asInt()).isEqualTo(21);
        assertThat(a.path("nombre").asString()).isEqualTo("Anuncio A");
        assertThat(a.path("leads").asInt()).isEqualTo(10);
        assertThat(b.path("leads").asInt()).isEqualTo(11);
        assertThat(a.path("vip").asInt() + b.path("vip").asInt()).isEqualTo(c.path("vip").asInt());
        assertThat(a.path("ventas").asInt()).isEqualTo(3);    // 1, 2 y 5
        assertThat(b.path("ventas").asInt()).isEqualTo(1);    // 11
        assertThat(a.path("gasto").isNull() || a.path("gasto").isMissingNode()).isTrue();    // el gasto de 400 es de la campaña, no de un anuncio
        assertThat(a.path("costoMotivo").asString()).isEqualTo("SIN_GASTO");

        // coincide con el embudo de la misma campaña en lo que el embudo cuenta (solo registros de la landing, los leads 1 a 10):
        // 10 registros, 3 confirmados (1, 2 y 3) y 4 que pasaron por la puerta; el tablero suma además a quienes llegaron por el bot (11 a 20)
        var e = embudo.de(campana);
        assertThat(e.total().registros()).isEqualTo(10L);
        assertThat(e.total().confirmados()).isEqualTo(3L);
        assertThat((long) c.path("asistentes").asInt()).isEqualTo(e.total().asistieron());
        assertThat(e.bot().entradas()).isEqualTo(10L);
        assertThat((long) c.path("leads").asInt()).isEqualTo(e.total().registros() + e.bot().entradas());
    }

    @Test
    @DisplayName("evento GRATUITO: VIP y ventas son 0 y el costo por venta dice «sin ventas» (no se inventa)")
    void gratuito() throws Exception {
        sembrar(false);
        gasto("{\"campanaId\":\"" + campana + "\",\"varianteId\":null,\"dia\":\"" + LocalDate.now(zona) + "\",\"monto\":400.00}");
        JsonNode c = tablero().path("campanas").get(0);
        assertThat(c.path("leads").asInt()).isEqualTo(20);
        assertThat(c.path("vip").asInt()).isZero();
        assertThat(c.path("ventas").asInt()).isZero();
        assertThat(c.path("costoPorVenta").isNull() || c.path("costoPorVenta").isMissingNode()).isTrue();
        assertThat(c.path("costoMotivo").asString()).isEqualTo("SIN_VENTAS");
    }

    @Test
    @DisplayName("sin gasto cargado dice «sin gasto», no 0; el rango de fechas deja fuera a quien llegó antes; el tablero solo lee")
    void sinGastoYRango() throws Exception {
        sembrar(true);
        JsonNode c = tablero().path("campanas").get(0);
        assertThat(c.path("costoMotivo").asString()).isEqualTo("SIN_GASTO");
        assertThat(c.path("gasto").isNull() || c.path("gasto").isMissingNode()).isTrue();
        long antes = jdbc.sql("select count(*) from crm.auditoria").query(Long.class).single();
        LocalDate hoy = LocalDate.now(zona);
        JsonNode viejo = json.readTree(mvc.perform(get("/api/admin/tablero").param("marcaId", MARCA.toString()).param("desde", hoy.minusDays(30).toString())
                .param("hasta", hoy.minusDays(10).toString())).andReturn().getResponse().getContentAsString()).path("campanas").get(0);
        assertThat(viejo.path("leads").asInt()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria").query(Long.class).single()).isEqualTo(antes);
    }
}
