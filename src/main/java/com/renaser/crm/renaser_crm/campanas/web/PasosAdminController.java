package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.PasosDeLanding;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Los seis pasos de una landing (specs/Done/033-landings-por-pasos): leerlos, la dirección del paso 4 y las
 * comprobaciones del paso 6. Aprobar (paso 5) sigue siendo {@code POST /variantes/{id}/aprobar}.
 */
@RestController
@RequestMapping("/api/admin/variantes/{varianteId}")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class PasosAdminController {

    public record Direccion(String direccion) {
    }

    private final PasosDeLanding pasos;

    public PasosAdminController(PasosDeLanding pasos) {
        this.pasos = pasos;
    }

    @GetMapping("/pasos")
    public PasosDeLanding.Pasos pasos(@PathVariable UUID varianteId) {
        return pasos.de(varianteId);
    }

    /** Paso 4 de una landing subida: dónde vivirá en otra web. Vacía la quita. */
    @PutMapping("/direccion")
    public PasosDeLanding.Pasos direccion(@PathVariable UUID varianteId, @RequestBody Direccion peticion) {
        return pasos.fijarDireccion(varianteId, peticion == null ? null : peticion.direccion());
    }

    /** Paso 6: su dirección con una marca de prueba que vale 24 horas. */
    @PostMapping("/pasos/enlace-prueba")
    public PasosDeLanding.EnlaceDePrueba enlaceDePrueba(@PathVariable UUID varianteId) {
        return pasos.enlaceDePrueba(varianteId);
    }

    /** Paso 6: «Ya lo vi en Meta». */
    @PostMapping("/pasos/meta-visto")
    public PasosDeLanding.Pasos metaVisto(@PathVariable UUID varianteId) {
        return pasos.vistoEnMeta(varianteId);
    }

    /** Paso 6: el CRM abre su link (landing del generador o que vive en el link del CRM). */
    @PostMapping("/pasos/comprobar-link")
    public PasosDeLanding.Pasos comprobarLink(@PathVariable UUID varianteId) {
        return pasos.comprobarLink(varianteId);
    }
}
