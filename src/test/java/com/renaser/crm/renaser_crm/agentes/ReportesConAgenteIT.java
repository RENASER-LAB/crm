package com.renaser.crm.renaser_crm.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeProyecto;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ProcesarTareas;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reportes con IA, de punta a punta en H2 (spec 028, AC-01 a AC-08): un evento de pago y uno gratuito, con el analista como un
 * doble que cumple el contrato. El trabajo en segundo plano no corre solo en las pruebas: se llama a {@link ProcesarTareas}.
 */
class ReportesConAgenteIT extends PruebaDeIntegracion {

    private static final String RUTA = "/api/admin/agentes/reportes";
    private static final String TELEFONO = "+51900000777";

    @MockitoBean
    AnalistaDeProyecto analista;

    @Autowired
    ProcesarTareas procesar;
    @Autowired
    ObjectMapper json;

    private LocalDate semana;
    private Evento pago;
    private Evento gratis;

    @BeforeEach
    void sembrar() {
        semana = LocalDate.now(zona).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        pago = crearEvento("evento-de-pago", 15, 4);
        gratis = crearEvento("evento-gratis", 15, 4);
        UUID campanaPago = campana(pago, "PAGO");
        campana(gratis, "GRATIS");

        UUID a1 = asistente(pago, TELEFONO, "CONFIRMADO");
        UUID a2 = asistente(pago, "+51900000778", "REGISTRADO");
        asistente(gratis, "+51900000779", "REGISTRADO");
        UUID cuenta = cuentaDeCobro();
        orden(a1, campanaPago, pago, cuenta, "PAGADA", "150.00");
        orden(a2, campanaPago, pago, cuenta, "PENDIENTE", "150.00");

        // Por defecto el analista cumple el contrato: un reporte con las cifras que recibe.
        FakeAnalistaDeProyecto fake = new FakeAnalistaDeProyecto();
        when(analista.analizar(any())).thenAnswer(i -> fake.analizar(i.getArgument(0)));
    }

    // ---------------------------------------------------------------- AC-01

    @Test
    @DisplayName("AC-01: pedir dos veces el mismo evento y semana deja una sola tarea")
    void unaSolaTarea() throws Exception {
        JsonNode primera = pedir(pago, semana, 202);
        JsonNode segunda = pedir(pago, semana, 202);

        assertThat(segunda.get("id").asText()).isEqualTo(primera.get("id").asText());
        assertThat(primera.get("estado").asText()).isEqualTo("PENDIENTE");
        assertThat(jdbc.sql("select count(*) from crm.agente_tarea").query(Long.class).single()).isEqualTo(1L);
        // Otra semana o otro evento sí son otra tarea.
        assertThat(pedir(pago, semana.minusWeeks(1), 202).get("id").asText()).isNotEqualTo(primera.get("id").asText());
        assertThat(pedir(gratis, semana, 202).get("id").asText()).isNotEqualTo(primera.get("id").asText());
    }

