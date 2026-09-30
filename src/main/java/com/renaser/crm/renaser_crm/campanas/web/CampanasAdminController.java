package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ConsultasCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EmbudoCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Campañas de un evento ({@code contracts/campanas-api.yaml}). Detrás de la clave del panel, como
 * toda {@code /api/admin*}, y con el mismo interruptor que la gestión de eventos: si el Caddyfile
 * del servidor no protege {@code /api/admin*}, esto no existe.
 *
 * <p>La ruta del bot de la campaña ({@code /campanas/{id}/ruta}) no está aquí: es del módulo del bot.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CampanasAdminController {

    /** {@code CampanaGuardar} del contrato. */
    public record CampanaGuardar(String nombre, UUID diaEventoId, String saludoWa) {
    }

    /** Crear variante: nombre y saludo del enlace de WhatsApp. */
    public record VarianteNueva(String nombre, String saludoWa) {
    }

    private final GestionCampanas gestion;
    private final GestionVariantes variantes;
    private final ConsultasCampanas consultas;
    private final EmbudoCampanas embudo;

    public CampanasAdminController(GestionCampanas gestion, GestionVariantes variantes, ConsultasCampanas consultas,
                                   EmbudoCampanas embudo) {
        this.gestion = gestion;
        this.variantes = variantes;
        this.consultas = consultas;
        this.embudo = embudo;
    }

    @GetMapping("/eventos/{eventoId}/campanas")
    public List<ConsultasCampanas.CampanaVista> delEvento(@PathVariable UUID eventoId) {
        return consultas.delEvento(eventoId);
    }

    @PostMapping("/eventos/{eventoId}/campanas")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.CampanaVista crear(@PathVariable UUID eventoId, @RequestBody CampanaGuardar peticion) {
        return consultas.campana(gestion.crear(eventoId, peticion.nombre(), peticion.diaEventoId(),
                peticion.saludoWa()).getId());
    }

    @GetMapping("/campanas/{campanaId}")
    public ConsultasCampanas.CampanaVista detalle(@PathVariable UUID campanaId) {
        return consultas.campana(campanaId);
    }

    @PutMapping("/campanas/{campanaId}")
    public ConsultasCampanas.CampanaVista editar(@PathVariable UUID campanaId, @RequestBody CampanaGuardar peticion) {
        gestion.editar(campanaId, peticion.nombre(), peticion.diaEventoId(), peticion.saludoWa());
        return consultas.campana(campanaId);
    }

    @PostMapping("/campanas/{campanaId}/archivar")
    public ConsultasCampanas.CampanaVista archivar(@PathVariable UUID campanaId) {
        gestion.archivar(campanaId);
        return consultas.campana(campanaId);
    }

    @PostMapping("/campanas/{campanaId}/variantes")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.VarianteDetalle crearVariante(@PathVariable UUID campanaId,
                                                           @RequestBody VarianteNueva peticion) {
        return consultas.variante(variantes.crear(campanaId, peticion.nombre(), peticion.saludoWa()).getId());
    }

    @GetMapping("/campanas/{campanaId}/embudo")
    public EmbudoCampanas.EmbudoCampana embudo(@PathVariable UUID campanaId) {
        return embudo.de(campanaId);
    }
}
