package com.renaser.crm.renaser_crm.agentclient.application;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.agentclient.application.OpcionBot.Paso;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.CaptacionRedesSink;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo.Opcion;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.MenuBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;
import com.renaser.crm.renaser_crm.whatsapp.HistorialSaliente;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.BotonId;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.domain.TextoBaja;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;

/**
 * La capa determinista del bot: el menú, los botones y las respuestas que el equipo configuró.
 * Corre antes que el agente y, si contesta, el agente no se entera.
 *
 * <pre>
 *   botón bot:…            -> la acción que lleva en el id
 *   «hola», «menú»…        -> el menú
 *   un disparador del CRM  -> esa respuesta (primero las del evento de la persona, luego las generales)
 *   número desconocido     -> el menú (una vez cada 10 min, no a cada mensaje)
 *   lo demás               -> no es mío: sigue el agente
 * </pre>
 *
 * <p><b>Flujos por evento (V13).</b> Las respuestas de un evento marcadas «entrada» son sus flujos:
 * salen como lista en la tarjeta del evento, y el primer evento próximo que los tiene se destaca
 * con ⭐ al principio del menú. Un evento sin entradas activas se ve exactamente como antes. Quién
 * abre qué flujo y quién toca «Inscribirme» se anota en {@link RecorridoBot} para /kpis.
 *
 * <p><b>Por qué no lo decide el modelo.</b> Lo que el equipo dejó escrito tiene que salir tal cual,
 * sin depender de cómo se interpretó una frase, y sin gastar una llamada al agente. Y un número que
 * todavía no es asistente —justo quien más necesita saber qué puede pedir— no llega al agente.
 *
 * <p><b>Todo es respuesta.</b> Cada envío de aquí contesta a un mensaje que la persona acaba de
 * mandar, sale por {@link MensajeriaSaliente} con origen {@link OrigenEnvio#MENU} y el gate le exige
 * la ventana de 24 h. Nada de plantillas ni de mensajes por iniciativa propia.
 *
 * <p>Los botones de las plantillas ({@code CONFIRMO}, {@code NO_PODRE}) y la palabra {@code BAJA}
 * no pasan por aquí: tienen su camino y una segunda respuesta sobraría.
 *
 * <p><b>Rutas de campaña (V17), solo con {@code renaser.campanas.bot=true}.</b> Se busca de dónde
 * viene la persona ({@link OrigenDelContacto}: atribución, registro, interesado o recorrido
 * reciente) y, si su campaña tiene la ruta encendida, un saludo recibe las entradas de esa ruta y
 * lo que escriba se busca primero en ella. Un saludo sin ningún rastro recibe los próximos eventos.
 * «Inscribirme» lleva la campaña a la inscripción por chat para que el registro quede atribuido.
 * Con el interruptor apagado no se consulta nada de esto y el bot es exactamente el de antes.
 */
@Component
public class MenuDelBot {

    private static final Logger log = LoggerFactory.getLogger(MenuDelBot.class);

    /** Lo que tarda el menú en volver a ofrecerse solo a un número que sigue escribiendo. */
    static final Duration SIN_REPETIR_MENU = Duration.ofMinutes(10);
    /** Filas de una lista de WhatsApp. */
    static final int MAX_FILAS = 10;
    static final int MAX_BOTONES = 3;

    /** El menú mientras el equipo no configure uno (o si P2 todavía no ofrece {@link RespuestasBotSource}). */
    public static final MenuBot MENU_POR_DEFECTO = new MenuBot(
            "¡Hola{nombre}! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?",
            List.of(new Boton("📅 Próximos eventos", Accion.PROXIMOS_EVENTOS, null),
                    new Boton("📍 Ubicación", Accion.UBICACION, null),
                    new Boton("🙋 Hablar con alguien", Accion.HABLAR_CON_PERSONA, null)));

    private final ObjectProvider<RespuestasBotSource> respuestas;
    private final MessagingContextSource contextos;
    private final ProximosEventosSource proximos;
    private final EventoInfoSource infoEventos;
    private final InscripcionPorChat inscripcion;
    private final MensajeriaSaliente mensajeria;
    private final HistorialSaliente historial;
    private final ApplicationEventPublisher eventos;
    private final AgenteProperties propiedades;
    private final Clock reloj;
    private final String baseEntrada;
    private final InteresadosSink interesados;
    private final RecorridoBot recorrido;
    private final OrigenDelContacto origenes;
    private final RutasDeCampana rutas;
    /** {@code renaser.campanas.bot}: sin él, ni se busca el origen ni existen las rutas de campaña. */
    private final boolean campanas;
    /** Quien llega desde Facebook, Instagram o TikTok. Null (bot armado a mano): no existe. */
    private final CaptacionRedes captacion;
    private final CaptacionRedesSink captados;

