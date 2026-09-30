package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.BorradoresActivadosDto;
import com.renaser.crm.renaser_crm.api.dto.BotonBot;
import com.renaser.crm.renaser_crm.api.dto.EstadoBotDto;
import com.renaser.crm.renaser_crm.api.dto.EstadoBotGuardar;
import com.renaser.crm.renaser_crm.api.dto.FlujosSugeridosDto;
import com.renaser.crm.renaser_crm.api.dto.MenuBotDto;
import com.renaser.crm.renaser_crm.api.dto.MenuBotGuardar;
import com.renaser.crm.renaser_crm.api.dto.OrdenRespuestasBot;
import com.renaser.crm.renaser_crm.api.dto.RespuestaBotActiva;
import com.renaser.crm.renaser_crm.api.dto.RespuestaBotDto;
import com.renaser.crm.renaser_crm.api.dto.RespuestaBotGuardar;
import com.renaser.crm.renaser_crm.api.dto.RespuestaIaEvento;
import com.renaser.crm.renaser_crm.attendee.EstadoDelBot;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.api.dto.RutaCampanaDto;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RutaDeCampana;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lo que contesta el bot, desde la consola ({@code /bot}): el menú de bienvenida y las respuestas
 * generales, de un evento o de la ruta de una campaña (V17), y el interruptor de esa ruta
 * ({@code /api/admin/campanas/{id}/ruta}, que vive aquí porque es la misma pantalla {@code /bot}).
 *
 * <p>Mismas condiciones que {@link EventosAdminController}: detrás de la clave del panel
 * ({@code /api/admin*} en el {@code basic_auth} de Caddy) y apagado sin
 * {@code RENASER_GESTION_EVENTOS}, por la misma razón (que no quede abierta antes que el Caddyfile).
 *
 * <p>Las reglas (límites de WhatsApp, botones que apuntan a respuestas que existen) viven en
 * {@link RespuestasDelBot}; aquí solo se traduce. Cada escritura devuelve lo que quedó guardado.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class BotAdminController {

    private final RespuestasDelBot bot;
    private final FlujosSugeridosService sugeridos;
    private final EstadoDelBot estado;
    private final RutaDeCampana rutas;

    public BotAdminController(RespuestasDelBot bot, FlujosSugeridosService sugeridos, EstadoDelBot estado,
                              RutaDeCampana rutas) {
        this.bot = bot;
        this.sugeridos = sugeridos;
        this.estado = estado;
        this.rutas = rutas;
    }

    // ------------------------------------------------------------------ pausa

    @GetMapping("/bot/estado")
    public EstadoBotDto estado() {
        return dto(estado.estado());
    }

    /** En pausa no sale ninguna respuesta automática; los mensajes se siguen guardando. */
    @PutMapping("/bot/estado")
    public EstadoBotDto cambiarEstado(@Valid @RequestBody EstadoBotGuardar peticion) {
        return dto(estado.cambiar(peticion.activo(), peticion.staffUsuario()));
    }

    private static EstadoBotDto dto(EstadoDelBot.Estado e) {
        return new EstadoBotDto(e.activo(), e.cambiadoPor(), e.cambiadoEn());
    }

    // ------------------------------------------------------------------ menú

    @GetMapping("/bot/menu")
    public MenuBotDto menu() {
        return dto(bot.menuEditable());
    }

    @PutMapping("/bot/menu")
    public MenuBotDto guardarMenu(@RequestBody MenuBotGuardar peticion) {
        return dto(bot.guardarMenu(peticion.saludo(), botones(peticion.opciones())));
    }

    /** Vuelve al menú que trae el CRM. */
    @DeleteMapping("/bot/menu")
    public MenuBotDto restablecerMenu() {
        return dto(bot.restablecerMenu());
    }

    // ------------------------------------------------------------------ respuestas

    /**
     * Sin {@code eventoId}: las generales. Con {@code campanaId}: la ruta de esa campaña (el
     * {@code eventoId} se ignora). Incluye las apagadas.
     */
    @GetMapping("/bot/respuestas")
    public List<RespuestaBotDto> respuestas(@RequestParam(required = false) UUID eventoId,
                                            @RequestParam(required = false) UUID campanaId) {
        List<RespuestasDelBot.Ficha> fichas = campanaId != null ? bot.listarDeCampana(campanaId) : bot.listar(eventoId);
        return fichas.stream().map(BotAdminController::dto).toList();
    }

    /**
     * Con {@code campanaId} la respuesta es de la ruta de esa campaña y su {@code eventoId} lo fija
     * el backend (el de la campaña): lo que mande la consola en {@code eventoId} no cuenta.
     */
    @PostMapping("/bot/respuestas")
    @ResponseStatus(HttpStatus.CREATED)
    public RespuestaBotDto crear(@RequestBody RespuestaBotGuardar peticion) {
        UUID campanaId = peticion.campanaId();
        UUID eventoId = campanaId != null ? rutas.eventoDe(campanaId) : peticion.eventoId();
        return dto(bot.crear(datos(peticion, eventoId, campanaId)));
    }

    @PutMapping("/bot/respuestas/{id}")
    public RespuestaBotDto actualizar(@PathVariable UUID id, @RequestBody RespuestaBotGuardar peticion) {
        // El grupo (evento o campaña) no cambia al editar: solo cuenta al crear.
        return dto(bot.actualizar(id, datos(peticion, peticion.eventoId(), null)));
    }

    @PutMapping("/bot/respuestas/{id}/activa")
    public RespuestaBotDto activar(@PathVariable UUID id, @Valid @RequestBody RespuestaBotActiva peticion) {
        return dto(bot.activar(id, peticion.activo()));
    }

    @PutMapping("/bot/respuestas/orden")
    public List<RespuestaBotDto> reordenar(@RequestBody OrdenRespuestasBot peticion) {
        return bot.reordenar(peticion.eventoId(), peticion.campanaId(), peticion.ids()).stream()
                .map(BotAdminController::dto).toList();
    }

    @DeleteMapping("/bot/respuestas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrar(@PathVariable UUID id) {
        bot.borrar(id);
    }

    // ------------------------------------------------------------------ flujos del evento

    /**
     * Crea los flujos sugeridos del evento como borradores apagados. {@code ia=false}: solo
     * plantillas. Si la IA no contesta, también plantillas (lo dice {@code origen}).
     */
    @PostMapping("/bot/eventos/{eventoId}/flujos-sugeridos")
    @ResponseStatus(HttpStatus.CREATED)
    public FlujosSugeridosDto flujosSugeridos(@PathVariable UUID eventoId,
                                              @RequestParam(defaultValue = "true") boolean ia) {
        FlujosSugeridosService.Resultado r = sugeridos.crear(eventoId, ia);
        return new FlujosSugeridosDto(r.creados().creadas().stream().map(BotAdminController::dto).toList(),
                r.creados().omitidos(), r.origen().name());
    }

    /**
     * Activa los borradores del evento que ya no tienen {@code [COMPLETAR …]}. Con {@code campanaId},
     * los de la ruta de esa campaña (los que dejó «Copiar la ruta del evento»).
     */
    @PostMapping("/bot/eventos/{eventoId}/borradores/activar")
    public BorradoresActivadosDto activarBorradores(@PathVariable UUID eventoId,
                                                    @RequestParam(required = false) UUID campanaId) {
        RespuestasDelBot.BorradoresActivados r = bot.activarBorradores(eventoId, campanaId);
        return new BorradoresActivadosDto(r.activadas().stream().map(BotAdminController::dto).toList(),
                r.pendientes().stream()
                        .map(p -> new BorradoresActivadosDto.Pendiente(p.id(), p.titulo(), p.motivo())).toList());
    }

    @GetMapping("/bot/eventos/{eventoId}/respuesta-ia")
    public RespuestaIaEvento respuestaIa(@PathVariable UUID eventoId) {
        return new RespuestaIaEvento(bot.respuestaIa(eventoId));
    }

    /** Encender o apagar «Responder con IA cuando nada coincide» en este evento. */
    @PutMapping("/bot/eventos/{eventoId}/respuesta-ia")
    public RespuestaIaEvento cambiarRespuestaIa(@PathVariable UUID eventoId,
                                                @Valid @RequestBody RespuestaIaEvento peticion) {
        return new RespuestaIaEvento(bot.cambiarRespuestaIa(eventoId, peticion.activo()));
    }

    // ------------------------------------------------------------------ ruta de una campaña

    /** Encender o apagar la ruta propia de la campaña. 409 si no tiene ninguna entrada activa. */
    @PutMapping("/campanas/{campanaId}/ruta")
    public RutaCampanaDto cambiarRuta(@PathVariable UUID campanaId, @Valid @RequestBody RutaCampanaDto peticion) {
        return new RutaCampanaDto(rutas.cambiar(campanaId, peticion.activa()));
    }

    /** Copia las respuestas del evento a la ruta como borradores apagados. */
    @PostMapping("/campanas/{campanaId}/ruta/copiar-del-evento")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Integer> copiarRutaDelEvento(@PathVariable UUID campanaId) {
        return Map.of("copiadas", rutas.copiarDelEvento(campanaId));
    }

    // ------------------------------------------------------------------ traducción

    private static RespuestasDelBot.Datos datos(RespuestaBotGuardar p, UUID eventoId, UUID campanaId) {
        return new RespuestasDelBot.Datos(eventoId, p.titulo(), p.disparadores(), p.texto(),
                botones(p.botones()), p.activo(), p.inicio(), campanaId);
    }

    private static List<Boton> botones(List<BotonBot> botones) {
        return botones == null ? List.of()
                : botones.stream().map(b -> b == null ? null : new Boton(b.titulo(), accion(b), b.destino())).toList();
    }

    private static Accion accion(BotonBot b) {
        if (b.accion() == null || b.accion().isBlank()) {
            return null; // el dominio lo rechaza con el título del botón
        }
        try {
            return Accion.valueOf(b.accion().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Acción desconocida en «" + b.titulo() + "»: " + b.accion()
                    + " (valen " + Arrays.stream(Accion.values()).map(Enum::name).collect(Collectors.joining(", "))
                    + ")");
        }
    }

    private static MenuBotDto dto(RespuestasDelBot.MenuEditable m) {
        return new MenuBotDto(m.menu().saludo(), dtos(m.menu().opciones()), m.porDefecto());
    }

    private static RespuestaBotDto dto(RespuestasDelBot.Ficha f) {
        var r = f.respuesta();
        return new RespuestaBotDto(r.id(), r.eventoId(), r.titulo(), r.disparadores(), r.texto(),
                dtos(r.botones()), f.activo(), f.orden(), r.inicio(), f.borrador(), f.campanaId());
    }

    private static List<BotonBot> dtos(List<Boton> botones) {
        return botones.stream().map(b -> new BotonBot(b.titulo(), b.accion().name(), b.destino())).toList();
    }
}
