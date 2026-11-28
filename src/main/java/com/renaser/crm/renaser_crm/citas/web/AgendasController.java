package com.renaser.crm.renaser_crm.citas.web;

import com.renaser.crm.renaser_crm.citas.aplicacion.DisponibilidadDeAgenda;
import com.renaser.crm.renaser_crm.citas.aplicacion.GestionAgendas;
import com.renaser.crm.renaser_crm.citas.aplicacion.GestionAgendas.Datos;
import com.renaser.crm.renaser_crm.citas.aplicacion.GestionAgendas.Detalle;
import com.renaser.crm.renaser_crm.citas.aplicacion.PlantillasDeAgenda;
import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.ModoDeCobro;
import com.renaser.crm.renaser_crm.citas.dominio.Tramo;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/** Agendas de citas uno a uno para la consola (spec 040, C7). Bajo {@code /api/admin}; se enciende con {@code RENASER_GESTION_EVENTOS}. */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AgendasController {

    private static final String ACTOR = "CONSOLA";

    private final GestionAgendas agendas;
    private final DisponibilidadDeAgenda disponibilidad;
    private final PlantillasDeAgenda plantillas;

    public AgendasController(GestionAgendas agendas, DisponibilidadDeAgenda disponibilidad, PlantillasDeAgenda plantillas) {
        this.agendas = agendas;
        this.disponibilidad = disponibilidad;
        this.plantillas = plantillas;
    }

    public record AgendaRequest(String nombre, String responsable, Integer duracionMin, String enlaceVideollamada, UUID eventoId,
                                UUID cuentaId, String zona, Integer anticipacionHoras, Integer diasAdelante, Integer avisoLargoMin,
                                Integer avisoCortoMin, String textoPreparacion, Integer preparacionMinAntes, List<String> frases,
                                Map<String, String> plantillas, Map<String, String> textos, String cobro, BigDecimal precio,
                                UUID cobroCampanaId, Boolean agenteSoloTrasEvento) {
        Datos aDatos() {
            ModoDeCobro modo;
            try {
                modo = cobro == null || cobro.isBlank() ? ModoDeCobro.SIN_COBRO : ModoDeCobro.valueOf(cobro.strip().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new RechazoConCodigoException(422, "agenda_invalida", "El cobro es SIN_COBRO, PAGAR_ANTES_DE_ELEGIR o RESERVAR_Y_PAGAR.");
            }
            return new Datos(nombre, responsable, duracionMin, enlaceVideollamada, eventoId, cuentaId, zona, anticipacionHoras, diasAdelante,
                    avisoLargoMin, avisoCortoMin, textoPreparacion, preparacionMinAntes, frases, plantillas, textos, modo, precio, cobroCampanaId, agenteSoloTrasEvento);
        }
    }

    public record TramoJson(int diaSemana, String desde, String hasta) {
    }

    public record BloqueoJson(UUID id, Instant desde, Instant hasta, String motivo) {
    }

    public record BloqueoRequest(Instant desde, Instant hasta, String motivo) {
    }

    public record TramosRequest(List<TramoJson> tramos) {
    }

    public record AgendaResponse(UUID id, UUID marcaId, UUID eventoId, String nombre, String responsable, int duracionMin,
                                 String enlaceVideollamada, UUID cuentaId, String zona, int anticipacionHoras, int diasAdelante,
                                 int avisoLargoMin, int avisoCortoMin, String textoPreparacion, Integer preparacionMinAntes,
                                 List<String> frases, Map<String, String> plantillas, Map<String, String> textos, String cobro,
                                 BigDecimal precio, UUID cobroCampanaId, boolean activa, Instant archivadaEn, boolean googleConectado,
                                 List<TramoJson> tramos, List<BloqueoJson> bloqueos, boolean agenteSoloTrasEvento) {
        static AgendaResponse de(Detalle d) {
            Agenda a = d.agenda();
            return new AgendaResponse(a.id(), a.marcaId(), a.eventoId(), a.nombre(), a.responsable(), a.duracionMin(), a.enlaceVideollamada(),
                    a.cuentaId(), a.zona(), a.anticipacionHoras(), a.diasAdelante(), a.avisoLargoMin(), a.avisoCortoMin(), a.textoPreparacion(),
                    a.preparacionMinAntes(), a.frases(), a.plantillas(), a.textos(), a.cobroModo().name(), a.precio(), a.cobroCampanaId(),
                    a.activa(), a.archivadaEn(), d.googleConectado(),
                    d.tramos().stream().map(t -> new TramoJson(t.diaSemana(), t.desde().toString(), t.hasta().toString())).toList(),
                    d.bloqueos().stream().map(b -> new BloqueoJson(b.id(), b.desde(), b.hasta(), b.motivo())).toList(), a.agenteSoloTrasEvento());
        }
    }

    public record HorarioJson(Instant inicio, Instant fin) {
    }

    public record DisponibilidadResponse(List<HorarioJson> items, long total, int pagina, boolean hayMas) {
    }

    public record PlantillaJson(String tipo, String nombre, String estado, List<String> variables, String textoSugerido, boolean conBoton) {
    }

    @GetMapping("/marcas/{marcaId}/agendas")
    public List<AgendaResponse> listar(@PathVariable UUID marcaId, @RequestParam(defaultValue = "false") boolean archivadas) {
        return agendas.listar(marcaId, archivadas).stream().map(a -> agendas.detalle(a.id())).map(AgendaResponse::de).toList();
    }

    @PostMapping("/marcas/{marcaId}/agendas")
    @ResponseStatus(HttpStatus.CREATED)
    public AgendaResponse crear(@PathVariable UUID marcaId, @RequestBody AgendaRequest c) {
        return AgendaResponse.de(agendas.crear(marcaId, c.aDatos(), ACTOR));
    }

    @GetMapping("/agendas/{id}")
    public AgendaResponse detalle(@PathVariable UUID id) {
        return AgendaResponse.de(agendas.detalle(id));
    }

    @PutMapping("/agendas/{id}")
    public AgendaResponse editar(@PathVariable UUID id, @RequestBody AgendaRequest c) {
        return AgendaResponse.de(agendas.editar(id, c.aDatos(), ACTOR));
    }

    @PostMapping("/agendas/{id}/activar")
    public AgendaResponse activar(@PathVariable UUID id) {
        return AgendaResponse.de(agendas.activar(id, ACTOR));
    }

    @PostMapping("/agendas/{id}/archivar")
    public AgendaResponse archivar(@PathVariable UUID id) {
        return AgendaResponse.de(agendas.archivar(id, ACTOR));
    }

    @PutMapping("/agendas/{id}/horarios")
    public AgendaResponse horarios(@PathVariable UUID id, @RequestBody TramosRequest c) {
        List<Tramo> tramos = (c.tramos() == null ? List.<TramoJson>of() : c.tramos()).stream().map(t -> {
            try {
                return new Tramo(null, t.diaSemana(), LocalTime.parse(t.desde()), LocalTime.parse(t.hasta()));
            } catch (RuntimeException e) {
                throw new RechazoConCodigoException(422, "tramo_invalido", "Las horas van como 09:00.");
            }
        }).toList();
        return AgendaResponse.de(agendas.reemplazarTramos(id, tramos, ACTOR));
    }

    @PostMapping("/agendas/{id}/bloqueos")
    @ResponseStatus(HttpStatus.CREATED)
    public AgendaResponse bloquear(@PathVariable UUID id, @RequestBody BloqueoRequest c) {
        return AgendaResponse.de(agendas.agregarBloqueo(id, c.desde(), c.hasta(), c.motivo(), ACTOR));
    }

    @DeleteMapping("/agendas/{id}/bloqueos/{bloqueoId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desbloquear(@PathVariable UUID id, @PathVariable UUID bloqueoId) {
        agendas.quitarBloqueo(id, bloqueoId, ACTOR);
    }

    @GetMapping("/agendas/{id}/disponibilidad")
    public DisponibilidadResponse disponibilidad(@PathVariable UUID id, @RequestParam(required = false) Instant desde,
                                                 @RequestParam(required = false) Instant hasta, @RequestParam(defaultValue = "0") int pagina) {
        var p = disponibilidad.pagina(id, desde, hasta, pagina);
        return new DisponibilidadResponse(p.items().stream().map(h -> new HorarioJson(h.inicio(), h.fin())).toList(), p.total(), p.pagina(), p.hayMas());
    }

    @GetMapping("/agendas/{id}/plantillas")
    public List<PlantillaJson> plantillas(@PathVariable UUID id) {
        return plantillas.deAgenda(id).stream().map(e -> new PlantillaJson(e.tipo().name(), e.nombre(), e.estado(), e.variables(),
                e.textoSugerido(), e.conBoton())).toList();
    }
}
