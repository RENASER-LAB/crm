package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.EstadoDelAgente;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** El estado del servicio de modelos y del agente para la consola (spec 041, C-09, FR-70). Solo lectura y sin secretos. */
@RestController
@RequestMapping("/api/admin/agente/estado")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class EstadoAgenteController {

    private final EstadoDelAgente estado;

    public EstadoAgenteController(EstadoDelAgente estado) {
        this.estado = estado;
    }

    @GetMapping
    public ResponseEntity<JsonNode> ver() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(estado.estado());
    }
}