    @Test
    @DisplayName("una semana que no empieza lunes es un 400 y un evento que no existe, un 404")
    void entradasInvalidas() throws Exception {
        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventoId\":\"" + pago.getId() + "\",\"semana\":\"" + semana.plusDays(1) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventoId\":\"" + UUID.randomUUID() + "\",\"semana\":\"" + semana + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(RUTA + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- AC-02 y AC-05

    @Test
    @DisplayName("AC-02 y AC-05: evento de pago, las cifras son las de la pantalla de KPIs y el reporte habla de ingresos")
    void eventoDePago() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        assertThat(procesar.procesarSiguiente()).isTrue();

        JsonNode r = leer(id);
        assertThat(r.get("estado").asText()).isEqualTo("LISTA");
        assertThat(r.get("propuesta").get("texto").asText()).containsIgnoringCase("ingresos").contains("Evento evento-de-pago");
        assertThat(r.get("propuesta").get("validacion").get("resultado").asText()).isEqualTo("AUTOMATICO");
        assertThat(r.get("propuesta").get("validacion").get("regla").asText()).isEqualTo("OK");
        assertThat(r.get("propuesta").get("decision").get("quien").asText()).isEqualTo("SISTEMA");

        ArgumentCaptor<AnalistaDeProyecto.Peticion> captura = ArgumentCaptor.forClass(AnalistaDeProyecto.Peticion.class);
        verify(analista).analizar(captura.capture());
        AnalistaDeProyecto.Peticion p = captura.getValue();
        assertThat(p.acceso()).isEqualTo("PAGO");
        assertThat(p.desde()).isEqualTo(semana);
        assertThat(p.hasta()).isEqualTo(semana.plusDays(6));
        assertThat(p.cifras().get("ingresosPen")).isEqualByComparingTo("150");
        assertThat(p.cifras().get("pagosPagados")).isEqualByComparingTo("1");
        assertThat(p.cifras().get("pagosPendientes")).isEqualByComparingTo("1");

        // AC-02: el embudo es exactamente el de /api/admin/kpis del mismo período.
        JsonNode kpis = json.readTree(mvc.perform(get("/api/admin/kpis").param("eventoId", pago.getId().toString())
                .param("desde", semana.toString()).param("hasta", semana.plusDays(6).toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode embudo = kpis.get("embudo");
        assertThat(p.cifras().get("interesados")).isEqualByComparingTo(BigDecimal.valueOf(embudo.get("interesados").asLong()));
        assertThat(p.cifras().get("inscritos")).isEqualByComparingTo(BigDecimal.valueOf(embudo.get("inscritos").asLong()));
        assertThat(p.cifras().get("confirmados")).isEqualByComparingTo(BigDecimal.valueOf(embudo.get("confirmados").asLong()));
        assertThat(p.cifras().get("asistieron")).isEqualByComparingTo(BigDecimal.valueOf(embudo.get("asistieron").asLong()));
        assertThat(p.cifras().get("inscritos")).isEqualByComparingTo("2");

        // Las cifras quedaron guardadas con su huella (SHA-256) antes de llamar a la IA.
        String huella = jdbc.sql("select huella from crm.agente_contexto where tarea_id = ?").param(id)
                .query(String.class).single();
        assertThat(huella).hasSize(64);
    }

    @Test
    @DisplayName("AC-05: evento gratuito, el reporte no trae cifras de dinero ni habla de ingresos")
    void eventoGratuito() throws Exception {
        UUID id = UUID.fromString(pedir(gratis, semana, 202).get("id").asText());
        procesar.procesarSiguiente();

        JsonNode r = leer(id);
        assertThat(r.get("estado").asText()).isEqualTo("LISTA");
        assertThat(r.get("propuesta").get("texto").asText()).doesNotContainIgnoringCase("ingreso");
        assertThat(r.get("propuesta").get("validacion").get("resultado").asText()).isEqualTo("AUTOMATICO");

        ArgumentCaptor<AnalistaDeProyecto.Peticion> captura = ArgumentCaptor.forClass(AnalistaDeProyecto.Peticion.class);
        verify(analista).analizar(captura.capture());
        assertThat(captura.getValue().acceso()).isEqualTo("GRATIS");
        assertThat(captura.getValue().cifras()).doesNotContainKeys("ingresosPen", "pagosPagados", "pagosPendientes");
    }

    @Test
    @DisplayName("AC-05: si la IA habla de ingresos en un evento gratuito, el Validador lo bloquea")
    void ingresosEnGratuito() throws Exception {
        responde("Evento evento-gratis, semana: hubo 1 inscritos e ingresos de buen nivel.");
        UUID id = UUID.fromString(pedir(gratis, semana, 202).get("id").asText());
        procesar.procesarSiguiente();

        JsonNode v = leer(id).get("propuesta").get("validacion");
        assertThat(v.get("resultado").asText()).isEqualTo("BLOQUEADO");
        assertThat(v.get("regla").asText()).isEqualTo("INGRESOS_EN_GRATUITO");
    }

    // ---------------------------------------------------------------- AC-03

    @Test
    @DisplayName("AC-03: una cifra inventada queda BLOQUEADO con CIFRA_NO_CALCULADA, y solo se puede descartar")
    void cifraInventada() throws Exception {
        responde("Evento evento-de-pago, semana: hubo 7777 inscritos e ingresos de S/ 150.");
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();

        JsonNode r = leer(id);
        assertThat(r.get("estado").asText()).isEqualTo("LISTA");
        JsonNode v = r.get("propuesta").get("validacion");
        assertThat(v.get("resultado").asText()).isEqualTo("BLOQUEADO");
        assertThat(v.get("regla").asText()).isEqualTo("CIFRA_NO_CALCULADA");
        assertThat(v.get("reglaTexto").asText()).contains("cifra");
        assertThat(r.get("propuesta").has("decision")).isFalse();

        mvc.perform(post(RUTA + "/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"accion\":\"APROBADA\"}")).andExpect(status().isConflict());
        mvc.perform(post(RUTA + "/" + id + "/decision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"accion\":\"DESCARTADA\"}")).andExpect(status().isOk());
        assertThat(leer(id).get("propuesta").get("decision").get("accion").asText()).isEqualTo("DESCARTADA");
    }

    // ---------------------------------------------------------------- AC-04

    @Test
    @DisplayName("AC-04: sin clave de IA la tarea queda FALLIDA con motivo legible y se puede reintentar")
    void agenteNoDisponible() throws Exception {
        devuelve(AnalistaDeProyecto.Resultado.noDisponible("sin_clave"));
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();

        JsonNode r = leer(id);
        assertThat(r.get("estado").asText()).isEqualTo("FALLIDA");
        assertThat(r.get("motivo").asText()).contains("clave");
        assertThat(r.has("propuesta")).isFalse();

        // «Reintentar»: pedirlo de nuevo la deja en la cola, y con el agente de vuelta sale el reporte.
        comoFake();
        JsonNode reintento = pedir(pago, semana, 202);
        assertThat(reintento.get("id").asText()).isEqualTo(id.toString());
        assertThat(reintento.get("estado").asText()).isEqualTo("PENDIENTE");
        procesar.procesarSiguiente();
        assertThat(leer(id).get("estado").asText()).isEqualTo("LISTA");
        assertThat(leer(id).get("intentos").asInt()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- AC-06

    @Test
    @DisplayName("AC-06: pasado el tope mensual, la tarea nueva queda PAUSADA_POR_TOPE y no llama a la IA")
    void topeMensual() throws Exception {
        gastoDelMes("25.00");
        JsonNode r = pedir(pago, semana, 202);
        assertThat(r.get("estado").asText()).isEqualTo("PAUSADA_POR_TOPE");
        assertThat(r.get("motivo").asText()).contains("tope");

        assertThat(procesar.procesarSiguiente()).isFalse();
        verify(analista, times(0)).analizar(any());
    }

    @Test
    @DisplayName("AC-06: si el gasto pasa el tope mientras la tarea espera en la cola, el trabajo la pausa")
    void topeAlProcesar() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        gastoDelMes("25.00");
        procesar.procesarSiguiente();

        assertThat(leer(id).get("estado").asText()).isEqualTo("PAUSADA_POR_TOPE");
        verify(analista, times(0)).analizar(any());
    }

    @Test
    @DisplayName("con clave de API sin costo informado se estima con los tokens y cuenta para el tope; con suscripción es 0")
    void costoEstimado() throws Exception {
        devuelve(new AnalistaDeProyecto.Resultado(true,
                "Evento evento-de-pago, semana: hubo 2 inscritos e ingresos de S/ 150.", List.of(), "CLAVE_API",
                "deepseek-flash", null, 1_000_000, 500_000, null, null));
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        // 1 Mtok x 0.30 + 0.5 Mtok x 1.20 = 0.90
        assertThat(leer(id).get("propuesta").get("costoUsd").decimalValue()).isEqualByComparingTo("0.90");

        devuelve(new AnalistaDeProyecto.Resultado(true,
                "Evento evento-gratis, semana: hubo 1 inscritos.", List.of(), "SUSCRIPCION", "gpt-6.1-sol", "xhigh",
                900, 100, null, null));
        UUID otro = UUID.fromString(pedir(gratis, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        JsonNode p = leer(otro).get("propuesta");
        assertThat(p.get("costoUsd").decimalValue()).isEqualByComparingTo("0");
        assertThat(p.get("tokensEntrada").asInt()).isEqualTo(900);
    }

    @Test
    @DisplayName("un proveedor o un motivo nuevo del contrato no rompe: se guarda como texto")
    void valoresNuevosDelContrato() throws Exception {
        devuelve(new AnalistaDeProyecto.Resultado(true,
                "Evento evento-gratis, semana: hubo 1 inscritos.", List.of(), "FALSO", "falso", null, 0, 0,
                BigDecimal.ZERO, "modelo_no_disponible"));
        UUID id = UUID.fromString(pedir(gratis, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        assertThat(leer(id).get("propuesta").get("proveedor").asText()).isEqualTo("FALSO");

        devuelve(AnalistaDeProyecto.Resultado.noDisponible("modelo_no_disponible"));
        UUID otro = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        assertThat(leer(otro).get("estado").asText()).isEqualTo("FALLIDA");
        assertThat(leer(otro).get("motivo").asText()).contains("modelo");
    }

    // ---------------------------------------------------------------- huella y regenerar

    @Test
    @DisplayName("con la misma huella no se llama de nuevo a la IA; «Regenerar» sí, y crea otra propuesta en la misma tarea")
    void mismaHuella() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        verify(analista, times(1)).analizar(any());

        // La tarea vuelve a la cola (por ejemplo, la programación semanal): las cifras son las mismas.
        jdbc.sql("update crm.agente_tarea set estado = 'PENDIENTE' where id = ?").param(id).update();
        procesar.procesarSiguiente();
        verify(analista, times(1)).analizar(any());
        assertThat(leer(id).get("estado").asText()).isEqualTo("LISTA");
        assertThat(count("agente_propuesta")).isEqualTo(1L);

        mvc.perform(post(RUTA + "/" + id + "/regenerar")).andExpect(status().isAccepted());
        procesar.procesarSiguiente();
        verify(analista, times(2)).analizar(any());
        assertThat(count("agente_propuesta")).isEqualTo(2L);
        assertThat(count("agente_tarea")).isEqualTo(1L);
        assertThat(leer(id).get("estado").asText()).isEqualTo("LISTA");
    }

    @Test
    @DisplayName("no se puede regenerar una tarea que sigue en la cola")
    void regenerarEnCola() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        mvc.perform(post(RUTA + "/" + id + "/regenerar")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("la cola es de una tarea a la vez")
    void unaALaVez() throws Exception {
        UUID uno = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        UUID otro = UUID.fromString(pedir(gratis, semana, 202).get("id").asText());

        assertThat(procesar.procesarSiguiente()).isTrue();
        List<String> estados = List.of(leer(uno).get("estado").asText(), leer(otro).get("estado").asText());
        assertThat(estados).containsExactlyInAnyOrder("LISTA", "PENDIENTE");
        verify(analista, times(1)).analizar(any());

        assertThat(procesar.procesarSiguiente()).isTrue();
        assertThat(procesar.procesarSiguiente()).isFalse();
    }

    @Test
    @DisplayName("una tarea EN_CURSO que lleva demasiado quieta se da por interrumpida y queda FALLIDA")
    void tareaInterrumpida() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        jdbc.sql("update crm.agente_tarea set estado = 'EN_CURSO', actualizada_en = ? where id = ?")
                .param(Timestamp.from(reloj.instant().minusSeconds(3 * 3600))).param(id).update();
        procesar.procesarSiguiente();

        JsonNode r = leer(id);
        assertThat(r.get("estado").asText()).isEqualTo("FALLIDA");
        assertThat(r.get("motivo").asText()).contains("interrumpi");
    }

    @Test
    @DisplayName("el listado del evento trae sus semanas, de la más reciente a la más antigua")
    void listado() throws Exception {
        pedir(pago, semana.minusWeeks(1), 202);
        pedir(pago, semana, 202);
        pedir(gratis, semana, 202);

        JsonNode lista = json.readTree(mvc.perform(get(RUTA).param("eventoId", pago.getId().toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(lista).hasSize(2);
        assertThat(lista.get(0).get("desde").asText()).isEqualTo(semana.toString());
        assertThat(lista.get(1).get("desde").asText()).isEqualTo(semana.minusWeeks(1).toString());
        assertThat(lista.get(0).get("alcanceNombre").asText()).isEqualTo("Evento evento-de-pago");
    }

    // ---------------------------------------------------------------- AC-07 y AC-08

    @Test
    @DisplayName("AC-07: la respuesta trae estado, texto, regla del Validador, proveedor, modelo y costo")
    void loQueVeLaConsola() throws Exception {
        devuelve(new AnalistaDeProyecto.Resultado(true,
                "Evento evento-de-pago, semana: hubo 2 inscritos e ingresos de S/ 150.", List.of("inscritos"),
                "CLAVE_API", "deepseek-flash", "xhigh", 1200, 300, new BigDecimal("0.0123"), "limite_plan"));
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();

        JsonNode p = leer(id).get("propuesta");
        assertThat(p.get("proveedor").asText()).isEqualTo("CLAVE_API");
        assertThat(p.get("modelo").asText()).isEqualTo("deepseek-flash");
        assertThat(p.get("esfuerzo").asText()).isEqualTo("xhigh");
        assertThat(p.get("tokensEntrada").asInt()).isEqualTo(1200);
        assertThat(p.get("costoUsd").decimalValue()).isEqualByComparingTo("0.0123");
        assertThat(p.get("validacion").get("regla").asText()).isEqualTo("OK");
        assertThat(p.get("validacion").get("reglaTexto").asText()).isNotBlank();
    }

    @Test
    @DisplayName("AC-08: cada paso queda en la auditoría, sin teléfonos ni el texto del reporte")
    void auditoriaSinDatosPersonales() throws Exception {
        UUID id = UUID.fromString(pedir(pago, semana, 202).get("id").asText());
        procesar.procesarSiguiente();
        String texto = leer(id).get("propuesta").get("texto").asText();

        List<String> acciones = jdbc.sql("select accion from crm.auditoria where entidad = 'agente_tarea' and entidad_id = ?")
                .param(id).query(String.class).list();
        assertThat(acciones).contains(Acciones.AGENTE_TAREA_CREADA, Acciones.AGENTE_PROPUESTA,
                Acciones.AGENTE_VALIDACION, Acciones.AGENTE_DECISION);

        List<String> filas = jdbc.sql("select coalesce(actor, '') || ' ' || coalesce(motivo, '') || ' ' || coalesce(detalle, '')"
                + " from crm.auditoria where entidad = 'agente_tarea'").query(String.class).list();
        assertThat(filas).isNotEmpty();
        for (String fila : filas) {
            assertThat(fila).doesNotContain("9000007").doesNotContain("+51").doesNotContain(texto);
        }
    }

    // ---------------------------------------------------------------- ayudas

    private void devuelve(AnalistaDeProyecto.Resultado r) {
        doReturn(r).when(analista).analizar(any());
    }

    private void comoFake() {
        FakeAnalistaDeProyecto fake = new FakeAnalistaDeProyecto();
        doAnswer(i -> fake.analizar(i.getArgument(0))).when(analista).analizar(any());
    }

    private void responde(String texto) {
        devuelve(new AnalistaDeProyecto.Resultado(true, texto, List.of(), "SUSCRIPCION",
                "gpt-6.1-sol", "xhigh", 100, 50, BigDecimal.ZERO, null));
    }

    private JsonNode pedir(Evento evento, LocalDate lunes, int estadoEsperado) throws Exception {
        ResultActions r = mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventoId\":\"" + evento.getId() + "\",\"semana\":\"" + lunes + "\"}"));
        r.andExpect(status().is(estadoEsperado));
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private JsonNode leer(UUID id) throws Exception {
        return json.readTree(mvc.perform(get(RUTA + "/" + id)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private long count(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    private UUID campana(Evento evento, String acceso) {
        UUID id = UUID.randomUUID();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, ?, ?, 'ACTIVA', 'test', ?, ?)")
                .params(id, evento.getId(), "Campaña " + acceso, "c-" + id.toString().substring(0, 8), t, t).update();
        if ("PAGO".equals(acceso)) {
            jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 150, moneda = 'PEN',"
                    + " enlace_pago = 'https://pago.ficticio.pe/x' where id = ?").param(id).update();
        }
        return id;
    }

    private UUID asistente(Evento evento, String telefono, String estado) {
        UUID id = UUID.randomUUID();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)"
                + " values (?, ?, ?, ?, ?, ?, ?)").params(id, evento.getId(), "Persona " + telefono, telefono, estado, t, t)
                .update();
        return id;
    }

    private UUID cuentaDeCobro() {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.cuenta_cobro (id, proveedor, alias, referencia_credenciales, vigente_desde, unica_activa)"
                + " values (?, 'SIMULADOR', 'Cuenta de prueba', 'SECRETO', ?, 1)")
                .params(id, Timestamp.from(reloj.instant())).update();
        return id;
    }

    private void orden(UUID asistente, UUID campana, Evento evento, UUID cuenta, String estado, String monto) {
        Instant ahora = reloj.instant();
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.orden_pago (id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor,"
                + " monto, moneda, estado, clave_idempotencia, creada_en, vence_en, pagada_en, pendiente_clave,"
                + " actualizada_en) values (?, ?, ?, ?, ?, ?, 'SIMULADOR', ?, 'PEN', ?, ?, ?, ?, ?, ?, ?)")
                .params(id, "ORD-" + id.toString().substring(0, 8), asistente, campana, evento.getId(), cuenta,
                        new BigDecimal(monto), estado, "clave-" + id, Timestamp.from(ahora),
                        Timestamp.from(ahora.plusSeconds(3600)),
                        "PAGADA".equals(estado) ? Timestamp.from(ahora) : null,
                        "PENDIENTE".equals(estado) ? asistente + ":" + campana : null, Timestamp.from(ahora))
                .update();
    }

    /** Una propuesta ya guardada en el mes, con ese costo: lo que gasta el mes. */
    private void gastoDelMes(String costo) {
        Instant ahora = reloj.instant();
        UUID tarea = UUID.randomUUID();
        UUID contexto = UUID.randomUUID();
        Timestamp t = Timestamp.from(ahora);
        jdbc.sql("insert into crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, intentos, regenerar,"
                + " creada_en, actualizada_en) values (?, 'PROYECTO', 'EVENTO', ?, ?, ?, 'LISTA', 1, false, ?, ?)")
                .params(tarea, gratis.getId(), semana.minusWeeks(30), semana.minusWeeks(30).plusDays(6), t, t).update();
        jdbc.sql("insert into crm.agente_contexto (id, tarea_id, contenido, huella, instrucciones_version, creado_en)"
                + " values (?, ?, '{}', ?, 'v', ?)").params(contexto, tarea, "0".repeat(64), t).update();
        jdbc.sql("insert into crm.agente_propuesta (id, tarea_id, contexto_id, texto, proveedor, costo_usd, creada_en)"
                + " values (?, ?, ?, 'x', 'CLAVE_API', ?, ?)")
                .params(UUID.randomUUID(), tarea, contexto, new BigDecimal(costo), t).update();
    }
}
