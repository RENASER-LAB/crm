package com.renaser.crm.renaser_crm.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeProyecto;
import com.renaser.crm.renaser_crm.agentes.aplicacion.AgentesProperties;
import com.renaser.crm.renaser_crm.agentes.aplicacion.Bitacora;
import com.renaser.crm.renaser_crm.agentes.aplicacion.FuenteDeCifrasDeMarca;
import com.renaser.crm.renaser_crm.agentes.aplicacion.GenerarReporte;
import com.renaser.crm.renaser_crm.agentes.aplicacion.MedirResultados;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ProcesarTareas;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ProgramarReportesDeMarca;
import com.renaser.crm.renaser_crm.agentes.aplicacion.RepositorioDePropuestas;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Agentes por marca, de punta a punta en H2 (spec 032, SC-001 a SC-003): el reporte de una marca con eventos de pago y
 * gratuitos y gente traída por una cuenta de otra marca; las propuestas con su Validador; la bandeja (editar, aprobar con
 * responsable y fecha, marcar hecha); la medición a 7 y 14 días con reloj fijo; y lo que se le cuenta a la IA la semana
 * siguiente. El analista es un doble que cumple el contrato; el trabajo en segundo plano no corre solo.
 */
class PropuestasPorMarcaIT extends PruebaDeIntegracion {

    private static final String REPORTES = "/api/admin/agentes/reportes";
    private static final String PROPUESTAS = "/api/admin/agentes/propuestas";
    private static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private static final UUID ESCUELA = UUID.fromString("0192a000-0000-7000-8000-000000000002");

    @MockitoBean
    AnalistaDeProyecto analista;

    @Autowired
    ProcesarTareas procesar;
    @Autowired
    GenerarReporte generar;
    @Autowired
    RepositorioDePropuestas propuestas;
    @Autowired
    FuenteDeCifrasDeMarca fuente;
    @Autowired
    Bitacora bitacora;
    @Autowired
    ObjectMapper json;

    private LocalDate semana;
    private Evento pago;
    private Evento gratis;
    private UUID campanaPago;
    private UUID variante;

    @BeforeEach
    void sembrar() {
        semana = LocalDate.now(zona).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        pago = crearEvento("evento-de-pago", 15, 4);
        gratis = crearEvento("evento-gratis", 15, 4);
        jdbc.sql("update crm.evento set marca_id = ? where id in (?, ?)").params(ESCUELA, pago.getId(), gratis.getId()).update();
        campanaPago = campana(pago, "PAGO");
        UUID campanaGratis = campana(gratis, "GRATIS");

        // Una cuenta de Instagram de OTRA marca (Paraíso) anuncia el evento de pago; la gratuita llega sin cuenta.
        UUID cuenta = UUID.randomUUID();
        jdbc.sql("insert into crm.red_cuenta (id, red, id_externo, usuario, created_at, updated_at, marca_id)"
                + " values (?, 'INSTAGRAM', 'ig-1', 'cuenta_paraiso', current_timestamp, current_timestamp, ?)")
                .params(cuenta, PARAISO).update();
        variante = UUID.randomUUID();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, creado_por, creado_en,"
                + " actualizado_en, red_cuenta_id) values (?, ?, 'Variante IG', ?, 'ACTIVA', 'test', ?, ?, ?)")
                .params(variante, campanaPago, "v-" + variante.toString().substring(0, 8), t, t, cuenta).update();

        UUID a1 = asistente(pago, "+51900000771", "CONFIRMADO");
        UUID a2 = asistente(pago, "+51900000772", "REGISTRADO");
        UUID a3 = asistente(gratis, "+51900000773", "REGISTRADO");
        atribuir(a1, campanaPago, variante, reloj.instant());
        atribuir(a2, campanaPago, variante, reloj.instant());
        atribuir(a3, campanaGratis, null, reloj.instant());
        UUID cobro = cuentaDeCobro();
        orden(a1, campanaPago, pago, cobro, "PAGADA", "150.00");
        orden(a2, campanaPago, pago, cobro, "PENDIENTE", "150.00");

