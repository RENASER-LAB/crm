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
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import jakarta.validation.Valid;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
 * generales o de un evento.
 *
 * <p>Mismas condiciones que {@link EventosAdminController}: detrás de la clave del panel
 * ({@code /api/admin*} en el {@code basic_auth} de Caddy) y apagado sin
 * {@code RENASER_GESTION_EVENTOS}, por la misma razón (que no quede abierta antes que el Caddyfile).
 *
 * <p>Las reglas (límites de WhatsApp, botones que apuntan a respuestas que existen) viven en
 * {@link RespuestasDelBot}; aquí solo se traduce. Cada escritura devuelve lo que quedó guardado.
 */
@RestController
@RequestMapping("/api/admin/bot")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class BotAdminController {

    private final RespuestasDelBot bot;
    private final FlujosSugeridosService sugeridos;
    private final EstadoDelBot estado;

    public BotAdminController(RespuestasDelBot bot, FlujosSugeridosService sugeridos, EstadoDelBot estado) {
        this.bot = bot;
        this.sugeridos = sugeridos;
        this.estado = estado;
    }

    // ------------------------------------------------------------------ pausa

    @GetMapping("/estado")
    public EstadoBotDto estado() {
        return dto(estado.estado());
    }

    /** En pausa no sale ninguna respuesta automática; los mensajes se siguen guardando. */
    @PutMapping("/estado")
    public EstadoBotDto cambiarEstado(@Valid @RequestBody EstadoBotGuardar peticion) {
        return dto(estado.cambiar(peticion.activo(), peticion.staffUsuario()));
    }

    private static EstadoBotDto dto(EstadoDelBot.Estado e) {
        return new EstadoBotDto(e.activo(), e.cambiadoPor(), e.cambiadoEn());
    }

    // ------------------------------------------------------------------ menú

    @GetMapping("/menu")
    public MenuBotDto menu() {
        return dto(bot.menuEditable());
    }

    @PutMapping("/menu")
    public MenuBotDto guardarMenu(@RequestBody MenuBotGuardar peticion) {
        return dto(bot.guardarMenu(peticion.saludo(), botones(peticion.opciones())));
    }

    /** Vuelve al menú que trae el CRM. */
    @DeleteMapping("/menu")
    public MenuBotDto restablecerMenu() {
        return dto(bot.restablecerMenu());
    }

    // ------------------------------------------------------------------ respuestas

    /** Sin {@code eventoId}: las generales. Incluye las apagadas. */
    @GetMapping("/respuestas")
    public List<RespuestaBotDto> respuestas(@RequestParam(required = false) UUID eventoId) {
        return bot.listar(eventoId).stream().map(BotAdminController::dto).toList();
    }

    @PostMapping("/respuestas")
    @ResponseStatus(HttpStatus.CREATED)
    public RespuestaBotDto crear(@RequestBody RespuestaBotGuardar peticion) {
        return dto(bot.crear(datos(peticion)));
    }

    @PutMapping("/respuestas/{id}")
    public RespuestaBotDto actualizar(@PathVariable UUID id, @RequestBody RespuestaBotGuardar peticion) {
        return dto(bot.actualizar(id, datos(peticion)));
    }

    @PutMapping("/respuestas/{id}/activa")
    public RespuestaBotDto activar(@PathVariable UUID id, @Valid @RequestBody RespuestaBotActiva peticion) {
        return dto(bot.activar(id, peticion.activo()));
    }

    @PutMapping("/respuestas/orden")
    public List<RespuestaBotDto> reordenar(@RequestBody OrdenRespuestasBot peticion) {
        return bot.reordenar(peticion.eventoId(), peticion.ids()).stream().map(BotAdminController::dto).toList();
    }

    @DeleteMapping("/respuestas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void borrar(@PathVariable UUID id) {
        bot.borrar(id);
    }

    // ------------------------------------------------------------------ flujos del evento

    /**
     * Crea los flujos sugeridos del evento como borradores apagados. {@code ia=false}: solo
     * plantillas. Si la IA no contesta, también plantillas (lo dice {@code origen}).
     */
    @PostMapping("/eventos/{eventoId}/flujos-sugeridos")
    @ResponseStatus(HttpStatus.CREATED)
    public FlujosSugeridosDto flujosSugeridos(@PathVariable UUID eventoId,
                                              @RequestParam(defaultValue = "true") boolean ia) {
        FlujosSugeridosService.Resultado r = sugeridos.crear(eventoId, ia);
        return new FlujosSugeridosDto(r.creados().creadas().stream().map(BotAdminController::dto).toList(),
                r.creados().omitidos(), r.origen().name());
    }

    /** Activa los borradores del evento que ya no tienen {@code [COMPLETAR …]}. */
    @PostMapping("/eventos/{eventoId}/borradores/activar")
    public BorradoresActivadosDto activarBorradores(@PathVariable UUID eventoId) {
        RespuestasDelBot.BorradoresActivados r = bot.activarBorradores(eventoId);
        return new BorradoresActivadosDto(r.activadas().stream().map(BotAdminController::dto).toList(),
                r.pendientes().stream()
                        .map(p -> new BorradoresActivadosDto.Pendiente(p.id(), p.titulo(), p.motivo())).toList());
    }

    @GetMapping("/eventos/{eventoId}/respuesta-ia")
    public RespuestaIaEvento respuestaIa(@PathVariable UUID eventoId) {
        return new RespuestaIaEvento(bot.respuestaIa(eventoId));
    }

    /** Encender o apagar «Responder con IA cuando nada coincide» en este evento. */
    @PutMapping("/eventos/{eventoId}/respuesta-ia")
    public RespuestaIaEvento cambiarRespuestaIa(@PathVariable UUID eventoId,
                                                @Valid @RequestBody RespuestaIaEvento peticion) {
        return new RespuestaIaEvento(bot.cambiarRespuestaIa(eventoId, peticion.activo()));
    }

    // ------------------------------------------------------------------ traducción

    private static RespuestasDelBot.Datos datos(RespuestaBotGuardar p) {
        return new RespuestasDelBot.Datos(p.eventoId(), p.titulo(), p.disparadores(), p.texto(),
                botones(p.botones()), p.activo(), p.inicio());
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
                dtos(r.botones()), f.activo(), f.orden(), r.inicio(), f.borrador());
    }

    private static List<BotonBot> dtos(List<Boton> botones) {
        return botones.stream().map(b -> new BotonBot(b.titulo(), b.accion().name(), b.destino())).toList();
    }
}
