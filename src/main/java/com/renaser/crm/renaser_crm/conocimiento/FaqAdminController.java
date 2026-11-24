package com.renaser.crm.renaser_crm.conocimiento;

import java.util.List;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * «Lo que el bot sabe en general» en Ajustes ({@code /api/admin/conocimiento/faq}, spec 011, T025).
 *
 * <p>Como el resto de {@code /api/admin*}: detrás de la clave del panel en Caddy y apagado sin
 * {@code RENASER_GESTION_EVENTOS}. Lo que se guarda aquí lo publica el feed del CRM al bot en un
 * minuto como mucho; el CRM no llama al bot.
 */
@RestController
@RequestMapping("/api/admin/conocimiento/faq")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class FaqAdminController {

    /** {@code FaqCambio} del contrato: lo mismo que al crear, más la revisión que se vio. */
    public record FaqCambio(String pregunta, List<String> palabras, String respuesta, String publico,
                            Long expectedRevision) {
    }

    private final GestionFaq gestion;
    private final SaberDelBot saber;

    public FaqAdminController(GestionFaq gestion, SaberDelBot saber) {
        this.gestion = gestion;
        this.saber = saber;
    }

    @GetMapping
    public List<GestionFaq.Vista> listar(@RequestParam(required = false) UUID marcaId) {
        return saber.conEstado(marcaId == null ? gestion.todas() : gestion.deLaMarca(marcaId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public GestionFaq.Vista crear(@RequestHeader("Idempotency-Key") String clave, @RequestBody GestionFaq.Cuerpo cuerpo) {
        return saber.conEstado(gestion.crear(clave, cuerpo));
    }

    @PutMapping("/{id}")
    public GestionFaq.Vista cambiar(@PathVariable UUID id, @RequestBody FaqCambio cambio) {
        return saber.conEstado(gestion.cambiar(id,
                new GestionFaq.Cuerpo(cambio.pregunta(), cambio.palabras(), cambio.respuesta(), cambio.publico()),
                cambio.expectedRevision()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retirar(@PathVariable UUID id) {
        gestion.retirar(id);
    }
}
