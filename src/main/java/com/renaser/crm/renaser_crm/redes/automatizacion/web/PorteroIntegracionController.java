package com.renaser.crm.renaser_crm.redes.automatizacion.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CatalogoParaPortero;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CredencialPortero;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ErroresRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RecepcionDelPortero;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo que el portero habla con el CRM ({@code /api/integraciones/redes/v1}, specs/014; contrato en
 * {@code contracts/openapi-chatbot-integration.yaml}). Con la credencial de servicio del portero; nada de esto
 * lo ve el navegador (Caddy no lo expone).
 */
@RestController
@RequestMapping("/api/integraciones/redes/v1")
public class PorteroIntegracionController {

    private final CredencialPortero credencial;
    private final CatalogoParaPortero catalogo;
    private final RecepcionDelPortero recepcion;
    private final ObjectMapper json;

    public PorteroIntegracionController(CredencialPortero credencial, CatalogoParaPortero catalogo,
                                        RecepcionDelPortero recepcion, ObjectMapper json) {
        this.credencial = credencial;
        this.catalogo = catalogo;
        this.recepcion = recepcion;
        this.json = json;
    }

    /** El catálogo desde la revisión {@code desde}; 304 si el {@code ETag} no cambió. */
    @GetMapping("/catalogo")
    public ResponseEntity<JsonNode> catalogo(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String autorizacion,
                                             @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String siNoCoincide,
                                             @RequestParam(defaultValue = "0") long desde) {
        credencial.exigir(autorizacion);
        String etag = catalogo.etag(Math.max(0, desde));
        if (etag.equals(siNoCoincide)) {
            return ResponseEntity.status(304).eTag(etag).cacheControl(CacheControl.noCache()).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache()).body(catalogo.catalogo(Math.max(0, desde)));
    }

    @PostMapping("/interacciones")
    public ResponseEntity<JsonNode> interacciones(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String autorizacion,
                                                  @RequestHeader("Idempotency-Key") String clave, @RequestBody JsonNode cuerpo) {
        credencial.exigir(autorizacion);
        var r = recepcion.interacciones(clave, cuerpo);
        ObjectNode salida = json.createObjectNode();
        salida.put("aplicados", r.aplicados());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(salida);
    }

    @PostMapping("/vinculos")
    public ResponseEntity<JsonNode> vinculos(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String autorizacion,
                                             @RequestHeader("Idempotency-Key") String clave, @RequestBody JsonNode cuerpo) {
        credencial.exigir(autorizacion);
        if (clave == null || clave.isBlank()) throw new ErroresRedes.Invalido("Idempotency-Key", "Falta la clave de la solicitud.");
        var v = recepcion.vincular(cuerpo);
        ObjectNode salida = json.createObjectNode();
        if (v.contactoId() != null) salida.put("contacto_id", v.contactoId().toString());
        salida.put("repetido", v.repetido());
        if (v.unidoA() != null) salida.put("unido_a", v.unidoA().toString());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(salida);
    }
}
