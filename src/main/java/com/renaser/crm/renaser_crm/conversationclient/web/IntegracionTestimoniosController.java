package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.TestimoniosDelBot;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Los testimonios que entrega el bot (spec 044, G7, G8): el resumen, el permiso con su evidencia, la revocación y el video. Scope {@code crm:capture}.
 * Idempotente por {@code (conversacion_ref, campana_id)} y tipo: el bot reintenta hasta un 2xx sin duplicar. Nada de esto lleva teléfono.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1/testimonios")
public class IntegracionTestimoniosController {

    private static final String SCOPE = "crm:capture";

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final TestimoniosDelBot testimonios;
    private final ConsultaDeMarcas marcas;

    public IntegracionTestimoniosController(IntegracionCredenciales credenciales, JsonContrato json, TestimoniosDelBot testimonios,
                                            ConsultaDeMarcas marcas) {
        this.marcas = marcas;
        this.credenciales = credenciales;
        this.json = json;
        this.testimonios = testimonios;
    }

    @PostMapping
    public ResponseEntity<JsonNode> entregar(@RequestHeader(value = "Authorization", required = false) String token,
                                             @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var permiso = credenciales.autenticar(token, SCOPE);
        JsonNode n = json.leer(cuerpo);
        // «telefono», «pedido», «canal» y «nombre» llegan del bot pero no se guardan: el banco nunca lleva teléfonos.
        json.campos(n, Set.of("tipo", "conversacion_ref", "referencia", "account_id"),
                Set.of("campana_id", "marca_id", "programa", "resumen", "permiso", "nombre_publico", "evidencia", "telefono", "pedido", "canal",
                        "nombre"));
        var cuenta = json.id(n, "account_id", false);
        permiso.cuenta(cuenta);
        UUID marca = n.has("marca_id") ? json.id(n, "marca_id", false) : marcas.marcaDeCuenta(cuenta)
                .orElseThrow(() -> new ErrorIntegracion(422, "marca_no_encontrada"));
        try {
            var entrega = new TestimoniosDelBot.Entrega(json.texto(n, "tipo", 20), json.texto(n, "conversacion_ref", 128), marca,
                    n.has("campana_id") ? json.id(n, "campana_id", false) : null,
                    n.has("programa") ? json.texto(n, "programa", 120) : null, n.has("resumen") ? json.texto(n, "resumen", 4000) : null,
                    n.has("permiso") ? json.texto(n, "permiso", 20) : null,
                    n.has("nombre_publico") ? json.texto(n, "nombre_publico", 80) : null,
                    n.has("evidencia") ? json.json.writeValueAsString(n.get("evidencia")) : null);
            var r = testimonios.entregar(entrega);
            var respuesta = json.json.createObjectNode().put("id", r.id().toString()).put("estado", r.estado());
            return ResponseEntity.status(r.nuevo() ? HttpStatus.CREATED : HttpStatus.OK).body(respuesta);
        } catch (TestimoniosDelBot.Rechazada e) {
            throw new ErrorIntegracion(409, e.codigo());
        } catch (com.renaser.crm.renaser_crm.shared.ErroresPorCampoException e) {
            throw new ErrorIntegracion(422, "contrato_invalido", java.util.Map.of("campos", e.campos()));
        }
    }

    @PutMapping(value = "/{id}/archivo", consumes = {"video/mp4", "video/3gpp"})
    public ResponseEntity<JsonNode> archivo(@RequestHeader(value = "Authorization", required = false) String token,
                                            @RequestHeader("Idempotency-Key") String clave,
                                            @RequestHeader(value = "Content-Type", required = false) String tipo, @PathVariable UUID id,
                                            @RequestBody byte[] contenido) {
        credenciales.autenticar(token, SCOPE);
        try {
            String archivo = testimonios.subirArchivo(id, tipo, contenido);
            return ResponseEntity.ok(json.json.createObjectNode().put("clave", archivo));
        } catch (TestimoniosDelBot.NoExiste e) {
            throw new ErrorIntegracion(404, "testimonio_no_encontrado");
        } catch (TestimoniosDelBot.Rechazada e) {
            throw new ErrorIntegracion(409, e.codigo());
        } catch (com.renaser.crm.renaser_crm.shared.RechazoConCodigoException e) {
            throw new ErrorIntegracion(e.getEstado() == 400 ? 422 : e.getEstado(), e.getCodigo());
        }
    }
}
