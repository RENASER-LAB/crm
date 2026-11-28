package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.application.MensajeriaSalienteImpl;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.CloudApiWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ClaveDeEnvio;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.time.Instant;
import java.util.UUID;

/**
 * T044 (US6): inventario de todo lo que en Java puede mandar un WhatsApp y prueba de que todo
 * pasa por un único puerto de salida. Es la condición para el routing por número (LEGADO / SOMBRA
 * / NUEVO…): si existiera un segundo camino hacia Meta, cambiar de dueño un número dejaría un
 * emisor olvidado enviando por su cuenta.
 *
 * <p>Si esta prueba falla porque aparece un emisor nuevo, no basta con añadirlo a la lista:
 * hay que comprobar que sale por {@link MensajeriaSaliente} y que el routing de T045 lo cubre.
 */
class EmisorUnicoIT extends PruebaDeIntegracion {
    private static final String RAIZ = "com.renaser.crm.renaser_crm";
    private static final JavaClasses CLASES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(RAIZ);

    /**
     * Quién pide envíos al puerto único: el inventario de emisores del CRM. El bot de Spring
     * ({@code PuenteAgente}, {@code MenuDelBot}, {@code RecordatorioInscripcion}) se quitó: las
     * respuestas automáticas las manda el bot de {@code conversation-service}.
     */
    static final Set<String> EMISORES = Set.of(
            RAIZ + ".api.RespuestaConsola",                     // respuesta manual desde /conversaciones
            RAIZ + ".scheduling.application.EnvioEjecutor",     // agenda: confirmación, recordatorios, QR, encuesta
            RAIZ + ".scheduling.application.EnvioDePasoConRespaldo", // agenda: el paso libre con respaldo de la bienvenida (specs/019) y de la lección (spec 044), solo vía EnvioEjecutor
            RAIZ + ".scheduling.application.EnvioLeccion",     // agenda: el audio de una lección, aparte del texto (spec 044), solo vía EnvioEjecutor
            RAIZ + ".leccion.aplicacion.EntregarLeccionesPendientes", // lecciones (spec 044, FR-21): el audio pendiente cuando la persona responde, con la ventana abierta
            RAIZ + ".pagos.aplicacion.Devoluciones",            // cupos (specs/023): disculpas por el pago devuelto, solo con ventana abierta
            RAIZ + ".conversationclient.AvisosDeCupos");        // cupos (specs/023): reserva vencida y oferta de la lista de espera

    @Autowired ApplicationContext contexto;

    private static Set<String> origenes(Predicate<JavaMethodCall> llamada) {
        Set<String> clases = new TreeSet<>();
        CLASES.forEach(c -> c.getMethodCallsFromSelf().stream().filter(llamada)
                .forEach(m -> clases.add(m.getOriginOwner().getName().replaceAll("\\$.*", ""))));
        return clases;
    }

    private static boolean haciaPuerto(JavaMethodCall m, Class<?> puerto) {
        return m.getTargetOwner().isAssignableTo(puerto);
    }

    @Test
    void todosLosEmisoresPidenElEnvioAlPuertoUnico() {
        assertThat(origenes(m -> haciaPuerto(m, MensajeriaSaliente.class) && m.getName().equals("enviar")))
                .containsExactlyInAnyOrderElementsOf(EMISORES);
    }

    @Test
    void soloElPuertoUnicoHablaConElGatewayDelCanal() {
        Set<String> llaman = origenes(m -> haciaPuerto(m, WhatsAppGateway.class) && m.getName().startsWith("send"));
        assertThat(llaman).containsExactly(MensajeriaSalienteImpl.class.getName());
        // Y dentro, solo desde el despacho: ahí se elegirá el dueño del número (T045).
        Set<String> metodos = new TreeSet<>();
        CLASES.get(MensajeriaSalienteImpl.class).getMethodCallsFromSelf().stream()
                .filter(m -> haciaPuerto(m, WhatsAppGateway.class) && m.getName().startsWith("send"))
                .forEach(m -> metodos.add(m.getOrigin().getName()));
        assertThat(metodos).containsExactlyInAnyOrder("despachar", "enviarInteractivo", "enviarUbicacionAdjunta");
    }