    /** Sin recorrido (lo de antes de V13): no anota flujos ni rachas. */
    public MenuDelBot(ObjectProvider<RespuestasBotSource> respuestas,
                      MessagingContextSource contextos,
                      ProximosEventosSource proximos,
                      EventoInfoSource infoEventos,
                      InscripcionPorChat inscripcion,
                      MensajeriaSaliente mensajeria,
                      HistorialSaliente historial,
                      ApplicationEventPublisher eventos,
                      AgenteProperties propiedades,
                      Clock reloj,
                      String baseEntrada,
                      InteresadosSink interesados) {
        this(respuestas, contextos, proximos, infoEventos, inscripcion, mensajeria, historial, eventos, propiedades,
                reloj, baseEntrada, interesados, RecorridoBot.NINGUNO);
    }

    /** Sin campañas (lo de antes de V17): el bot no busca el origen ni conoce rutas de campaña. */
    public MenuDelBot(ObjectProvider<RespuestasBotSource> respuestas,
                      MessagingContextSource contextos,
                      ProximosEventosSource proximos,
                      EventoInfoSource infoEventos,
                      InscripcionPorChat inscripcion,
                      MensajeriaSaliente mensajeria,
                      HistorialSaliente historial,
                      ApplicationEventPublisher eventos,
                      AgenteProperties propiedades,
                      Clock reloj,
                      String baseEntrada,
                      InteresadosSink interesados,
                      RecorridoBot recorrido) {
        this(respuestas, contextos, proximos, infoEventos, inscripcion, mensajeria, historial, eventos, propiedades,
                reloj, baseEntrada, interesados, recorrido, OrigenDelContacto.NINGUNO, RutasDeCampana.NINGUNA, false);
    }

    /** Sin captación desde redes: el bot de antes de que existiera. */
    public MenuDelBot(ObjectProvider<RespuestasBotSource> respuestas,
                      MessagingContextSource contextos,
                      ProximosEventosSource proximos,
                      EventoInfoSource infoEventos,
                      InscripcionPorChat inscripcion,
                      MensajeriaSaliente mensajeria,
                      HistorialSaliente historial,
                      ApplicationEventPublisher eventos,
                      AgenteProperties propiedades,
                      Clock reloj,
                      String baseEntrada,
                      InteresadosSink interesados,
                      RecorridoBot recorrido,
                      OrigenDelContacto origenes,
                      RutasDeCampana rutas,
                      boolean campanas) {
        this(respuestas, contextos, proximos, infoEventos, inscripcion, mensajeria, historial, eventos, propiedades,
                reloj, baseEntrada, interesados, recorrido, origenes, rutas, campanas, null, CaptacionRedesSink.NINGUNO);
    }

    @Autowired
    public MenuDelBot(ObjectProvider<RespuestasBotSource> respuestas,
                      MessagingContextSource contextos,
                      ProximosEventosSource proximos,
                      EventoInfoSource infoEventos,
                      InscripcionPorChat inscripcion,
                      MensajeriaSaliente mensajeria,
                      HistorialSaliente historial,
                      ApplicationEventPublisher eventos,
                      AgenteProperties propiedades,
                      Clock reloj,
                      @Value("${renaser.correo.base-entrada:}") String baseEntrada,
                      InteresadosSink interesados,
                      RecorridoBot recorrido,
                      OrigenDelContacto origenes,
                      RutasDeCampana rutas,
                      @Value("${renaser.campanas.bot:false}") boolean campanas,
                      CaptacionRedes captacion,
                      CaptacionRedesSink captados) {
        this.respuestas = respuestas;
        this.contextos = contextos;
        this.proximos = proximos;
        this.infoEventos = infoEventos;
        this.inscripcion = inscripcion;
        this.mensajeria = mensajeria;
        this.historial = historial;
        this.eventos = eventos;
        this.propiedades = propiedades;
        this.reloj = reloj;
        this.baseEntrada = baseEntrada == null ? "" : baseEntrada.strip().replaceAll("/+$", "");
        this.interesados = interesados;
        this.recorrido = recorrido == null ? RecorridoBot.NINGUNO : recorrido;
        this.origenes = origenes == null ? OrigenDelContacto.NINGUNO : origenes;
        this.rutas = rutas == null ? RutasDeCampana.NINGUNA : rutas;
        this.campanas = campanas;
        this.captacion = captacion;
        this.captados = captados == null ? CaptacionRedesSink.NINGUNO : captados;
    }

    /** @return {@code true} si contestó; entonces nadie más debe responder a este mensaje. */
    public boolean atender(MensajeEntranteRecibido mensaje) {
        boolean contesto = atenderSinApunte(mensaje);
        if (contesto) {
            // Algo coincidió: la racha de «no te entendí» vuelve a cero.
            recorrido.coincidio(mensaje.telefono());
        }
        return contesto;
    }

