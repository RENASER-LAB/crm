package com.renaser.crm.renaser_crm.agentes.web;

import com.renaser.crm.renaser_crm.agentes.aplicacion.AprobarPropuesta;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ConsultarPropuestas;
import com.renaser.crm.renaser_crm.agentes.aplicacion.DescartarPropuesta;
import com.renaser.crm.renaser_crm.agentes.aplicacion.EditarPropuesta;
import com.renaser.crm.renaser_crm.agentes.aplicacion.MarcarHecha;
import com.renaser.crm.renaser_crm.agentes.aplicacion.MedirResultados;
import com.renaser.crm.renaser_crm.agentes.aplicacion.ReasignarTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * La bandeja de propuestas para atraer más gente (spec 032): ver, editar, aprobar (queda como tarea con responsable y
 * fecha), descartar, marcar hecha y ver cómo les fue. <b>Aprobar no ejecuta nada</b>: la hace una persona del equipo. Bajo
 * {@code /api/admin} (detrás del {@code basic_auth} de Caddy), como {@link ReportesController}, y con las mismas
 * condiciones para existir.
 */
@RestController
@RequestMapping("/api/admin/agentes/propuestas")
@ConditionalOnProperty(name = {"renaser.gestion-eventos", "renaser.agentes.habilitado"}, havingValue = "true")
public class PropuestasController {

    private static final String ACTOR = "CONSOLA";

    private final ConsultarPropuestas consultar;
    private final EditarPropuesta editar;
    private final AprobarPropuesta aprobar;
    private final DescartarPropuesta descartar;
    private final ReasignarTarea reasignar;
    private final MarcarHecha hecha;
    private final MedirResultados medir;

    public PropuestasController(ConsultarPropuestas consultar, EditarPropuesta editar, AprobarPropuesta aprobar,
                                DescartarPropuesta descartar, ReasignarTarea reasignar, MarcarHecha hecha,
                                MedirResultados medir) {
        this.consultar = consultar;
        this.editar = editar;
        this.aprobar = aprobar;
        this.descartar = descartar;
        this.reasignar = reasignar;
        this.hecha = hecha;
        this.medir = medir;
    }

    public record EditarRequest(String cambio, String resultadoEsperado) {
    }

    /** Los campos van sin {@code @NotBlank}: si faltan, el caso de uso responde 422 con palabras de la consola. */
    public record TareaRequest(String responsable, LocalDate fechaLimite) {
    }

    @GetMapping
    public List<PropuestaResponse> listar(@RequestParam UUID marcaId, @RequestParam(required = false) EstadoDePropuesta estado) {
        return consultar.deLaMarca(marcaId, estado).stream().map(PropuestaResponse::de).toList();
    }

    @GetMapping("/resumen")
    public List<PropuestaResponse.Acierto> resumen(@RequestParam UUID marcaId) {
        return consultar.acierto(marcaId).stream().map(PropuestaResponse.Acierto::de).toList();
    }

    /** Mide ahora lo que ya venció (la misma medición corre sola cada día). */
    @PostMapping("/medir")
    public Map<String, Integer> medirAhora() {
        return Map.of("medidos", medir.medirVencidos());
    }

    @GetMapping("/{id}")
    public PropuestaResponse detalle(@PathVariable UUID id) {
        return PropuestaResponse.de(consultar.detalle(id));
    }

    @PutMapping("/{id}")
    public PropuestaResponse editar(@PathVariable UUID id, @RequestBody EditarRequest cuerpo) {
        return PropuestaResponse.de(editar.editar(id, cuerpo.cambio(), cuerpo.resultadoEsperado(), ACTOR));
    }

    @PostMapping("/{id}/aprobar")
    public PropuestaResponse aprobar(@PathVariable UUID id, @RequestBody TareaRequest cuerpo) {
        return PropuestaResponse.de(aprobar.aprobar(id, cuerpo.responsable(), cuerpo.fechaLimite(), ACTOR));
    }

    @PostMapping("/{id}/descartar")
    public PropuestaResponse descartar(@PathVariable UUID id) {
        return PropuestaResponse.de(descartar.descartar(id, ACTOR));
    }

    @PutMapping("/{id}/tarea")
    public PropuestaResponse tarea(@PathVariable UUID id, @RequestBody TareaRequest cuerpo) {
        return PropuestaResponse.de(reasignar.reasignar(id, cuerpo.responsable(), cuerpo.fechaLimite(), ACTOR));
    }

    @PostMapping("/{id}/hecha")
    public PropuestaResponse hecha(@PathVariable UUID id) {
        return PropuestaResponse.de(hecha.marcar(id, ACTOR));
    }
}
