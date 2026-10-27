package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * Aceptación de la bienvenida al confirmarse (specs/019), con el dominio real, la agenda real y el despachador real:
 * se arma la bienvenida por la API de la consola, la persona paga (Hotmart) o confirma (gratuito) y se mira qué sale
 * por el canal, en qué orden y cuántas veces. El reloj no se mueve: se adelanta la agenda conservando el orden.
 *
 * <p>La ventana de 24 h la decide {@link Ventana}: abierta salvo en el caso que la cierra.
 */
@Import({BienvenidaAlConfirmarseIT.CanalGrabado.class, BienvenidaAlConfirmarseIT.Ventana.class})
@PostgresDisponible
@TestPropertySource(properties = {
        "renaser.gestion-eventos=true",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class BienvenidaAlConfirmarseIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987000444";
    private static final byte[] VIDEO = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 1};
    static final AtomicBoolean VENTANA_ABIERTA = new AtomicBoolean(true);

    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService estados;
    @Autowired private RegistroMessagingContext registro;
    @Autowired private DominioMessagingContextSource dominio;
    @Autowired private EnvioWorker worker;
    @Autowired private WhatsAppGateway gateway;
    @Autowired private CampanaRepository campanas;
    @Autowired private AtribucionSink atribuciones;

    private GatewayGrabador canal;
    private Evento evento;
    private LocalDate fecha;

    @BeforeEach
    void preparar() {
        registro.leerDelDominio(dominio);
        canal = (GatewayGrabador) gateway;
        canal.limpiar();
        canal.fallarMedios(0);
        VENTANA_ABIERTA.set(true);
        evento = crearEvento("evento-gratis", 15, 6);
        fecha = LocalDate.now(zona).plusDays(3);
        crearDia(evento, fecha, LocalTime.of(18, 0), LocalTime.of(21, 0));
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
        VENTANA_ABIERTA.set(true);
    }

    // ------------------------------------------------------------------ AC-01, AC-05: evento de pago

    @Test
    void ac01AlPagarLlegaElVideoYElTextoDeSuCampanaEnOrdenYUnaSolaVez() throws Exception {
        Campana campana = campana("Facebook");
        bienvenida("campana/" + campana.getId(), "ANTES_DE_LA_ENTRADA",
                paso(1, "VIDEO", "Mira este video", subir("VIDEO", "v.mp4", "video/mp4", VIDEO), "bienvenida_video"),
                texto(2, "¡Te esperamos!"));
        UUID ana = inscribir(true);
        atribuir(ana, campana);
        despachar(reloj.instant());

        pagar("PAGO-B1");
        List<String> salio = despachar(reloj.instant());

        assertThat(salio).containsExactly("MEDIO_VIDEO", "TEXTO");
        assertThat(canal.envios().getFirst().params().getFirst()).contains("/archivos/bienvenida?clave=bienvenidas");
        assertThat(canal.envios().getFirst().params().get(1)).isEqualTo("Mira este video");
        assertThat(canal.envios().get(1).params()).containsExactly("¡Te esperamos!");

        // AC-05: el aviso repetido y otra confirmación no repiten la bienvenida.
        pagar("PAGO-B1");
        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");
        assertThat(despachar(reloj.instant())).isEmpty();
        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO");
        // La entrada sigue a su hora de siempre, después de la bienvenida.
        assertThat(plantillas(despachar(en(fecha.minusDays(1), 18, 0)))).contains("entrada_evento");
    }

    @Test
    void conElOrdenDespuesDeLaEntradaLaBienvenidaSaleDetrasDelQr() throws Exception {
        bienvenida("evento/" + evento.getId(), "DESPUES_DE_LA_ENTRADA",
                paso(1, "IMAGEN", "Tu flyer", subir("IMAGEN", "f.png", "image/png", PNG), null), texto(2, "¡Nos vemos!"));
        UUID ana = inscribir(true);
        despachar(reloj.instant());

        pagar("PAGO-B2");
        assertThat(despachar(reloj.instant())).as("al pagar todavía no: va detrás de la entrada").isEmpty();

        assertThat(despachar(en(fecha.minusDays(1), 18, 2)))
                .containsSubsequence("PLANTILLA_IMAGEN", "MEDIO_IMAGEN", "TEXTO");
        assertThat(canal.plantillasEnOrden()).contains("entrada_evento");
        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO");
    }

    // ------------------------------------------------------------------ AC-02, AC-03: evento gratuito

    @Test
    void ac02AlConfirmarEnUnGratuitoLleganLaImagenYLaFelicitacion() throws Exception {
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA",
                paso(1, "IMAGEN", null, subir("IMAGEN", "f.png", "image/png", PNG), null), texto(2, "¡Felicitaciones!"));
        UUID ana = inscribir(false);
        despachar(reloj.instant());

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despachar(reloj.instant())).containsExactly("MEDIO_IMAGEN", "TEXTO");
        assertThat(canal.envios().get(1).params()).containsExactly("¡Felicitaciones!");
    }

    @Test
    void ac03QuienVinoDeUnaCampanaSinLaSuyaRecibeLaDelEvento() throws Exception {
        Campana conLaSuya = campana("Instagram");
        Campana sinLaSuya = campana("TikTok");
        bienvenida("campana/" + conLaSuya.getId(), "ANTES_DE_LA_ENTRADA", texto(1, "Hola de Instagram"));
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA", texto(1, "Hola del evento"));
        UUID ana = inscribir(false);
        atribuir(ana, sinLaSuya);
        despachar(reloj.instant());

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despachar(reloj.instant())).containsExactly("TEXTO");
        assertThat(canal.envios().getFirst().params()).containsExactly("Hola del evento");
    }

    // ------------------------------------------------------------------ AC-04: ventana cerrada

    @Test
    void ac04ConLaVentanaCerradaSaleLaPlantillaDeRespaldoYSinPlantillaElPasoQuedaSuprimido() throws Exception {
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA",
                paso(1, "VIDEO", "Mira", subir("VIDEO", "v.mp4", "video/mp4", VIDEO), "bienvenida_video"),
                texto(2, "Sin respaldo"), texto(3, "Tampoco"));
        UUID ana = inscribir(true);
        despachar(reloj.instant());
        VENTANA_ABIERTA.set(false);

        pagar("PAGO-B4");

        assertThat(despachar(reloj.instant())).containsExactly("PLANTILLA_MEDIO_VIDEO");
        assertThat(canal.plantillasEnOrden()).containsExactly("bienvenida_video");
        assertThat(canal.envios().getFirst().params()).containsExactly("Ana Quispe", evento.getNombre());
        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=ENVIADO", "bienvenida:2=SUPRIMIDO",
                "bienvenida:3=SUPRIMIDO");
        assertThat(motivoDe(ana, "bienvenida:2")).startsWith("VENTANA_CERRADA_SIN_PLANTILLA");
    }

    // ------------------------------------------------------------------ AC-06: falla del canal

    @Test
    void ac06SiElVideoFallaSeReintentaYElTextoSiguienteSaleIgual() throws Exception {
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA",
                paso(1, "VIDEO", null, subir("VIDEO", "v.mp4", "video/mp4", VIDEO), null), texto(2, "Hola"));
        UUID ana = inscribir(false);
        despachar(reloj.instant());
        canal.fallarMedios(1);

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despachar(reloj.instant())).containsExactly("TEXTO");
        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=PENDIENTE", "bienvenida:2=ENVIADO");
        // El reintento (la fila vuelve a la cola media hora después).
        assertThat(despachar(reloj.instant().plus(Duration.ofMinutes(31)))).containsExactly("MEDIO_VIDEO");
        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=ENVIADO", "bienvenida:2=ENVIADO");
    }

    @Test
    void ac06AgotadosLosReintentosElPasoQuedaFallidoConSuMotivo() throws Exception {
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA",
                paso(1, "VIDEO", null, subir("VIDEO", "v.mp4", "video/mp4", VIDEO), null));
        UUID ana = inscribir(true);
        despachar(reloj.instant());
        canal.fallarMedios(100);

        pagar("PAGO-B6");
        for (int i = 0; i < 6; i++) {
            despachar(reloj.instant().plus(Duration.ofMinutes(31L * (i + 1))));
        }

        assertThat(filasDeBienvenida(ana)).containsExactly("bienvenida:1=FALLIDO");
        assertThat(motivoDe(ana, "bienvenida:1")).contains("500");
    }

    // ------------------------------------------------------------------ AC-07, AC-08, AC-10

    @Test
    void ac07SiElEventoYaTerminoNoHayBienvenidaNiDePagoNiGratis() throws Exception {
        bienvenida("evento/" + evento.getId(), "ANTES_DE_LA_ENTRADA", texto(1, "Hola"));
        UUID dePago = inscribir(true);
        UUID gratis = asistentes.save(com.renaser.crm.renaser_crm.attendee.Asistente.registrar(evento.getId(),
                "Luis Mamani", "+51987000445", null, reloj.instant())).getId();
        despachar(reloj.instant());
        // El evento pasa a ser de anteayer: pagan o confirman tarde, sobre un mensaje viejo.
        jdbc.sql("update crm.dia_evento set fecha = ? where evento_id = ?")
                .params(LocalDate.now(zona).minusDays(2), evento.getId()).update();

        pagar("PAGO-B7");
        estados.confirmar(gratis, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despachar(reloj.instant())).doesNotContain("TEXTO");
        assertThat(filasDeBienvenida(dePago)).isEmpty();
        assertThat(filasDeBienvenida(gratis)).isEmpty();
    }

    @Test
    void ac08QuienSeDaDeBajaAntesDelEnvioNoRecibeNada() throws Exception {
        bienvenida("evento/" + evento.getId(), "DESPUES_DE_LA_ENTRADA", texto(1, "Hola"));
        UUID ana = inscribir(true);
        despachar(reloj.instant());
        pagar("PAGO-B8");

        estados.darDeBaja(ana, "prueba", "pidió la baja");

        assertThat(despachar(en(fecha, 23, 0))).doesNotContain("TEXTO");
        assertThat(filasDeBienvenida(ana)).isNotEmpty().allMatch(f -> f.endsWith("=CANCELADO"));
    }

    @Test
    void ac10SinBienvenidaTodoSigueIgualQueHoy() throws Exception {
        UUID ana = inscribir(false);
        assertThat(plantillas(despachar(reloj.instant()))).containsExactly("confirmacion_inscripcion");

        estados.confirmar(ana, null, "prueba", "BOTON_CONFIRMO");

        assertThat(despachar(reloj.instant())).isEmpty();
        assertThat(filasDeBienvenida(ana)).isEmpty();
    }

    // ------------------------------------------------------------------ utilidades

    private void bienvenida(String ruta, String orden, String... pasos) throws Exception {
        mvc.perform(put("/api/admin/bienvenidas/" + ruta).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orden\":\"" + orden + "\",\"pasos\":[" + String.join(",", pasos) + "]}"))
                .andExpect(status().isOk());
    }

    private static String paso(int posicion, String tipo, String texto, String archivo, String respaldo) {
        return "{\"posicion\":%d,\"tipo\":\"%s\",\"texto\":%s,\"archivo\":%s,\"plantillaRespaldo\":%s}".formatted(
                posicion, tipo, texto == null ? "null" : "\"" + texto + "\"", archivo,
                respaldo == null ? "null" : "\"" + respaldo + "\"");
    }

    private static String texto(int posicion, String texto) {
        return paso(posicion, "TEXTO", texto, "null", null);
    }

    private String subir(String tipo, String nombre, String mime, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/admin/bienvenidas/archivos")
                        .file(new MockMultipartFile("archivo", nombre, mime, bytes)).param("tipo", tipo))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private Campana campana(String nombre) {
        return campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, nombre, CodigoPublico.nuevo(c -> false),
                null, "prueba", reloj.instant()));
    }

    private void atribuir(UUID asistente, Campana campana) {
        atribuciones.atribuir(asistente, evento.getId(), campana.getCodigo(), null, AtribucionSink.Canal.LANDING,
                Map.of());
    }

    private UUID inscribir(boolean requierePago) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"evento-gratis","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(TELEFONO, requierePago)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
    }

    private void pagar(String transaccion) throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "hottok-de-prueba")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"id":"aviso-%s","creation_date":1791900000000,"event":"PURCHASE_APPROVED","version":"2.0.0",
                                 "data":{"product":{"id":4512345,"name":"Taller"},
                                   "buyer":{"email":null,"name":"Ana Quispe","checkout_phone":"987000444","checkout_phone_code":"51"},
                                   "purchase":{"transaction":"%s","status":"APPROVED",
                                     "price":{"value":30.0,"currency_value":"PEN"},"origin":{"src":"evento-gratis"}}}}"""
                                .formatted(transaccion, transaccion)))
                .andExpect(status().isOk());
    }

    /**
     * Lo que habría salido si el reloj llegara a {@code momento}, por tipo de envío ({@code MEDIO_VIDEO}, {@code TEXTO},
     * {@code PLANTILLA}…). Adelanta lo que vence hasta entonces <b>conservando el orden</b> entre filas; los pasos de
     * la bienvenida van un segundo detrás uno de otro, así que «hasta entonces» incluye los segundos siguientes.
     */
    private List<String> despachar(Instant momento) {
        momento = momento.plusSeconds(10);
        long adelanto = Math.max(0, Duration.between(reloj.instant(), momento).toSeconds()) + 60;
        jdbc.sql("update crm.envio_programado set send_at = send_at - make_interval(secs => ?)"
                        + " where estado = 'PENDIENTE' and send_at <= ?")
                .param((double) adelanto).param(java.sql.Timestamp.from(momento)).update();
        canal.limpiar();
        worker.despachar();
        return canal.envios().stream().map(GatewayGrabador.Envio::tipo).toList();
    }

    /** Las plantillas de lo que acaba de salir ({@code tipos} es el resultado de {@link #despachar}). */
    private List<String> plantillas(List<String> tipos) {
        return tipos.isEmpty() ? List.of() : canal.plantillasEnOrden();
    }

    private Instant en(LocalDate dia, int hora, int minuto) {
        return dia.atTime(hora, minuto).atZone(zona).toInstant();
    }

    private List<String> filasDeBienvenida(UUID asistente) {
        return jdbc.sql("select plantilla || '=' || estado from crm.envio_programado where asistente_id = ?"
                        + " and plantilla like 'bienvenida:%' order by plantilla")
                .param(asistente).query(String.class).list();
    }

    private String motivoDe(UUID asistente, String plantilla) {
        return jdbc.sql("select motivo from crm.envio_programado where asistente_id = ? and plantilla = ?")
                .params(asistente, plantilla).query(String.class).single();
    }

    @TestConfiguration
    static class CanalGrabado {

        @Bean
        @Primary
        WhatsAppGateway gatewayGrabador() {
            return new GatewayGrabador();
        }
    }

    /** La ventana de 24 h la decide la prueba; las plantillas están aprobadas. */
    @TestConfiguration
    static class Ventana {

        @Bean
        @Primary
        ChannelPolicy ventanaDeLaPrueba() {
            return new ChannelPolicy() {
                @Override
                public boolean ventanaAbierta(UUID conversacionId) {
                    return VENTANA_ABIERTA.get();
                }

                @Override
                public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
                    return VENTANA_ABIERTA.get();
                }

                @Override
                public EstadoPlantilla estadoDe(String plantilla) {
                    return EstadoPlantilla.APROBADA;
                }

                @Override
                public boolean tierPermite(int destinatariosHoy) {
                    return true;
                }
            };
        }
    }
}