    private boolean atenderSinApunte(MensajeEntranteRecibido mensaje) {
        if (mensaje.tipo() == TipoMensaje.BOTON) {
            return atenderBoton(mensaje);
        }
        if (mensaje.tipo() != TipoMensaje.TEXTO || mensaje.texto() == null || mensaje.texto().isBlank()
                || TextoBaja.pideBaja(mensaje.texto())) {
            return false;
        }
        Persona persona = persona(mensaje);
        if (persona.desconocida()) {
            // Alguien que todavía no es asistente nos escribió: es un interesado, aún sin evento.
            interesados.registrar(persona.telefono(), null, InteresadosSink.ORIGEN_CONSULTA,
                    InteresadosSink.Temperatura.FRIO);
        }
        if (atenderCaptacion(persona, mensaje.texto())) {
            return true;
        }
        if (TextoBot.esSaludo(mensaje.texto())) {
            if (campanas && saludarPorOrigen(persona)) {
                return true;
            }
            log.info("bot.menu motivo=saludo from={}", Telefono.enmascarar(persona.telefono()));
            enviarMenu(persona);
            return true;
        }
        if (TextoBot.pideParar(mensaje.texto())) {
            log.info("bot.parar from={}", Telefono.enmascarar(persona.telefono()));
            interactivo(persona, MensajeInteractivo.conBotones(TextosBot.PARAR, List.of(
                    Opcion.de(OpcionBot.de(Paso.HABLAR_CON_PERSONA, null).id(), TextosBot.BOTON_PERSONA),
                    Opcion.de(OpcionBot.de(Paso.MENU, null).id(), TextosBot.BOTON_MENU))));
            return true;
        }
        Optional<RespuestaBot> configurada = respuestaPara(persona, mensaje.texto());
        if (configurada.isPresent()) {
            log.info("bot.respuesta id={} from={}", configurada.get().id(), Telefono.enmascarar(persona.telefono()));
            enviarRespuesta(persona, configurada.get());
            return true;
        }
        if (persona.desconocida()) {
            // Ya se le dijo que el equipo le responde: no se le repite nada (ni el menú, que haría
            // un vaivén menú/respaldo con cada mensaje). El equipo lo ve en «Pasado al equipo».
            if (respaldoReciente(persona)) {
                log.info("bot.silencio motivo=ya_pasado_al_equipo from={}", Telefono.enmascarar(persona.telefono()));
                return false;
            }
            if (menuReciente(persona)) {
                // Ya vio el menú y escribió otra cosa: nunca silencio. Se pasa al equipo con el
                // texto de respaldo (la consola lo marca «Pasado al equipo»), una sola vez.
                log.info("bot.handoff motivo=sin_coincidencia_tras_menu from={}", Telefono.enmascarar(persona.telefono()));
                texto(persona, propiedades.textoFallback());
                return true;
            }
            log.info("bot.menu motivo=numero_desconocido from={}", Telefono.enmascarar(persona.telefono()));
            enviarMenu(persona);
            return true;
        }
        return false;
    }

    private boolean atenderBoton(MensajeEntranteRecibido mensaje) {
        String id = mensaje.botonId();
        if (id == null || BotonId.esConfirmo(id) || BotonId.esNoPodre(id) || !OpcionBot.esDelBot(id)) {
            return false;
        }
        Persona persona = persona(mensaje);
        Optional<OpcionBot> opcion = OpcionBot.leer(id);
        if (opcion.isEmpty()) {
            log.info("bot.opcion.ilegible id={} from={}", id, Telefono.enmascarar(persona.telefono()));
            enviarMenu(persona);
            return true;
        }
        log.info("bot.opcion paso={} from={}", opcion.get().paso(), Telefono.enmascarar(persona.telefono()));
        ejecutar(persona, opcion.get());
        return true;
    }

    // ------------------------------------------------------------------ captación desde redes

    /**
     * Quien llega desde una publicación de Facebook, Instagram o TikTok ({@link CaptacionRedes}):
     * saludo, nombre, ciudad y el enlace al grupo. Solo quien todavía no es asistente empieza el
     * recorrido; el paso sale del último mensaje que le mandamos.
     *
     * @return {@code true} si el mensaje era del recorrido y ya se contestó
     */
    private boolean atenderCaptacion(Persona persona, String texto) {
        if (captacion == null) {
            return false;
        }
        String anterior = leer(() -> historial.ultimo(persona.telefono())
                .map(HistorialSaliente.SalienteReciente::texto).orElse(""), "");
        Optional<CaptacionRedes.Respuesta> respuesta = captacion.atender(texto, anterior, persona.desconocida());
        if (respuesta.isEmpty()) {
            return false;
        }
        CaptacionRedes.Respuesta r = respuesta.get();
        String telefono = persona.telefono();
        if (r.alEquipo()) {
            log.info("bot.captacion.handoff from={}", Telefono.enmascarar(telefono));
            texto(persona, propiedades.textoFallback());
            return true;
        }
        if (r.red() != null) {
            captados.red(telefono, r.red());
            interesados.registrar(telefono, null, InteresadosSink.ORIGEN_REDES, InteresadosSink.Temperatura.TIBIO);
        }
        if (r.nombre() != null) {
            interesados.registrar(telefono, null, InteresadosSink.ORIGEN_REDES, InteresadosSink.Temperatura.TIBIO,
                    r.nombre());
        }
        if (r.ciudad() != null) {
            captados.ciudad(telefono, r.ciudad());
        }
        log.info("bot.captacion red={} nombre={} ciudad={} from={}", r.red(), r.nombre() != null,
                r.ciudad() != null, Telefono.enmascarar(telefono));
        texto(persona, r.texto());
        return true;
    }

