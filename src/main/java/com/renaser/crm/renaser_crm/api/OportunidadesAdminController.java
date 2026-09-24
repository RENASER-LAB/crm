package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.TableroOportunidades;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * El pipeline de oportunidades de un evento ({@code /oportunidades}): Nuevo → Interesado →
 * Inscrito → Confirmado → Asistió, más Perdido.
 *
 * <p>Se deriva solo (ver {@link EtapaOportunidad#derivar}). Lo único que el equipo puede tocar es
 * dar una oportunidad por perdida ({@code PUT .../perdido}) y deshacerlo ({@code DELETE}): mover a
 * alguien a «Confirmado» sin que confirmara sería mentirle al tablero.
 *
 * <p>Mismas condiciones que {@link ContactosAdminController}.
 */
@RestController
@RequestMapping("/api/admin/oportunidades")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class OportunidadesAdminController {

    /** Cuerpo opcional de {@code PUT .../perdido}. */
    public record Perdida(String motivo, String autor) {
    }

    private final ContactosService contactos;

    public OportunidadesAdminController(ContactosService contactos) {
        this.contactos = contactos;
    }

    @GetMapping
    public TableroOportunidades tablero(@RequestParam UUID eventoId) {
        return contactos.tablero(eventoId);
    }

    @PutMapping("/{clave}/eventos/{eventoId}/perdido")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void marcarPerdida(@PathVariable UUID clave, @PathVariable UUID eventoId,
                              @RequestBody(required = false) Perdida cuerpo) {
        contactos.marcarPerdida(clave, eventoId, cuerpo == null ? null : cuerpo.motivo(),
                cuerpo == null ? null : cuerpo.autor());
    }

    @DeleteMapping("/{clave}/eventos/{eventoId}/perdido")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void volver(@PathVariable UUID clave, @PathVariable UUID eventoId) {
        contactos.volver(clave, eventoId);
    }
}
