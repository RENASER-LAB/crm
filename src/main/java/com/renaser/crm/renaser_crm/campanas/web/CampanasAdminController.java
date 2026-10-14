package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ConsultasCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DiasDeCampana;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EmbudoCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding;
import java.time.LocalDate;
import java.time.LocalTime;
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

    /**
     * {@code CampanaGuardar} del contrato. Con {@code dias} la campaña trae sus fechas y su sede (V18)
     * y {@code diaEventoId} se ignora: pasa a ser el primero. Sin {@code dias}, como antes.
     */
    public record CampanaGuardar(String nombre, UUID diaEventoId, String saludoWa, List<DiaCampanaGuardar> dias) {
    }

    /** {@code id} ausente: día nuevo. Presente (solo al editar): uno que ya es de la campaña. */
    public record DiaCampanaGuardar(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede,
                                    String direccion, String mapsUrl) {
    }

    /** Crear variante: nombre y saludo del enlace de WhatsApp. */
    public record VarianteNueva(String nombre, String saludoWa) {
    }

    private final GestionCampanas gestion;
    private final GestionVariantes variantes;
    private final ConsultasCampanas consultas;
    private final EmbudoCampanas embudo;
    private final RecorridoLanding recorrido;

    public CampanasAdminController(GestionCampanas gestion, GestionVariantes variantes, ConsultasCampanas consultas,
                                   EmbudoCampanas embudo, RecorridoLanding recorrido) {
        this.gestion = gestion;
        this.variantes = variantes;
        this.consultas = consultas;
        this.embudo = embudo;
        this.recorrido = recorrido;
    }

    @GetMapping("/eventos/{eventoId}/campanas")
    public List<ConsultasCampanas.CampanaVista> delEvento(@PathVariable UUID eventoId) {
        return consultas.delEvento(eventoId);
    }

    @PostMapping("/eventos/{eventoId}/campanas")
    @ResponseStatus(HttpStatus.CREATED)
    public ConsultasCampanas.CampanaVista crear(@PathVariable UUID eventoId, @RequestBody CampanaGuardar peticion) {
        return consultas.campana(gestion.crear(eventoId, peticion.nombre(), peticion.diaEventoId(),
                peticion.saludoWa(), dias(peticion)).getId());
    }

    @GetMapping("/campanas/{campanaId}")
    public ConsultasCampanas.CampanaVista detalle(@PathVariable UUID campanaId) {
        return consultas.campana(campanaId);
    }

    @PutMapping("/campanas/{campanaId}")
    public ConsultasCampanas.CampanaVista editar(@PathVariable UUID campanaId, @RequestBody CampanaGuardar peticion) {
        gestion.editar(campanaId, peticion.nombre(), peticion.diaEventoId(), peticion.saludoWa(), dias(peticion));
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

    /** Hasta dónde llega la gente en las landings del generador de la campaña (antes de registrarse). */
    @GetMapping("/campanas/{campanaId}/recorrido")
    public RecorridoLanding.RecorridoCampana recorrido(@PathVariable UUID campanaId) {
        return recorrido.de(campanaId);
    }

    private static List<DiasDeCampana.DiaPedido> dias(CampanaGuardar peticion) {
        return peticion.dias() == null ? null : peticion.dias().stream()
                .map(d -> d == null ? null : new DiasDeCampana.DiaPedido(d.id(), d.fecha(), d.inicio(), d.fin(),
                        d.sede(), d.direccion(), d.mapsUrl()))
                .toList();
    }
}