    // ------------------------------------------------------------------ campañas (V17)

    /**
     * Quien escribió con el enlace {@code (c:…)} de una campaña ({@link EntradaPorCampana}): las
     * entradas de la ruta de la campaña si está encendida y tiene alguna; si no, la tarjeta del
     * evento, como si hubiera elegido el evento en «Próximos eventos».
     */
    void entrarPorCampana(MensajeEntranteRecibido mensaje, Origen origen) {
        Persona persona = persona(mensaje, origen);
        List<RespuestaBot> entradas = entradasDeRuta(origen);
        log.info("bot.campana.entrada campana={} ruta={} from={}", origen.campanaId(), !entradas.isEmpty(),
                Telefono.enmascarar(persona.telefono()));
        if (!entradas.isEmpty()) {
            enviarRuta(persona, origen, entradas);
        } else {
            enviarTarjeta(persona, origen.eventoId());
        }
        recorrido.coincidio(persona.telefono());
    }

    /**
     * Un saludo, con el interruptor encendido: si la persona viene de una campaña con ruta, las
     * entradas de esa ruta; si no hay ningún rastro de ella, los próximos eventos (FR-027: solo los
     * publicados y que no pasaron, que es lo que ya filtra {@link ProximosEventosSource}).
     *
     * @return {@code false} si no aplica: sigue el menú de siempre
     */
    private boolean saludarPorOrigen(Persona persona) {
        Origen origen = persona.origen();
        List<RespuestaBot> entradas = entradasDeRuta(origen);
        if (!entradas.isEmpty()) {
            log.info("bot.campana.saludo campana={} fuente={} from={}", origen.campanaId(), origen.fuente(),
                    Telefono.enmascarar(persona.telefono()));
            enviarRuta(persona, origen, entradas);
            return true;
        }
        if (origen == null && persona.eventoId() == null) {
            log.info("bot.proximos motivo=sin_rastro from={}", Telefono.enmascarar(persona.telefono()));
            recorrido.anotar(persona.telefono(), null, null, RecorridoBot.Paso.PROXIMOS_OFRECIDOS);
            enviarProximos(persona, TextosBot.PROXIMOS);
            return true;
        }
        return false;
    }

    /** Las entradas de la ruta de la campaña de origen, solo si está encendida. Vacía si no aplica. */
    private List<RespuestaBot> entradasDeRuta(Origen origen) {
        if (origen == null || origen.campanaId() == null || !origen.rutaActiva()) {
            return List.of();
        }
        return leer(() -> rutas.entradasDeCampana(origen.campanaId()), List.<RespuestaBot>of());
    }

    /**
     * La ruta de una campaña. Con una sola entrada, esa respuesta tal cual (la bienvenida con sus
     * botones). Con varias, como la tarjeta de un evento con flujos, pero con las entradas de la
     * campaña: la persona navega en vez de escribir.
     */
    private void enviarRuta(Persona persona, Origen origen, List<RespuestaBot> entradas) {
        EventoProximo evento = evento(origen.eventoId()).orElse(null);
        if (evento != null && evento.yaPaso()) {
            enviarYaPaso(persona, evento);
            return;
        }
        if (entradas.size() == 1 || evento == null) {
            enviarRespuesta(persona, entradas.getFirst());
            return;
        }
        interactivo(persona, MensajeInteractivo.conLista(
                TextosBot.conComoElegir(TextosBot.tarjeta(evento) + "\n\n" + TextosBot.QUE_QUIERES_SABER),
                TextosBot.VER_OPCIONES,
                OpcionesDeFlujo.filas(evento, entradas)));
    }

    /**
     * Un paso del recorrido. Si la persona va por una campaña de ese evento, el paso lleva la campaña
     * y la variante (FR-024); si no, es el apunte de siempre.
     */
    private void anotar(Persona persona, UUID eventoId, UUID respuestaId, RecorridoBot.Paso paso) {
        Origen origen = deCampana(persona, eventoId);
        if (origen == null) {
            recorrido.anotar(persona.telefono(), eventoId, respuestaId, paso);
        } else {
            recorrido.anotar(persona.telefono(), eventoId, respuestaId, paso, origen.campanaId(), origen.varianteId());
        }
    }