    @Test
    void soloElGatewayDeMetaConoceLasUrlsDeEnvio() {
        Set<String> urls = origenes(m -> m.getTargetOwner().isEquivalentTo(MetaProperties.class)
                && Set.of("urlMensajes", "urlMedia").contains(m.getName()));
        assertThat(urls).containsExactly(CloudApiWhatsAppGateway.class.getName());
        Set<String> construyen = new TreeSet<>();
        CLASES.forEach(c -> c.getConstructorCallsFromSelf().stream()
                .filter(k -> k.getTargetOwner().isAssignableTo(WhatsAppGateway.class))
                .forEach(k -> construyen.add(k.getOriginOwner().getName())));
        assertThat(construyen).containsExactly(RAIZ + ".whatsapp.config.CanalConfig");
    }

    @Test
    void elContextoTieneUnSoloPuertoYUnSoloGateway() {
        assertThat(contexto.getBeansOfType(MensajeriaSaliente.class)).hasSize(1);
        assertThat(contexto.getBeansOfType(WhatsAppGateway.class)).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void porDefectoNoHayRuteoYTodoNumeroEsLegado() {
        // Sin renaser.conversacion.envios.habilitado no existe RutaDeSalida: producción no cambia.
        assertThat(contexto.getBeansOfType(RutaDeSalida.class)).isEmpty();
    }

    static final String NUMERO = "1000000000001";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000201");
    static final String TOKEN = "credencial-ficticia-envios-2026";

    static void configurarFase(DynamicPropertyRegistry r, String fase) {
        r.add("renaser.meta.phone-number-id", () -> NUMERO);
        r.add("renaser.conversacion.envios.habilitado", () -> "true");
        r.add("renaser.conversacion.envios.base-url", ServicioConversacionFalso::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
        r.add("renaser.conversacion.envios.permitir-http-local", () -> "true");
        r.add("renaser.conversacion.envios.numeros", () -> """
                [{"phone_number_id":"%s","account_id":"%s","fase":"%s"}]""".formatted(NUMERO, CUENTA, fase));
    }

    /** NUEVO: Java no llama a Meta; entrega la solicitud estable al servicio de conversación. */
    @Nested
    @Import(BaseIntegracion.ConfiguracionDePrueba.class)
    class EnFaseNueva {
        @DynamicPropertySource
        static void fase(DynamicPropertyRegistry r) { configurarFase(r, "NUEVO"); }

        @Autowired MensajeriaSaliente mensajeria;
        @Autowired WhatsAppGateway gateway;
        @Autowired ApplicationContext propio;

        @BeforeEach
        void limpiar() {
            ServicioConversacionFalso.limpiar();
            ((GatewayGrabador) gateway).limpiar();
        }

        @Test
        void nuncaLlegaAlGatewayYUnReprocesoNoDuplica() {
            assertThat(propio.getBean(RutaDeSalida.class).fase()).isEqualTo(RutaDeSalida.Fase.NUEVO);
            ResultadoEnvio r = ClaveDeEnvio.enTurno("wamid.entrante.1", () -> mensajeria.enviar(
                    PeticionEnvio.texto(null, "+51999999301", "Hola, ¿en qué te ayudo?", OrigenEnvio.MENU)));
            assertThat(r.estado()).isEqualTo(ResultadoEnvio.Estado.ENVIADO);
            assertThat(r.providerMessageId()).startsWith("wamid.nuevo.");
            var recibida = ServicioConversacionFalso.RECIBIDAS.getFirst();
            assertThat(recibida.autorizacion()).isEqualTo("Bearer " + TOKEN);
            assertThat(recibida.modo()).isNull();
            assertThat(recibida.cuerpo()).contains("\"origin\":\"RESPUESTA\"", "wamid.entrante.1", recibida.idempotencyKey());
            // El mismo mensaje entrante procesado otra vez: misma clave, el servicio no lo duplica.
            ResultadoEnvio otra = ClaveDeEnvio.enTurno("wamid.entrante.1", () -> mensajeria.enviar(
                    PeticionEnvio.texto(null, "+51999999301", "Hola, ¿en qué te ayudo?", OrigenEnvio.MENU)));
            // Reprocesado más tarde difiere en fechas: 409 y no sale; en el mismo milisegundo, mismo envío.
            assertThat(otra.salio() ? otra.providerMessageId() : "conflicto").isIn(r.providerMessageId(), "conflicto");
            assertThat(ServicioConversacionFalso.RECIBIDAS).extracting(ServicioConversacionFalso.Recibida::idempotencyKey)
                    .containsOnly(recibida.idempotencyKey());
            assertThat(((GatewayGrabador) gateway).envios()).isEmpty();
        }

        @Test
        void agendaConPinEsDosSolicitudesYReintentarDevuelveLoMismo() {
            PeticionEnvio p = PeticionEnvio.texto(null, "+51999999302", "Te esperamos mañana", OrigenEnvio.MENU)
                    .conClave("agenda:prueba-1", Instant.parse("2026-10-05T14:00:00Z"));
            p = PeticionEnvio.textoConUbicacion(null, p.telefono(), p.texto(), new PeticionEnvio.Ubicacion(-16.4, -71.5, "Auditorio"),
                    OrigenEnvio.MENU).conClave(p.clave(), p.momento());
            ResultadoEnvio a = mensajeria.enviar(p);
            ResultadoEnvio b = mensajeria.enviar(p);
            assertThat(a.providerMessageId()).isEqualTo(b.providerMessageId());
            assertThat(ServicioConversacionFalso.RECIBIDAS).hasSize(4);
            assertThat(ServicioConversacionFalso.RECIBIDAS.get(1).cuerpo()).contains("\"type\":\"location\"");
            assertThat(((GatewayGrabador) gateway).envios()).isEmpty();
        }

        @Test
        void laBajaGanaYUnServicioCaidoDejaElEnvioDiferido() {
            jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51999999303', 'BAJA', 'PRUEBA', ?)")
                    .params(UUID.randomUUID(), java.sql.Timestamp.from(Instant.now())).update();
            ResultadoEnvio baja = mensajeria.enviar(PeticionEnvio.texto(null, "+51999999303", "hola", OrigenEnvio.MENU));
            assertThat(baja.estado()).isEqualTo(ResultadoEnvio.Estado.SUPRIMIDO);
            ServicioConversacionFalso.forzar = 503;
            ResultadoEnvio caido = mensajeria.enviar(PeticionEnvio.texto(null, "+51999999305", "hola", OrigenEnvio.MENU));
            assertThat(caido.estado()).isEqualTo(ResultadoEnvio.Estado.DIFERIDO);
            assertThat(ServicioConversacionFalso.RECIBIDAS).hasSize(1);
            assertThat(((GatewayGrabador) gateway).envios()).isEmpty();
        }
    }

    /** SOMBRA: sale por Meta como siempre y se refleja al servicio nuevo, que no envía. */
    @Nested
    @Import(BaseIntegracion.ConfiguracionDePrueba.class)
    class EnFaseSombra {
        @DynamicPropertySource
        static void fase(DynamicPropertyRegistry r) { configurarFase(r, "SOMBRA"); }

        @Autowired MensajeriaSaliente mensajeria;
        @Autowired WhatsAppGateway gateway;

        @Test
        void saleUnaVezPorMetaYSeReflejaSinAfectarAlEnvio() {
            ServicioConversacionFalso.limpiar();
            ((GatewayGrabador) gateway).limpiar();
            ResultadoEnvio r = mensajeria.enviar(PeticionEnvio.texto(null, "+51999999311", "hola", OrigenEnvio.MENU));
            assertThat(r.estado()).isEqualTo(ResultadoEnvio.Estado.ENVIADO);
            assertThat(((GatewayGrabador) gateway).envios()).hasSize(1);
            assertThat(ServicioConversacionFalso.RECIBIDAS).hasSize(1);
            assertThat(ServicioConversacionFalso.RECIBIDAS.getFirst().modo()).isEqualTo("SOMBRA");
            ServicioConversacionFalso.forzar = 500;
            assertThat(mensajeria.enviar(PeticionEnvio.texto(null, "+51999999312", "hola", OrigenEnvio.MENU)).estado())
                    .isEqualTo(ResultadoEnvio.Estado.ENVIADO);
            assertThat(((GatewayGrabador) gateway).envios()).hasSize(2);
        }
    }
}
