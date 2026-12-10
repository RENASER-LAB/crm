package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.DifusionConversacion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion.PlantillasFalsas;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.DifusionAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot.Resultado;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * Confirmar y enviar una difusión (spec 046, C-05) con la base real (H2) y el bot falso: el envío por tandas de 20, la
 * misma clave en cada reintento, la reprogramación por calendario, los rechazos definitivos y la plantilla que deja de estar
 * aprobada. AC-04 (lado CRM), AC-06 y AC-08.
 */
@Import(PruebasDeDifusion.class)
class EnviarDifusionesIT extends PruebaDeIntegracion {

    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID NUMERO = UUID.fromString("0199f000-0000-7000-8000-00000000c0a4");

    @Autowired ImportarLista importar;
    @Autowired ConfirmarDifusion confirmar;
    @Autowired EnviarDifusiones enviar;
    @Autowired DifusionConversacion.Falsa bot;
    @Autowired PlantillasFalsas plantillas;
    @Autowired com.renaser.crm.renaser_crm.conversationclient.InteresConversacion.Falsa interes;
    @Autowired com.renaser.crm.renaser_crm.invitaciones.OfertaDeInvitacion ofertas;

    @BeforeEach
    void preparar() {
        bot.limpiar();
        plantillas.aprobadas.clear();
        plantillas.aprobadas.add(new Aprobada("taller_abierto", "es", "MARKETING", "Hola {{1}} 👋 Te invitamos a {{2}}.", 2, List.of()));
    }