    /** El origen de la persona si es una campaña de ese evento; null si no (o con el interruptor apagado). */
    private static Origen deCampana(Persona persona, UUID eventoId) {
        Origen origen = persona.origen();
        return origen != null && origen.campanaId() != null && eventoId != null && eventoId.equals(origen.eventoId())
                ? origen : null;
    }

    // ------------------------------------------------------------------ acciones

    void ejecutar(Persona persona, OpcionBot opcion) {
        anotarInteres(persona, opcion);
        switch (opcion.paso()) {
            case MENU -> enviarMenu(persona);
            case RESPUESTA -> leer(() -> fuente().flatMap(f -> f.porId(opcion.destino())), Optional.<RespuestaBot>empty())
                    .ifPresentOrElse(r -> enviarRespuesta(persona, r), () -> enviarMenu(persona));
            case PROXIMOS_EVENTOS -> enviarProximos(persona, TextosBot.PROXIMOS);
            case EVENTO -> enviarTarjeta(persona, opcion.destino());
            case INSCRIBIRME -> inscribir(persona, opcion.destino());
            case UBICACION -> enviarUbicacion(persona, eventoDe(persona, opcion.destino()));
            case HORARIO -> enviarHorario(persona, eventoDe(persona, opcion.destino()));
            case MI_ENTRADA -> enviarEntrada(persona);
            case HABLAR_CON_PERSONA -> {
                // Exactamente el texto de respaldo: la consola lo reconoce y marca la conversación
                // «Pasado al equipo».
                log.info("bot.handoff from={}", Telefono.enmascarar(persona.telefono()));
                texto(persona, propiedades.textoFallback());
            }
        }
    }

