package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.AgendasParaElBot;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Agendas para el bot (spec 040, C7): horarios libres, agendar y reagendar, con scope {@code crm:agenda:write}. La identidad se resuelve como en
 * {@code /operaciones}: un {@code subject_ref} con la cuenta y el interlocutor, y la cuenta debe estar en la credencial. Una agenda o cita de una
 * marca que no es la de la cuenta es 404.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1")
public class IntegracionAgendaController {

    private static final String SCOPE = "crm:agenda:write";

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final AgendasParaElBot agendas;

    public IntegracionAgendaController(IntegracionCredenciales credenciales, JsonContrato json, AgendasParaElBot agendas) {
        this.credenciales = credenciales;
        this.json = json;
        this.agendas = agendas;
    }

    @GetMapping("/agendas/{id}/horarios")
    public ResponseEntity<JsonNode> horarios(@RequestHeader(value = "Authorization", required = false) String token, @PathVariable UUID id,
                                             @RequestParam UUID account_id, @RequestParam(defaultValue = "9") int limite,
                                             @RequestParam(required = false) String despues) {
        credenciales.autenticar(token, SCOPE).cuenta(account_id);
        var h = agendas.horarios(id, account_id, limite, cursor(despues)).orElseThrow(() -> new ErrorIntegracion(404, "agenda_no_encontrada"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(horarios(h));
    }

    /** El botón «Reagendar» solo trae la cita: sus horarios son los de su agenda. */
    @GetMapping("/citas/{id}/horarios")
    public ResponseEntity<JsonNode> horariosDeCita(@RequestHeader(value = "Authorization", required = false) String token, @PathVariable UUID id,
                                                   @RequestParam UUID account_id, @RequestParam(defaultValue = "9") int limite,
                                                   @RequestParam(required = false) String despues) {
        credenciales.autenticar(token, SCOPE).cuenta(account_id);
        var h = agendas.horariosDeCita(id, account_id, limite, cursor(despues)).orElseThrow(() -> new ErrorIntegracion(404, "cita_no_encontrada"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(horarios(h));
    }

    private ObjectNode horarios(AgendasParaElBot.Horarios h) {
        ObjectNode n = json.json.createObjectNode();
        var items = n.putArray("items");
        h.items().forEach(x -> items.addObject().put("inicio_utc", x.inicio().toString()).put("inicio_local", x.inicioLocal()));
        if (h.siguiente() == null) n.putNull("next_cursor"); else n.put("next_cursor", h.siguiente().toString());
        return n;
    }

    private static Instant cursor(String despues) {
        if (despues == null || despues.isBlank()) return null;
        try {
            return java.time.OffsetDateTime.parse(despues).toInstant();
        } catch (RuntimeException e) {
            throw new ErrorIntegracion(422, "parametro_requerido_o_invalido");
        }
    }

    @PostMapping("/agendas/{id}/citas")
    public ResponseEntity<JsonNode> agendar(@RequestHeader(value = "Authorization", required = false) String token,
                                            @RequestHeader("Idempotency-Key") String clave, @PathVariable UUID id, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, SCOPE);
        JsonNode n = json.leer(cuerpo);
        var sujeto = sujeto(p, n);
        try {
            var c = agendas.agendar(id, sujeto.cuenta(), sujeto.interlocutor(), nombre(n), inicio(n), "bot:" + clave);
            return ResponseEntity.status(HttpStatus.CREATED).body(respuesta(c));
        } catch (AgendasParaElBot.Rechazo e) {
            throw rechazo(e);
        }
    }

    @PostMapping("/citas/{id}/reagendar")
    public ResponseEntity<JsonNode> reagendar(@RequestHeader(value = "Authorization", required = false) String token,
                                              @RequestHeader("Idempotency-Key") String clave, @PathVariable UUID id, @RequestBody byte[] cuerpo) {
        var p = credenciales.autenticar(token, SCOPE);
        JsonNode n = json.leer(cuerpo);
        var sujeto = sujeto(p, n);
        try {
            var c = agendas.reagendar(id, sujeto.cuenta(), sujeto.interlocutor(), inicio(n), "bot:" + clave);
            return ResponseEntity.status(HttpStatus.CREATED).body(respuesta(c));
        } catch (AgendasParaElBot.Rechazo e) {
            throw rechazo(e);
        }
    }

    /** Los rechazos de negocio llevan {@code codigo} y, en {@code ya_tiene_cita}, la cita que ya tiene la persona. */
    private static ErrorIntegracion rechazo(AgendasParaElBot.Rechazo e) {
        java.util.Map<String, Object> extra = null;
        if (e.existente != null) {
            extra = java.util.Map.of("cita", java.util.Map.of("id", e.existente.id().toString(), "inicio_utc", e.existente.inicio().toString(),
                    "inicio_local", e.existente.inicioLocal()));
        }
        return new ErrorIntegracion(e.estado, e.codigo, extra);
    }

    private record Sujeto(UUID cuenta, String interlocutor) {
    }

    private Sujeto sujeto(IntegracionCredenciales.Permiso p, JsonNode n) {
        json.campos(n, java.util.Set.of("account_id", "subject_ref", "inicio_utc"), java.util.Set.of("nombre"));
        JsonNode s = n.path("subject_ref");
        json.sujeto(s);
        UUID cuenta = json.id(s, "account_id", true);
        if (!cuenta.equals(json.id(n, "account_id", true))) throw new ErrorIntegracion(422, "sujeto_invalido");
        p.cuenta(cuenta);
        return new Sujeto(cuenta, s.path("interlocutor").asString());
    }

    private String nombre(JsonNode n) {
        return n.hasNonNull("nombre") ? json.texto(n, "nombre", 120) : null;
    }

    private Instant inicio(JsonNode n) {
        return json.fecha(n, "inicio_utc");
    }

    private JsonNode respuesta(AgendasParaElBot.CitaAgendada c) {
        ObjectNode n = json.json.createObjectNode().put("id", c.id().toString()).put("inicio_utc", c.inicio().toString())
                .put("inicio_local", c.inicioLocal()).put("agenda_id", c.agendaId().toString()).put("fin_utc", c.fin().toString())
                .put("hora_local", c.horaLocal()).put("responsable", c.responsable()).put("estado", c.estado());
        if (c.enlaceVideollamada() == null) n.putNull("enlace_videollamada"); else n.put("enlace_videollamada", c.enlaceVideollamada());
        if (c.textoConfirmacion() == null) n.putNull("texto_confirmacion"); else n.put("texto_confirmacion", c.textoConfirmacion());
        return n;
    }
}
