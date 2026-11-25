package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.AgenteParaElBot;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Las herramientas del agente del bot que necesitan al CRM (spec 041, C-05): {@code perfil}, {@code calificacion}, {@code etapa} y {@code entrada}, con
 * scope {@code crm:agente:write}. La identidad es la de {@code /operaciones}: un {@code subject_ref} con la cuenta y el interlocutor, y la cuenta debe
 * estar en la credencial. Siempre se actúa sobre la persona del {@code subject_ref} y la marca de la cuenta, nunca sobre un dato de un texto.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1/personas")
public class IntegracionAgenteController {

    private static final String SCOPE = "crm:agente:write";

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final AgenteParaElBot agente;

    public IntegracionAgenteController(IntegracionCredenciales credenciales, JsonContrato json, AgenteParaElBot agente) {
        this.credenciales = credenciales;
        this.json = json;
        this.agente = agente;
    }

    private record Sujeto(UUID cuenta, String interlocutor) {
    }

    /** Valida la identidad como en las agendas y, si llega {@code marca}, que sea la de la cuenta. */
    private Sujeto sujeto(String token, JsonNode n, Set<String> requeridos, Set<String> opcionales) {
        var p = credenciales.autenticar(token, SCOPE);
        json.campos(n, requeridos, opcionales);
        JsonNode s = n.path("subject_ref");
        json.sujeto(s);
        UUID cuenta = json.id(s, "account_id", true);
        if (!cuenta.equals(json.id(n, "account_id", true))) throw new ErrorIntegracion(422, "sujeto_invalido");
        p.cuenta(cuenta);
        if (n.has("marca")) {
            UUID marca = json.id(n, "marca", false);
            if (!agente.marcaDe(cuenta).filter(marca::equals).isPresent()) throw new ErrorIntegracion(422, "marca_invalida");
        }
        return new Sujeto(cuenta, s.path("interlocutor").asString());
    }

    @PostMapping("/perfil")
    public ResponseEntity<JsonNode> perfil(@RequestHeader(value = "Authorization", required = false) String token, @RequestBody byte[] cuerpo) {
        JsonNode n = json.leer(cuerpo);
        var s = sujeto(token, n, Set.of("account_id", "subject_ref"), Set.of("marca", "evento"));
        UUID evento = n.has("evento") ? json.id(n, "evento", false) : null;
        return ok(() -> perfil(agente.perfil(s.cuenta(), s.interlocutor(), evento)));
    }

    @PostMapping("/calificacion")
    public ResponseEntity<JsonNode> calificacion(@RequestHeader(value = "Authorization", required = false) String token,
                                                 @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        JsonNode n = json.leer(cuerpo);
        var s = sujeto(token, n, Set.of("account_id", "subject_ref"), Set.of("marca", "temperatura", "dolor", "negocio", "nombre", "notas"));
        var c = new AgenteParaElBot.Calificacion(opcional(n, "nombre"), opcional(n, "negocio"), opcional(n, "temperatura"), opcional(n, "dolor"),
                opcional(n, "notas"));
        return ok(() -> perfil(agente.calificar(s.cuenta(), s.interlocutor(), c)));
    }

    @PostMapping("/etapa")
    public ResponseEntity<Void> etapa(@RequestHeader(value = "Authorization", required = false) String token,
                                      @RequestHeader("Idempotency-Key") String clave, @RequestBody byte[] cuerpo) {
        JsonNode n = json.leer(cuerpo);
        var s = sujeto(token, n, Set.of("account_id", "subject_ref", "evento", "etapa"), Set.of("marca"));
        UUID evento = json.id(n, "evento", false);
        String etapa = json.texto(n, "etapa", 20);
        try {
            // Solo CITA. Cualquier otra etapa, aunque exista, es de la persona o se calcula sola.
            if (!"CITA".equals(etapa)) throw new AgenteParaElBot.Rechazo(409, "etapa_no_permitida");
            agente.marcarCita(s.cuenta(), s.interlocutor(), evento);
        } catch (AgenteParaElBot.Rechazo e) {
            throw rechazo(e);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/entrada")
    public ResponseEntity<JsonNode> entrada(@RequestHeader(value = "Authorization", required = false) String token, @RequestBody byte[] cuerpo) {
        JsonNode n = json.leer(cuerpo);
        var s = sujeto(token, n, Set.of("account_id", "subject_ref", "evento"), Set.of("marca"));
        UUID evento = json.id(n, "evento", false);
        return ok(() -> {
            var e = agente.entrada(s.cuenta(), s.interlocutor(), evento);
            ObjectNode r = json.json.createObjectNode().put("gratis", e.gratis());
            if (e.monto() == null) r.putNull("monto"); else r.put("monto", e.monto());
            if (e.cupos() == null) r.putNull("cupos"); else r.put("cupos", e.cupos());
            return r.put("yaOfrecida", e.yaOfrecida());
        });
    }

    private String opcional(JsonNode n, String campo) {
        if (!n.hasNonNull(campo)) return null;
        if (!n.get(campo).isString()) throw new ErrorIntegracion(422, "contrato_invalido");
        return n.get(campo).asString();
    }

    private ObjectNode perfil(AgenteParaElBot.Perfil p) {
        ObjectNode r = json.json.createObjectNode();
        texto(r, "nombre", p.nombre());
        texto(r, "negocio", p.negocio());
        texto(r, "temperatura", p.temperatura());
        texto(r, "dolor", p.dolor());
        texto(r, "notas", p.notas());
        return r.put("asistio", p.asistio()).put("tieneCita", p.tieneCita()).put("pagoValidado", p.pagoValidado())
                .put("pago_validado", p.pagoValidado()).put("inscrita", p.inscrita());
    }

    private static void texto(ObjectNode r, String campo, String valor) {
        if (valor == null) r.putNull(campo); else r.put(campo, valor);
    }

    private ResponseEntity<JsonNode> ok(java.util.function.Supplier<JsonNode> cuerpo) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cuerpo.get());
        } catch (AgenteParaElBot.Rechazo e) {
            throw rechazo(e);
        }
    }

    /** Los 409 llevan además {@code motivo}, con el mismo valor que {@code codigo}. */
    private static ErrorIntegracion rechazo(AgenteParaElBot.Rechazo e) {
        return e.estado == 409 ? new ErrorIntegracion(e.estado, e.codigo, Map.<String, Object>of("motivo", e.codigo)) : new ErrorIntegracion(e.estado, e.codigo);
    }
}
