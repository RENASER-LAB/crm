package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.PendientesDeLeccion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaALeccion;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * La persona respondió (spec 044, G5, FR-21, A-03): el bot avisa y el CRM entrega ya, como mensaje libre y una sola vez, las lecciones de audio que
 * esperaban y libera la lección siguiente (la respuesta a la pregunta de una lección es lo que la hace salir). {@code 204} si no había nada. Scope {@code crm:capture}; la cuenta debe estar en la credencial.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1/lecciones")
public class IntegracionLeccionesController {

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final PendientesDeLeccion pendientes;
    private final RespuestaALeccion respuesta;

    public IntegracionLeccionesController(IntegracionCredenciales credenciales, JsonContrato json, PendientesDeLeccion pendientes,
                                          RespuestaALeccion respuesta) {
        this.respuesta = respuesta;
        this.credenciales = credenciales;
        this.json = json;
        this.pendientes = pendientes;
    }

    @PostMapping("/pendientes/entregar")
    public ResponseEntity<JsonNode> entregar(@RequestHeader(value = "Authorization", required = false) String token,
                                             @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        var permiso = credenciales.autenticar(token, "crm:capture");
        JsonNode n = json.leer(cuerpo);
        json.campos(n, Set.of("account_id", "telefono"), Set.of("mensaje_id"));
        var cuenta = json.id(n, "account_id", false);
        permiso.cuenta(cuenta);
        // El bot manda el número con o sin «+»; el CRM lo usa en E.164 y no lo guarda.
        String telefono = "+" + json.texto(n, "telefono", 20).replaceAll("\\D", "");
        int entregadas = pendientes.entregar(cuenta, telefono);
        int liberadas = respuesta.alResponder(telefono);
        if (entregadas == 0 && liberadas == 0) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(json.json.createObjectNode().put("entregadas", entregadas).put("liberadas", liberadas));
    }
}
