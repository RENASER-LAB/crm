package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Lo que el equipo configura en la consola para que el bot conteste: el menú de bienvenida y las
 * respuestas («si preguntan por X, responde Y»), generales o de un evento. Es la implementación de
 * {@link RespuestasBotSource} que lee el runtime del agente, y a la vez las operaciones de la
 * pantalla {@code /bot}.
 *
 * <h2>Para el runtime</h2>
 * <ul>
 *   <li><b>{@code {nombre}} en el saludo</b> se reemplaza por un espacio y el primer nombre
 *       ({@code " Ana"}) cuando se sabe cómo se llama la persona, y por nada cuando no:
 *       «¡Hola{nombre}! 👋» queda «¡Hola Ana! 👋» o «¡Hola! 👋». Por eso va pegado a la palabra
 *       anterior, sin espacio: así el mismo saludo se lee bien en los dos casos. Si el equipo no
 *       pone {@code {nombre}}, el saludo sale tal cual.</li>
 *   <li><b>Siempre hay menú</b> ({@link #menu()}): si nadie lo guardó, {@link #MENU_POR_DEFECTO}.</li>
 *   <li>{@link #generales()} y {@link #deEvento(UUID)} devuelven <b>solo las activas</b>, en el orden
 *       que eligió el equipo (el de la lista en la consola). Si dos coinciden con lo que escribió
 *       la persona, gana la primera. Un disparador no se repite dentro de un mismo grupo
 *       (general o un evento), comparado con {@link #normalizar(String)}.</li>
 *   <li>{@link #porId(UUID)} también devuelve solo activas: un botón que apunta a una respuesta
 *       apagada da vacío, y el runtime decide (p. ej. volver al menú).</li>
 *   <li>Un botón {@link Accion#RESPUESTA} apunta a una respuesta general o del mismo evento; las
 *       opciones del menú, solo a generales (el menú es para todos).</li>
 * </ul>
 *
 * <p>Cada cambio queda en {@code auditoria}, como la gestión de eventos.
 */
@Service
public class RespuestasDelBot implements RespuestasBotSource {

    /** Ver la nota de {@code {nombre}} arriba. */
    public static final String SALUDO_POR_DEFECTO = "¡Hola{nombre}! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?";

    public static final MenuBot MENU_POR_DEFECTO = new MenuBot(SALUDO_POR_DEFECTO, List.of(
            new Boton("📅 Próximos eventos", Accion.PROXIMOS_EVENTOS, null),
            new Boton("📍 Ubicación", Accion.UBICACION, null),
            new Boton("🙋 Hablar con alguien", Accion.HABLAR_CON_PERSONA, null)));

    private static final String ACTOR = "consola";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final MenuDelBotRepository menus;
    private final RespuestaDelBotRepository respuestas;
    private final EventoRepository eventos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public RespuestasDelBot(MenuDelBotRepository menus, RespuestaDelBotRepository respuestas,
                            EventoRepository eventos, AuditoriaService auditoria, Clock reloj) {
        this.menus = menus;
        this.respuestas = respuestas;
        this.eventos = eventos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ tipos de la consola

    /** Lo que se guarda de una respuesta. {@code eventoId} solo cuenta al crearla. */
    public record Datos(UUID eventoId, String titulo, List<String> disparadores, String texto,
                        List<Boton> botones, Boolean activo) {
    }

    /** Una respuesta tal como la ve la consola: también las apagadas, con su estado y lugar. */
    public record Ficha(RespuestaBot respuesta, boolean activo, int orden) {
    }

    /** @param porDefecto nadie lo guardó: es {@link #MENU_POR_DEFECTO} */
    public record MenuEditable(MenuBot menu, boolean porDefecto) {
    }

    // ------------------------------------------------------------------ RespuestasBotSource

    @Override
    @Transactional(readOnly = true)
    public MenuBot menu() {
        return menuEditable().menu();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RespuestaBot> deEvento(UUID eventoId) {
        return eventoId == null ? List.of() : activas(respuestas.findByEventoIdOrderByOrdenAscCreadoEnAsc(eventoId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<RespuestaBot> generales() {
        return activas(respuestas.findByEventoIdIsNullOrderByOrdenAscCreadoEnAsc());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RespuestaBot> porId(UUID respuestaId) {
        return respuestaId == null ? Optional.empty()
                : respuestas.findById(respuestaId).filter(RespuestaDelBot::isActivo).map(this::aContrato);
    }

    /** Sin mayúsculas, tildes ni signos: así se comparan disparadores (y así debe comparar el runtime). */
    public static String normalizar(String texto) {
        return ReglasDelBot.normalizar(texto);
    }

    // ------------------------------------------------------------------ menú

    @Transactional(readOnly = true)
    public MenuEditable menuEditable() {
        return menus.findById(MenuDelBot.UNICO)
                .map(m -> new MenuEditable(new MenuBot(m.getSaludo(), leerBotones(m.getOpciones())), false))
                .orElse(new MenuEditable(MENU_POR_DEFECTO, true));
    }

    @Transactional
    public MenuEditable guardarMenu(String saludo, List<Boton> opciones) {
        MenuBot menu = ReglasDelBot.menu(saludo, opciones);
        for (Boton b : menu.opciones()) {
            if (b.accion() == Accion.RESPUESTA) {
                RespuestaDelBot destino = respuestas.findById(b.destino())
                        .orElseThrow(() -> new IllegalArgumentException("La opción «" + b.titulo()
                                + "» apunta a una respuesta que ya no existe."));
                if (destino.getEventoId() != null) {
                    throw new IllegalArgumentException("La opción «" + b.titulo()
                            + "» tiene que mostrar una respuesta general: el menú lo ve todo el que escribe.");
                }
            }
        }
        String opcionesJson = escribir(menu.opciones());
        menus.findById(MenuDelBot.UNICO).ifPresentOrElse(
                m -> m.cambiar(menu.saludo(), opcionesJson, reloj.instant()),
                () -> menus.save(new MenuDelBot(menu.saludo(), opcionesJson, reloj.instant())));
        auditoria.registrar(ACTOR, Acciones.BOT_MENU_ACTUALIZADO, "BOT_MENU", null, null,
                escribir(Map.of("opciones", menu.opciones().size())));
        return new MenuEditable(menu, false);
    }

    /** Vuelve al menú de por defecto (borra el guardado). */
    @Transactional
    public MenuEditable restablecerMenu() {
        menus.findById(MenuDelBot.UNICO).ifPresent(menus::delete);
        auditoria.registrar(ACTOR, Acciones.BOT_MENU_ACTUALIZADO, "BOT_MENU", null, "RESTABLECIDO", null);
        return new MenuEditable(MENU_POR_DEFECTO, true);
    }

    // ------------------------------------------------------------------ respuestas

    /** Todas las de un grupo (activas o no), en orden. {@code eventoId} null: las generales. */
    @Transactional(readOnly = true)
    public List<Ficha> listar(UUID eventoId) {
        return grupo(eventoId).stream().map(this::ficha).toList();
    }

    @Transactional(readOnly = true)
    public Ficha ficha(UUID id) {
        return ficha(respuesta(id));
    }

    @Transactional
    public Ficha crear(Datos datos) {
        UUID eventoId = datos.eventoId();
        if (eventoId != null && !eventos.existsById(eventoId)) {
            throw new IllegalArgumentException("El evento elegido ya no existe. Recarga la página.");
        }
        int orden = grupo(eventoId).stream().mapToInt(RespuestaDelBot::getOrden).max().orElse(-1) + 1;
        RespuestaDelBot nueva = new RespuestaDelBot(UUID.randomUUID(), eventoId, orden, reloj.instant());
        aplicar(nueva, datos, true);
        respuestas.save(nueva);
        auditoria.registrar(ACTOR, Acciones.BOT_RESPUESTA_CREADA, "BOT_RESPUESTA", nueva.getId(), null,
                escribir(Map.of("titulo", nueva.getTitulo())));
        return ficha(nueva);
    }

    @Transactional
    public Ficha actualizar(UUID id, Datos datos) {
        RespuestaDelBot respuesta = respuesta(id);
        aplicar(respuesta, datos, respuesta.isActivo());
        auditoria.registrar(ACTOR, Acciones.BOT_RESPUESTA_ACTUALIZADA, "BOT_RESPUESTA", id, null,
                escribir(Map.of("titulo", respuesta.getTitulo())));
        return ficha(respuesta);
    }

    @Transactional
    public Ficha activar(UUID id, boolean activo) {
        RespuestaDelBot respuesta = respuesta(id);
        respuesta.activar(activo, reloj.instant());
        auditoria.registrar(ACTOR, Acciones.BOT_RESPUESTA_ACTUALIZADA, "BOT_RESPUESTA", id,
                activo ? "ACTIVADA" : "DESACTIVADA", null);
        return ficha(respuesta);
    }

    /**
     * Borrar una respuesta a la que apunta un botón o el menú dejaría ese botón sin salida: se pide
     * cambiar esos botones antes. Apagarla sí se puede siempre.
     */
    @Transactional
    public void borrar(UUID id) {
        RespuestaDelBot respuesta = respuesta(id);
        List<String> quienes = new ArrayList<>();
        if (apunta(menu().opciones(), id)) {
            quienes.add("el menú de bienvenida");
        }
        respuestas.findAll().stream()
                .filter(r -> !r.getId().equals(id) && apunta(leerBotones(r.getBotones()), id))
                .forEach(r -> quienes.add("«" + r.getTitulo() + "»"));
        if (!quienes.isEmpty()) {
            throw new OperacionNoPermitidaException("No se puede borrar: la muestran los botones de "
                    + String.join(", ", quienes) + ". Cambia esos botones primero (o apágala).");
        }
        respuestas.delete(respuesta);
        auditoria.registrar(ACTOR, Acciones.BOT_RESPUESTA_BORRADA, "BOT_RESPUESTA", id, null,
                escribir(Map.of("titulo", respuesta.getTitulo())));
    }

    /** Nuevo orden de un grupo: {@code ids} tiene que traer exactamente las del grupo. */
    @Transactional
    public List<Ficha> reordenar(UUID eventoId, List<UUID> ids) {
        List<RespuestaDelBot> actuales = grupo(eventoId);
        Map<UUID, RespuestaDelBot> porId = new LinkedHashMap<>();
        actuales.forEach(r -> porId.put(r.getId(), r));
        List<UUID> nuevos = ids == null ? List.of() : ids;
        if (nuevos.size() != porId.size() || !porId.keySet().equals(new HashSet<>(nuevos))) {
            throw new IllegalArgumentException(
                    "La lista cambió mientras la ordenabas. Recarga la página e inténtalo de nuevo.");
        }
        for (int i = 0; i < nuevos.size(); i++) {
            porId.get(nuevos.get(i)).ordenar(i);
        }
        auditoria.registrar(ACTOR, Acciones.BOT_RESPUESTAS_REORDENADAS, "BOT_RESPUESTA", null,
                eventoId == null ? "GENERALES" : eventoId.toString(), null);
        return nuevos.stream().map(porId::get).map(this::ficha).toList();
    }

    // ------------------------------------------------------------------ interno

    private void aplicar(RespuestaDelBot respuesta, Datos datos, boolean activoSiNoDice) {
        String titulo = ReglasDelBot.titulo(datos.titulo());
        List<String> disparadores = ReglasDelBot.disparadores(datos.disparadores());
        String texto = ReglasDelBot.texto(datos.texto());
        List<Boton> botones = ReglasDelBot.botonesDeRespuesta(datos.botones());
        validarDestinos(respuesta, botones);
        validarDisparadoresLibres(respuesta, disparadores);
        respuesta.cambiar(titulo, escribir(disparadores), texto, escribir(botones),
                datos.activo() == null ? activoSiNoDice : datos.activo(), reloj.instant());
    }

    private void validarDestinos(RespuestaDelBot respuesta, List<Boton> botones) {
        for (Boton b : botones) {
            if (b.accion() != Accion.RESPUESTA) {
                continue;
            }
            if (b.destino().equals(respuesta.getId())) {
                throw new IllegalArgumentException("El botón «" + b.titulo()
                        + "» no puede mostrar la misma respuesta en la que está.");
            }
            RespuestaDelBot destino = respuestas.findById(b.destino())
                    .orElseThrow(() -> new IllegalArgumentException("El botón «" + b.titulo()
                            + "» apunta a una respuesta que ya no existe."));
            if (destino.getEventoId() != null && !destino.getEventoId().equals(respuesta.getEventoId())) {
                throw new IllegalArgumentException("El botón «" + b.titulo()
                        + "» apunta a una respuesta de otro evento.");
            }
        }
    }

    /**
     * Una misma palabra no puede llevar a dos respuestas del mismo grupo: el bot no sabría cuál
     * mandar y el equipo no entendería por qué sale una y no la otra.
     */
    private void validarDisparadoresLibres(RespuestaDelBot respuesta, List<String> disparadores) {
        Set<String> mios = new HashSet<>(disparadores.stream().map(ReglasDelBot::normalizar).toList());
        for (RespuestaDelBot otra : grupo(respuesta.getEventoId())) {
            if (otra.getId().equals(respuesta.getId())) {
                continue;
            }
            for (String d : leerTextos(otra.getDisparadores())) {
                if (mios.contains(ReglasDelBot.normalizar(d))) {
                    throw new OperacionNoPermitidaException("«" + d + "» ya activa la respuesta «"
                            + otra.getTitulo() + "». Cada palabra lleva a una sola respuesta.");
                }
            }
        }
    }

    private List<RespuestaDelBot> grupo(UUID eventoId) {
        return eventoId == null
                ? respuestas.findByEventoIdIsNullOrderByOrdenAscCreadoEnAsc()
                : respuestas.findByEventoIdOrderByOrdenAscCreadoEnAsc(eventoId);
    }

    private RespuestaDelBot respuesta(UUID id) {
        return respuestas.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la respuesta " + id));
    }

    private List<RespuestaBot> activas(List<RespuestaDelBot> lista) {
        return lista.stream().filter(RespuestaDelBot::isActivo).map(this::aContrato).toList();
    }

    private Ficha ficha(RespuestaDelBot r) {
        return new Ficha(aContrato(r), r.isActivo(), r.getOrden());
    }

    private RespuestaBot aContrato(RespuestaDelBot r) {
        return new RespuestaBot(r.getId(), r.getEventoId(), r.getTitulo(), leerTextos(r.getDisparadores()),
                r.getTexto(), leerBotones(r.getBotones()));
    }

    private static boolean apunta(List<Boton> botones, UUID id) {
        return botones.stream().anyMatch(b -> b.accion() == Accion.RESPUESTA && Objects.equals(b.destino(), id));
    }

    private static List<Boton> leerBotones(String json) {
        return json == null || json.isBlank() ? List.of() : List.of(JSON.readValue(json, Boton[].class));
    }

    private static List<String> leerTextos(String json) {
        return json == null || json.isBlank() ? List.of() : Stream.of(JSON.readValue(json, String[].class)).toList();
    }

    private static String escribir(Object valor) {
        return JSON.writeValueAsString(valor);
    }
}
