package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Spec 041, C-05: las rutas del bot al CRM para las herramientas del agente (perfil, calificación, etapa y entrada). */
class AgenteIntegracionIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID OTRA_MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    static final String PERSONA = "51999000111";
    static final String TEL = "+" + PERSONA;
    static final String RUTA = "/personas";
    final Timestamp ahora = Timestamp.from(Instant.now());

    @BeforeEach
    void preparar() {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
    }

    ObjectNode cuerpo(String interlocutor) {
        ObjectNode n = json.createObjectNode().put("account_id", CUENTA.toString());
        n.set("subject_ref", sujeto(interlocutor, Instant.now()));
        return n;
    }

    MvcResult llamar(String ruta, ObjectNode n, int estado, boolean conClave) throws Exception {
        var p = post(BASE + RUTA + ruta).header("Authorization", "Bearer " + TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(n));
        if (conClave) p.header("Idempotency-Key", UUID.randomUUID().toString());
        MvcResult r = mvc.perform(p).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(estado);
        return r;
    }

    JsonNode json(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    Evento evento(String slug) {
        Evento e = crearEvento(slug, 0, 100);
        return e;
    }

    UUID asistente(Evento e, String telefono, String estado) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Rosa', ?, ?, ?, ?)").params(id, e.getId(), telefono, estado, ahora, ahora).update();
        return id;
    }

    UUID agenda(UUID evento) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.agenda (id, marca_id, evento_id, nombre, responsable, duracion_min, zona, anticipacion_horas, dias_adelante,"
                + " aviso_largo_min, aviso_corto_min, frases, plantillas, textos, creada_en, actualizada_en)"
                + " values (?, ?, ?, 'A', 'R', 30, 'America/Lima', 0, 14, 1440, 60, ?, '{}', '{}', ?, ?)")
                .params(id, MARCA, evento, new String[0], ahora, ahora).update();
        return id;
    }

    void cita(UUID agenda, String estado, Instant inicio) {
        jdbc.sql("insert into crm.cita (id, agenda_id, telefono_normalizado, inicio, fin, estado, origen, horario_clave, creada_en, actualizada_en)"
                + " values (?, ?, ?, ?, ?, ?, 'BOT', ?, ?, ?)").params(UUID.randomUUID(), agenda, TEL, Timestamp.from(inicio),
                Timestamp.from(inicio.plusSeconds(1800)), estado, "AGENDADA".equals(estado) ? agenda + "|" + inicio : null, ahora, ahora).update();
    }

    UUID campana(Evento e, String codigo, String acceso, Double precio, Integer cupos) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en, acceso, precio, cupos,"
                + " modo_cobro) values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, 'CRM')")
                .params(id, e.getId(), "Campaña " + codigo, codigo, ahora, ahora, acceso, precio, cupos).update();
        return id;
    }

    @Test
    @DisplayName("perfil: sin nada guardado devuelve nulos y tres hechos en falso; con asistencia, cita y pago de esa persona y marca, en verdadero")
    void perfil() throws Exception {
        JsonNode vacio = json(llamar("/perfil", cuerpo(PERSONA), 200, false));
        assertThat(vacio.get("nombre").isNull()).isTrue();
        assertThat(vacio.get("asistio").asBoolean()).isFalse();
        assertThat(vacio.get("tieneCita").asBoolean()).isFalse();
        assertThat(vacio.get("pagoValidado").asBoolean()).isFalse();

        Evento e = evento("perfil");
        UUID asistente = asistente(e, TEL, "ASISTIO");
        cita(agenda(e.getId()), "AGENDADA", Instant.now().plusSeconds(86400));
        UUID campana = campana(e, "perfil-c", "GRATIS", null, null);
        UUID cuentaCobro = UUID.randomUUID();
        jdbc.sql("insert into crm.cuenta_cobro (id, proveedor, alias, referencia_credenciales, vigente_desde, unica_activa) values (?, 'SIMULADOR',"
                + " 'Prueba', 'REF', ?, 1)").params(cuentaCobro, ahora).update();
        jdbc.sql("insert into crm.orden_pago (id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor, monto, moneda, estado,"
                + " clave_idempotencia, creada_en, vence_en, actualizada_en) values (?, 'C1', ?, ?, ?, ?, 'SIMULADOR', 30, 'PEN', 'PAGADA', 'k', ?, ?, ?)")
                .params(UUID.randomUUID(), asistente, campana, e.getId(), cuentaCobro, ahora, ahora, ahora).update();
        JsonNode lleno = json(llamar("/perfil", cuerpo(PERSONA), 200, false));
        assertThat(lleno.get("asistio").asBoolean()).isTrue();
        assertThat(lleno.get("tieneCita").asBoolean()).isTrue();
        assertThat(lleno.get("pagoValidado").asBoolean()).isTrue();
        // Otra persona no ve nada de esto.
        JsonNode otra = json(llamar("/perfil", cuerpo("51999000222"), 200, false));
        assertThat(otra.get("asistio").asBoolean()).isFalse();
        assertThat(otra.get("tieneCita").asBoolean()).isFalse();
        assertThat(otra.get("pagoValidado").asBoolean()).isFalse();
        assertThat(lleno.toString()).doesNotContain("999000111");
    }

    @Test
    @DisplayName("perfil: inscrita según el evento pedido (no cuenta cancelada ni de baja ni de otro evento) y pago_validado con el nombre del bot")
    void inscrita() throws Exception {
        Evento e = evento("insc");
        Evento otro = evento("insc-otro");
        assertThat(json(llamar("/perfil", cuerpo(PERSONA).put("evento", e.getId().toString()), 200, false)).get("inscrita").asBoolean()).isFalse();
        asistente(e, TEL, "REGISTRADO");
        JsonNode si = json(llamar("/perfil", cuerpo(PERSONA).put("evento", e.getId().toString()), 200, false));
        assertThat(si.get("inscrita").asBoolean()).isTrue();
        assertThat(si.get("pago_validado").asBoolean()).isFalse();
        assertThat(json(llamar("/perfil", cuerpo(PERSONA).put("evento", otro.getId().toString()), 200, false)).get("inscrita").asBoolean()).isFalse();
        assertThat(json(llamar("/perfil", cuerpo(PERSONA), 200, false)).get("inscrita").asBoolean()).isTrue();
        jdbc.sql("update crm.asistente set estado = 'CANCELADO' where telefono_normalizado = ?").param(TEL).update();
        assertThat(json(llamar("/perfil", cuerpo(PERSONA).put("evento", e.getId().toString()), 200, false)).get("inscrita").asBoolean()).isFalse();
        llamar("/perfil", cuerpo(PERSONA).put("evento", UUID.randomUUID().toString()), 404, false);
    }

    @Test
    @DisplayName("un evento de otra marca no cuenta: ni asistencia ni pago de la marca de la cuenta")
    void otraMarca() throws Exception {
        Evento e = evento("ajeno");
        jdbc.sql("update crm.evento set marca_id = ? where id = ?").params(OTRA_MARCA, e.getId()).update();
        asistente(e, TEL, "ASISTIO");
        assertThat(json(llamar("/perfil", cuerpo(PERSONA), 200, false)).get("asistio").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("calificacion: upsert que no borra lo que no se manda, perfil con lo guardado, largos y temperatura inválida en 422")
    void calificacion() throws Exception {
        ObjectNode a = cuerpo(PERSONA).put("negocio", "Panadería").put("temperatura", "TIBIO");
        JsonNode r = json(llamar("/calificacion", a, 200, true));
        assertThat(r.get("negocio").asText()).isEqualTo("Panadería");
        assertThat(r.get("temperatura").asText()).isEqualTo("TIBIO");
        ObjectNode b = cuerpo(PERSONA).put("dolor", "No tiene clientes los lunes").put("temperatura", "caliente");
        r = json(llamar("/calificacion", b, 200, true));
        assertThat(r.get("negocio").asText()).isEqualTo("Panadería");
        assertThat(r.get("dolor").asText()).isEqualTo("No tiene clientes los lunes");
        assertThat(r.get("temperatura").asText()).isEqualTo("CALIENTE");
        assertThat(jdbc.sql("select count(*) from crm.lead_calificacion").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select origen from crm.lead_calificacion").query(String.class).single()).isEqualTo("AGENTE");
        assertThat(json(llamar("/perfil", cuerpo(PERSONA), 200, false)).get("negocio").asText()).isEqualTo("Panadería");
        assertThat(json(llamar("/calificacion", cuerpo(PERSONA).put("dolor", "x".repeat(201)), 422, true)).get("codigo").asText())
                .isEqualTo("calificacion_invalida");
        llamar("/calificacion", cuerpo(PERSONA).put("nombre", "x".repeat(61)), 422, true);
        llamar("/calificacion", cuerpo(PERSONA).put("notas", "x".repeat(501)), 422, true);
        llamar("/calificacion", cuerpo(PERSONA).put("temperatura", "HELADO"), 422, true);
        llamar("/calificacion", cuerpo(PERSONA), 422, true);
    }

    @Test
    @DisplayName("calificacion con un dato delicado (salud, DNI, tarjeta) se rechaza con dato_delicado y no guarda nada")
    void delicados() throws Exception {
        for (String texto : new String[] {"Tiene diabetes y no puede viajar", "Su DNI es 45678912", "Paga con 4111 1111 1111 1111", "Es de religión evangélica"}) {
            assertThat(json(llamar("/calificacion", cuerpo(PERSONA).put("notas", texto), 422, true)).get("codigo").asText()).isEqualTo("dato_delicado");
        }
        assertThat(jdbc.sql("select count(*) from crm.lead_calificacion").query(Long.class).single()).isZero();
        llamar("/calificacion", cuerpo(PERSONA).put("notas", "Quiere mejorar sus ventas del mes"), 200, true);
    }

    @Test
    @DisplayName("etapa: sin cita 409 sin_cita; con cita AGENDADA del evento 204 e idempotente; CLIENTE y PERDIDO no se piden; un CLIENTE no se pisa")
    void etapa() throws Exception {
        Evento e = evento("etapa");
        ObjectNode pedido = cuerpo(PERSONA).put("evento", e.getId().toString()).put("etapa", "CITA");
        JsonNode sin = json(llamar("/etapa", pedido, 409, true));
        assertThat(sin.get("codigo").asText()).isEqualTo("sin_cita");
        assertThat(sin.get("motivo").asText()).isEqualTo("sin_cita");
        // Una cita de otro evento no sirve.
        cita(agenda(evento("otro-evento").getId()), "AGENDADA", Instant.now().plusSeconds(86400));
        llamar("/etapa", pedido, 409, true);
        cita(agenda(e.getId()), "AGENDADA", Instant.now().plusSeconds(172800));
        llamar("/etapa", pedido, 204, true);
        llamar("/etapa", pedido, 204, true);
        assertThat(jdbc.sql("select etapa from crm.oportunidad_etapa where telefono_normalizado = ? and evento_id = ?").params(TEL, e.getId())
                .query(String.class).single()).isEqualTo("CITA");
        assertThat(json(llamar("/etapa", cuerpo(PERSONA).put("evento", e.getId().toString()).put("etapa", "CLIENTE"), 409, true)).get("codigo").asText())
                .isEqualTo("etapa_no_permitida");
        llamar("/etapa", cuerpo(PERSONA).put("evento", e.getId().toString()).put("etapa", "PERDIDO"), 409, true);
        jdbc.sql("update crm.oportunidad_etapa set etapa = 'CLIENTE' where telefono_normalizado = ?").param(TEL).update();
        assertThat(json(llamar("/etapa", pedido, 409, true)).get("codigo").asText()).isEqualTo("etapa_no_permitida");
        // Un evento que no es de la marca no existe para el agente.
        Evento ajeno = evento("ajeno-etapa");
        jdbc.sql("update crm.evento set marca_id = ? where id = ?").params(OTRA_MARCA, ajeno.getId()).update();
        llamar("/etapa", cuerpo(PERSONA).put("evento", ajeno.getId().toString()).put("etapa", "CITA"), 404, true);
    }

    @Test
    @DisplayName("entrada: gratis sin monto; de pago con el monto y los cupos que quedan; yaOfrecida cuando la persona ya reservó")
    void entrada() throws Exception {
        Evento gratis = evento("gratis");
        campana(gratis, "g-1", "GRATIS", null, null);
        ObjectNode pedido = cuerpo(PERSONA).put("evento", gratis.getId().toString());
        JsonNode g = json(llamar("/entrada", pedido, 200, false));
        assertThat(g.get("gratis").asBoolean()).isTrue();
        assertThat(g.get("monto").isNull()).isTrue();
        assertThat(g.get("cupos").isNull()).isTrue();
        assertThat(g.get("yaOfrecida").asBoolean()).isFalse();

        Evento pago = evento("pago");
        UUID c = campana(pago, "p-1", "PAGO", 30.0, 10);
        pedido = cuerpo(PERSONA).put("evento", pago.getId().toString());
        JsonNode p = json(llamar("/entrada", pedido, 200, false));
        assertThat(p.get("gratis").asBoolean()).isFalse();
        assertThat(p.get("monto").asDouble()).isEqualTo(30.0);
        assertThat(p.get("cupos").asInt()).isEqualTo(10);
        UUID otro = asistente(pago, "+51999000333", "REGISTRADO");
        jdbc.sql("insert into crm.cupo (id, campana_id, asistente_id, estado, medio, creado_en, actualizado_en) values (?, ?, ?, 'OCUPADO', 'LINK', ?, ?)")
                .params(UUID.randomUUID(), c, otro, ahora, ahora).update();
        JsonNode menos = json(llamar("/entrada", pedido, 200, false));
        assertThat(menos.get("cupos").asInt()).isEqualTo(9);
        assertThat(menos.get("yaOfrecida").asBoolean()).isFalse();
        UUID mio = asistente(pago, TEL, "REGISTRADO");
        jdbc.sql("insert into crm.cupo (id, campana_id, asistente_id, estado, medio, creado_en, actualizado_en) values (?, ?, ?, 'RESERVADO', 'LINK', ?, ?)")
                .params(UUID.randomUUID(), c, mio, ahora, ahora).update();
        assertThat(json(llamar("/entrada", pedido, 200, false)).get("yaOfrecida").asBoolean()).isTrue();
        // Sin campaña activa o de otro evento: 404.
        llamar("/entrada", cuerpo(PERSONA).put("evento", evento("sin-campana").getId().toString()), 404, false);
        llamar("/entrada", cuerpo(PERSONA).put("evento", UUID.randomUUID().toString()), 404, false);
    }

    @Test
    @DisplayName("la credencial manda: otra cuenta es 403, sin el scope es 403, la marca que no es de la cuenta es 422, y siempre sobre el subject_ref")
    void seguridad() throws Exception {
        ObjectNode otraCuenta = cuerpo(PERSONA);
        UUID ajena = UUID.fromString("0199aabc-0000-7000-8000-0000000009ff");
        otraCuenta.put("account_id", ajena.toString());
        ((ObjectNode) otraCuenta.get("subject_ref")).put("account_id", ajena.toString());
        llamar("/perfil", otraCuenta, 403, false);
        var sinScope = post(BASE + RUTA + "/perfil").header("Authorization", "Bearer " + TOKEN_LECTURA).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(cuerpo(PERSONA)));
        assertThat(mvc.perform(sinScope).andReturn().getResponse().getStatus()).isEqualTo(403);
        llamar("/perfil", cuerpo(PERSONA).put("marca", OTRA_MARCA.toString()), 422, false);
        llamar("/perfil", cuerpo(PERSONA).put("marca", MARCA.toString()), 200, false);
        llamar("/perfil", cuerpo(PERSONA).put("telefono", "+51999999999"), 422, false);
        ObjectNode desigual = cuerpo(PERSONA);
        ((ObjectNode) desigual.get("subject_ref")).put("interlocutor", "51999000444");
        llamar("/calificacion", desigual.put("negocio", "Solo de la persona del subject_ref"), 200, true);
        assertThat(jdbc.sql("select telefono_normalizado from crm.lead_calificacion").query(String.class).single()).isEqualTo("+51999000444");
    }

    @Test
    @DisplayName("la ficha del contacto trae calificaciones por marca con lo que el agente guardó")
    void fichaConCalificaciones() throws Exception {
        asistente(evento("ficha"), TEL, "REGISTRADO");
        llamar("/calificacion", cuerpo(PERSONA).put("negocio", "Panadería").put("temperatura", "TIBIO"), 200, true);
        UUID clave = contactos.idDe(TEL);
        JsonNode ficha = json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/contactos/" + clave))
                .andReturn().getResponse().getContentAsString());
        assertThat(ficha.get("calificaciones")).hasSize(1);
        JsonNode c = ficha.get("calificaciones").get(0);
        assertThat(c.get("marcaId").asText()).isEqualTo(MARCA.toString());
        assertThat(c.get("marca").asText()).isEqualTo("Paraíso Renaser");
        assertThat(c.get("negocio").asText()).isEqualTo("Panadería");
        assertThat(c.get("temperatura").asText()).isEqualTo("TIBIO");
        assertThat(c.get("origen").asText()).isEqualTo("AGENTE");
    }

    @org.springframework.beans.factory.annotation.Autowired com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos contactos;
}