    UUID lista(String csv) {
        return importar.importar(PARAISO, "Lista", "clientes.csv", csv.getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
    }

    PedidoDeDifusion pedido(Fuentes fuentes) {
        return new PedidoDeDifusion(PARAISO, NUMERO, "taller_abierto", "es", Map.of("1", "{nombre}", "2", "nuestro taller"), "hola", fuentes);
    }

    PedidoDeDifusion pedido(UUID lista) {
        return pedido(new Fuentes(List.of(lista), false));
    }

    String listaDe(int n) {
        var csv = new StringBuilder("nombre,telefono,acepto\n");
        for (int i = 0; i < n; i++) {
            csv.append("Persona").append(i).append(",9").append(String.format("%08d", i)).append(",sí\n");
        }
        return csv.toString();
    }

    long envios(String where) {
        return jdbc.sql("select count(*) from crm.difusion_envio where " + where).query(Long.class).single();
    }

    Evento evento(String slug, boolean pago) {
        Evento e = crearEvento(slug, 15, 6);
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), e.getId(), "Campaña " + slug, "c" + Math.abs(slug.hashCode() % 1000000), ahora, ahora,
                pago ? "PAGO" : "GRATIS", pago ? new BigDecimal("30.00") : null, pago ? "PEN" : null, pago ? "https://pago.prueba" : null).update();
        return e;
    }

    void inscribir(Evento e, String tel, String nombre) {
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, ?, ?, 'REGISTRADO', ?, ?)")
                .params(id, e.getId(), nombre, tel, ahora, ahora).update();
        jdbc.sql("insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado, canal_origen, otorgado_en) values (?, ?, true, 'landing-v3', 'Acepto recibir mensajes', 'LANDING', ?)")
                .params(UUID.randomUUID(), id, Timestamp.from(Instant.parse("2026-10-01T12:00:00Z"))).update();
    }

    // ------------------------------------------------------------------ confirmar

    @Test
    @DisplayName("confirmar deja un envío PENDIENTE por persona, con su permiso, y no habla con el bot")
    void confirmarEncola() {
        UUID lista = lista("nombre,telefono,acepto\nAna Pérez,987654321,sí\nBeto,912345678,sí\nCarla,955555555,no\n");

        var c = confirmar.confirmar(pedido(lista), "clave-1", "CONSOLA");

        assertThat(c.publico()).isEqualTo(2);
        assertThat(envios("estado = 'PENDIENTE'")).isEqualTo(2);
        assertThat(bot.llamadas()).isEmpty();
        var fila = jdbc.sql("select origen, permiso_version, evidencia from crm.difusion_envio where telefono_normalizado = '+51987654321'")
                .query().singleRow();
        assertThat(fila).containsEntry("origen", "IMPORTADO_ACEPTO").containsEntry("permiso_version", "difusion-importada-v1");
        assertThat((String) fila.get("evidencia")).contains("clientes.csv").contains("\"fila\":\"2\"");
    }

    @Test
    @DisplayName("AC-06: confirmar otra vez con la misma clave no crea otra difusión ni otro envío")
    void ac06_confirmarDosVecesNoDuplica() {
        UUID lista = lista(listaDe(3));

        var uno = confirmar.confirmar(pedido(lista), "misma-clave", "CONSOLA");
        enviar.enviar(Instant.now());
        var dos = confirmar.confirmar(pedido(lista), "misma-clave", "CONSOLA");
        enviar.enviar(Instant.now());

        assertThat(dos.id()).isEqualTo(uno.id());
        assertThat(dos.publico()).isEqualTo(3);
        assertThat(jdbc.sql("select count(*) from crm.difusion").query(Long.class).single()).isEqualTo(1);
        assertThat(envios("1 = 1")).isEqualTo(3);
        assertThat(bot.llamadas()).hasSize(3);
    }

    @Test
    @DisplayName("sin clave, sin fuentes, sin público o con una plantilla no aprobada se rechaza")
    void rechazos() {
        UUID lista = lista(listaDe(1));
        assertThatThrownBy(() -> confirmar.confirmar(pedido(lista), " ", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("clave_requerida"));
        assertThatThrownBy(() -> confirmar.confirmar(pedido(new Fuentes(List.of(), false)), "k2", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("sin_fuentes"));
        UUID nadie = lista("telefono,acepto\n987654321,no\n");
        assertThatThrownBy(() -> confirmar.confirmar(pedido(nadie), "k3", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("sin_publico"));
        plantillas.aprobadas.clear();
        assertThatThrownBy(() -> confirmar.confirmar(pedido(lista), "k4", "CONSOLA"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("plantilla_no_aprobada"));
        assertThat(jdbc.sql("select count(*) from crm.difusion").query(Long.class).single()).isZero();
    }

    // ------------------------------------------------------------------ enviar

    @Test
    @DisplayName("AC-04: cada persona recibe su nombre, con la plantilla, la cuenta y el permiso con su evidencia")
    void ac04_cuerpoDelPedido() {
        UUID lista = lista("nombre,telefono,acepto,fecha_aceptacion\nAna Pérez,987654321,sí,3/11/2026\nSin Nombre,912345678,sí,\n");
        confirmar.confirmar(pedido(lista), "k", "CONSOLA");

        assertThat(enviar.enviar(Instant.now())).isEqualTo(2);

        var ana = bot.llamadas().stream().filter(s -> s.interlocutor().equals("51987654321")).findFirst().orElseThrow();
        assertThat(ana.cuentaId()).isEqualTo(NUMERO);
        assertThat(ana.nombre()).isEqualTo("Ana Pérez");
        assertThat(ana.plantilla().nombre()).isEqualTo("taller_abierto");
        assertThat(ana.plantilla().idioma()).isEqualTo("es");
        assertThat(ana.plantilla().variables()).containsEntry("1", "Ana").containsEntry("2", "nuestro taller");
        assertThat(ana.consentimiento().origen()).isEqualTo("IMPORTADO_ACEPTO");
        assertThat(ana.consentimiento().version()).isEqualTo("difusion-importada-v1");
        assertThat(ana.consentimiento().evidencia()).containsEntry("archivo", "clientes.csv").containsEntry("fila", "2")
                .containsEntry("fecha_aceptacion", "2026-11-03").containsEntry("marca_id", PARAISO.toString())
                .containsEntry("importado_por", "CONSOLA").containsKey("lista_id").containsKey("importado_en");
        var sinNombre = bot.llamadas().stream().filter(s -> s.interlocutor().equals("51912345678")).findFirst().orElseThrow();
        assertThat(sinNombre.plantilla().variables()).containsEntry("1", "Sin"); // tiene nombre: «Sin Nombre» → «Sin»
        assertThat(envios("estado = 'ENVIADO' and resultado = 'PLANTILLA'")).isEqualTo(2);
    }

    @Test
    @DisplayName("sin nombre en la lista, la variable {nombre} usa el texto de respaldo")
    void sinNombreUsaElRespaldo() {
        UUID lista = lista("telefono,acepto\n987654321,sí\n");
        confirmar.confirmar(pedido(lista), "k", "CONSOLA");

        enviar.enviar(Instant.now());

        assertThat(bot.llamadas().getFirst().plantilla().variables()).containsEntry("1", "hola");
    }

    @Test
    @DisplayName("con el respaldo {telefono}, quien no tiene nombre recibe su número nacional con espacios")
    void respaldoTelefono() {
        UUID lista = lista("telefono,acepto\n987654321,sí\n");
        var p = new PedidoDeDifusion(PARAISO, NUMERO, "taller_abierto", "es", Map.of("1", "{nombre}", "2", "x"), "{telefono}",
                new Fuentes(List.of(lista), false));
        confirmar.confirmar(p, "k", "CONSOLA");

        enviar.enviar(Instant.now());

        assertThat(bot.llamadas().getFirst().plantilla().variables()).containsEntry("1", "987 654 321");
    }

    @Test
    @DisplayName("tandas de 20 por vuelta: 25 personas salen 20 y luego 5")
    void tandasDeVeinte() {
        confirmar.confirmar(pedido(lista(listaDe(25))), "k", "CONSOLA");

        assertThat(enviar.enviar(Instant.now())).isEqualTo(20);
        assertThat(envios("estado = 'PENDIENTE'")).isEqualTo(5);
        assertThat(enviar.enviar(Instant.now())).isEqualTo(5);
        assertThat(envios("estado = 'ENVIADO'")).isEqualTo(25);
        assertThat(enviar.enviar(Instant.now())).isZero();
    }

    @Test
    @DisplayName("el bot caído deja todo PENDIENTE y al volver se pide con la misma clave sin duplicar")
    void botCaidoReintentaConLaMismaClave() {
        confirmar.confirmar(pedido(lista(listaDe(2))), "k", "CONSOLA");
        bot.fallarCon(new DifusionAlBot.NoDisponible("caído"));

        assertThat(enviar.enviar(Instant.now())).isZero();
        assertThat(envios("estado = 'PENDIENTE'")).isEqualTo(2);

        bot.fallarCon(null);
        assertThat(enviar.enviar(Instant.now())).isEqualTo(2);
        assertThat(bot.llamadas()).extracting(DifusionAlBot.Solicitud::difusionEnvioId).doesNotHaveDuplicates();
        var ids = jdbc.sql("select id from crm.difusion_envio").query(UUID.class).list();
        assertThat(bot.llamadas()).extracting(DifusionAlBot.Solicitud::difusionEnvioId).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    @DisplayName("un rechazo por calendario se reprograma en la fecha del bot y el reintento lleva la misma clave y el mismo cuerpo")
    void calendarioSeReprograma() {
        confirmar.confirmar(pedido(lista(listaDe(1))), "k", "CONSOLA");
        Instant ahora = Instant.now();
        Instant retry = ahora.plus(1, ChronoUnit.DAYS);
        bot.responderCon(new InteresAlBot.Respuesta(Resultado.RECHAZADO, "calendario_tope_diario", null, retry));

        assertThat(enviar.enviar(ahora)).isEqualTo(1);
        var fila = jdbc.sql("select estado, motivo, reintentar_desde from crm.difusion_envio").query().singleRow();
        assertThat(fila).containsEntry("estado", "PENDIENTE").containsEntry("motivo", "calendario_tope_diario");

        assertThat(enviar.enviar(ahora.plus(1, ChronoUnit.HOURS))).isZero(); // todavía no toca
        bot.limpiarRespuestas();
        assertThat(enviar.enviar(retry.plusSeconds(1))).isEqualTo(1);

        assertThat(bot.llamadas()).hasSize(2);
        assertThat(bot.llamadas().get(1).difusionEnvioId()).isEqualTo(bot.llamadas().get(0).difusionEnvioId());
        assertThat(bot.llamadas().get(1).consentimiento()).isEqualTo(bot.llamadas().get(0).consentimiento());
        assertThat(bot.llamadas().get(1).plantilla()).isEqualTo(bot.llamadas().get(0).plantilla());
        assertThat(envios("estado = 'ENVIADO'")).isEqualTo(1);
    }

    @Test
    @DisplayName("un rechazo definitivo (sin_permiso) o SUPRIMIDO queda NO_ENVIADO con su motivo y no se reintenta")
    void rechazosDefinitivos() {
        confirmar.confirmar(pedido(lista(listaDe(1))), "k", "CONSOLA");
        bot.responderCon(new InteresAlBot.Respuesta(Resultado.RECHAZADO, "sin_permiso", null));

        enviar.enviar(Instant.now());
        enviar.enviar(Instant.now());

        assertThat(bot.llamadas()).hasSize(1);
        assertThat(envios("estado = 'NO_ENVIADO' and resultado = 'RECHAZADO' and motivo = 'sin_permiso'")).isEqualTo(1);
    }

    @Test
    @DisplayName("un rechazo «postulante» del bot es definitivo y se cuenta en los motivos")
    void postulanteRechazadoPorElBot() {
        UUID id = confirmar.confirmar(pedido(lista(listaDe(2))), "k", "CONSOLA").id();
        bot.responderCon(new InteresAlBot.Respuesta(Resultado.RECHAZADO, "postulante", null));

        enviar.enviar(Instant.now());

        assertThat(consultas.detalle(id).motivos()).containsEntry("postulante", 2);
        assertThat(consultas.detalle(id).cifras().respondieron()).isNull();
    }

    @Autowired ConsultarDifusiones consultas;

    @Test
    @DisplayName("quien pidió la baja a mitad de la difusión no se le pide al bot: NO_ENVIADO por baja")
    void bajaAMitad() {
        confirmar.confirmar(pedido(lista(listaDe(2))), "k", "CONSOLA");
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51900000000', 'BAJA', 'prueba', ?)")
                .params(UUID.randomUUID(), Timestamp.from(Instant.now())).update();

        assertThat(enviar.enviar(Instant.now())).isEqualTo(1);

        assertThat(envios("estado = 'NO_ENVIADO' and motivo = 'baja'")).isEqualTo(1);
        assertThat(bot.llamadas()).extracting(DifusionAlBot.Solicitud::interlocutor).containsExactly("51900000001");
    }

    @Test
    @DisplayName("si la plantilla deja de estar aprobada, lo pendiente se cierra con ese motivo y no se le pide nada al bot")
    void plantillaPerdida() {
        confirmar.confirmar(pedido(lista(listaDe(5))), "k", "CONSOLA");
        plantillas.aprobadas.clear();

        assertThat(enviar.enviar(Instant.now())).isZero();

        assertThat(bot.llamadas()).isEmpty();
        assertThat(envios("estado = 'NO_ENVIADO' and motivo = 'plantilla_no_aprobada'")).isEqualTo(5);
    }

    @Test
    @DisplayName("si no se puede consultar la plantilla ahora, no se cierra nada: espera la siguiente vuelta")
    void plantillasNoConsultables() {
        confirmar.confirmar(pedido(lista(listaDe(2))), "k", "CONSOLA");
        var rota = new PlantillasFalsas() {
            @Override
            public List<Aprobada> de(UUID cuentaId) {
                throw new RechazoConCodigoException(503, "bot_no_disponible", "no");
            }
        };
        var sinConsulta = new EnviarDifusiones(difusionesJdbc, jsonDeDifusion, bot, interes, ofertas, new ElegirPlantilla(rota), 20);

        assertThat(sinConsulta.enviar(Instant.now())).isZero();

        assertThat(envios("estado = 'PENDIENTE'")).isEqualTo(2);
        assertThat(bot.llamadas()).isEmpty();
    }

    @Test
    @DisplayName("AC-08: inscritos de un evento gratuito y de uno de pago salen con INSCRITO_EVENTO y su consentimiento")
    void ac08_inscritosGratisYDePago() {
        inscribir(evento("taller-gratis", false), "+51911111111", "Gratis Uno");
        inscribir(evento("congreso-pago", true), "+51922222222", "Pago Dos");
        confirmar.confirmar(pedido(new Fuentes(List.of(), true)), "k", "CONSOLA");

        assertThat(enviar.enviar(Instant.now())).isEqualTo(2);

        assertThat(bot.llamadas()).allSatisfy(s -> {
            assertThat(s.consentimiento().origen()).isEqualTo("INSCRITO_EVENTO");
            assertThat(s.consentimiento().version()).isEqualTo("landing-v3");
            assertThat(s.consentimiento().texto()).isEqualTo("Acepto recibir mensajes");
            assertThat(s.consentimiento().aceptadoEn()).isEqualTo("2026-10-01T12:00:00Z");
            assertThat(s.consentimiento().evidencia()).containsKey("asistente_id");
        });
        assertThat(bot.llamadas()).extracting(s -> s.plantilla().variables().get("1")).containsExactlyInAnyOrder("Gratis", "Pago");
    }

    @Test
    @DisplayName("el programador nace apagado: sin RENASER_DIFUSIONES_HABILITADO no hay reloj que envíe")
    void elProgramadorNaceApagado() {
        assertThat(contexto.getBeansOfType(ProgramadorDifusiones.class)).isEmpty();
    }

    @Autowired org.springframework.context.ApplicationContext contexto;
    @Autowired com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc difusionesJdbc;
    @Autowired com.renaser.crm.renaser_crm.difusiones.infraestructura.JsonDeDifusion jsonDeDifusion;
}
