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
 * Inscrito → Confirmado → Asistió → Cita → Cliente, más Perdido.
 *
 * <p>Se deriva solo (ver {@link EtapaOportunidad#derivar}). Lo único que el equipo puede tocar es
 * dar una oportunidad por perdida ({@code PUT .../perdido}), marcarla «Cita» o «Cliente»
 * ({@code PUT .../etapa}) y deshacerlo ({@code DELETE}): mover a alguien a «Confirmado» sin que
 * confirmara sería mentirle al tablero.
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

    /** Cuerpo de {@code PUT .../etapa}: {@code etapa} es CITA o CLIENTE. */
    public record MarcaDeEtapa(String etapa, String nota, String autor) {
    }

    /**
     * @param campanaId solo quienes llegaron de esa campaña
     * @param etapa     solo esa columna: NUEVO, INTERESADO, INSCRITO, CONFIRMADO, ASISTIO, CITA, CLIENTE o PERDIDO
     */
    @GetMapping
    public TableroOportunidades tablero(@RequestParam UUID eventoId,
                                        @RequestParam(required = false) UUID campanaId,
                                        @RequestParam(required = false) String etapa) {
        return contactos.tablero(eventoId, campanaId, etapa == null || etapa.isBlank() ? null : etapa(etapa));
    }

    /**
     * Marca «Cita» o «Cliente» a mano; idempotente (marcarla otra vez actualiza la nota). 204; 404 si la
     * persona no está en el evento; 400 si {@code etapa} no es CITA ni CLIENTE.
     */
    @PutMapping("/{clave}/eventos/{eventoId}/etapa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void marcarEtapa(@PathVariable UUID clave, @PathVariable UUID eventoId, @RequestBody MarcaDeEtapa cuerpo) {
        if (cuerpo == null || cuerpo.etapa() == null) {
            throw new IllegalArgumentException("Falta la etapa: CITA o CLIENTE");
        }
        contactos.marcarEtapa(clave, eventoId, etapa(cuerpo.etapa()), cuerpo.nota(), cuerpo.autor());
    }

    /** Quita la marca a mano (Cita, Cliente o Perdido): la etapa calculada manda otra vez. */
    @DeleteMapping("/{clave}/eventos/{eventoId}/etapa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void volverEtapa(@PathVariable UUID clave, @PathVariable UUID eventoId) {
        contactos.volver(clave, eventoId);
    }

    private static EtapaOportunidad etapa(String valor) {
        try {
            return EtapaOportunidad.valueOf(valor.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("etapa no vale: " + valor);
        }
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
