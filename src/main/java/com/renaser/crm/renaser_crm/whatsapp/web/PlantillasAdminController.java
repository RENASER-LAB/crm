package com.renaser.crm.renaser_crm.whatsapp.web;

import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.GestionPlantillas;

/**
 * Plantillas de WhatsApp desde la consola: verlas con su estado en Meta, crearlas y sincronizarlas.
 *
 * <p>Mismas condiciones que el resto de {@code /api/admin}: detrás de la clave del panel
 * ({@code basic_auth} de Caddy) y apagado sin {@code RENASER_GESTION_EVENTOS}.
 */
@RestController
@RequestMapping("/api/admin/plantillas")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class PlantillasAdminController {

    /** Cuerpo de {@code POST}. {@code categoria}: UTILIDAD o MARKETING. {@code idioma} ausente: {@code es}. */
    public record PlantillaNueva(String nombre, String categoria, String idioma, String cuerpo, List<String> ejemplos,
                                 List<String> botones) {
    }

    private final GestionPlantillas gestion;

    public PlantillasAdminController(GestionPlantillas gestion) {
        this.gestion = gestion;
    }

    @GetMapping
    public List<GestionPlantillas.Vista> listar() {
        return gestion.listar();
    }

    /** 201 con la plantilla ya mandada a Meta (normalmente {@code EN_REVISION}). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public GestionPlantillas.Vista crear(@RequestBody PlantillaNueva p) {
        return gestion.crear(new GestionPlantillas.Nueva(p.nombre(), p.categoria(), p.idioma(), p.cuerpo(),
                p.ejemplos(), p.botones()), "consola");
    }

    /** Trae todas las plantillas de la cuenta de Meta y devuelve la lista actualizada. */
    @PostMapping("/sincronizar")
    public List<GestionPlantillas.Vista> sincronizar() {
        return gestion.sincronizar();
    }
}
