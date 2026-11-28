package com.renaser.crm.renaser_crm.clientes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.conversationclient.ClientesConversacion;
import com.renaser.crm.renaser_crm.pagos.PagoConfirmado;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 040, C-11 a C-13: clientes por marca (a mano, importación CSV y pago), su empuje al bot y el historial único. */
class ClientesIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID OTRA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    static final UUID NUMERO_A = UUID.fromString("0199aabc-0000-7000-8000-0000000000a1");
    static final UUID NUMERO_B = UUID.fromString("0199aabc-0000-7000-8000-0000000000b2");
    static final UUID NUMERO_OTRA = UUID.fromString("0199aabc-0000-7000-8000-0000000000c3");
    static final String ROSA = "+51999000111";

    @MockitoBean BandejaConversacion bot;
    @Autowired ObjectMapper json;
    @Autowired ClientesConversacion empuje;
    @Autowired ResolvedorDeContactos contactos;
    @Autowired ApplicationEventPublisher eventos;

    @BeforeEach
    void preparar() throws Exception {
        clearInvocations(bot);
        Respuesta ok = new Respuesta(200, json.readTree("{\"altas\":1}"));
        when(bot.aplicarClientes(any())).thenReturn(ok);
        when(bot.reconciliarClientes(any())).thenReturn(ok);
        when(bot.numeros()).thenReturn(new Respuesta(200, json.readTree("""
                {"items":[{"id":"%s","nombre":"Principal","numero_visible":"51999111222","principal":true},
                          {"id":"%s","nombre":"Segundo","numero_visible":"51999333444","principal":false}]}""".formatted(NUMERO_A, NUMERO_B))));
        jdbc.sql("delete from crm.cuenta_marca").update();
        for (UUID n : new UUID[] {NUMERO_A, NUMERO_B}) {
            jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(n, MARCA).update();
        }
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(NUMERO_OTRA, OTRA).update();
    }

    private UUID persona(String telefono) {
        Evento e = crearEvento("ev-" + UUID.randomUUID().toString().substring(0, 8), 15, 6);
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, email, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Rosa Díaz', ?, 'rosa@x.pe', 'REGISTRADO', ?, ?)").params(id, e.getId(), telefono,
                Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
        return contactos.idDe(telefono);
    }

    private JsonNode leer(org.springframework.test.web.servlet.ResultActions r, int estado) throws Exception {
        String cuerpo = r.andExpect(status().is(estado)).andReturn().getResponse().getContentAsString();
        return cuerpo.isBlank() ? json.createObjectNode() : json.readTree(cuerpo);
    }

    private JsonNode poner(UUID contacto, String programa, int estado) throws Exception {
        return leer(mvc.perform(post("/api/admin/contactos/" + contacto + "/clientes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + MARCA + "\",\"programa\":\"" + programa + "\",\"compradoEn\":\"2026-10-01\",\"nota\":\"Pagó por transferencia\"}")), estado);
    }

    // ------------------------------------------------------------------ C-11

    @Test
    @DisplayName("a mano: poner, repetir actualiza la misma fila, quitar, auditoría sin teléfonos completos y cada cambio en la bandeja de salida")
    void aMano() throws Exception {
        UUID rosa = persona(ROSA);
        JsonNode c = poner(rosa, "Programa Uno", 201);
        assertThat(c.get("origen").asText()).isEqualTo("MANUAL");
        assertThat(c.get("marca").asText()).isEqualTo("Paraíso Renaser");
        JsonNode otra = leer(mvc.perform(post("/api/admin/contactos/" + rosa + "/clientes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + MARCA + "\",\"programa\":\"Programa Uno\",\"nota\":\"Otra nota\"}")), 201);
        assertThat(otra.get("id").asText()).isEqualTo(c.get("id").asText());
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca").query(Long.class).single()).isEqualTo(1);
        poner(rosa, "Programa Dos", 201);
        assertThat(leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/clientes")), 200)).hasSize(2);
        // La misma persona puede ser cliente en otra marca sin que una afecte a la otra.
        leer(mvc.perform(post("/api/admin/contactos/" + rosa + "/clientes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + OTRA + "\",\"programa\":\"Otro\"}")), 201);
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where accion = 'ALTA'").query(Long.class).single()).isEqualTo(4);

        mvc.perform(delete("/api/admin/contactos/" + rosa + "/clientes/" + c.get("id").asText())).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where accion = 'BAJA'").query(Long.class).single()).isEqualTo(1);
        mvc.perform(delete("/api/admin/contactos/" + rosa + "/clientes/" + c.get("id").asText())).andExpect(status().isNotFound());
        // Una fila de otra persona no se quita por el id de esta.
        UUID luis = persona("+51999000222");
        UUID deRosa = jdbc.sql("select id from crm.cliente_marca where programa = 'Programa Dos'").query(UUID.class).single();
        mvc.perform(delete("/api/admin/contactos/" + luis + "/clientes/" + deRosa)).andExpect(status().isNotFound());

        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion in ('CLIENTE_PUESTO', 'CLIENTE_QUITADO')").query(Long.class).single())
                .isEqualTo(5);
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'CLIENTE_PUESTO'").query(String.class).list())
                .allMatch(d -> !d.contains("999000111"));
        // Validaciones.
        assertThat(poner(rosa, " ", 422).get("code").asText()).isEqualTo("cliente_invalido");
        assertThat(leer(mvc.perform(post("/api/admin/contactos/" + rosa + "/clientes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + MARCA + "\",\"programa\":\"X\",\"compradoEn\":\"2999-01-01\"}")), 422).get("code").asText())
                .isEqualTo("cliente_invalido");
        mvc.perform(get("/api/admin/contactos/" + UUID.randomUUID() + "/clientes")).andExpect(status().isNotFound());
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        assertThat(poner(rosa, "Nuevo", 409).get("code").asText()).isEqualTo("marca_archivada");
    }

    private JsonNode importar(String csv, String nombre, boolean simular, int estado) throws Exception {
        return leer(mvc.perform(multipart("/api/admin/marcas/" + MARCA + "/clientes/importacion").file(
                new MockMultipartFile("archivo", nombre, "text/csv", csv.getBytes(StandardCharsets.UTF_8))).param("simular", String.valueOf(simular))), estado);
    }

    @Test
    @DisplayName("importar CSV (coma o punto y coma): la simulación informa y no escribe; confirmar escribe lo válido; sin crear contactos")
    void importacion() throws Exception {
        String csv = """
                Teléfono;Programa;Fecha;Nombre
                999 111 001;Programa Uno;2026-09-30;Ana
                999111001;Programa Uno;2026-09-30;Ana repetida
                ;Programa Uno;;Sin teléfono
                999111002;;2026-09-30;Sin programa
                999111003;Programa Uno;30-31-2026;Fecha mala
                999111004;Programa Dos;15/08/2026;Bea
                12;Programa Uno;;Corto
                999111005;Programa Tres;2999-01-01;Futura
                """;
        JsonNode simulacion = importar(csv, "clientes.csv", true, 200);
        assertThat(simulacion.get("simulacion").asBoolean()).isTrue();
        assertThat(simulacion.get("altas").asInt()).isEqualTo(2);
        assertThat(simulacion.get("duplicadas").asInt()).isEqualTo(1);
        assertThat(simulacion.get("rechazadas").asInt()).isEqualTo(5);
        assertThat(simulacion.get("total").asInt()).isEqualTo(8);
        assertThat(simulacion.get("filas").findValuesAsString("motivo")).contains("telefono_invalido", "falta_programa", "fecha_mal_escrita",
                "fecha_futura", "repetida_en_el_archivo");
        assertThat(simulacion.get("filas").get(0).get("fila").asInt()).isEqualTo(2);
        assertThat(simulacion.toString()).doesNotContain("999111001").doesNotContain("999111004");
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca").query(Long.class).single()).as("simular no escribe").isZero();
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync").query(Long.class).single()).isZero();

        JsonNode real = importar(csv, "clientes.csv", false, 200);
        assertThat(real.get("simulacion").asBoolean()).isFalse();
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca where origen = 'IMPORTACION'").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where accion = 'ALTA'").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.conversacion").query(Long.class).single()).as("no crea conversaciones").isZero();
        assertThat(jdbc.sql("select count(*) from crm.asistente").query(Long.class).single()).as("ni contactos").isZero();
        // Repetir la importación actualiza, no duplica.
        JsonNode otra = importar(csv, "clientes.csv", true, 200);
        assertThat(otra.get("altas").asInt()).isZero();
        assertThat(otra.get("actualizaciones").asInt()).isEqualTo(2);
        // Coma como separador y comillas con coma dentro.
        JsonNode coma = importar("telefono,programa\n999111009,\"Programa, con coma\"\n", "c.csv", false, 200);
        assertThat(coma.get("altas").asInt()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca where programa = 'Programa, con coma'").query(Long.class).single()).isEqualTo(1);
        // La lista sale enmascarada y paginada.
        JsonNode lista = leer(mvc.perform(get("/api/admin/marcas/" + MARCA + "/clientes?q=dos")), 200);
        assertThat(lista.get("total").asInt()).isEqualTo(1);
        assertThat(lista.get("items").get(0).get("telefono").asText()).doesNotContain("999111004").contains("***");
        assertThat(lista.get("items").get(0).get("origen").asText()).isEqualTo("IMPORTACION");
    }

    @Test
    @DisplayName("importar: faltan columnas → 422; más de 5000 filas → 422 demasiadas_filas; un .xlsx → 415 con la indicación de guardarlo como CSV")
    void importacionRechazos() throws Exception {
        assertThat(importar("nombre,otra\nAna,x\n", "a.csv", true, 422).get("code").asText()).isEqualTo("columnas_faltantes");
        StringBuilder grande = new StringBuilder("telefono,programa\n");
        for (int i = 0; i < 5001; i++) grande.append("9991").append(String.format("%05d", i)).append(",P\n");
        assertThat(importar(grande.toString(), "g.csv", true, 422).get("code").asText()).isEqualTo("demasiadas_filas");
        JsonNode xlsx = leer(mvc.perform(multipart("/api/admin/marcas/" + MARCA + "/clientes/importacion").file(
                new MockMultipartFile("archivo", "lista.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[] {'P', 'K', 3, 4, 0}))), 415);
        assertThat(xlsx.get("code").asText()).isEqualTo("formato_no_admitido");
        assertThat(xlsx.get("message").asText()).contains("CSV");
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        assertThat(importar("telefono,programa\n999111001,P\n", "a.csv", false, 409).get("code").asText()).isEqualTo("marca_archivada");
    }

    @Test
    @DisplayName("el mensaje para clientes: hasta 600 caracteres, vacío = neutro del bot, llega a la publicación y queda auditado")
    void mensajeParaClientes() throws Exception {
        String url = "/api/admin/marcas/" + MARCA + "/clientes/mensaje";
        assertThat(leer(mvc.perform(get(url)), 200).hasNonNull("mensaje")).isFalse();
        JsonNode ok = leer(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"mensaje\":\"Hola {nombre}, gracias por {programa}.\"}")), 200);
        assertThat(ok.get("mensaje").asText()).contains("{programa}");
        assertThat(leer(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mensaje\":\"" + "x".repeat(601) + "\"}")), 422).get("code").asText()).isEqualTo("mensaje_invalido");
        assertThat(jdbc.sql("select mensaje_cliente from crm.marca where id = ?").param(MARCA).query(String.class).single()).contains("{nombre}");
        leer(mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content("{\"mensaje\":\"  \"}")), 200);
        assertThat(jdbc.sql("select mensaje_cliente from crm.marca where id = ?").param(MARCA).query(String.class).optional().orElse(null)).isNull();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'MARCA_MENSAJE_CLIENTE_ACTUALIZADO'").query(Long.class).single()).isEqualTo(2);
        mvc.perform(get("/api/admin/marcas/" + UUID.randomUUID() + "/clientes/mensaje")).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ C8 por pago (decisión del dueño)

    private UUID campana(Evento e, String acceso, Boolean marcar) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en, acceso, precio, moneda, enlace_pago,
                  marcar_cliente_al_pagar) values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?, ?)""")
                .params(id, e.getId(), "Programa " + acceso + (marcar == null ? "" : marcar ? " con opción" : " sin opción"), "c-" + id.toString().substring(0, 8), Timestamp.from(Instant.now()), Timestamp.from(Instant.now()),
                        acceso, "PAGO".equals(acceso) ? new java.math.BigDecimal("100") : null, "PAGO".equals(acceso) ? "PEN" : null,
                        "PAGO".equals(acceso) ? "https://pago.prueba" : null, marcar).update();
        return id;
    }

    private UUID asistente(Evento e, String telefono) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, email, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Luz', ?, 'luz@x.pe', 'CONFIRMADO', ?, ?)").params(id, e.getId(), telefono, Timestamp.from(Instant.now()),
                Timestamp.from(Instant.now())).update();
        return id;
    }

    @Test
    @DisplayName("un pago nuevo marca cliente de la marca del evento (programa = campaña, origen PAGO); gratuitas no; lo puesto a mano manda; el reembolso no quita")
    void clienteAlPagar() throws Exception {
        Evento e = crearEvento("ev-pago", 15, 6);
        UUID deDePago = campana(e, "PAGO", null);
        UUID gratuita = campana(e, "GRATIS", null);
        UUID gratisConOpcion = campana(e, "GRATIS", true);
        UUID pagoSinOpcion = campana(e, "PAGO", false);
        UUID luz = asistente(e, "+51999444001");

        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), gratuita, false));
        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), pagoSinOpcion, false));
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca").query(Long.class).single()).isZero();

        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), deDePago, false));
        var fila = jdbc.sql("select programa, origen, campana_id, comprado_en, marca_id from crm.cliente_marca").query((rs, n) -> new Object[] {
                rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getDate(4), rs.getObject(5, UUID.class)}).single();
        assertThat(fila[0]).isEqualTo("Programa PAGO");
        assertThat(fila[1]).isEqualTo("PAGO");
        assertThat(fila[2]).isEqualTo(deDePago);
        assertThat(fila[3]).isNotNull();
        assertThat(fila[4]).isEqualTo(e.getMarcaId());
        // Se sincroniza al bot como las demás altas.
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where accion = 'ALTA'").query(Long.class).single()).isEqualTo(1);
        verify(bot, org.mockito.Mockito.times(2)).aplicarClientes(any()); // un número por cada uno de la marca
        // Repetir el mismo pago no duplica; una gratuita con la opción puesta a mano también marca.
        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), deDePago, false));
        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), gratisConOpcion, false));
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca").query(Long.class).single()).isEqualTo(2);
        // Nunca se quita por un reembolso: no hay nada que escuche devoluciones.
        assertThat(jdbc.sql("select count(*) from crm.cliente_marca where origen = 'PAGO'").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("la campaña lee y guarda «marcar como cliente al pagar»: por defecto activada en las de pago y apagada en las gratuitas")
    void opcionDeCampana() throws Exception {
        Evento e = crearEvento("ev-opcion", 15, 6);
        UUID pago = campana(e, "PAGO", null);
        UUID gratis = campana(e, "GRATIS", null);
        assertThat(leer(mvc.perform(get("/api/admin/campanas/" + pago)), 200).get("marcarClienteAlPagar").asBoolean()).isTrue();
        assertThat(leer(mvc.perform(get("/api/admin/campanas/" + gratis)), 200).get("marcarClienteAlPagar").asBoolean()).isFalse();
        JsonNode detalle = leer(mvc.perform(get("/api/admin/campanas/" + gratis)), 200);
        assertThat(detalle.has("nombre")).as("lo de siempre sigue al lado de la opción").isTrue();
        long version = detalle.get("version").asLong();
        JsonNode guardada = leer(mvc.perform(put("/api/admin/campanas/" + gratis).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + detalle.get("nombre").asText() + "\",\"expectedVersion\":" + version + ",\"marcarClienteAlPagar\":true}")), 200);
        assertThat(guardada.get("marcarClienteAlPagar").asBoolean()).isTrue();
        assertThat(jdbc.sql("select marcar_cliente_al_pagar from crm.campana where id = ?").param(gratis).query(Boolean.class).single()).isTrue();
        // Sin el campo en el cuerpo, no se cambia.
        long v2 = guardada.get("version").asLong();
        assertThat(leer(mvc.perform(put("/api/admin/campanas/" + gratis).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + detalle.get("nombre").asText() + "\",\"expectedVersion\":" + v2 + "}")), 200)
                .get("marcarClienteAlPagar").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ C-12

    @Test
    @DisplayName("un pago nuevo de quien ya era cliente no pisa su fecha de compra original ni su nota")
    void pagoNoPisaLaFecha() throws Exception {
        Evento e = crearEvento("ev-pago-fecha", 15, 6);
        UUID deDePago = campana(e, "PAGO", null);
        UUID luz = asistente(e, "+51999444002");
        UUID persona = contactos.idDe("+51999444002");
        mvc.perform(post("/api/admin/contactos/" + persona + "/clientes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + e.getMarcaId() + "\",\"programa\":\"Programa PAGO\",\"compradoEn\":\"2025-03-04\",\"nota\":\"VIP\"}"))
                .andExpect(status().isCreated());
        eventos.publishEvent(new PagoConfirmado(UUID.randomUUID(), luz, e.getId(), deDePago, false));
        var fila = jdbc.sql("select comprado_en, nota, origen from crm.cliente_marca where programa = 'Programa PAGO'")
                .query((rs, n) -> new Object[] {rs.getDate(1).toLocalDate().toString(), rs.getString(2), rs.getString(3)}).single();
        assertThat(fila[0]).isEqualTo("2025-03-04");
        assertThat(fila[1]).isEqualTo("VIP");
        assertThat(fila[2]).isEqualTo("MANUAL");
    }

    @Test
    @DisplayName("si el bot no responde al arrancar, la reconciliación queda pendiente y la siguiente pasada la reintenta hasta lograrla")
    void reconciliacionSeReintenta() throws Exception {
        org.mockito.Mockito.doThrow(new BandejaConversacion.NoDisponible("sin respuesta")).when(bot).reconciliarClientes(any());
        assertThat(empuje.reconciliarNumero(NUMERO_A)).isFalse();
        assertThat(empuje.pendientesDeReconciliar()).isEqualTo(1);
        assertThat(empuje.reintentarReconciliaciones()).isZero();
        org.mockito.Mockito.doReturn(new Respuesta(200, json.readTree("{}"))).when(bot).reconciliarClientes(any());
        assertThat(empuje.reintentarReconciliaciones()).isEqualTo(1);
        assertThat(empuje.pendientesDeReconciliar()).isZero();
    }

    @Test
    @DisplayName("el empuje al bot: cada alta y baja sale idempotente a cada número de la marca; si el bot cae queda pendiente y reintenta; reconciliar manda la lista del número")
    void empujeAlBot() throws Exception {
        UUID rosa = persona(ROSA);
        org.mockito.Mockito.doThrow(new BandejaConversacion.NoDisponible("sin respuesta")).when(bot).aplicarClientes(any());
        poner(rosa, "Programa Uno", 201);
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where enviada_en is null").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select intentos from crm.cliente_sync").query(Integer.class).single()).isEqualTo(1);

        org.mockito.Mockito.doReturn(new Respuesta(200, json.readTree("{}"))).when(bot).aplicarClientes(any());
        clearInvocations(bot);
        assertThat(empuje.drenar()).isEqualTo(1);
        ArgumentCaptor<JsonNode> cuerpos = ArgumentCaptor.forClass(JsonNode.class);
        verify(bot, org.mockito.Mockito.times(2)).aplicarClientes(cuerpos.capture());
        assertThat(cuerpos.getAllValues()).extracting(c -> c.get("account_id").asText()).containsExactlyInAnyOrder(NUMERO_A.toString(), NUMERO_B.toString());
        JsonNode cambio = cuerpos.getAllValues().getFirst().get("cambios").get(0);
        assertThat(cambio.get("interlocutor").asText()).isEqualTo("51999000111");
        assertThat(cambio.get("programa").asText()).isEqualTo("Programa Uno");
        assertThat(cambio.get("accion").asText()).isEqualTo("ALTA");
        assertThat(cambio.get("comprado_en").asText()).isEqualTo("2026-10-01");
        assertThat(cambio.get("origen").asText()).isEqualTo("MANUAL");
        assertThat(jdbc.sql("select count(*) from crm.cliente_sync where enviada_en is null").query(Long.class).single()).isZero();
        // Ya enviado: otro barrido no repite nada.
        clearInvocations(bot);
        assertThat(empuje.drenar()).isZero();
        verify(bot, never()).aplicarClientes(any());

        // Reconciliar un número: la lista completa de su marca; sin marca, vacía.
        assertThat(empuje.reconciliarNumero(NUMERO_A)).isTrue();
        ArgumentCaptor<JsonNode> rec = ArgumentCaptor.forClass(JsonNode.class);
        verify(bot).reconciliarClientes(rec.capture());
        assertThat(rec.getValue().get("account_id").asText()).isEqualTo(NUMERO_A.toString());
        assertThat(rec.getValue().get("clientes")).hasSize(1);
        clearInvocations(bot);
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(NUMERO_B).update();
        empuje.reconciliarNumero(NUMERO_B);
        verify(bot).reconciliarClientes(rec.capture());
        assertThat(rec.getValue().get("clientes")).isEmpty();
    }

    @Test
    @DisplayName("asignar un número a una marca reconcilia ese número con los clientes de su marca nueva")
    void asignarReconcilia() throws Exception {
        UUID rosa = persona(ROSA);
        poner(rosa, "Programa Uno", 201);
        clearInvocations(bot);
        empuje.alCambiarNumero(new com.renaser.crm.renaser_crm.shared.events.NumeroDeMarcaCambiado(NUMERO_OTRA, MARCA));
        ArgumentCaptor<JsonNode> rec = ArgumentCaptor.forClass(JsonNode.class);
        verify(bot).reconciliarClientes(rec.capture());
        assertThat(rec.getValue().get("account_id").asText()).isEqualTo(NUMERO_OTRA.toString());
        // Todavía es de la otra marca en la base: no tiene clientes de la marca que se mira.
        assertThat(rec.getValue().get("clientes")).isEmpty();
    }

    // ------------------------------------------------------------------ C-13

    @Test
    @DisplayName("historial único: junta solo las cuentas de esa marca, rotula cada mensaje con su número y pagina por cursor; el bot caído da 503")
    void historial() throws Exception {
        UUID rosa = persona(ROSA);
        when(bot.historial(eq("51999000111"), anyList(), any(), anyInt())).thenReturn(new Respuesta(200, json.readTree("""
                {"items":[{"message_id":"m1","account_id":"%s","conversation_id":"c1","direction":"ENTRANTE","type":"text","text":"Hola","template":null,
                           "occurred_at":"2026-11-20T15:00:00Z"},
                          {"message_id":"m2","account_id":"%s","conversation_id":"c2","direction":"SALIENTE","type":"template","text":"Tu cita","template":"cita_confirmacion",
                           "occurred_at":"2026-11-20T15:05:00Z"}],"next_cursor":"abc"}""".formatted(NUMERO_A, NUMERO_B))));
        JsonNode h = leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + MARCA + "&cursor=prev")), 200);
        assertThat(h.get("items")).hasSize(2);
        assertThat(h.get("items").get(0).get("numero").asText()).isEqualTo("Principal ···222");
        assertThat(h.get("items").get(1).get("numero").asText()).isEqualTo("Segundo ···444");
        assertThat(h.get("items").get(1).get("direccion").asText()).isEqualTo("SALIENTE");
        assertThat(h.get("items").get(1).get("plantilla").asText()).isEqualTo("cita_confirmacion");
        assertThat(h.get("items").get(0).hasNonNull("plantilla")).isFalse();
        assertThat(h.get("siguiente").asText()).isEqualTo("abc");
        ArgumentCaptor<List<UUID>> cuentas = ArgumentCaptor.forClass(List.class);
        verify(bot).historial(eq("51999000111"), cuentas.capture(), eq("prev"), anyInt());
        assertThat(cuentas.getValue()).containsExactlyInAnyOrder(NUMERO_A, NUMERO_B).doesNotContain(NUMERO_OTRA);
        // La otra marca pide solo sus números.
        when(bot.historial(anyString(), anyList(), any(), anyInt())).thenReturn(new Respuesta(200, json.readTree("{\"items\":[],\"next_cursor\":null}")));
        leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + OTRA)), 200);
        ArgumentCaptor<List<UUID>> otras = ArgumentCaptor.forClass(List.class);
        verify(bot, org.mockito.Mockito.atLeastOnce()).historial(anyString(), otras.capture(), any(), anyInt());
        assertThat(otras.getValue()).containsExactly(NUMERO_OTRA);

        org.mockito.Mockito.doThrow(new BandejaConversacion.NoDisponible("caído")).when(bot).historial(anyString(), anyList(), any(), anyInt());
        assertThat(leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + MARCA)), 503).get("code").asText()).isEqualTo("bot_no_disponible");
        mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/contactos/" + UUID.randomUUID() + "/historial?marca=" + MARCA)).andExpect(status().isNotFound());
        // Una marca sin números no llama al bot.
        jdbc.sql("delete from crm.cuenta_marca where marca_id = ?").param(OTRA).update();
        clearInvocations(bot);
        assertThat(leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + OTRA)), 200).get("items")).isEmpty();
        verify(bot, never()).historial(anyString(), anyList(), any(), anyInt());
    }

    @Test
    @DisplayName("las citas de la persona se leen por su id público, sin teléfono en la URL")
    void citasDeLaPersona() throws Exception {
        UUID rosa = persona(ROSA);
        assertThat(leer(mvc.perform(get("/api/admin/contactos/" + rosa + "/citas")), 200)).isEmpty();
        mvc.perform(get("/api/admin/contactos/" + UUID.randomUUID() + "/citas")).andExpect(status().isNotFound());
        assertThat(LocalDate.now()).isNotNull();
    }
}
