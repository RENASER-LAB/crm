package com.renaser.crm.renaser_crm.grupos;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Los grupos de WhatsApp en Ajustes ({@code /api/admin/grupos-whatsapp}, specs/013).
 *
 * <p>Como el resto de {@code /api/admin*}: detrás de la clave del panel en Caddy y apagado sin
 * {@code RENASER_GESTION_EVENTOS}. Lo que se guarda aquí lo publica el feed del CRM al bot en un minuto como
 * mucho; el CRM no llama al bot.
 */
@RestController
@RequestMapping("/api/admin/grupos-whatsapp")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class GruposAdminController {

    /** {@code GrupoCambio} del contrato: lo mismo que al crear, más si está activo y la revisión que se vio. */
    public record GrupoCambio(String nombre, String enlace, List<String> ciudades, Boolean fueraDelPeru, Boolean activo,
                              Long expectedRevision) {
    }

    private final GestionGrupos gestion;

    public GruposAdminController(GestionGrupos gestion) {
        this.gestion = gestion;
    }

    @GetMapping
    public List<GestionGrupos.Vista> listar() {
        return gestion.todos();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public GestionGrupos.Vista crear(@RequestHeader("Idempotency-Key") String clave, @RequestBody GestionGrupos.Cuerpo cuerpo) {
        return gestion.crear(clave, cuerpo);
    }

    @PutMapping("/{id}")
    public GestionGrupos.Vista cambiar(@PathVariable UUID id, @RequestBody GrupoCambio c) {
        return gestion.cambiar(id, new GestionGrupos.Cuerpo(c.nombre(), c.enlace(), c.ciudades(), c.fueraDelPeru()),
                c.activo(), c.expectedRevision());
    }

    /** {@code BORRADO} si nadie lo usaba; {@code DESACTIVADO} si una campaña o un evento lo tiene. */
    @DeleteMapping("/{id}")
    public Map<String, String> quitar(@PathVariable UUID id) {
        return Map.of("resultado", gestion.quitar(id).name());
    }
}