        // Por defecto el analista cumple el contrato: el reporte del falso y tres propuestas, la primera válida.
        FakeAnalistaDeProyecto fake = new FakeAnalistaDeProyecto();
        doAnswer(i -> fake.analizar(i.getArgument(0))).when(analista).analizar(any());
    }

    // ---------------------------------------------------------------- T001

    @Test
    @DisplayName("T001: el alcance MARCA existe, PROYECTO ya no, y EVENTO sigue")
    void alcanceMarca() {
        assertThat(insertarTarea("MARCA", ESCUELA, semana)).isEqualTo(1);
        assertThat(insertarTarea("EVENTO", pago.getId(), semana.minusWeeks(1))).isEqualTo(1);
        assertThatThrownBy(() -> insertarTarea("PROYECTO", ESCUELA, semana.minusWeeks(2)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------------------------------------------------------------- T002 / SC-001

    @Test
    @DisplayName("SC-001: el reporte de la marca suma sus eventos de pago y gratuitos y la gente que trajo una cuenta de otra marca")
    void reporteDeMarca() throws Exception {
        JsonNode primera = pedirMarca(semana, 202);
        assertThat(primera.get("alcanceTipo").asText()).isEqualTo("MARCA");
        assertThat(primera.get("alcanceNombre").asText()).isEqualTo("Escuela Renaser");
        assertThat(pedirMarca(semana, 202).get("id").asText()).isEqualTo(primera.get("id").asText());
        assertThat(count("agente_tarea")).isEqualTo(1L);

        assertThat(procesar.procesarSiguiente()).isTrue();
        AnalistaDeProyecto.Peticion p = peticion();
        assertThat(p.alcanceTipo()).isEqualTo("MARCA");
        assertThat(p.acceso()).isEqualTo("MIXTO");
        assertThat(p.maxPropuestas()).isEqualTo(3);
        assertThat(p.cifras().get("ingresosPen")).isEqualByComparingTo("150");
        assertThat(p.cifras().get("pagosPagados")).isEqualByComparingTo("1");
        assertThat(p.cifras().get("pagosPendientes")).isEqualByComparingTo("1");
        assertThat(p.cifras().get("registros")).isEqualByComparingTo("3");
        assertThat(p.cifras().get("registrosDeOtrasMarcas")).isEqualByComparingTo("2");
        assertThat(p.desglose()).anySatisfy(f -> {
            assertThat(f.etiqueta()).isEqualTo("Instagram de Paraíso Renaser");
            assertThat(f.cifras().get("registros")).isEqualByComparingTo("2");
        });
        assertThat(p.desglose()).anySatisfy(f -> assertThat(f.etiqueta()).isEqualTo("Sin cuenta registrada"));
        assertThat(leerReporte(primera.get("id").asText()).get("estado").asText()).isEqualTo("LISTA");

        // Otra marca (sin eventos) no cuenta lo de esta.
        assertThat(fuente.deMarca(PARAISO, semana, semana.plusDays(6)).orElseThrow().cifras().get("registros"))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("una marca que solo tiene eventos gratuitos no trae cifras de dinero")
    void marcaGratuita() {
        jdbc.sql("update crm.evento set marca_id = ? where id = ?").params(PARAISO, gratis.getId()).update();
        var c = fuente.deMarca(PARAISO, semana, semana.plusDays(6)).orElseThrow();
        assertThat(c.acceso().name()).isEqualTo("GRATIS");
        assertThat(c.cifras()).doesNotContainKeys("ingresosPen", "pagosPagados", "pagosPendientes");
    }

    @Test
    @DisplayName("una marca o una semana inválidas son 404 y 400, y hay que mandar eventoId o marcaId, no los dos")
    void entradasInvalidas() throws Exception {
        mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + UUID.randomUUID() + "\",\"semana\":\"" + semana + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + ESCUELA + "\",\"semana\":\"" + semana.plusDays(1) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + ESCUELA + "\",\"eventoId\":\"" + pago.getId() + "\",\"semana\":\"" + semana + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON).content("{\"semana\":\"" + semana + "\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- T003 / T004 / T005

    @Test
    @DisplayName("SC-002: una propuesta sin dato, con una cifra inventada o de un tipo no permitido queda BLOQUEADA y solo se descarta")
    void validadorDePropuestas() throws Exception {
        responde(p -> List.of(
                propuesta("CUENTA_O_DIA", "Concentrar el esfuerzo en la cuenta que más registra.", "registros", p, "registros"),
                new AnalistaDeProyecto.PropuestaIA("MENSAJE_O_LANDING", "Probar otro título.", "ventasTotales",
                        BigDecimal.valueOf(77), null, "Más registros."),
                new AnalistaDeProyecto.PropuestaIA("PRECIO", "Cambiar algo.", "registros", p.cifras().get("registros"),
                        null, "Más registros."),
                new AnalistaDeProyecto.PropuestaIA("RECUPERAR_INTERESADOS", "Volver a escribirles.", null, null, null,
                        "Más registros.")));
        pedirMarca(semana, 202);
        procesar.procesarSiguiente();

        // Como mucho tres (D-01): la cuarta no se guarda.
        JsonNode lista = propuestas();
        assertThat(lista).hasSize(3);
        JsonNode valida = porRegla(lista, "POCA_EVIDENCIA", "IMPLICA_ACCION_DE_PERSONA", "OK");
        assertThat(valida.get("tipo").asText()).isEqualTo("CUENTA_O_DIA");
        assertThat(valida.get("dato").get("cifra").asText()).isEqualTo("registros");

        JsonNode inventada = porRegla(lista, "DATO_NO_EN_CONTEXTO");
        JsonNode tipoMalo = porRegla(lista, "TIPO_NO_PERMITIDO");
        for (JsonNode bloqueada : List.of(inventada, tipoMalo)) {
            assertThat(bloqueada.get("validacion").get("resultado").asText()).isEqualTo("BLOQUEADO");
            mvc.perform(post(PROPUESTAS + "/" + bloqueada.get("id").asText() + "/aprobar")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"responsable\":\"Ana\",\"fechaLimite\":\"" + LocalDate.now(zona).plusDays(3) + "\"}"))
                    .andExpect(status().isConflict());
            mvc.perform(post(PROPUESTAS + "/" + bloqueada.get("id").asText() + "/descartar")).andExpect(status().isOk());
        }
        assertThat(propuestas("DESCARTADA")).hasSize(2);
    }

    @Test
    @DisplayName("SC-003 y D-07: aprobar exige responsable y fecha y no mide nada; la línea base se guarda al marcarla hecha y ahí arranca la medición")
    void aprobarYMarcarHecha() throws Exception {
        responde(p -> List.of(propuesta("CUENTA_O_DIA", "Concentrar el esfuerzo en la cuenta que más registra.", "registros", p, "registros")));
        pedirMarca(semana, 202);
        procesar.procesarSiguiente();
        JsonNode una = propuestas().get(0);
        String id = una.get("id").asText();
        assertThat(una.get("estado").asText()).isEqualTo("PENDIENTE");
        assertThat(una.get("pocaEvidencia").asBoolean()).isTrue(); // 3 registros y ninguna visita: menos que el mínimo

        // Editar: el texto nuevo se revisa; un teléfono se rechaza y un texto limpio se guarda.
        mvc.perform(put(PROPUESTAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cambio\":\"Escribir al 987654321.\",\"resultadoEsperado\":\"Más gente.\"}"))
                .andExpect(status().is(422));
        JsonNode editada = json.readTree(mvc.perform(put(PROPUESTAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cambio\":\"Probar la cuenta que más registra.\",\"resultadoEsperado\":\"Más gente se registra.\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(editada.get("cambio").asText()).isEqualTo("Probar la cuenta que más registra.");

        // Sin responsable, sin fecha o con fecha pasada: 422.
        for (String cuerpo : List.of("{}", "{\"responsable\":\"Ana\"}",
                "{\"responsable\":\"Ana\",\"fechaLimite\":\"" + LocalDate.now(zona).minusDays(1) + "\"}")) {
            mvc.perform(post(PROPUESTAS + "/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().is(422));
        }
        LocalDate limite = LocalDate.now(zona).plusDays(3);
        JsonNode aprobada = json.readTree(mvc.perform(post(PROPUESTAS + "/" + id + "/aprobar")
                .contentType(MediaType.APPLICATION_JSON).content("{\"responsable\":\"Ana\",\"fechaLimite\":\"" + limite + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(aprobada.get("estado").asText()).isEqualTo("APROBADA");
        assertThat(aprobada.get("responsable").asText()).isEqualTo("Ana");
        assertThat(aprobada.get("fechaLimite").asText()).isEqualTo(limite.toString());
        // D-07: al aprobar no hay línea base; se toma al marcar hecha. Tampoco se ejecuta sola: sin hecha_en ni resultados.
        assertThat(aprobada.has("lineaBase")).isFalse();
        assertThat(aprobada.has("hechaEn")).isFalse();
        assertThat(aprobada.get("resultados")).isEmpty();

        // Ya no se puede aprobar, descartar ni editar; sí cambiar la tarea.
        mvc.perform(post(PROPUESTAS + "/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"responsable\":\"Luis\",\"fechaLimite\":\"" + limite + "\"}")).andExpect(status().isConflict());
        mvc.perform(post(PROPUESTAS + "/" + id + "/descartar")).andExpect(status().isConflict());
        mvc.perform(put(PROPUESTAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cambio\":\"x\",\"resultadoEsperado\":\"y\"}")).andExpect(status().isConflict());
        JsonNode cambiada = json.readTree(mvc.perform(put(PROPUESTAS + "/" + id + "/tarea")
                .contentType(MediaType.APPLICATION_JSON).content("{\"responsable\":\"Luis\",\"fechaLimite\":\"" + limite + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(cambiada.get("responsable").asText()).isEqualTo("Luis");

        JsonNode hecha = json.readTree(mvc.perform(post(PROPUESTAS + "/" + id + "/hecha"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(hecha.get("estado").asText()).isEqualTo("HECHA");
        assertThat(hecha.get("hechaEn").asText()).isNotBlank();
        // D-07: la línea base son las 2 semanas anteriores a «hecha».
        assertThat(hecha.get("lineaBase").get("cifra").asText()).isEqualTo("registros");
        assertThat(hecha.get("lineaBase").get("hasta").asText()).isEqualTo(LocalDate.now(zona).minusDays(1).toString());
        assertThat(hecha.get("lineaBase").get("desde").asText()).isEqualTo(LocalDate.now(zona).minusDays(14).toString());
        mvc.perform(post(PROPUESTAS + "/" + id + "/hecha")).andExpect(status().isConflict());
        mvc.perform(put(PROPUESTAS + "/" + id + "/tarea").contentType(MediaType.APPLICATION_JSON)
                .content("{\"responsable\":\"Luis\",\"fechaLimite\":\"" + limite + "\"}")).andExpect(status().isConflict());
        mvc.perform(get(PROPUESTAS + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(get(PROPUESTAS).param("marcaId", UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("regenerar reemplaza las pendientes del reporte: sigue habiendo a lo más tres por marca y semana")
    void regenerarReemplaza() throws Exception {
        responde(p -> List.of(propuesta("CUENTA_O_DIA", "Concentrar el esfuerzo en la cuenta que más registra.", "registros", p, "registros")));
        JsonNode r = pedirMarca(semana, 202);
        procesar.procesarSiguiente();
        mvc.perform(post(REPORTES + "/" + r.get("id").asText() + "/regenerar")).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        assertThat(propuestas("PENDIENTE")).hasSize(1);
        assertThat(propuestas("DESCARTADA")).hasSize(1);
    }

    // ---------------------------------------------------------------- T006

    @Test
    @DisplayName("T006: a los 7 y 14 días se mide contra la línea base y la semana siguiente la IA recibe los resultados")
    void medicion() throws Exception {
        responde(p -> List.of(propuesta("CUENTA_O_DIA", "Concentrar el esfuerzo en la cuenta que más registra.", "registros", p, "registros")));
        pedirMarca(semana, 202);
        procesar.procesarSiguiente();
        String id = propuestas().get(0).get("id").asText();
        mvc.perform(post(PROPUESTAS + "/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"responsable\":\"Ana\",\"fechaLimite\":\"" + LocalDate.now(zona).plusDays(3) + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(PROPUESTAS + "/" + id + "/hecha")).andExpect(status().isOk());

        // Reloj fijo: se marcó hecha hace 8 días (período de 7 ya terminado, el de 14 todavía no) y la línea base era 14 en
        // 14 días (1 por día). Entre el día 0 y el 6 hubo 12 registros: 3 de hoy y 9 de nueve personas más.
        Instant hoy = reloj.instant().plus(Duration.ofDays(8));
        LocalDate inicio = hoy.minus(Duration.ofDays(8)).atZone(zona).toLocalDate();
        jdbc.sql("update crm.agente_mejora set hecha_en = ?, linea_base_valor = 14 where id = ?")
                .params(Timestamp.from(hoy.minus(Duration.ofDays(8))), UUID.fromString(id)).update();
        for (int i = 0; i < 9; i++) {
            UUID a = asistente(pago, "+5190000090" + i, "REGISTRADO");
            atribuir(a, campanaPago, variante, inicio.plusDays(2).atTime(12, 0).atZone(zona).toInstant());
        }

        var criterios = new AgentesProperties(false, 60000, BigDecimal.TEN, new BigDecimal("0.30"), new BigDecimal("1.20"),
                Duration.ofSeconds(5), Duration.ofMinutes(30), 3, 30, 2, new BigDecimal("15"));
        MedirResultados a7 = new MedirResultados(propuestas, fuente, criterios, bitacora, Clock.fixed(hoy, ZoneOffset.UTC), zona);
        assertThat(a7.medirVencidos()).isEqualTo(1);
        assertThat(a7.medirVencidos()).as("idempotente").isZero();

        JsonNode p7 = detalle(id);
        assertThat(p7.get("resultados")).hasSize(1);
        JsonNode r7 = p7.get("resultados").get(0);
        assertThat(r7.get("plazoDias").asInt()).isEqualTo(7);
        // 12 en 7 días (3 de hoy y 9 nuevos) = 1.7143 por día contra 1 por día: +71.43 %, más del 15 %.
        assertThat(r7.get("veredicto").asText()).isEqualTo("FUNCIONO");
        assertThat(r7.get("mejoraPct").decimalValue()).isEqualByComparingTo("71.43");

        // Ocho días más tarde se mide el de 14 días: 12 en 14 días = 0.86 por día, peor que antes.
        Instant mas = hoy.plus(Duration.ofDays(8));
        MedirResultados a14 = new MedirResultados(propuestas, fuente, criterios, bitacora, Clock.fixed(mas, ZoneOffset.UTC), zona);
        assertThat(a14.medirVencidos()).isEqualTo(1);
        JsonNode p14 = detalle(id);
        assertThat(p14.get("resultados")).hasSize(2);
        assertThat(p14.get("resultados").get(1).get("veredicto").asText()).isEqualTo("NO_FUNCIONO");

        // El acierto por tipo cuenta el último veredicto de cada propuesta.
        JsonNode resumen = json.readTree(mvc.perform(get(PROPUESTAS + "/resumen").param("marcaId", ESCUELA.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(resumen).hasSize(3);
        JsonNode cuenta = resumen.get(0);
        assertThat(cuenta.get("tipo").asText()).isEqualTo("CUENTA_O_DIA");
        assertThat(cuenta.get("medidas").asInt()).isEqualTo(1);
        assertThat(cuenta.get("noFuncionaron").asInt()).isEqualTo(1);
        assertThat(cuenta.get("aciertoPct").decimalValue()).isEqualByComparingTo("0");

        // FR-010: el reporte de la semana siguiente le cuenta a la IA cómo les fue a las propuestas anteriores.
        pedirMarca(semana.plusWeeks(1), 202);
        procesar.procesarSiguiente();
        ArgumentCaptor<AnalistaDeProyecto.Peticion> captura = ArgumentCaptor.forClass(AnalistaDeProyecto.Peticion.class);
        verify(analista, times(2)).analizar(captura.capture());
        var previos = captura.getAllValues().get(1).resultadosPrevios();
        assertThat(previos).hasSize(1);
        assertThat(previos.get(0).tipo()).isEqualTo("CUENTA_O_DIA");
        assertThat(previos.get(0).veredicto()).isEqualTo("NO_FUNCIONO");
        assertThat(captura.getAllValues().get(0).resultadosPrevios()).isEmpty();
    }

    @Test
    @DisplayName("sin muestra suficiente el veredicto es SIN_EVIDENCIA aunque la cifra suba")
    void medicionSinMuestra() throws Exception {
        responde(p -> List.of(propuesta("CUENTA_O_DIA", "Concentrar el esfuerzo en la cuenta que más registra.", "registros", p, "registros")));
        pedirMarca(semana, 202);
        procesar.procesarSiguiente();
        String id = propuestas().get(0).get("id").asText();
        mvc.perform(post(PROPUESTAS + "/" + id + "/aprobar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"responsable\":\"Ana\",\"fechaLimite\":\"" + LocalDate.now(zona).plusDays(3) + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(PROPUESTAS + "/" + id + "/hecha")).andExpect(status().isOk());
        Instant hoy = reloj.instant().plus(Duration.ofDays(8));
        LocalDate inicio = hoy.minus(Duration.ofDays(8)).atZone(zona).toLocalDate();
        jdbc.sql("update crm.agente_mejora set hecha_en = ?, linea_base_valor = 2 where id = ?")
                .params(Timestamp.from(hoy.minus(Duration.ofDays(8))), UUID.fromString(id)).update();
        for (int i = 0; i < 3; i++) { // 3 registros: menos que los 10 por defecto
            atribuir(asistente(pago, "+5190000080" + i, "REGISTRADO"), campanaPago, variante,
                    inicio.plusDays(1).atTime(12, 0).atZone(zona).toInstant());
        }
        var porDefecto = new AgentesProperties(false, 60000, BigDecimal.TEN, new BigDecimal("0.30"), new BigDecimal("1.20"),
                Duration.ofSeconds(5), Duration.ofMinutes(30), 3, 30, 10, new BigDecimal("15"));
        new MedirResultados(propuestas, fuente, porDefecto, bitacora, Clock.fixed(hoy, ZoneOffset.UTC), zona).medirVencidos();
        assertThat(detalle(id).get("resultados").get(0).get("veredicto").asText()).isEqualTo("SIN_EVIDENCIA");
    }

    // ---------------------------------------------------------------- T009 y FR-012

    @Test
    @DisplayName("T009: el lunes se piden los reportes de las marcas con eventos, de la semana que terminó, sin duplicar")
    void programadoDelLunes() {
        // Un lunes a las 5:00 de Lima.
        Instant lunes = LocalDate.of(2026, 11, 9).atTime(5, 0).atZone(zona).toInstant();
        var programar = new ProgramarReportesDeMarca(fuente, generar, Clock.fixed(lunes, ZoneOffset.UTC), zona);

        assertThat(programar.programar()).isEqualTo(1); // solo Escuela Renaser tiene eventos
        assertThat(programar.programar()).isEqualTo(1);
        var tareas = jdbc.sql("select alcance_tipo, alcance_id, desde, hasta, estado from crm.agente_tarea")
                .query((rs, n) -> List.of(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)))
                .list();
        assertThat(tareas).hasSize(1);
        assertThat(tareas.get(0)).containsExactly("MARCA", ESCUELA.toString(), "2026-11-02", "2026-11-08", "PENDIENTE");

        // Una marca archivada no se reporta.
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(ESCUELA).update();
        assertThat(programar.programar()).isZero();
    }

    @Test
    @DisplayName("FR-012: si las cifras no cambiaron, volver a procesar la tarea no llama a la IA")
    void mismaHuella() throws Exception {
        JsonNode r = pedirMarca(semana, 202);
        procesar.procesarSiguiente();
        jdbc.sql("update crm.agente_tarea set estado = 'PENDIENTE' where id = ?").param(UUID.fromString(r.get("id").asText())).update();
        procesar.procesarSiguiente();
        verify(analista, times(1)).analizar(any());
        assertThat(leerReporte(r.get("id").asText()).get("estado").asText()).isEqualTo("LISTA");
    }

    @Test
    @DisplayName("un reporte de evento (spec 028) sigue sin pedir propuestas")
    void eventoSinPropuestas() throws Exception {
        mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventoId\":\"" + pago.getId() + "\",\"semana\":\"" + semana + "\"}")).andExpect(status().isAccepted());
        procesar.procesarSiguiente();
        assertThat(peticion().maxPropuestas()).isZero();
        assertThat(count("agente_mejora")).isZero();
    }

    // ---------------------------------------------------------------- ayudas

    private AnalistaDeProyecto.PropuestaIA propuesta(String tipo, String cambio, String cifra,
                                                      AnalistaDeProyecto.Peticion p, String objetivo) {
        return new AnalistaDeProyecto.PropuestaIA(tipo, cambio, cifra, p.cifras().get(cifra), objetivo, "Más gente se registra.");
    }

    /** El analista devuelve el reporte del falso y las propuestas que arme {@code propuestas} con las cifras del pedido. */
    private void responde(java.util.function.Function<AnalistaDeProyecto.Peticion, List<AnalistaDeProyecto.PropuestaIA>> propuestas) {
        FakeAnalistaDeProyecto fake = new FakeAnalistaDeProyecto();
        doAnswer(i -> {
            AnalistaDeProyecto.Peticion p = i.getArgument(0);
            var base = fake.analizar(p);
            return new AnalistaDeProyecto.Resultado(true, base.texto(), base.cifrasCitadas(), "SUSCRIPCION", "gpt-6.1-sol",
                    "xhigh", 100, 50, BigDecimal.ZERO, null, p.maxPropuestas() > 0 ? propuestas.apply(p) : List.of());
        }).when(analista).analizar(any());
    }

    private AnalistaDeProyecto.Peticion peticion() {
        ArgumentCaptor<AnalistaDeProyecto.Peticion> captura = ArgumentCaptor.forClass(AnalistaDeProyecto.Peticion.class);
        verify(analista, org.mockito.Mockito.atLeastOnce()).analizar(captura.capture());
        return captura.getValue();
    }

    private JsonNode porRegla(JsonNode lista, String... reglas) {
        List<String> buscadas = List.of(reglas);
        for (JsonNode p : lista) {
            if (buscadas.contains(p.get("validacion").get("regla").asText())) {
                return p;
            }
        }
        throw new AssertionError("Ninguna propuesta con la regla " + buscadas + ": " + lista);
    }

    private JsonNode pedirMarca(LocalDate lunes, int estadoEsperado) throws Exception {
        ResultActions r = mvc.perform(post(REPORTES).contentType(MediaType.APPLICATION_JSON)
                .content("{\"marcaId\":\"" + ESCUELA + "\",\"semana\":\"" + lunes + "\"}"));
        r.andExpect(status().is(estadoEsperado));
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private JsonNode leerReporte(String id) throws Exception {
        return json.readTree(mvc.perform(get(REPORTES + "/" + id)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private JsonNode propuestas() throws Exception {
        return propuestas(null);
    }

    private JsonNode propuestas(String estado) throws Exception {
        var req = get(PROPUESTAS).param("marcaId", ESCUELA.toString());
        if (estado != null) {
            req = req.param("estado", estado);
        }
        return json.readTree(mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode detalle(String id) throws Exception {
        return json.readTree(mvc.perform(get(PROPUESTAS + "/" + id)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private long count(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    private int insertarTarea(String alcance, UUID alcanceId, LocalDate desde) {
        Timestamp t = Timestamp.from(reloj.instant());
        return jdbc.sql("insert into crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, intentos,"
                + " regenerar, creada_en, actualizada_en) values (?, 'PROYECTO', ?, ?, ?, ?, 'LISTA', 0, false, ?, ?)")
                .params(UUID.randomUUID(), alcance, alcanceId, desde, desde.plusDays(6), t, t).update();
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

    private void atribuir(UUID asistente, UUID campana, UUID variante, Instant cuando) {
        jdbc.sql("insert into crm.campana_atribucion (id, asistente_id, campana_id, variante_id, canal, primera,"
                + " desde_archivada, utm, creado_en) values (?, ?, ?, ?, 'LANDING', true, false, '{}', ?)")
                .params(UUID.randomUUID(), asistente, campana, variante, Timestamp.from(cuando)).update();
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
}
