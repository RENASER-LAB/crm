package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ConsultaFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescarteHallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * El flyer de una campaña ({@code contracts/flyers-api.yaml}, specs/003). Detrás de la clave del
 * panel, como toda {@code /api/admin*}, y con el mismo interruptor que las campañas: si el Caddyfile
 * del servidor no protege {@code /api/admin*}, esto no existe.
 */
@RestController
@RequestMapping("/api/admin/campanas/{campanaId}/flyer")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class FlyerAdminController {

    /** {@code idPeticion}: uno nuevo por clic; repetirlo devuelve la misma versión. */
    public record Generar(UUID idPeticion, VersionFlyer.Angulo angulo) {
    }

    /** {@code actor}: el nombre de Ajustes; sin él, se firma «consola». */
    public record Descartar(String motivo, String actor) {
    }

    private final ConsultaFlyer consulta;
    private final GeneracionFlyer generacion;
    private final DescarteHallazgoFlyer descarte;

    public FlyerAdminController(ConsultaFlyer consulta, GeneracionFlyer generacion, DescarteHallazgoFlyer descarte) {
        this.consulta = consulta;
        this.generacion = generacion;
        this.descarte = descarte;
    }

    /** Todo lo que la pantalla del flyer necesita para componer y avisar. 404 si la campaña no existe. */
    @GetMapping
    public ConsultaFlyer.FlyerVista ver(@PathVariable UUID campanaId) {
        return consulta.de(campanaId);
    }

    /**
     * Generar una versión con IA: 201 la nueva, 200 si la petición se repitió; 409 si la campaña está
     * archivada, 422 con lo que falta y 503 con el motivo si la IA no escribió.
     */
    @PostMapping("/versiones")
    public ResponseEntity<ConsultaFlyer.VersionVista> generar(@PathVariable UUID campanaId, @RequestBody Generar peticion) {
        GeneracionFlyer.Generada g = generacion.generar(campanaId, peticion.angulo(), peticion.idPeticion());
        return ResponseEntity.status(g.nueva() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(consulta.version(campanaId, g.version().getId()));
    }

    @GetMapping("/versiones/{versionId}")
    public ConsultaFlyer.VersionVista version(@PathVariable UUID campanaId, @PathVariable UUID versionId) {
        return consulta.version(campanaId, versionId);
    }

    /** Descartar un hallazgo con motivo. Devuelve su versión tal como queda. */
    @PostMapping("/hallazgos/{hallazgoId}/descarte")
    public ConsultaFlyer.VersionVista descartar(@PathVariable UUID campanaId, @PathVariable UUID hallazgoId,
                                                @RequestBody Descartar peticion) {
        UUID versionId = descarte.descartar(campanaId, hallazgoId, peticion.motivo(), peticion.actor());
        return consulta.version(campanaId, versionId);
    }
}
