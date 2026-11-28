package com.renaser.crm.renaser_crm.agente.web;

import com.renaser.crm.renaser_crm.agente.aplicacion.GestionAgente;
import com.renaser.crm.renaser_crm.agente.dominio.VersionDelAgente;
import java.time.Instant;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * Las instrucciones y los textos del agente de una marca para la consola (spec 041, C-02, FR-67). Bajo {@code /api/admin}, detrás de la clave del
 * panel; se enciende con {@code RENASER_GESTION_EVENTOS}.
 */
@RestController
@RequestMapping("/api/admin/marcas/{marcaId}/agente")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AgenteController {

    private static final String ACTOR = "CONSOLA";

    private final GestionAgente agente;

    public AgenteController(GestionAgente agente) {
        this.agente = agente;
    }

    public record GuardarRequest(Integer versionBase, String instrucciones, Map<String, String> textos) {
    }

    public record VersionJson(int version, String creadaPor, Instant creadaEn,
                              @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) Integer restauradaDe) {
        static VersionJson de(VersionDelAgente v) {
            return new VersionJson(v.version(), v.creadaPor(), v.creadaEn(), v.restauradaDe());
        }
    }

    public record AgenteResponse(@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS) Integer version, String instrucciones, Map<String, String> textos, List<VersionJson> versiones) {
        static AgenteResponse de(GestionAgente.Vigente v) {
            return new AgenteResponse(v.version(), v.instrucciones(), v.textos(), v.versiones().stream().map(VersionJson::de).toList());
        }
    }

    @GetMapping
    public AgenteResponse ver(@PathVariable UUID marcaId) {
        return AgenteResponse.de(agente.ver(marcaId));
    }

    @PutMapping
    public AgenteResponse guardar(@PathVariable UUID marcaId, @RequestBody GuardarRequest c) {
        return AgenteResponse.de(agente.guardar(marcaId, c.versionBase(), c.instrucciones(), c.textos(), ACTOR));
    }

    @PostMapping("/versiones/{n}/restaurar")
    public AgenteResponse restaurar(@PathVariable UUID marcaId, @PathVariable int n) {
        return AgenteResponse.de(agente.restaurar(marcaId, n, ACTOR));
    }
}
