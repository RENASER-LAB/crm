package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeMaterial;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * El enlace de una pieza de la biblioteca de material para el bot (spec 040, C6, FR-08): se pide justo antes de enviar, vence a los
 * 15 minutos y solo se entrega si la pieza está activa y la cuenta es de la misma marca; si no, {@code 404 material_no_encontrado}.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1")
public class IntegracionMaterialController {

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final EnlacesDeMaterial material;

    public IntegracionMaterialController(IntegracionCredenciales credenciales, JsonContrato json, EnlacesDeMaterial material) {
        this.credenciales = credenciales;
        this.json = json;
        this.material = material;
    }

    @GetMapping("/material/{id}/enlace")
    public ResponseEntity<JsonNode> enlace(@RequestHeader(value = "Authorization", required = false) String token,
                                           @PathVariable UUID id, @RequestParam UUID account_id) {
        credenciales.autenticar(token, "crm:material:read").cuenta(account_id);
        var e = material.de(id, account_id).orElseThrow(() -> new ErrorIntegracion(404, "material_no_encontrado"));
        var cuerpo = json.json.createObjectNode().put("enlace", e.enlace()).put("vence_en", e.venceEn().toString())
                .put("kind", e.kind()).put("nombre", e.nombre());
        if (e.mime() == null) cuerpo.putNull("mime"); else cuerpo.put("mime", e.mime());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cuerpo);
    }
}
