package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.DifusionConversacion;
import com.renaser.crm.renaser_crm.conversationclient.InteresConversacion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion.PlantillasFalsas;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/**
 * La plantilla {@code invitacion_evento} en una difusión (spec 046, C-08): pide el evento, y sale por {@code /v1/interes}
 * con la campaña del evento y la evidencia del permiso, no por {@code /v1/difusion}.
 */
@Import(PruebasDeDifusion.class)
@TestPropertySource(properties = {"renaser.difusiones.habilitado=true", "renaser.difusiones.intervalo-ms=3600000"})
class DifusionInvitacionIT extends PruebaDeIntegracion {

    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID NUMERO = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    @Autowired ImportarLista importar;
    @Autowired ConfirmarDifusion confirmar;
    @Autowired VistaPreviaDeDifusion vistaPrevia;
    @Autowired EnviarDifusiones enviar;
    @Autowired DifusionConversacion.Falsa difusion;
    @Autowired InteresConversacion.Falsa interes;
    @Autowired PlantillasFalsas plantillas;

    @BeforeEach
    void preparar() {
        difusion.limpiar();
        interes.limpiar();
        plantillas.aprobadas.clear();
        plantillas.aprobadas.add(new Aprobada("invitacion_evento", "es", "MARKETING",
                "Hola {{1}} 👋 Te invitamos a {{2}}, el {{3}}.", 3, List.of("Sí, inscribirme", "Ahora no")));
    }

