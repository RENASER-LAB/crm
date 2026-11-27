package com.renaser.crm.renaser_crm.conversationclient.web;

import com.renaser.crm.renaser_crm.conversationclient.ErrorIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.IntegracionCredenciales;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.ports.PublicadorDeGrupos;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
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
 * El publicador asistido para el bot (spec 044, G2, C-04): lo vencido, con la administradora (el teléfono viaja solo aquí) y la redacción
 * elegida, y el avance que el bot informa. Lectura con {@code crm:capture:read}; escritura con {@code crm:capture}. Idempotente por
 * {@code (publicación, estado)}; una transición que no cabe es 409 {@code transicion_invalida}.
 */
@RestController
@RequestMapping("/api/integraciones/conversacion/v1/grupos/publicaciones")
public class IntegracionGruposController {

    private final IntegracionCredenciales credenciales;
    private final JsonContrato json;
    private final PublicadorDeGrupos publicador;
    private final Clock reloj;

    public IntegracionGruposController(IntegracionCredenciales credenciales, JsonContrato json, PublicadorDeGrupos publicador, Clock reloj) {
        this.credenciales = credenciales;
        this.json = json;
        this.publicador = publicador;
        this.reloj = reloj;
    }

    @GetMapping("/vencidas")
    public ResponseEntity<JsonNode> vencidas(@RequestHeader(value = "Authorization", required = false) String token,
                                             @RequestParam(required = false) String hasta) {
        credenciales.autenticar(token, "crm:capture:read");
        Instant limite = hasta == null || hasta.isBlank() ? reloj.instant() : instante(hasta);
        ObjectNode cuerpo = json.json.createObjectNode();
        var items = cuerpo.putArray("items");
        for (PublicadorDeGrupos.Vencida v : publicador.vencidas(limite)) {
            ObjectNode n = items.addObject();
            n.put("id", v.id().toString()).put("grupo", v.grupoNombre()).put("grupo_id", v.grupoId().toString());
            n.put("campana_id", v.campanaId().toString()).put("marca_id", v.marcaId().toString()).put("estado", v.estado());
            n.put("programada_para", v.programadaPara().toString()).put("tipo", v.tipo()).put("texto", v.redaccion());
            poner(n, "enlace_archivo", v.enlaceArchivo());
            poner(n, "mime_archivo", v.mimeArchivo());
            poner(n, "entregada_en", v.entregadaEn() == null ? null : v.entregadaEn().toString());
            poner(n, "recordada_en", v.recordadaEn() == null ? null : v.recordadaEn().toString());
            poner(n, "avisada_jefe_en", v.avisadaJefeEn() == null ? null : v.avisadaJefeEn().toString());
            n.putObject("minutos").put("recordatorio", v.minutosRecordatorio()).put("jefe", v.minutosJefe());
            // La administradora (puesto 1) y el segundo administrador (puesto 2, o null): el teléfono viaja solo por aquí.
            n.set("administradora", persona(v, 1, n));
            n.set("segundo_administrador", persona(v, 2, n));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cuerpo);
    }

    @PostMapping("/{id}/estados")
    public ResponseEntity<JsonNode> estado(@RequestHeader(value = "Authorization", required = false) String token,
                                           @RequestHeader("Idempotency-Key") String clave, @PathVariable UUID id,
                                           @RequestBody byte[] cuerpo) {
        credenciales.autenticar(token, "crm:capture");
        JsonNode n = json.leer(cuerpo);
        json.campos(n, Set.of("estado", "ocurrio_en"), Set.of("publicada_por"));
        String publicadaPor = n.has("publicada_por") ? json.texto(n, "publicada_por", 80) : null;
        try {
            var resultado = publicador.registrarEstado(id, json.texto(n, "estado", 20), json.fecha(n, "ocurrio_en"), publicadaPor);
            return ResponseEntity.ok().body(json.json.createObjectNode().put("resultado", resultado.name()));
        } catch (PublicadorDeGrupos.PublicacionNoExiste e) {
            throw new ErrorIntegracion(404, "publicacion_no_encontrada");
        } catch (PublicadorDeGrupos.TransicionInvalida e) {
            throw new ErrorIntegracion(409, "transicion_invalida");
        } catch (IllegalArgumentException e) {
            throw new ErrorIntegracion(422, "estado_invalido");
        }
    }

    private static tools.jackson.databind.JsonNode persona(PublicadorDeGrupos.Vencida v, int puesto, ObjectNode padre) {
        return v.administradores().stream().filter(a -> a.puesto() == puesto).findFirst()
                .<tools.jackson.databind.JsonNode>map(a -> padre.objectNode().put("nombre", a.nombre()).put("telefono", a.telefono()))
                .orElse(padre.nullNode());
    }

    private static void poner(ObjectNode n, String campo, String valor) {
        if (valor == null) {
            n.putNull(campo);
        } else {
            n.put(campo, valor);
        }
    }

    private static Instant instante(String texto) {
        try {
            return java.time.OffsetDateTime.parse(texto).toInstant();
        } catch (RuntimeException e) {
            throw new ErrorIntegracion(422, "parametro_requerido_o_invalido");
        }
    }
}
