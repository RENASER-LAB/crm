package com.renaser.crm.renaser_crm.devsupport.demo;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.scheduling.AgendaConsulta;
import com.renaser.crm.renaser_crm.shared.events.EstadoAsistente;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;

/**
 * Mando a distancia de la demo. <b>Sólo en perfiles {@code dev} y {@code demo}</b>: en
 * producción este controlador no existe.
 *
 * <p>No es {@code /api/**} a propósito — ese espacio es de P2 y lo consume la UI de P3. Esto
 * vive bajo {@code /dev/demo/**} para que nadie lo confunda con la API real.
 */
@RestController
@RequestMapping("/dev/demo")
@Profile({"dev", "demo"})
public class DemoController {

    private final DemoHarness harness;
    private final AgendaConsulta agenda;

    public DemoController(DemoHarness harness, AgendaConsulta agenda) {
        this.harness = harness;
        this.agenda = agenda;
    }

    /** Crea un evento que empieza dentro de unos minutos, con los offsets del vault. */
    @PostMapping("/evento")
    public Map<String, Object> prepararEvento(
            @RequestParam(defaultValue = "6") int minutosHastaInicio,
            @RequestParam(defaultValue = "2") int duracionMin) {
        EventConfig config = harness.prepararEventoInminente(minutosHastaInicio, duracionMin);
        return Map.of(
                "slug", config.slug(),
                "dias", config.dias(),
                "recordatoriosMin", config.recordatoriosMin(),
                "qrMin", config.qrMin(),
                "encuestaPostMin", config.encuestaPostMin());
    }

    /** Equivalente de {@code POST /api/intake} mientras P2 no lo tenga. */
    @PostMapping("/registro")
    public ResponseEntity<Map<String, Object>> registrar(@RequestBody Registro peticion) {
        EventConfig config = harness.prepararEventoInminente(
                peticion.minutosHastaInicio() == null ? 6 : peticion.minutosHastaInicio(),
                peticion.duracionMin() == null ? 2 : peticion.duracionMin());
        UUID asistenteId = harness.registrar(peticion.nombre(), peticion.telefono(), config);
        return ResponseEntity.accepted().body(Map.of(
                "asistenteId", asistenteId,
                "eventoSlug", config.slug()));
    }

    /** Simula lo que P2 hace al recibir {@code AsistenteConfirmo}: confirmar y emitir tickets. */
    @PostMapping("/{asistenteId}/confirmar")
    public ResponseEntity<Void> confirmar(@PathVariable UUID asistenteId,
                                          @RequestParam(defaultValue = SLUG) String slug) {
        harness.confirmarPorSlug(asistenteId, slug);
        return ResponseEntity.accepted().build();
    }

    /** Simula {@code AsistenteEstadoCambiado}: cancelación, baja o no-show. */
    @PostMapping("/{asistenteId}/estado/{destino}")
    public ResponseEntity<Void> cambiarEstado(@PathVariable UUID asistenteId,
                                              @PathVariable EstadoAsistente destino,
                                              @RequestParam(defaultValue = "CONFIRMADO") EstadoAsistente de) {
        harness.cambiarEstado(asistenteId, de, destino);
        return ResponseEntity.accepted().build();
    }

    /** La agenda de esa persona, para ver en la demo qué quedó programado, enviado o suprimido. */
    @GetMapping("/{asistenteId}/agenda")
    public List<AgendaConsulta.EnvioAgendado> agenda(@PathVariable UUID asistenteId) {
        return agenda.de(asistenteId);
    }

    private static final String SLUG = DemoHarness.SLUG_DEMO;

    public record Registro(String nombre, String telefono, Integer minutosHastaInicio, Integer duracionMin) {
    }
}
