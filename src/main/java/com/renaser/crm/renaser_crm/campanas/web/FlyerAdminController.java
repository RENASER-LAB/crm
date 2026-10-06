package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ConsultaFlyer;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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

    private final ConsultaFlyer consulta;

    public FlyerAdminController(ConsultaFlyer consulta) {
        this.consulta = consulta;
    }

    /** Todo lo que la pantalla del flyer necesita para componer y avisar. 404 si la campaña no existe. */
    @GetMapping
    public ConsultaFlyer.FlyerVista ver(@PathVariable UUID campanaId) {
        return consulta.de(campanaId);
    }
}
