package com.renaser.crm.renaser_crm.agentclient;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

import com.renaser.crm.renaser_crm.agentclient.application.EntradaPorCampana;
import com.renaser.crm.renaser_crm.agentclient.application.MenuDelBot;
import com.renaser.crm.renaser_crm.agentclient.application.PuenteAgente;
import com.renaser.crm.renaser_crm.agentclient.application.RutasDeCampana;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Fuente;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.Dia;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;
import com.renaser.crm.renaser_crm.whatsapp.HistorialSaliente;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * El bot entero (puente, entrada por campaña y menú) con dobles, para las pruebas de V17: un evento
 * con su campaña «Riqueza» (código de variante {@value #CODIGO}) y su slug {@value #SLUG}.
 *
 * <p>La inscripción por chat es un doble que reconoce el slug con el patrón del contrato
 * ({@code contracts/bot-texto-campana.md}); la de verdad se prueba en {@code RutaDeCampanaIT}.
 */
final class BotConCampanas {

    static final String FALLBACK = "¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo.";
    static final String DESCONOCIDO = "+51900000009";
    static final String SLUG = "renaser-riqueza-16";
    static final String CODIGO = "7k2m9qxa";
    static final Instant AHORA = Instant.parse("2026-09-24T15:00:00Z");
    static final UUID EVENTO = UUID.fromString("55555555-5555-5555-5555-555555555555");
    static final UUID CAMPANA = UUID.fromString("66666666-6666-6666-6666-666666666666");
    static final UUID VARIANTE = UUID.fromString("77777777-7777-7777-7777-777777777777");
    static final UUID DIA = UUID.fromString("88888888-8888-8888-8888-888888888888");

    /** El patrón del slug, copiado del contrato: si alguien lo cambia, esta prueba lo nota. */
    static final Pattern SLUG_DEL_CONTRATO = Pattern.compile("\\(([a-z0-9]+(?:-[a-z0-9]+)*)\\)");

    static final RespuestaBot BIENVENIDA = new RespuestaBot(UUID.randomUUID(), EVENTO, "Bienvenida Riqueza",
            List.of("riqueza"), "¡Bienvenida a Riqueza!{nombre}",
            List.of(new Boton("Quiero mi entrada", Accion.INSCRIBIRME, null)), true);
    static final RespuestaBot DEL_EVENTO = new RespuestaBot(UUID.randomUUID(), EVENTO, "Precio",
            List.of("precio"), "Cuesta 10 soles (evento)", List.of(), false);
    static final RespuestaBot PRECIO_CAMPANA = new RespuestaBot(UUID.randomUUID(), EVENTO, "Precio campaña",
            List.of("precio"), "Para ti, 5 soles (campaña)", List.of(), false);

    final MensajeriaSaliente mensajeria = mock(MensajeriaSaliente.class);
    final List<PeticionEnvio> enviados = new ArrayList<>();
    final InteresadosSink interesados = mock(InteresadosSink.class);
    final RecorridoBot recorrido = mock(RecorridoBot.class);
    final OrigenDelContacto origenes = mock(OrigenDelContacto.class);
    final List<String> inscripciones = new ArrayList<>();
    final List<Origen> origenesDeInscripcion = new ArrayList<>();
    /** Origen por teléfono cuando el mensaje no trae código (atribución, registro…). */
    final Map<String, Origen> historia = new ConcurrentHashMap<>();
    boolean rutaActiva = true;

    private final MessagingContextSource contextos = mock(MessagingContextSource.class);
    private final ProximosEventosSource proximos = mock(ProximosEventosSource.class);
    private final HistorialSaliente historial = mock(HistorialSaliente.class);
    private final RespuestasBotSource fuente = mock(RespuestasBotSource.class);

    @SuppressWarnings("unchecked")
    BotConCampanas() {
        given(mensajeria.enviar(any())).willAnswer(i -> {
            enviados.add(i.getArgument(0));
            return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.X", null, UUID.randomUUID());
        });
        given(contextos.porTelefono(any())).willReturn(Optional.empty());
        given(historial.ultimo(any())).willReturn(Optional.empty());
        EventoProximo evento = new EventoProximo(EVENTO, SLUG, "Riqueza", "Arequipa", true,
                List.of(new Dia(LocalDate.of(2026, 9, 30), LocalTime.of(19, 0), LocalTime.of(22, 0))),
                LocalDate.of(2026, 9, 30));
        given(proximos.de(EVENTO)).willReturn(Optional.of(evento));
        given(proximos.proximos(anyInt())).willReturn(List.of(evento,
                new EventoProximo(UUID.randomUUID(), "otro-evento", "Otro", "Lima", false,
                        List.of(new Dia(LocalDate.of(2026, 10, 9), LocalTime.of(19, 0), LocalTime.of(22, 0))),
                        LocalDate.of(2026, 10, 9))));
        given(fuente.menu()).willReturn(MenuDelBot.MENU_POR_DEFECTO);
        given(fuente.deEvento(EVENTO)).willReturn(List.of(DEL_EVENTO));
        given(fuente.generales()).willReturn(List.of());
        given(fuente.entradasDeEvento(any())).willReturn(List.of());
        given(fuente.porId(BIENVENIDA.id())).willReturn(Optional.of(BIENVENIDA));
        given(origenes.resolver(any(), any())).willAnswer(i -> resolver(i.getArgument(0), i.getArgument(1)));
    }

    /** Lo que haría {@code OrigenDelContactoDb}: el código primero, luego la historia del teléfono. */
    private Optional<Origen> resolver(String telefono, String texto) {
        Optional<String> codigo = OrigenDelContacto.codigoEn(texto);
        if (codigo.filter(CODIGO::equals).isPresent()) {
            return Optional.of(new Origen(EVENTO, CAMPANA, VARIANTE, DIA, rutaActiva, Fuente.CODIGO));
        }
        return Optional.ofNullable(historia.get(telefono));
    }

    Origen atribuido() {
        return new Origen(EVENTO, CAMPANA, VARIANTE, DIA, rutaActiva, Fuente.ATRIBUCION);
    }

    private InscripcionPorChat inscripcion() {
        return new InscripcionPorChat() {
            @Override
            public Optional<Respuesta> atender(String telefono, String texto) {
                inscripciones.add(texto);
                Matcher m = SLUG_DEL_CONTRATO.matcher(texto.toLowerCase());
                while (m.find()) {
                    if (m.group(1).equals(SLUG)) {
                        return Optional.of(new Respuesta(null, "¿Me dices tu nombre y apellido?"));
                    }
                }
                return Optional.empty();
            }

            @Override
            public Optional<Respuesta> atender(String telefono, String texto, Origen origen) {
                origenesDeInscripcion.add(origen);
                return atender(telefono, texto);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private MenuDelBot menu(boolean campanas, boolean anterior) {
        ObjectProvider<RespuestasBotSource> proveedor = mock(ObjectProvider.class);
        given(proveedor.getIfAvailable()).willReturn(fuente);
        RutasDeCampana rutas = new RutasDeCampana() {
            @Override
            public List<RespuestaBot> deCampana(UUID campanaId) {
                return CAMPANA.equals(campanaId) ? List.of(BIENVENIDA, PRECIO_CAMPANA) : List.of();
            }

            @Override
            public List<RespuestaBot> entradasDeCampana(UUID campanaId) {
                return CAMPANA.equals(campanaId) ? List.of(BIENVENIDA) : List.of();
            }
        };
        AgenteProperties propiedades = new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK);
        Clock reloj = Clock.fixed(AHORA, ZoneOffset.UTC);
        if (anterior) {
            // El MenuDelBot de antes de V17, tal cual lo construía Spring.
            return new MenuDelBot(proveedor, contextos, proximos, id -> Optional.empty(), inscripcion(), mensajeria,
                    historial, mock(ApplicationEventPublisher.class), propiedades, reloj, "https://renaser.pe",
                    interesados, recorrido);
        }
        return new MenuDelBot(proveedor, contextos, proximos, id -> Optional.empty(), inscripcion(), mensajeria,
                historial, mock(ApplicationEventPublisher.class), propiedades, reloj, "https://renaser.pe",
                interesados, recorrido, origenes, rutas, campanas);
    }

    /** El puente con {@code renaser.campanas.bot} encendido o apagado. */
    PuenteAgente puente(boolean campanas) {
        MenuDelBot menu = menu(campanas, false);
        return new PuenteAgente(mock(AgentClient.class), contextos, mensajeria, mock(AgentActionSink.class),
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK),
                new CanalMetricas(new SimpleMeterRegistry()), id -> Optional.empty(), inscripcion(), menu, null, null,
                new EntradaPorCampana(origenes, interesados, recorrido, menu, campanas));
    }

    /** El puente tal como era antes de V17 (sin la entrada por campaña ni el origen). */
    PuenteAgente puenteAnterior() {
        return new PuenteAgente(mock(AgentClient.class), contextos, mensajeria, mock(AgentActionSink.class),
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK),
                new CanalMetricas(new SimpleMeterRegistry()), id -> Optional.empty(), inscripcion(),
                menu(false, true), null, null);
    }

    static MensajeEntranteRecibido texto(String telefono, String cuerpo) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), telefono, null, TipoMensaje.TEXTO, cuerpo, null, null,
                "wamid.T");
    }

    static MensajeEntranteRecibido boton(String telefono, String id) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), telefono, null, TipoMensaje.BOTON, "título", id, null,
                "wamid.B");
    }

    boolean origenConsultado() {
        return !mockingDetails(origenes).getInvocations().isEmpty();
    }

    PeticionEnvio ultimo() {
        return enviados.getLast();
    }
}