    UUID lista() {
        return importar.importar(PARAISO, "Lista", "clientes.csv",
                "nombre,telefono,acepto\nAna Pérez,987654321,sí\n".getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
    }

    Evento evento(String slug, boolean pago, boolean conCampana) {
        Evento e = crearEvento(slug, 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        if (conCampana) {
            Timestamp ahora = Timestamp.from(Instant.now());
            jdbc.sql("""
                    insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                      acceso, precio, moneda, enlace_pago)
                    values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                    """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "cod-" + slug, ahora, ahora,
                    pago ? "PAGO" : "GRATIS", pago ? new BigDecimal("30.00") : null, pago ? "PEN" : null, pago ? "https://pago.prueba" : null).update();
        }
        return e;
    }

    PedidoDeDifusion pedido(UUID lista, UUID eventoId) {
        return new PedidoDeDifusion(PARAISO, NUMERO, "invitacion_evento", "es", Map.of(), null,
                new Fuentes(List.of(lista), false), eventoId);
    }

    @Test
    @DisplayName("invitacion_evento sin eventoId: 409 evento_requerido, en la vista previa y al confirmar")
    void sinEventoEs409() {
        UUID lista = lista();

        assertThatThrownBy(() -> vistaPrevia.de(pedido(lista, null)))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(409);
                    assertThat(e.getCodigo()).isEqualTo("evento_requerido");
                });
        assertThatThrownBy(() -> confirmar.confirmar(pedido(lista, null), "k", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("evento_requerido"));
        assertThat(jdbc.sql("select count(*) from crm.difusion").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("el evento debe tener campaña activa con código y un día por delante, como en las invitaciones (409)")
    void eventoSinCampanaOSinDia() {
        UUID lista = lista();
        Evento sinCampana = evento("sin-campana", false, false);
        Evento sinDia = crearEvento("sin-dia", 15, 6);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en, acceso)
                values (?, ?, 'c', 'cod-sin-dia', 'ACTIVA', 'prueba', ?, ?, 'GRATIS')
                """).params(UUID.randomUUID(), sinDia.getId(), Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();

        assertThatThrownBy(() -> confirmar.confirmar(pedido(lista, sinCampana.getId()), "k1", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(409);
                    assertThat(e.getCodigo()).isEqualTo("sin_campana_activa");
                });
        assertThatThrownBy(() -> confirmar.confirmar(pedido(lista, sinDia.getId()), "k2", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("sin_dia"));
    }

    @Test
    @DisplayName("con eventoId, quien ya está inscrito en ese evento no entra y se cuenta en fuera.inscritos; sin eventoId no se excluye")
    void inscritosEnElEventoQuedanFuera() {
        Evento e = evento("evento-lleno", false, true);
        UUID lista = importar.importar(PARAISO, "L", "l.csv",
                "telefono,acepto\n987654321,sí\n912345678,sí\n".getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'Ya', '+51987654321', 'REGISTRADO', ?, ?)")
                .params(UUID.randomUUID(), e.getId(), ahora, ahora).update();

        var con = vistaPrevia.de(pedido(lista, e.getId()));
        assertThat(con.publico()).isEqualTo(1);
        assertThat(con.fuera().inscritos()).isEqualTo(1);

        plantillas.aprobadas.add(new Aprobada("taller_abierto", "es", "MARKETING", "Hola {{1}}", 1, List.of()));
        var sin = vistaPrevia.de(new PedidoDeDifusion(PARAISO, NUMERO, "taller_abierto", "es", Map.of("1", "{nombre}"), "hola",
                new Fuentes(List.of(lista), false), e.getId()));
        assertThat(sin.publico()).isEqualTo(2);
        assertThat(sin.fuera().inscritos()).isZero();
    }

    @Test
    @DisplayName("la vista previa muestra la plantilla con el nombre, el evento y el día")
    void vistaPreviaConEvento() {
        Evento e = evento("taller-gratis", false, true);

        var v = vistaPrevia.de(pedido(lista(), e.getId()));

        assertThat(v.publico()).isEqualTo(1);
        assertThat(v.ejemplo()).startsWith("Hola Ana 👋 Te invitamos a Evento taller-gratis, el ");
    }

    @Test
    @DisplayName("con eventoId la petición va a /v1/interes con el código de la campaña y la evidencia, y no a /v1/difusion")
    void sale_por_interes() {
        Evento e = evento("congreso-pago", true, true);
        confirmar.confirmar(pedido(lista(), e.getId()), "k", "CONSOLA");

        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);

        assertThat(difusion.llamadas()).isEmpty();
        assertThat(interes.llamadas()).hasSize(1);
        var s = interes.llamadas().getFirst();
        assertThat(s.cuentaId()).isEqualTo(NUMERO);
        assertThat(s.interlocutor()).isEqualTo("51987654321");
        assertThat(s.nombre()).isEqualTo("Ana Pérez");
        assertThat(s.eventos()).singleElement().satisfies(o -> {
            assertThat(o.eventoId()).isEqualTo(e.getId());
            assertThat(o.campanaCodigo()).isEqualTo("cod-congreso-pago");
            assertThat(o.etapa()).isEqualTo("DATOS");
            assertThat(o.precio()).isEqualTo("S/ 30.00");
        });
        assertThat(s.plantilla().nombre()).isEqualTo("invitacion_evento");
        assertThat(s.plantilla().variables()).containsEntry("1", "Ana").containsEntry("2", "Evento congreso-pago").containsKey("3");
        assertThat(s.textoNormal()).startsWith("Hola Ana 👋");
        assertThat(s.consentimiento().origen()).isEqualTo("IMPORTADO_ACEPTO");
        assertThat(s.consentimiento().version()).isEqualTo("difusion-importada-v1");
        assertThat(s.consentimiento().evidencia()).containsEntry("archivo", "clientes.csv").containsEntry("fila", "2")
                .containsEntry("marca_id", PARAISO.toString());
        var envioId = jdbc.sql("select id from crm.difusion_envio").query(UUID.class).single();
        assertThat(s.interesMensajeId()).isEqualTo(envioId);
        assertThat(jdbc.sql("select count(*) from crm.difusion_envio where estado = 'ENVIADO'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("un inscrito de un evento anterior sale con INSCRITO_EVENTO y el asistente en la evidencia")
    void inscritoSaleConSuEvidencia() {
        Evento anterior = evento("taller-anterior", false, true);
        UUID asistente = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'Luz', '+51911111111', 'REGISTRADO', ?, ?)")
                .params(asistente, anterior.getId(), ahora, ahora).update();
        jdbc.sql("insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado, canal_origen, otorgado_en) values (?, ?, true, 'landing-v3', 'Acepto recibir mensajes', 'LANDING', ?)")
                .params(UUID.randomUUID(), asistente, Timestamp.from(Instant.parse("2026-10-01T12:00:00Z"))).update();
        Evento nuevo = evento("evento-nuevo", false, true);
        var p = new PedidoDeDifusion(PARAISO, NUMERO, "invitacion_evento", "es", Map.of(), null, new Fuentes(List.of(), true), nuevo.getId());

        confirmar.confirmar(p, "k", "CONSOLA");
        enviar.enviar(Instant.now());

        var s = interes.llamadas().stream().filter(x -> x.interlocutor().equals("51911111111")).findFirst().orElseThrow();
        assertThat(s.eventos().getFirst().campanaCodigo()).isEqualTo("cod-evento-nuevo");
        assertThat(s.consentimiento().origen()).isEqualTo("INSCRITO_EVENTO");
        assertThat(s.consentimiento().version()).isEqualTo("landing-v3");
        assertThat(s.consentimiento().aceptadoEn()).isEqualTo("2026-10-01T12:00:00Z");
        assertThat(s.consentimiento().evidencia()).containsEntry("asistente_id", asistente.toString());
    }

    @Test
    @DisplayName("el reintento sale con la misma clave; si la campaña ya no está activa, ese envío se cierra sin pedirle nada al bot")
    void reintentoYCampanaCerrada() {
        Evento e = evento("evento", false, true);
        confirmar.confirmar(pedido(lista(), e.getId()), "k", "CONSOLA");
        interes.fallarCon(new com.renaser.crm.renaser_crm.shared.ports.InteresAlBot.NoDisponible("caído"));
        assertThat(enviar.enviar(Instant.now())).isZero();
        interes.fallarCon(null);
        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);
        assertThat(interes.llamadas()).hasSize(1);

        Evento otro = evento("otro", false, true);
        confirmar.confirmar(new PedidoDeDifusion(PARAISO, NUMERO, "invitacion_evento", "es", Map.of(), null,
                new Fuentes(List.of(lista()), false), otro.getId()), "k-2", "CONSOLA");
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where evento_id = ?").param(otro.getId()).update();
        enviar.enviar(Instant.now());
        assertThat(interes.llamadas()).hasSize(1);
        assertThat(jdbc.sql("select count(*) from crm.difusion_envio where motivo = 'sin_campana_activa'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("por la API: el body acepta eventoId; sin él, 409 evento_requerido")
    void porLaApi() throws Exception {
        Evento e = evento("api", false, true);
        UUID lista = lista();
        String sinEvento = """
                {"marcaId":"%s","cuentaId":"%s","plantilla":"invitacion_evento","idioma":"es","variables":{},
                 "fuentes":{"listas":["%s"],"inscritosAnteriores":false}}""".formatted(PARAISO, NUMERO, lista);
        mvc.perform(post("/api/admin/difusiones/vista-previa").contentType(MediaType.APPLICATION_JSON).content(sinEvento))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("evento_requerido"));
        String conEvento = sinEvento.replace("\"variables\":{},", "\"variables\":{},\"eventoId\":\"" + e.getId() + "\",");
        mvc.perform(post("/api/admin/difusiones").header("Idempotency-Key", "api-1").contentType(MediaType.APPLICATION_JSON).content(conEvento))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.publico").value(1));
    }
}