    /**
     * Tocar un evento, «Inscribirme», su ubicación o su horario dice de qué evento es el interés:
     * TIBIO para ese evento. El registro ignora solo a quien ya es asistente de ese evento.
     */
    private void anotarInteres(Persona persona, OpcionBot opcion) {
        switch (opcion.paso()) {
            case EVENTO, INSCRIBIRME, UBICACION, HORARIO -> {
                UUID eventoId = opcion.destino() != null ? opcion.destino() : persona.eventoId();
                if (eventoId != null) {
                    interesados.registrar(persona.telefono(), eventoId, InteresadosSink.ORIGEN_MENU,
                            InteresadosSink.Temperatura.TIBIO);
                }
            }
            case HABLAR_CON_PERSONA -> interesados.registrar(persona.telefono(), null,
                    InteresadosSink.ORIGEN_CONSULTA, InteresadosSink.Temperatura.FRIO);
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ menú y respuestas

    private void enviarMenu(Persona persona) {
        enviarMenu(persona, null);
    }

    /** @param cuerpo en lugar del saludo, cuando el menú llega porque faltó algo (no sé de qué evento) */
    private void enviarMenu(Persona persona, String cuerpo) {
        MenuBot menu = menu();
        String texto = cuerpo != null ? cuerpo : TextosBot.conNombre(menu.saludo(), persona.primerNombre());
        List<Opcion> opciones = new ArrayList<>();
        for (Boton boton : menu.opciones()) {
            idDe(boton, null).ifPresent(id -> opciones.add(Opcion.de(id, boton.titulo())));
        }
        if (!opciones.isEmpty() && opciones.size() < MAX_FILAS) {
            destacado().filter(d -> opciones.stream().noneMatch(o -> o.id().equals(d.id())))
                    .ifPresent(d -> opciones.addFirst(Opcion.de(d.id(), OpcionesDeFlujo.recortar(d.titulo(),
                            opciones.size() + 1 <= MAX_BOTONES ? OpcionesDeFlujo.MAX_TITULO_BOTON
                                    : OpcionesDeFlujo.MAX_TITULO_FILA))));
        }
        if (opciones.isEmpty()) {
            texto(persona, texto);
        } else if (opciones.size() <= MAX_BOTONES) {
            interactivo(persona, MensajeInteractivo.conBotones(texto, opciones));
        } else {
            interactivo(persona, MensajeInteractivo.conLista(TextosBot.conComoElegir(texto), TextosBot.VER_OPCIONES,
                    opciones.subList(0, Math.min(MAX_FILAS, opciones.size()))));
        }
    }

    /**
     * El evento que se destaca con ⭐ al principio del menú: el próximo (el más cercano) que tiene
     * flujos activos. Sin ninguno, nada: el menú queda como lo dejó el equipo.
     */
    private Optional<Opcion> destacado() {
        return leer(() -> {
            Optional<RespuestasBotSource> fuente = fuente();
            if (fuente.isEmpty()) {
                return Optional.<Opcion>empty();
            }
            for (EventoProximo e : proximos.proximos(MAX_FILAS)) {
                if (!e.yaPaso() && !fuente.get().entradasDeEvento(e.id()).isEmpty()) {
                    return Optional.of(Opcion.de(OpcionBot.de(Paso.EVENTO, e.id()).id(), TextosBot.DESTACADO + e.nombre()));
                }
            }
            return Optional.<Opcion>empty();
        }, Optional.empty());
    }

    private MenuBot menu() {
        MenuBot configurado = leer(() -> fuente().map(RespuestasBotSource::menu).orElse(null), null);
        return configurado == null || configurado.saludo() == null || configurado.saludo().isBlank()
                ? MENU_POR_DEFECTO : configurado;
    }

    private Optional<RespuestaBot> respuestaPara(Persona persona, String texto) {
        return leer(() -> {
            Optional<RespuestasBotSource> fuente = fuente();
            if (fuente.isEmpty()) {
                return Optional.<RespuestaBot>empty();
            }
            List<RespuestaBot> candidatas = new ArrayList<>();
            Origen origen = persona.origen();
            if (origen != null && origen.campanaId() != null && origen.rutaActiva()) {
                // Primero la ruta de su campaña: es la que marketing armó para esta persona.
                candidatas.addAll(rutas.deCampana(origen.campanaId()));
            }
            UUID eventoId = persona.eventoId() != null ? persona.eventoId()
                    : origen != null ? origen.eventoId() : null;
            if (eventoId != null) {
                candidatas.addAll(fuente.get().deEvento(eventoId));
            }
            candidatas.addAll(fuente.get().generales());
            return candidatas.stream()
                    .filter(r -> r.disparadores().stream().anyMatch(d -> TextoBot.contieneFrase(texto, d)))
                    .findFirst();
        }, Optional.empty());
    }

    private void enviarRespuesta(Persona persona, RespuestaBot respuesta) {
        if (respuesta.inicio() && respuesta.eventoId() != null) {
            anotar(persona, respuesta.eventoId(), respuesta.id(), RecorridoBot.Paso.FLUJO);
        }
        String texto = TextosBot.conNombre(respuesta.texto(), persona.primerNombre());
        if (texto == null || texto.isBlank()) {
            texto = respuesta.titulo() == null ? "" : respuesta.titulo();
        }
        List<Opcion> botones = new ArrayList<>();
        for (Boton boton : respuesta.botones()) {
            if (botones.size() == MAX_BOTONES) {
                break;
            }
            idDe(boton, respuesta.eventoId()).ifPresent(id -> botones.add(Opcion.de(id, boton.titulo())));
        }
        if (botones.isEmpty()) {
            texto(persona, texto);
        } else {
            interactivo(persona, MensajeInteractivo.conBotones(texto, botones));
        }
    }

    /**
     * El id de un botón configurado. Los que dependen de un evento (inscribirme, ubicación, horario)
     * llevan el de la respuesta: «📍 Ubicación» en una respuesta del evento X es la ubicación de X,
     * aunque quien la toque esté inscrito en otro.
     */
    static Optional<String> idDe(Boton boton, UUID eventoId) {
        if (boton == null || boton.accion() == null) {
            return Optional.empty();
        }
        Paso paso = Paso.de(boton.accion());
        return switch (paso) {
            case RESPUESTA -> Optional.ofNullable(boton.destino()).map(d -> OpcionBot.de(paso, d).id());
            case INSCRIBIRME, UBICACION, HORARIO -> Optional.of(OpcionBot.de(paso, eventoId).id());
            default -> Optional.of(OpcionBot.de(paso).id());
        };
    }

    /**
     * ¿Lo último que le mandamos, hace menos de 10 minutos, fue el menú? Entonces a quien sigue
     * escribiendo no se le repite: ya tiene las opciones en pantalla.
     */
    private boolean respaldoReciente(Persona persona) {
        String respaldo = propiedades.textoFallback();
        return leer(() -> historial.ultimo(persona.telefono())
                .filter(HistorialSaliente.SalienteReciente::salio)
                .filter(s -> s.en() != null && s.en().isAfter(reloj.instant().minus(SIN_REPETIR_MENU)))
                .filter(s -> s.texto() != null && s.texto().strip().equals(respaldo.strip()))
                .isPresent(), false);
    }

    private boolean menuReciente(Persona persona) {
        String saludo = TextosBot.conNombre(menu().saludo(), persona.primerNombre());
        return leer(() -> historial.ultimo(persona.telefono())
                .filter(HistorialSaliente.SalienteReciente::salio)
                .filter(s -> s.tipo() == TipoMensajeCanal.INTERACTIVO)
                .filter(s -> s.en() != null && s.en().isAfter(reloj.instant().minus(SIN_REPETIR_MENU)))
                .filter(s -> s.texto() != null && s.texto().startsWith(saludo))
                .isPresent(), false);
    }

    // ------------------------------------------------------------------ eventos

    private void enviarProximos(Persona persona, String cuerpo) {
        List<EventoProximo> lista = leer(() -> proximos.proximos(MAX_FILAS), List.<EventoProximo>of());
        if (lista.isEmpty()) {
            texto(persona, TextosBot.SIN_EVENTOS);
            return;
        }
        if (lista.size() == 1) {
            // Un solo evento: la lista obliga a abrirla, elegir y pulsar «Enviar» (en producción
            // la gente se quedó ahí). Directo a su ficha, que ya trae sus botones.
            enviarTarjeta(persona, lista.getFirst());
            return;
        }
        List<Opcion> filas = lista.stream()
                .map(e -> new Opcion(OpcionBot.de(Paso.EVENTO, e.id()).id(), e.nombre(),
                        e.primerDia().map(TextosBot::cuando).orElse(null)))
                .toList();
        interactivo(persona, MensajeInteractivo.conLista(cuerpo + TextosBot.COMO_ELEGIR, TextosBot.VER_EVENTOS, filas));
    }

    private void enviarTarjeta(Persona persona, UUID eventoId) {
        EventoProximo evento = evento(eventoId).orElse(null);
        if (evento == null) {
            enviarMenu(persona);
            return;
        }
        enviarTarjeta(persona, evento);
    }

    private void enviarTarjeta(Persona persona, EventoProximo evento) {
        if (evento.yaPaso()) {
            enviarYaPaso(persona, evento);
            return;
        }
        List<RespuestaBot> entradas = leer(() -> fuente().map(f -> f.entradasDeEvento(evento.id())).orElse(List.of()),
                List.<RespuestaBot>of());
        if (!entradas.isEmpty()) {
            // Con flujos: la persona navega en vez de escribir.
            interactivo(persona, MensajeInteractivo.conLista(
                    TextosBot.conComoElegir(TextosBot.tarjeta(evento) + "\n\n" + TextosBot.QUE_QUIERES_SABER),
                    TextosBot.VER_OPCIONES,
                    OpcionesDeFlujo.filas(evento, entradas)));
            return;
        }
        interactivo(persona, MensajeInteractivo.conBotones(TextosBot.tarjeta(evento), List.of(
                Opcion.de(OpcionBot.de(Paso.INSCRIBIRME, evento.id()).id(), TextosBot.BOTON_INSCRIBIRME),
                Opcion.de(OpcionBot.de(Paso.UBICACION, evento.id()).id(), TextosBot.BOTON_UBICACION),
                Opcion.de(OpcionBot.de(Paso.MENU).id(), TextosBot.BOTON_MENU))));
    }

    private void enviarYaPaso(Persona persona, EventoProximo evento) {
        interactivo(persona, MensajeInteractivo.conBotones(
                TextosBot.yaPaso(evento, persona.primerNombre()),
                List.of(Opcion.de(OpcionBot.de(Paso.PROXIMOS_EVENTOS).id(), TextosBot.BOTON_PROXIMOS))));
    }

    /**
     * Si el evento tiene activada la inscripción por WhatsApp, la conversación de P2 arranca aquí
     * mismo, como si la persona hubiera escrito con el enlace. Si no, el enlace de la página.
     */
    private void inscribir(Persona persona, UUID eventoId) {
        if (eventoId == null) {
            enviarProximos(persona, TextosBot.A_CUAL_INSCRIBIRTE);
            return;
        }
        EventoProximo evento = evento(eventoId).orElse(null);
        if (evento == null) {
            enviarMenu(persona);
            return;
        }
        if (evento.yaPaso()) {
            enviarYaPaso(persona, evento);
            return;
        }
        anotar(persona, evento.id(), null, RecorridoBot.Paso.INSCRIBIRME);
        if (evento.inscripcionWhatsapp()) {
            // Si viene de una campaña de este evento, la inscripción se lleva la campaña, la variante
            // y el día: el registro sale atribuido (FR-028). Si no, exactamente como antes.
            Origen origen = deCampana(persona, evento.id());
            String pedido = "Quiero mi entrada (" + evento.slug() + ")";
            Optional<InscripcionPorChat.Respuesta> respuesta = origen == null
                    ? inscripcion.atender(persona.telefono(), pedido)
                    : inscripcion.atender(persona.telefono(), pedido, origen);
            if (respuesta.isPresent()) {
                mensajeria.enviar(PeticionEnvio.texto(respuesta.get().asistenteId(), persona.telefono(),
                        respuesta.get().texto(), OrigenEnvio.INSCRIPCION));
                return;
            }
        }
        texto(persona, TextosBot.enlaceInscripcion(evento, baseEntrada));
    }

    private void enviarUbicacion(Persona persona, UUID eventoId) {
        EventoProximo evento = evento(eventoId).orElse(null);
        if (evento == null) {
            enviarMenu(persona, TextosBot.SIN_EVENTO_UBICACION);
            return;
        }
        if (evento.yaPaso()) {
            enviarYaPaso(persona, evento);
            return;
        }
        EventoInfoSource.InfoEvento info = leer(() -> infoEventos.de(evento.id()).orElse(null), null);
        String texto = TextosBot.ubicacion(evento, info, persona.primerNombre());
        if (info != null && info.tieneCoordenadas() && TextosBot.daElLugar(evento, info)) {
            mensajeria.enviar(PeticionEnvio.textoConUbicacion(persona.asistenteId(), persona.telefono(), texto,
                    new PeticionEnvio.Ubicacion(info.lat(), info.lng(), evento.nombre()), OrigenEnvio.MENU));
        } else {
            texto(persona, texto);
        }
    }

    private void enviarHorario(Persona persona, UUID eventoId) {
        EventoProximo evento = evento(eventoId).orElse(null);
        if (evento == null) {
            enviarMenu(persona, TextosBot.SIN_EVENTO_HORARIO);
            return;
        }
        if (evento.yaPaso()) {
            enviarYaPaso(persona, evento);
            return;
        }
        EventoInfoSource.InfoEvento info = leer(() -> infoEventos.de(evento.id()).orElse(null), null);
        texto(persona, TextosBot.horario(evento, info, persona.primerNombre()));
    }

    /**
     * Pedir la entrada otra vez es el mismo evento que produce el agente con {@code REENVIAR_QR}:
     * P2 comprueba que la inscripción siga activa y la entrada sale por la agenda.
     */
    private void enviarEntrada(Persona persona) {
        if (persona.asistenteId() == null) {
            interactivo(persona, MensajeInteractivo.conBotones(TextosBot.NO_INSCRITO,
                    List.of(Opcion.de(OpcionBot.de(Paso.PROXIMOS_EVENTOS).id(), TextosBot.BOTON_PROXIMOS))));
            return;
        }
        eventos.publishEvent(new AsistentePidioReenvioQr(persona.asistenteId(), null));
        texto(persona, TextosBot.entradaEnCamino(persona.primerNombre()));
    }

    private UUID eventoDe(Persona persona, UUID delBoton) {
        return delBoton != null ? delBoton : persona.eventoId();
    }

    private Optional<EventoProximo> evento(UUID eventoId) {
        if (eventoId == null) {
            return Optional.empty();
        }
        return leer(() -> proximos.de(eventoId), Optional.empty());
    }

    // ------------------------------------------------------------------ utilidades

    private void texto(Persona persona, String texto) {
        mensajeria.enviar(PeticionEnvio.texto(persona.asistenteId(), persona.telefono(), texto, OrigenEnvio.MENU));
    }

    private void interactivo(Persona persona, MensajeInteractivo mensaje) {
        mensajeria.enviar(PeticionEnvio.interactivo(persona.asistenteId(), persona.telefono(), mensaje,
                OrigenEnvio.MENU));
    }

    private Optional<RespuestasBotSource> fuente() {
        return Optional.ofNullable(respuestas.getIfAvailable());
    }

    /**
     * Las lecturas a P2 no pueden dejar a la persona sin respuesta: si fallan, se sigue con lo que
     * hay (el menú por defecto, sin respuestas configuradas, sin eventos).
     */
    private static <T> T leer(Supplier<T> lectura, T siFalla) {
        try {
            return lectura.get();
        } catch (RuntimeException e) {
            log.warn("bot.lectura_fallida detalle={}", e.getMessage());
            return siFalla;
        }
    }

    private Persona persona(MensajeEntranteRecibido mensaje) {
        return persona(mensaje, campanas
                ? leer(() -> origenes.resolver(mensaje.telefono(), mensaje.texto()).orElse(null), null)
                : null);
    }

    private Persona persona(MensajeEntranteRecibido mensaje, Origen origen) {
        MessagingContext contexto = leer(() -> (mensaje.asistenteId() != null
                ? contextos.loadForMessaging(mensaje.asistenteId())
                : contextos.porTelefono(mensaje.telefono())).orElse(null), null);
        UUID asistenteId = contexto != null ? contexto.asistenteId() : mensaje.asistenteId();
        return new Persona(mensaje.telefono(), asistenteId, contexto, origen);
    }

    /**
     * Quien escribe, con lo poco que el bot necesita saber: su evento y su primer nombre.
     *
     * @param origen de dónde viene (V17); siempre null con {@code renaser.campanas.bot=false}
     */
    record Persona(String telefono, UUID asistenteId, MessagingContext contexto, Origen origen) {

        Persona(String telefono, UUID asistenteId, MessagingContext contexto) {
            this(telefono, asistenteId, contexto, null);
        }


        boolean desconocida() {
            return asistenteId == null && contexto == null;
        }

        UUID eventoId() {
            return contexto == null || contexto.evento() == null ? null : contexto.evento().id();
        }

        String primerNombre() {
            if (contexto == null || contexto.nombre() == null || contexto.nombre().isBlank()) {
                return null;
            }
            return contexto.nombre().strip().split("\\s+")[0];
        }
    }
}
