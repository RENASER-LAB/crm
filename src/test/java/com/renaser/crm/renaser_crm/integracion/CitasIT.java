package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.citas.aplicacion.CalendarioDeResponsable;
import com.renaser.crm.renaser_crm.citas.infraestructura.CalendarioFalso;
import com.renaser.crm.renaser_crm.citas.infraestructura.EnvioDeAvisos;
import com.renaser.crm.renaser_crm.citas.aplicacion.AgendarCita;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasDeCuenta;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/** Spec 040, C-05 a C-10: agendas, horarios, citas sin choques, avisos, reagendar, Google y las rutas del bot, de punta a punta en H2. */
@Import(CitasIT.Pruebas.class)
class CitasIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID OTRA_MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    /** Domingo 22 de noviembre de 2026, 09:00 en Lima. La cita del martes 24 a las 09:00 en Lima es 2026-11-24T14:00:00Z. */
    static final Instant AHORA = Instant.parse("2026-11-22T14:00:00Z");
    static final Instant MARTES_9 = Instant.parse("2026-11-24T14:00:00Z");
    static final Instant MARTES_930 = MARTES_9.plus(Duration.ofMinutes(30));

    static class RelojMovil extends Clock {
        volatile Instant ahora = AHORA;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    /** El bot de mentira: guarda lo que se le entrega y responde lo que cada prueba programe. */
    static class RutaFalsa implements RutaDeSalida {
        final List<PeticionEnvio> entregadas = new CopyOnWriteArrayList<>();
        volatile Delegado respuesta = new Delegado(ResultadoEnvio.Estado.ENVIADO, "wamid.falso", null);

        @Override public Fase fase() { return Fase.NUEVO; }
        @Override public Fase fase(UUID cuenta) { return Fase.NUEVO; }
        @Override public Delegado delegar(PeticionEnvio peticion) { entregadas.add(peticion); return respuesta; }
        @Override public void reflejar(PeticionEnvio peticion) { }
        @Override public boolean listo() { return true; }
    }

    /** Las plantillas del número: las cinco aprobadas salvo lo que la prueba cambie. */
    static class PlantillasFalsas implements PlantillasDeCuenta {
        volatile List<Remota> remotas = List.of();
        volatile String rechazo;

        @Override public Creada crear(UUID cuentaId, Solicitud solicitud) { throw new UnsupportedOperationException(); }
        @Override public List<Remota> listar(UUID cuentaId) {
            if (rechazo != null) throw new Rechazada(rechazo);
            return remotas;
        }
    }

    /** Los números del bot: ninguno es el principal salvo que la prueba lo diga. */
    static class NumerosFalsos implements com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp {
        volatile boolean principal;

        @Override public List<Numero> disponibles() { return List.of(); }
        @Override public boolean esPrincipal(UUID cuentaId) { return principal; }
    }

    @TestConfiguration
    static class Pruebas {
        @Bean @Primary NumerosFalsos numerosFalsos() { return new NumerosFalsos(); }
        @Bean @Primary RelojMovil relojMovil() { return new RelojMovil(); }
        @Bean @Primary RutaFalsa rutaFalsa() { return new RutaFalsa(); }
        @Bean @Primary PlantillasFalsas plantillasFalsas() { return new PlantillasFalsas(); }
    }

    @Autowired RelojMovil reloj2;
    @Autowired RutaFalsa ruta;
    @Autowired PlantillasFalsas plantillas;
    @Autowired NumerosFalsos numeros;
    @Autowired com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas catalogo;
    @Autowired EnvioDeAvisos avisos;
    @Autowired CalendarioDeResponsable calendario;
    @Autowired AgendarCita agendarCita;

    static final String[] TIPOS = {"CONFIRMACION", "RECORDATORIO_LARGO", "RECORDATORIO_CORTO", "PREPARACION", "REAGENDAR"};

    @BeforeEach
    void preparar() {
        reloj2.ahora = AHORA;
        ruta.entregadas.clear();
        ruta.respuesta = new RutaDeSalida.Delegado(ResultadoEnvio.Estado.ENVIADO, "wamid.falso", null);
        plantillas.remotas = aprobadas();
        plantillas.rechazo = null;
        numeros.principal = false;
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
        if (calendario instanceof CalendarioFalso f) {
            f.eventos.clear();
            f.ocupados.clear();
            f.llamadas.clear();
            f.caido = false;
        }
    }

    static List<PlantillasDeCuenta.Remota> aprobadas() {
        List<PlantillasDeCuenta.Remota> lista = new ArrayList<>();
        for (String t : TIPOS) lista.add(new PlantillasDeCuenta.Remota("id-" + t, "plantilla_" + t.toLowerCase(), "es", "UTILITY", "APPROVED",
                null, "cuerpo", List.of(), null));
        return lista;
    }

    // ------------------------------------------------------------------ ayudas

    private String cuerpoAgenda(String extra) {
        return "{\"nombre\":\"Cita uno a uno\",\"responsable\":\"Ana\",\"duracionMin\":30,\"cuentaId\":\"" + CUENTA + "\","
                + "\"enlaceVideollamada\":\"https://meet.ejemplo.pe/sala\",\"frases\":[\"quiero una cita\"],"
                + "\"plantillas\":{\"CONFIRMACION\":\"plantilla_confirmacion\",\"RECORDATORIO_LARGO\":\"plantilla_recordatorio_largo\","
                + "\"RECORDATORIO_CORTO\":\"plantilla_recordatorio_corto\",\"PREPARACION\":\"plantilla_preparacion\",\"REAGENDAR\":\"plantilla_reagendar\"},"
                + "\"textoPreparacion\":\"Ten a mano tu DNI\"" + extra + "}";
    }

    private JsonNode leer(org.springframework.test.web.servlet.ResultActions r, int estado) throws Exception {
        String cuerpo = r.andExpect(status().is(estado)).andReturn().getResponse().getContentAsString();
        return cuerpo.isBlank() ? json.createObjectNode() : json.readTree(cuerpo);
    }

    /** Una agenda activa con los martes de 09:00 a 11:00. */
    private UUID agendaActiva(String extra) throws Exception {
        JsonNode a = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(extra))), 201);
        String id = a.get("id").asText();
        leer(mvc.perform(put("/api/admin/agendas/" + id + "/horarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"tramos\":[{\"diaSemana\":2,\"desde\":\"09:00\",\"hasta\":\"11:00\"}]}")), 200);
        leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 200);
        return UUID.fromString(id);
    }

    private JsonNode agendarPanel(UUID agenda, String telefono, Instant inicio, int estado) throws Exception {
        return leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/citas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"telefono\":\"" + telefono + "\",\"nombre\":\"Luz\",\"inicio\":\"" + inicio + "\"}")), estado);
    }

    private List<String> estadosDeAvisos(String citaId) {
        return jdbc.sql("select tipo || ':' || estado || ':' || coalesce(motivo, '') from crm.cita_aviso where cita_id = ? order by tipo")
                .param(UUID.fromString(citaId)).query(String.class).list();
    }

    // ------------------------------------------------------------------ C-05

    @Test
    @DisplayName("agenda: se crea inactiva, el número debe ser de la marca, los tramos y bloqueos arman la disponibilidad, y archivar no borra citas")
    void agendaYDisponibilidad() throws Exception {
        JsonNode ajena = leer(mvc.perform(post("/api/admin/marcas/" + OTRA_MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(""))), 422);
        assertThat(ajena.get("code").asText()).isEqualTo("agenda_invalida");
        assertThat(leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(",\"zona\":\"Marte/Olimpo\""))), 422).get("code").asText()).isEqualTo("agenda_invalida");

        JsonNode a = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(""))), 201);
        String id = a.get("id").asText();
        assertThat(a.get("activa").asBoolean()).isFalse();
        assertThat(a.get("zona").asText()).isEqualTo("America/Lima");
        assertThat(a.get("diasAdelante").asInt()).isEqualTo(14);
        assertThat(a.get("cobro").asText()).isEqualTo("SIN_COBRO");
        // Sin tramos, la disponibilidad es una lista vacía y no un error.
        assertThat(leer(mvc.perform(get("/api/admin/agendas/" + id + "/disponibilidad")), 200).get("items")).isEmpty();
        assertThat(leer(mvc.perform(put("/api/admin/agendas/" + id + "/horarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"tramos\":[{\"diaSemana\":2,\"desde\":\"11:00\",\"hasta\":\"09:00\"}]}")), 422).get("code").asText()).isEqualTo("tramo_invalido");
        leer(mvc.perform(put("/api/admin/agendas/" + id + "/horarios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"tramos\":[{\"diaSemana\":2,\"desde\":\"09:00\",\"hasta\":\"11:00\"}]}")), 200);
        JsonNode libres = leer(mvc.perform(get("/api/admin/agendas/" + id + "/disponibilidad")), 200);
        assertThat(libres.get("items").get(0).get("inicio").asText()).isEqualTo(MARTES_9.toString());
        assertThat(libres.get("total").asInt()).isEqualTo(8);

        JsonNode conBloqueo = leer(mvc.perform(post("/api/admin/agendas/" + id + "/bloqueos").contentType(MediaType.APPLICATION_JSON)
                .content("{\"desde\":\"" + MARTES_930 + "\",\"hasta\":\"" + MARTES_930.plus(Duration.ofMinutes(30)) + "\",\"motivo\":\"Reunión\"}")), 201);
        assertThat(libres(id)).doesNotContain(MARTES_930.toString()).contains(MARTES_9.toString());
        String bloqueo = conBloqueo.get("bloqueos").get(0).get("id").asText();
        mvc.perform(delete("/api/admin/agendas/" + id + "/bloqueos/" + bloqueo)).andExpect(status().isNoContent());
        assertThat(libres(id)).contains(MARTES_930.toString());
        mvc.perform(post("/api/admin/agendas/" + id + "/bloqueos").contentType(MediaType.APPLICATION_JSON)
                .content("{\"desde\":\"" + MARTES_930 + "\",\"hasta\":\"" + MARTES_9 + "\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/admin/agendas/" + UUID.randomUUID())).andExpect(status().isNotFound());
        assertThat(leer(mvc.perform(post("/api/admin/agendas/" + id + "/archivar")), 200).get("archivadaEn").asText()).isNotBlank();
        mvc.perform(put("/api/admin/agendas/" + id).contentType(MediaType.APPLICATION_JSON).content(cuerpoAgenda(""))).andExpect(status().isConflict());
    }

    private List<String> libres(String agenda) throws Exception {
        List<String> lista = new ArrayList<>();
        leer(mvc.perform(get("/api/admin/agendas/" + agenda + "/disponibilidad")), 200).get("items").forEach(i -> lista.add(i.get("inicio").asText()));
        return lista;
    }

    // ------------------------------------------------------------------ C-09

    @Test
    @DisplayName("activar exige las cinco plantillas aprobadas en el número: 409 agenda_incompleta diciendo cuál; el texto sugerido sale con variables fijas")
    void plantillasDeLaAgenda() throws Exception {
        JsonNode a = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(""))), 201);
        String id = a.get("id").asText();
        plantillas.remotas = List.of(new PlantillasDeCuenta.Remota("1", "plantilla_confirmacion", "es", "UTILITY", "APPROVED", null, "c", List.of(), null),
                new PlantillasDeCuenta.Remota("2", "plantilla_reagendar", "es", "UTILITY", "PENDING", null, "c", List.of(), null));
        JsonNode lista = leer(mvc.perform(get("/api/admin/agendas/" + id + "/plantillas")), 200);
        assertThat(lista).hasSize(5);
        assertThat(lista.findValuesAsString("estado")).containsExactlyInAnyOrder("APROBADA", "PENDIENTE", "NO_EXISTE", "NO_EXISTE", "NO_EXISTE");
        assertThat(lista.get(0).get("textoSugerido").asText()).contains("{{1}}").contains("{{4}}");
        JsonNode rechazo = leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 409);
        assertThat(rechazo.get("code").asText()).isEqualTo("agenda_incompleta");
        assertThat(rechazo.get("message").asText()).contains("REAGENDAR").contains("PENDIENTE").contains("RECORDATORIO_LARGO");
        plantillas.remotas = aprobadas();
        assertThat(leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 200).get("activa").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("un número sin cuenta de WhatsApp propia no rompe la activación: 409 agenda_incompleta con el motivo, no 500")
    void activarSinCuentaPropia() throws Exception {
        String id = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(""))), 201).get("id").asText();
        plantillas.rechazo = "Este número no tiene cuenta de WhatsApp propia: usa la cuenta por defecto del CRM";
        JsonNode rechazo = leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 409);
        assertThat(rechazo.get("code").asText()).isEqualTo("agenda_incompleta");
        assertThat(rechazo.get("message").asText()).contains("cuenta de WhatsApp propia");
    }

    @Test
    @DisplayName("la cita de una agenda con cobro queda anotada como pendiente de pago sin bloquearla; sin cobro no")
    void citaConCobroQuedaPendiente() throws Exception {
        UUID conCobro = agendaActiva(",\"cobro\":\"RESERVAR_Y_PAGAR\",\"precio\":50.00");
        JsonNode c = agendarPanel(conCobro, "999999011", MARTES_9, 201);
        assertThat(c.get("estado").asText()).isEqualTo("AGENDADA");
        assertThat(c.get("pagoPendiente").asBoolean()).isTrue();
        assertThat(leer(mvc.perform(get("/api/admin/agendas/" + conCobro + "/citas")), 200).get(0).get("pagoPendiente").asBoolean()).isTrue();
        UUID gratis = agendaActiva("");
        assertThat(agendarPanel(gratis, "999999012", MARTES_9, 201).get("pagoPendiente").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("en el número principal las plantillas se leen del catálogo del CRM (cuenta por defecto), no del bot")
    void plantillasDelNumeroPrincipal() throws Exception {
        String id = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(""))), 201).get("id").asText();
        numeros.principal = true;
        plantillas.rechazo = "el bot no debería consultarse para el principal";
        JsonNode lista = leer(mvc.perform(get("/api/admin/agendas/" + id + "/plantillas")), 200);
        assertThat(lista).hasSize(5);
        assertThat(lista.findValuesAsString("estado")).containsOnly("NO_EXISTE");
        assertThat(leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 409).get("code").asText()).isEqualTo("agenda_incompleta");
    }

    @Test
    @DisplayName("sin número, la agenda no se activa y su lista de plantillas dice por qué")
    void sinNumero() throws Exception {
        String sinCuenta = cuerpoAgenda("").replace(",\"cuentaId\":\"" + CUENTA + "\"", "").replace("\"cuentaId\":\"" + CUENTA + "\",", "");
        String id = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON).content(sinCuenta)), 201)
                .get("id").asText();
        assertThat(leer(mvc.perform(post("/api/admin/agendas/" + id + "/activar")), 409).get("code").asText()).isEqualTo("agenda_incompleta");
        assertThat(leer(mvc.perform(get("/api/admin/agendas/" + id + "/plantillas")), 409).get("code").asText()).isEqualTo("agenda_sin_numero");
    }

    @Test
    @DisplayName("el cobro de la cita se modela: con cobro el precio es obligatorio y sin cobro se descarta")
    void cobroDeLaCita() throws Exception {
        assertThat(leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(",\"cobro\":\"RESERVAR_Y_PAGAR\""))), 422).get("code").asText()).isEqualTo("agenda_invalida");
        JsonNode ok = leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(",\"cobro\":\"PAGAR_ANTES_DE_ELEGIR\",\"precio\":50.00"))), 201);
        assertThat(ok.get("cobro").asText()).isEqualTo("PAGAR_ANTES_DE_ELEGIR");
        assertThat(ok.get("precio").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda(",\"cobro\":\"INVENTADO\""))), 422).get("code").asText()).isEqualTo("agenda_invalida");
    }

    // ------------------------------------------------------------------ C-06

    @Test
    @DisplayName("agendar: libre → 201 con sus avisos; ocupado → 409; una cita futura por persona; fuera de la grilla → 422; misma clave → misma cita")
    void agendar() throws Exception {
        UUID agenda = agendaActiva("");
        JsonNode cita = agendarPanel(agenda, "999 111 001", MARTES_9, 201);
        assertThat(cita.get("estado").asText()).isEqualTo("AGENDADA");
        assertThat(cita.get("origen").asText()).isEqualTo("PANEL");
        assertThat(cita.get("telefono").asText()).doesNotContain("999111001").contains("***");
        assertThat(libres(agenda.toString())).doesNotContain(MARTES_9.toString());
        assertThat(cita.get("avisos")).hasSize(4);
        assertThat(estadosDeAvisos(cita.get("id").asText())).containsExactlyInAnyOrder("CONFIRMACION:PENDIENTE:", "PREPARACION:PENDIENTE:",
                "RECORDATORIO_LARGO:PENDIENTE:", "RECORDATORIO_CORTO:PENDIENTE:");
        assertThat(agendarPanel(agenda, "999111002", MARTES_9, 409).get("code").asText()).isEqualTo("horario_ocupado");
        JsonNode ya = agendarPanel(agenda, "999111001", MARTES_930, 409);
        assertThat(ya.get("code").asText()).isEqualTo("ya_tiene_cita");
        assertThat(ya.get("message").asText()).contains(cita.get("id").asText());
        assertThat(agendarPanel(agenda, "999111003", MARTES_9.plus(Duration.ofMinutes(10)), 422).get("code").asText()).isEqualTo("horario_invalido");
        assertThat(agendarPanel(agenda, "999111003", AHORA.minus(Duration.ofDays(1)), 422).get("code").asText()).isEqualTo("horario_invalido");
        assertThat(agendarPanel(agenda, "12", MARTES_930, 422).get("code").asText()).isEqualTo("telefono_invalido");

        // La misma Idempotency-Key devuelve la misma cita y no crea otra.
        String clave = UUID.randomUUID().toString();
        String cuerpo = "{\"telefono\":\"999111004\",\"nombre\":\"Rosa\",\"inicio\":\"" + MARTES_930 + "\"}";
        String primera = leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/citas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)), 201).get("id").asText();
        String segunda = leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/citas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)), 201).get("id").asText();
        assertThat(segunda).isEqualTo(primera);
        assertThat(jdbc.sql("select count(*) from crm.cita").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CITA_AGENDADA'").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'CITA_AGENDADA' order by ocurrido_en limit 1").query(String.class).single())
                .doesNotContain("999111001");
    }

    @Test
    @DisplayName("dos pedidos a la vez por el mismo horario: uno gana y el otro recibe 409 horario_ocupado")
    void dosAlaVez() throws Exception {
        UUID agenda = agendaActiva("");
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<String>> resultados = new ArrayList<>();
        for (String telefono : new String[] {"+51999222001", "+51999222002"}) {
            resultados.add(hilos.submit(() -> {
                largada.await();
                try {
                    agendarCita.agendar(new AgendarCita.Pedido(agenda, telefono, "X", MARTES_9, null, OrigenDeCita.PANEL, "PRUEBA"));
                    return "ok";
                } catch (com.renaser.crm.renaser_crm.shared.RechazoConCodigoException e) {
                    return e.getCodigo();
                }
            }));
        }
        largada.countDown();
        List<String> vistos = new ArrayList<>();
        for (Future<String> f : resultados) vistos.add(f.get());
        hilos.shutdown();
        assertThat(vistos).containsExactlyInAnyOrder("ok", "horario_ocupado");
        assertThat(jdbc.sql("select count(*) from crm.cita where estado = 'AGENDADA'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("etapa «Cita»: con evento ligado se marca sin pisar CLIENTE ni un PERDIDO posterior; sin evento no se marca nada")
    void etapaCita() throws Exception {
        UUID evento = crearEvento("ev-citas", 60, 3).getId();
        UUID agenda = agendaActiva(",\"eventoId\":\"" + evento + "\"");
        agendarPanel(agenda, "999333001", MARTES_9, 201);
        assertThat(etapa("+51999333001")).isEqualTo("CITA");
        jdbc.sql("insert into crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, autor, creado_en) values ('+51999333002', ?, 'CLIENTE', 'x', current_timestamp)")
                .param(evento).update();
        agendarPanel(agenda, "999333002", MARTES_930, 201);
        assertThat(etapa("+51999333002")).isEqualTo("CLIENTE");
        // Sin evento ligado: no se marca nada y la cita lo dice.
        UUID sinEvento = agendaActiva("");
        JsonNode c = agendarPanel(sinEvento, "999333003", MARTES_9, 201);
        assertThat(c.hasNonNull("etapa")).isFalse();
        assertThat(etapa("+51999333003")).isNull();
    }

    private String etapa(String telefono) {
        return jdbc.sql("select etapa from crm.oportunidad_etapa where telefono_normalizado = ?").param(telefono).query(String.class).optional().orElse(null);
    }

    // ------------------------------------------------------------------ C-07

    @Test
    @DisplayName("avisos: la confirmación del panel sale como plantilla con {{1}}..{{4}} y botón Reagendar; −24 h y −1 h a su hora; la preparación una sola vez")
    void avisosSalen() throws Exception {
        UUID agenda = agendaActiva("");
        JsonNode cita = agendarPanel(agenda, "999444001", MARTES_9, 201);
        String id = cita.get("id").asText();
        assertThat(avisos.procesar()).isEqualTo(2);
        assertThat(ruta.entregadas).hasSize(2);
        PeticionEnvio conf = ruta.entregadas.stream().filter(p -> "plantilla_confirmacion".equals(p.plantilla())).findFirst().orElseThrow();
        assertThat(conf.params()).containsExactly("Luz", "martes 24 de noviembre, 9:00 a. m.", "Ana", "https://meet.ejemplo.pe/sala");
        assertThat(conf.botonesRapidos()).containsExactly("CITA_REAGENDAR:" + id);
        assertThat(conf.origen().name()).isEqualTo("AGENDA");
        assertThat(conf.cuenta()).isEqualTo(CUENTA);
        assertThat(conf.venceEn()).isEqualTo(MARTES_9);
        PeticionEnvio prep = ruta.entregadas.stream().filter(p -> "plantilla_preparacion".equals(p.plantilla())).findFirst().orElseThrow();
        assertThat(prep.params()).containsExactly("Luz", "Ten a mano tu DNI");
        assertThat(prep.botonesRapidos()).isEmpty();
        // Un segundo barrido no repite nada (un reinicio tampoco).
        assertThat(avisos.procesar()).isZero();

        // El enlace cambia antes de que salga el recordatorio de 1 h: el aviso lo lleva.
        mvc.perform(put("/api/admin/agendas/" + agenda).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoAgenda("").replace("https://meet.ejemplo.pe/sala", "https://meet.ejemplo.pe/nueva"))).andExpect(status().isOk());
        ruta.entregadas.clear();
        reloj2.ahora = MARTES_9.minus(Duration.ofHours(24));
        assertThat(avisos.procesar()).isEqualTo(1);
        assertThat(ruta.entregadas.getFirst().plantilla()).isEqualTo("plantilla_recordatorio_largo");
        reloj2.ahora = MARTES_9.minus(Duration.ofMinutes(59));
        avisos.procesar();
        PeticionEnvio corto = ruta.entregadas.getLast();
        assertThat(corto.plantilla()).isEqualTo("plantilla_recordatorio_corto");
        assertThat(corto.params().get(3)).isEqualTo("https://meet.ejemplo.pe/nueva");
        assertThat(estadosDeAvisos(id)).allMatch(s -> s.contains(":ENVIADO:"));
    }

    @Test
    @DisplayName("por chat la confirmación sale como texto libre de la agenda y la preparación inmediata también; el texto por defecto no nombra marcas")
    void avisosPorChat() throws Exception {
        UUID agenda = agendaActiva("");
        JsonNode cita = leer(mvc.perform(post(BASE + "/agendas/" + agenda + "/citas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-chat-1").contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoBot("51999555001", MARTES_9))), 201);
        assertThat(cita.get("texto_confirmacion").asText()).contains("martes 24 de noviembre").contains("Ana").contains("30 min")
                .contains("https://meet.ejemplo.pe/sala");
        avisos.procesar();
        assertThat(ruta.entregadas).extracting(PeticionEnvio::tipo).containsOnly(PeticionEnvio.Tipo.TEXTO);
        assertThat(ruta.entregadas).extracting(PeticionEnvio::texto).anyMatch(t -> t.contains("Ana")).anyMatch(t -> t.equals("Ten a mano tu DNI"));
    }

    @Test
    @DisplayName("un rechazo del bot deja el aviso OMITIDO con su motivo; una baja lo frena; el bot caído reintenta y, pasada la cita, queda OMITIDO vencido")
    void avisosRechazadosYDiferidos() throws Exception {
        UUID agenda = agendaActiva("");
        String id = agendarPanel(agenda, "999444002", MARTES_9, 201).get("id").asText();
        ruta.respuesta = new RutaDeSalida.Delegado(ResultadoEnvio.Estado.RECHAZADO, null, "conversacion_rechazo:plantilla_no_aprobada");
        avisos.procesar();
        assertThat(estadosDeAvisos(id)).contains("CONFIRMACION:OMITIDO:conversacion_rechazo:plantilla_no_aprobada");

        // El bot no responde: queda pendiente con espera creciente.
        ruta.respuesta = new RutaDeSalida.Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "conversacion_no_disponible");
        reloj2.ahora = MARTES_9.minus(Duration.ofHours(24));
        avisos.procesar();
        assertThat(estadosDeAvisos(id)).contains("RECORDATORIO_LARGO:PENDIENTE:conversacion_no_disponible");
        // Cuando el siguiente intento ya caería después de la cita, se omite.
        reloj2.ahora = MARTES_9.minus(Duration.ofSeconds(30));
        jdbc.sql("update crm.cita_aviso set enviar_en = ? where cita_id = ? and tipo = 'RECORDATORIO_LARGO'")
                .params(java.sql.Timestamp.from(reloj2.ahora.minusSeconds(5)), UUID.fromString(id)).update();
        avisos.procesar();
        assertThat(estadosDeAvisos(id)).contains("RECORDATORIO_LARGO:OMITIDO:vencido");

        // Un aviso aceptado por el bot pero diferido en su cola no se repite.
        reloj2.ahora = AHORA;
        UUID otra = agendaActiva("");
        String id2 = agendarPanel(otra, "999444003", MARTES_9, 201).get("id").asText();
        ruta.respuesta = new RutaDeSalida.Delegado(ResultadoEnvio.Estado.DIFERIDO, null, "delegado_pendiente:abc");
        avisos.procesar();
        assertThat(estadosDeAvisos(id2)).contains("CONFIRMACION:ENVIADO:delegado_pendiente:abc");
        // La baja manda sobre todo.
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, creado_en) values (?, '+51999444004', 'BAJA', current_timestamp)")
                .param(UUID.randomUUID()).update();
        String id3 = agendarPanel(agendaActiva(""), "999444004", MARTES_9, 201).get("id").asText();
        avisos.procesar();
        assertThat(estadosDeAvisos(id3)).contains("CONFIRMACION:OMITIDO:baja");
    }

    // ------------------------------------------------------------------ C-08

    @Test
    @DisplayName("«No asistió» envía una sola vez el aviso de reagendar; el botón reagenda: la vieja REAGENDADA y sus avisos CANCELADO, la nueva con los suyos")
    void noAsistioYReagendar() throws Exception {
        UUID agenda = agendaActiva("");
        String vieja = agendarPanel(agenda, "999666001", MARTES_9, 201).get("id").asText();
        avisos.procesar();
        ruta.entregadas.clear();
        JsonNode r = leer(mvc.perform(post("/api/admin/citas/" + vieja + "/asistencia").contentType(MediaType.APPLICATION_JSON)
                .content("{\"asistio\":false}")), 200);
        assertThat(r.get("estado").asText()).isEqualTo("NO_ASISTIO");
        assertThat(estadosDeAvisos(vieja)).contains("REAGENDAR:PENDIENTE:", "RECORDATORIO_LARGO:CANCELADO:no_asistio");
        avisos.procesar();
        assertThat(ruta.entregadas).hasSize(1);
        assertThat(ruta.entregadas.getFirst().plantilla()).isEqualTo("plantilla_reagendar");
        assertThat(ruta.entregadas.getFirst().botonesRapidos()).containsExactly("CITA_REAGENDAR:" + vieja);
        assertThat(leer(mvc.perform(post("/api/admin/citas/" + vieja + "/asistencia").contentType(MediaType.APPLICATION_JSON)
                .content("{\"asistio\":false}")), 409).get("code").asText()).isEqualTo("cita_no_agendada");
        avisos.procesar();
        assertThat(ruta.entregadas).hasSize(1);

        // El bot: botón «Reagendar» tras el «No asistió».
        Instant otro = MARTES_9.plus(Duration.ofDays(7));
        JsonNode nueva = leer(mvc.perform(post(BASE + "/citas/" + vieja + "/reagendar").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-re-1").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999666001", otro))), 201);
        assertThat(nueva.get("estado").asText()).isEqualTo("AGENDADA");
        assertThat(jdbc.sql("select estado from crm.cita where id = ?").param(UUID.fromString(vieja)).query(String.class).single()).isEqualTo("REAGENDADA");
        assertThat(estadosDeAvisos(nueva.get("id").asText())).contains("CONFIRMACION:PENDIENTE:", "RECORDATORIO_CORTO:PENDIENTE:");
        assertThat(jdbc.sql("select reagendada_de from crm.cita where id = ?").param(UUID.fromString(nueva.get("id").asText()))
                .query(UUID.class).single()).isEqualTo(UUID.fromString(vieja));
        // Mismo pedido, misma clave: la misma cita.
        assertThat(leer(mvc.perform(post(BASE + "/citas/" + vieja + "/reagendar").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-re-1").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999666001", otro))), 201)
                .get("id").asText()).isEqualTo(nueva.get("id").asText());
        // A un horario ocupado: 409.
        String c2 = agendarPanel(agenda, "999666002", MARTES_930, 201).get("id").asText();
        assertThat(leer(mvc.perform(post("/api/admin/citas/" + c2 + "/reagendar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"inicio\":\"" + otro + "\"}")), 409).get("code").asText()).isEqualTo("horario_ocupado");
    }

    @Test
    @DisplayName("cancelar: los avisos pendientes quedan CANCELADO y solo con la casilla sale el mensaje de reagendar; una cancelada libera el horario")
    void cancelar() throws Exception {
        UUID agenda = agendaActiva("");
        String c1 = agendarPanel(agenda, "999777001", MARTES_9, 201).get("id").asText();
        String c2 = agendarPanel(agenda, "999777002", MARTES_930, 201).get("id").asText();
        leer(mvc.perform(post("/api/admin/citas/" + c1 + "/cancelar")), 200);
        assertThat(estadosDeAvisos(c1)).noneMatch(s -> s.contains(":PENDIENTE:")).doesNotContain("REAGENDAR:PENDIENTE:");
        assertThat(libres(agenda.toString())).contains(MARTES_9.toString());
        leer(mvc.perform(post("/api/admin/citas/" + c2 + "/cancelar").contentType(MediaType.APPLICATION_JSON).content("{\"avisar\":true}")), 200);
        assertThat(estadosDeAvisos(c2)).contains("REAGENDAR:PENDIENTE:");
        assertThat(leer(mvc.perform(post("/api/admin/citas/" + c1 + "/cancelar")), 409).get("code").asText()).isEqualTo("cita_no_agendada");
        // Se puede volver a agendar el horario liberado; la agenda archivada no borra sus citas.
        agendarPanel(agenda, "999777003", MARTES_9, 201);
        leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/archivar")), 200);
        assertThat(jdbc.sql("select count(*) from crm.cita").query(Long.class).single()).isEqualTo(3);
        JsonNode lista = leer(mvc.perform(get("/api/admin/agendas/" + agenda + "/citas?estado=CANCELADA")), 200);
        assertThat(lista).hasSize(2);
    }

    // ------------------------------------------------------------------ C-10

    private String cuerpoBot(String interlocutor, Instant inicio) {
        var s = sujeto(interlocutor, java.time.Instant.now());
        return "{\"account_id\":\"" + CUENTA + "\",\"subject_ref\":" + s + ",\"inicio_utc\":\"" + inicio + "\",\"nombre\":\"Luz\"}";
    }

    @Test
    @DisplayName("rutas del bot: horarios, agendar con Idempotency-Key, ya_tiene_cita con la existente; una agenda de otra marca es 404")
    void rutasDelBot() throws Exception {
        UUID agenda = agendaActiva("");
        JsonNode h = leer(mvc.perform(get(BASE + "/agendas/" + agenda + "/horarios").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limite", "3")), 200);
        assertThat(h.get("items")).hasSize(3);
        assertThat(h.get("items").get(0).get("inicio_utc").asText()).isEqualTo(MARTES_9.toString());
        assertThat(h.get("items").get(0).get("inicio_local").asText()).isEqualTo("2026-11-24T09:00-05:00");
        String siguiente = h.get("next_cursor").asText();
        assertThat(siguiente).isEqualTo(h.get("items").get(2).get("inicio_utc").asText());
        JsonNode pag2 = leer(mvc.perform(get(BASE + "/agendas/" + agenda + "/horarios").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limite", "3").param("despues", siguiente)), 200);
        assertThat(Instant.parse(pag2.get("items").get(0).get("inicio_utc").asText())).isAfter(Instant.parse(siguiente));
        // Sin más horarios después, no hay cursor.
        JsonNode todos = leer(mvc.perform(get(BASE + "/agendas/" + agenda + "/horarios").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limite", "50")), 200);
        assertThat(todos.get("items")).hasSize(8);
        assertThat(todos.get("next_cursor").isNull()).isTrue();

        String cuerpo = cuerpoBot("51999888001", MARTES_9);
        JsonNode c = leer(mvc.perform(post(BASE + "/agendas/" + agenda + "/citas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-1").contentType(MediaType.APPLICATION_JSON).content(cuerpo)), 201);
        assertThat(jdbc.sql("select origen from crm.cita where id = ?").param(UUID.fromString(c.get("id").asText())).query(String.class).single())
                .isEqualTo("BOT");
        JsonNode ya = leer(mvc.perform(post(BASE + "/agendas/" + agenda + "/citas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-2").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999888001", MARTES_930))), 409);
        assertThat(ya.get("codigo").asText()).isEqualTo("ya_tiene_cita");
        assertThat(ya.get("cita").get("id").asText()).isEqualTo(c.get("id").asText());
        assertThat(ya.get("cita").get("inicio_utc").asText()).isEqualTo(MARTES_9.toString());
        assertThat(ya.get("cita").get("inicio_local").asText()).isEqualTo("2026-11-24T09:00-05:00");
        // El botón «Reagendar» solo trae la cita: sus horarios son los de su agenda.
        JsonNode deCita = leer(mvc.perform(get(BASE + "/citas/" + c.get("id").asText() + "/horarios").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limite", "2")), 200);
        assertThat(deCita.get("items")).hasSize(2);
        assertThat(deCita.get("items").get(0).get("inicio_utc").asText()).isEqualTo(MARTES_930.toString());
        assertThat(leer(mvc.perform(post(BASE + "/agendas/" + agenda + "/citas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-3").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999888002", MARTES_9))), 409)
                .get("codigo").asText()).isEqualTo("horario_ocupado");
        mvc.perform(post(BASE + "/agendas/" + agenda + "/citas").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .header("Idempotency-Key", "k-4").contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isForbidden());

        // La cuenta pasa a otra marca: la agenda y la cita dejan de existir para ese número.
        jdbc.sql("update crm.cuenta_marca set marca_id = ? where cuenta_id = ?").params(OTRA_MARCA, CUENTA).update();
        mvc.perform(get(BASE + "/agendas/" + agenda + "/horarios").header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString()))
                .andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/citas/" + c.get("id").asText() + "/horarios").header("Authorization", "Bearer " + TOKEN).param("account_id", CUENTA.toString()))
                .andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/citas/" + c.get("id").asText() + "/reagendar").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-5").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999888001", MARTES_930)))
                .andExpect(status().isNotFound());
        // Y la cita de otra persona tampoco se reagenda.
        jdbc.sql("update crm.cuenta_marca set marca_id = ? where cuenta_id = ?").params(MARCA, CUENTA).update();
        mvc.perform(post(BASE + "/citas/" + c.get("id").asText() + "/reagendar").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", "k-6").contentType(MediaType.APPLICATION_JSON).content(cuerpoBot("51999888009", MARTES_930)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("la publicación de la marca trae solo las agendas activas con número y el mensaje para clientes; sin eso, el contenido es el de antes")
    void feedDeAgendas() throws Exception {
        JsonNode antes = marcaPublicada();
        assertThat(antes.path("content").path("facts").has("agendas")).isFalse();
        assertThat(antes.path("content").path("facts").has("mensaje_cliente")).isFalse();
        UUID agenda = agendaActiva("");
        // Una agenda inactiva no se ofrece.
        leer(mvc.perform(post("/api/admin/marcas/" + MARCA + "/agendas").contentType(MediaType.APPLICATION_JSON).content(cuerpoAgenda(""))), 201);
        JsonNode con = marcaPublicada();
        JsonNode agendas = con.path("content").path("facts").path("agendas");
        assertThat(agendas).hasSize(1);
        assertThat(agendas.get(0).propertyNames()).containsExactlyInAnyOrder("id", "nombre", "frases", "activa", "cuenta_id");
        assertThat(agendas.get(0).path("id").asString()).isEqualTo(agenda.toString());
        assertThat(agendas.get(0).path("frases").get(0).asString()).isEqualTo("quiero una cita");
        assertThat(con.toString()).doesNotContain("999").doesNotContain("meet.ejemplo");
        leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/archivar")), 200);
        assertThat(marcaPublicada().path("content")).isEqualTo(antes.path("content"));
    }

    private JsonNode marcaPublicada() throws Exception {
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode i : pagina.path("items")) if (i.path("external_entity").asString().equals("marca:" + MARCA)) ultimo = i;
        return ultimo;
    }

    // ------------------------------------------------------------------ Google (C7, decisión 4)

    @Test
    @DisplayName("Google Calendar: se conecta con un state firmado, el permiso se guarda cifrado, descuenta lo ocupado, y crea y borra el evento; si Google cae, agendar sigue")
    void googleCalendar() throws Exception {
        CalendarioFalso google = (CalendarioFalso) calendario;
        UUID agenda = agendaActiva("");
        JsonNode estado = leer(mvc.perform(get("/api/admin/agendas/" + agenda + "/google")), 200);
        assertThat(estado.get("configurado").asBoolean()).isTrue();
        assertThat(estado.get("conectado").asBoolean()).isFalse();
        String url = leer(mvc.perform(post("/api/admin/agendas/" + agenda + "/google")), 200).get("url").asText();
        String state = url.substring(url.indexOf("state=") + 6);
        // Un state de otra agenda o alterado no conecta nada.
        mvc.perform(get("/api/admin/google/callback").param("code", "abc").param("state", UUID.randomUUID() + ".00")).andExpect(status().isBadRequest());
        var vuelta = mvc.perform(get("/api/admin/google/callback").param("code", "abc").param("state", state)).andExpect(status().isFound()).andReturn();
        assertThat(vuelta.getResponse().getHeader("Location")).isEqualTo("/agendas/" + agenda);
        estado = leer(mvc.perform(get("/api/admin/agendas/" + agenda + "/google")), 200);
        assertThat(estado.get("conectado").asBoolean()).isTrue();
        assertThat(estado.get("cuenta").asText()).isEqualTo("responsable@example.test");
        String guardado = jdbc.sql("select google_refresco_cifrado from crm.agenda where id = ?").param(agenda).query(String.class).single();
        assertThat(guardado).startsWith("v1:").doesNotContain("refresco-falso");
        assertThat(mvc.perform(get("/api/admin/agendas/" + agenda)).andReturn().getResponse().getContentAsString()).doesNotContain("v1:").doesNotContain("refresco");

        google.ocupados.add(new Intervalo(MARTES_9, MARTES_930));
        assertThat(libres(agenda.toString())).doesNotContain(MARTES_9.toString()).contains(MARTES_930.toString());
        String cita = agendarPanel(agenda, "999999001", MARTES_930, 201).get("id").asText();
        assertThat(google.eventos).hasSize(1);
        assertThat(jdbc.sql("select google_evento_id from crm.cita where id = ?").param(UUID.fromString(cita)).query(String.class).single()).startsWith("ev-");
        leer(mvc.perform(post("/api/admin/citas/" + cita + "/cancelar")), 200);
        assertThat(google.eventos).isEmpty();
        assertThat(google.llamadas).contains("crear", "borrar");

        // Google caído: la agenda propia sigue siendo la base.
        google.caido = true;
        assertThat(libres(agenda.toString())).contains(MARTES_9.toString());
        assertThat(agendarPanel(agenda, "999999002", MARTES_9, 201).get("estado").asText()).isEqualTo("AGENDADA");
        google.caido = false;
        assertThat(leer(mvc.perform(delete("/api/admin/agendas/" + agenda + "/google")), 200).get("conectado").asBoolean()).isFalse();
        assertThat(jdbc.sql("select google_refresco_cifrado from crm.agenda where id = ?").param(agenda).query(String.class).optional().orElse(null)).isNull();
    }
}
