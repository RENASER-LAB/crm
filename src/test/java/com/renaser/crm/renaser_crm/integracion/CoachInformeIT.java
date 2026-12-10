package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.agentclient.fake.FakeRedactorDelInforme;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionAgente;
import com.renaser.crm.renaser_crm.coach.aplicacion.ProcesarInformes;
import com.renaser.crm.renaser_crm.coach.aplicacion.ProgramarInformes;
import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/**
 * Spec 043, C-07 y C-08 (FR-17 a FR-23, FR-35, FR-38): el informe de los lunes, idempotente por marca y semana, con hasta 3 cambios revisados; sin modelo
 * sale solo con cifras y nunca cae a la clave de pago; al tope diario se pausa; todo apagado no hace nada.
 */
class CoachInformeIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    @MockitoBean RedactorDelInforme redactor;
    @Autowired ProgramarInformes programar;
    @Autowired ProcesarInformes procesar;
    @Autowired GestionAgente agente;
    @Autowired com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos documentos;

    @BeforeEach
    void delegarEnElFalso() {
        FakeRedactorDelInforme falso = new FakeRedactorDelInforme();
        when(redactor.redactar(any())).thenAnswer(i -> falso.redactar(i.getArgument(0)));
    }

    LocalDate semana() {
        return reloj.instant().atZone(zona).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
    }

    void encender(boolean informe) throws Exception {
        mvc.perform(put("/api/admin/marcas/" + MARCA + "/coach").contentType(MediaType.APPLICATION_JSON)
                .content("{\"califica\":false,\"informe\":" + informe + "}")).andExpect(status().isOk());
    }

    JsonNode informes() throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/coach/informes").param("marcaId", MARCA.toString())).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    @Test
    @DisplayName("los interruptores nacen apagados y el informe no se programa; encendido, se pide una vez por marca y semana (idempotente)")
    void programa() throws Exception {
        var inicial = json.readTree(mvc.perform(get("/api/admin/marcas/" + MARCA + "/coach")).andReturn().getResponse().getContentAsString());
        assertThat(inicial.path("califica").asBoolean()).isFalse();
        assertThat(inicial.path("informe").asBoolean()).isFalse();
        assertThat(programar.programar()).isZero();
        assertThat(informes().path("total").asInt()).isZero();
        verify(redactor, never()).redactar(any());

        encender(true);
        assertThat(programar.programar()).isEqualTo(1);
        programar.programar();
        JsonNode lista = informes();
        assertThat(lista.path("total").asInt()).isEqualTo(1);
        assertThat(lista.path("items").get(0).path("semana").asString()).isEqualTo(semana().toString());
        assertThat(lista.path("items").get(0).path("estado").asString()).isEqualTo("PENDIENTE");
        verify(redactor, never()).redactar(any());   // programar no llama al modelo
    }

    @Test
    @DisplayName("procesar arma las cifras, pide los cambios y deja hasta 3 revisados; el contexto no trae teléfonos; el detalle marca el informe como visto")
    void procesa() throws Exception {
        agente.guardar(MARCA, null, "Eres amable.", Map.of(), "PRUEBA");
        encender(true);
        programar.programar();
        assertThat(procesar.procesarSiguiente()).isTrue();
        assertThat(procesar.procesarSiguiente()).isFalse();

        JsonNode i = informes().path("items").get(0);
        assertThat(i.path("estado").asString()).isEqualTo("LISTO");
        assertThat(i.path("nuevo").asBoolean()).isTrue();
        assertThat(i.path("cambios")).hasSize(3);
        assertThat(i.path("cambios").get(0).path("tipo").asString()).isEqualTo("INSTRUCCIONES_DEL_AGENTE");
        assertThat(i.path("cambios").get(0).path("antes").asString()).isEqualTo("Eres amable.");
        assertThat(i.path("cambios").get(0).path("estado").asString()).isEqualTo("PROPUESTO");
        assertThat(i.path("cambios").get(0).path("cifra").asString()).contains("=");
        String contexto = jdbc.sql("select contexto from crm.coach_informe").query(String.class).single();
        assertThat(contexto).doesNotContainPattern("\\+?\\d{9,}").contains("cifras");
        assertThat(jdbc.sql("select costo_usd from crm.coach_informe").query(java.math.BigDecimal.class).single()).isEqualByComparingTo("0");

        JsonNode detalle = json.readTree(mvc.perform(get("/api/admin/coach/informes/" + i.path("id").asString())).andReturn().getResponse().getContentAsString());
        assertThat(detalle.path("nuevo").asBoolean()).isFalse();
        assertThat(informes().path("items").get(0).path("nuevo").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("privacidad: las instrucciones y los documentos con un celular, un correo o un DNI no llegan al redactor; los limpios sí")
    void sinDatosPersonalesHaciaElRedactor() throws Exception {
        agente.guardar(MARCA, null, "Si preguntan, llama al 987 654 321.", Map.of(), "PRUEBA");
        documentos.crear(MARCA, new com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos.Datos(
                com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo.CEREBRO, "Contacto", "Escribe a ana@renaser.pe o al 987654321", java.util.List.of("contacto"), null, null), "ana");
        documentos.crear(MARCA, new com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos.Datos(
                com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo.CEREBRO, "Taller", "El taller dura 2 horas.", java.util.List.of("taller"), null, null), "ana");
        encender(true);
        programar.programar();
        procesar.procesarSiguiente();
        var captor = org.mockito.ArgumentCaptor.forClass(RedactorDelInforme.Peticion.class);
        verify(redactor).redactar(captor.capture());
        RedactorDelInforme.Peticion p = captor.getValue();
        assertThat(p.instrucciones()).isEmpty();
        assertThat(p.documentos()).extracting(d -> d.titulo()).containsExactly("Taller");
        assertThat(jdbc.sql("select contexto from crm.coach_informe").query(String.class).single()).doesNotContain("987").doesNotContain("ana@");
    }

    @Test
    @DisplayName("coach apagado (ni calificar ni informe): no se programa nada y el redactor no recibe ninguna llamada")
    void apagadoNoLlamaAlRedactor() throws Exception {
        assertThat(programar.programar()).isZero();
        assertThat(procesar.procesarSiguiente()).isFalse();
        verify(redactor, never()).redactar(any());
    }

    @Test
    @DisplayName("sin sesión del modelo el informe sale SIN_MODELO con el motivo escrito y sin cambios; no hay otra llamada (nunca la clave de pago)")
    void sinModelo() throws Exception {
        org.mockito.Mockito.doReturn(RedactorDelInforme.Resultado.noDisponible("sin_sesion")).when(redactor).redactar(any());
        encender(true);
        programar.programar();
        procesar.procesarSiguiente();
        JsonNode i = informes().path("items").get(0);
        assertThat(i.path("estado").asString()).isEqualTo("SIN_MODELO");
        assertThat(i.path("motivo").asString()).contains("sesión de ChatGPT").contains("solo con las cifras");
        assertThat(i.path("cambios")).isEmpty();
        verify(redactor, times(1)).redactar(any());
        assertThat(jdbc.sql("select contexto from crm.coach_informe").query(String.class).single()).contains("cifras");   // las cifras igual se guardaron
    }

    @Test
    @DisplayName("al tope diario el informe queda PAUSADO_POR_TOPE sin llamar al modelo; regenerar con el coach apagado da 409 coach_apagado")
    void topeYApagado() throws Exception {
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.coach_informe (id, marca_id, desde, hasta, estado, contexto, huella, costo_usd, creado_en, actualizado_en)"
                + " values (?, ?, '2026-01-05', '2026-01-11', 'LISTO', '{}', ?, 5, ?, ?)")
                .params(UUID.randomUUID(), MARCA, "a".repeat(64), t, t).update();
        encender(true);
        programar.programar();
        assertThat(informes().path("items").get(0).path("estado").asString()).isEqualTo("PAUSADO_POR_TOPE");
        assertThat(informes().path("items").get(0).path("motivo").asString()).contains("tope diario");
        verify(redactor, never()).redactar(any());
        encender(false);
        UUID id = UUID.fromString(informes().path("items").get(0).path("id").asString());
        mvc.perform(post("/api/admin/coach/informes/" + id + "/regenerar")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("regenerar agrega un informe nuevo de la misma semana; si el anterior sigue en la cola, 409")
    void regenerar() throws Exception {
        encender(true);
        programar.programar();
        UUID primero = UUID.fromString(informes().path("items").get(0).path("id").asString());
        mvc.perform(post("/api/admin/coach/informes/" + primero + "/regenerar")).andExpect(status().isConflict());
        procesar.procesarSiguiente();
        mvc.perform(post("/api/admin/coach/informes/" + primero + "/regenerar")).andExpect(status().isOk());
        assertThat(informes().path("total").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("FR-35: ningún código nuevo del coach ni del tablero lee la clave de pago ni AGENTES_AUTH")
    void sinClaveDePago() throws Exception {
        for (String modulo : new String[]{"coach", "tablero", "experimentos"}) {
            try (Stream<Path> archivos = Files.walk(Path.of("src/main/java/com/renaser/crm/renaser_crm/" + modulo))) {
                for (Path p : archivos.filter(f -> f.toString().endsWith(".java")).toList()) {
                    String codigo = Files.readString(p);
                    assertThat(codigo).as(p.toString()).doesNotContain("RESPALDO_CLAVE").doesNotContain("AGENTES_AUTH");
                }
            }
        }
        for (String f : new String[]{"agentclient/infrastructure/http/HttpRedactorDelInforme.java", "agentclient/fake/FakeRedactorDelInforme.java"}) {
            assertThat(Files.readString(Path.of("src/main/java/com/renaser/crm/renaser_crm/" + f))).doesNotContain("RESPALDO_CLAVE").doesNotContain("AGENTES_AUTH");
        }
    }
}
