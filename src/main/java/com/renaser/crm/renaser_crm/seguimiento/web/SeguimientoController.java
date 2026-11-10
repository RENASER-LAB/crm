package com.renaser.crm.renaser_crm.seguimiento.web;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.AprobarYEnviar;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.ConsultarSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.GestionarCaso;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.PedirAnalisis;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * La bandeja de Seguimiento para la consola (spec 031). Sin IA en la ruta: pedir un análisis solo deja la lectura en la
 * cola y responde {@code 202}. Bajo {@code /api/admin} a propósito, como {@code agentes}: esa ruta ya va en el
 * {@code basic_auth} de Caddy. Se enciende con {@code renaser.seguimiento.habilitado}. Quién hace cada cosa se lee de la
 * cabecera {@code X-Operador} (nombre corto que pone la consola); sin ella, {@code equipo}.
 */
@RestController
@RequestMapping("/api/admin/seguimiento")
@ConditionalOnProperty(name = "renaser.seguimiento.habilitado", havingValue = "true")
public class SeguimientoController {

    static final String ACTOR_POR_DEFECTO = "equipo";

    private final ConsultarSeguimiento consultar;
    private final GestionarCaso gestionar;
    private final AprobarYEnviar aprobar;
    private final PedirAnalisis pedir;
    private final ObjectMapper json;

    public SeguimientoController(ConsultarSeguimiento consultar, GestionarCaso gestionar, AprobarYEnviar aprobar,
                                 PedirAnalisis pedir, ObjectMapper json) {
        this.consultar = consultar;
        this.gestionar = gestionar;
        this.aprobar = aprobar;
        this.pedir = pedir;
        this.json = json;
    }

    public record AprobarRequest(String texto) {
    }

    public record DescartarRequest(String motivo) {
    }

    public record RecalcularRequest(String comentario) {
    }

    public record AnalizarRequest(@NotNull UUID marcaId, UUID eventoId) {
    }

    public record Lista(List<CasoResponse> items, int total) {
    }

    public record Encoladas(int encoladas) {
    }

    public record RangoResponse(int desde, int hasta, long calificados, long inscritos, long pagaron, long asistieron,
                                BigDecimal tasaInscripcion) {
    }

    public record Acierto(List<RangoResponse> rangos) {
    }

    @GetMapping
    public Lista listar(@RequestParam UUID marcaId, @RequestParam(required = false) UUID eventoId,
                        @RequestParam(required = false) String estado) {
        EstadoCaso e = null;
        if (estado != null && !estado.isBlank()) {
            try {
                e = EstadoCaso.valueOf(estado.strip().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw new RechazoConCodigoException(400, "estado_invalido", "Ese estado no existe.");
            }
        }
        var items = consultar.lista(marcaId, eventoId, e).stream().map(d -> CasoResponse.de(d, json)).toList();
        return new Lista(items, items.size());
    }

    @GetMapping("/acierto")
    public Acierto acierto(@RequestParam UUID marcaId) {
        return new Acierto(consultar.acierto(marcaId).stream().map(r -> new RangoResponse(r.desde(), r.hasta(),
                r.calificados(), r.inscritos(), r.pagaron(), r.asistieron(), r.calificados() == 0 ? BigDecimal.ZERO
                        : BigDecimal.valueOf(r.inscritos()).divide(BigDecimal.valueOf(r.calificados()), 4, RoundingMode.HALF_UP)))
                .toList());
    }

    @GetMapping("/{id}")
    public CasoResponse detalle(@PathVariable UUID id) {
        return CasoResponse.de(consultar.detalle(id), json);
    }

    @PostMapping("/{id}/tomar")
    public CasoResponse tomar(@PathVariable UUID id, @RequestHeader(value = "X-Operador", required = false) String operador) {
        gestionar.tomar(id, actor(operador));
        return CasoResponse.de(consultar.detalle(id), json);
    }

    @PostMapping("/{id}/soltar")
    public CasoResponse soltar(@PathVariable UUID id, @RequestHeader(value = "X-Operador", required = false) String operador) {
        gestionar.soltar(id, actor(operador));
        return CasoResponse.de(consultar.detalle(id), json);
    }

    /** Aprueba el texto final y lo envía. 409 con {@code code} si algo cambió; 503 {@code bot_no_disponible} si el bot no responde. */
    @PostMapping("/{id}/aprobar")
    public CasoResponse aprobar(@PathVariable UUID id, @Valid @RequestBody AprobarRequest cuerpo,
                                @RequestHeader(value = "X-Operador", required = false) String operador) {
        aprobar.aprobar(id, cuerpo.texto(), actor(operador));
        return CasoResponse.de(consultar.detalle(id), json);
    }

    @PostMapping("/{id}/descartar")
    public CasoResponse descartar(@PathVariable UUID id, @RequestBody(required = false) DescartarRequest cuerpo,
                                  @RequestHeader(value = "X-Operador", required = false) String operador) {
        gestionar.descartar(id, cuerpo == null ? null : cuerpo.motivo(), actor(operador));
        return CasoResponse.de(consultar.detalle(id), json);
    }

    @PostMapping("/{id}/recalcular")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CasoResponse recalcular(@PathVariable UUID id, @RequestBody(required = false) RecalcularRequest cuerpo,
                                   @RequestHeader(value = "X-Operador", required = false) String operador) {
        pedir.recalcular(id, cuerpo == null ? null : cuerpo.comentario(), actor(operador));
        return CasoResponse.de(consultar.detalle(id), json);
    }

    @PostMapping("/analizar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Encoladas analizar(@Valid @RequestBody AnalizarRequest cuerpo,
                              @RequestHeader(value = "X-Operador", required = false) String operador) {
        return new Encoladas(pedir.analizarLista(cuerpo.marcaId(), cuerpo.eventoId(), actor(operador)));
    }

    static String actor(String operador) {
        if (operador == null || operador.isBlank()) {
            return ACTOR_POR_DEFECTO;
        }
        String limpio = operador.strip().replaceAll("[\\p{Cntrl}]", "");
        return limpio.length() > 60 ? limpio.substring(0, 60) : limpio;
    }
}
