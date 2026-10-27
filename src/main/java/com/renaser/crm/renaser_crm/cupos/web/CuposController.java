package com.renaser.crm.renaser_crm.cupos.web;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.cupos.Cupos;

/**
 * Para la consola: cuántos cupos de la campaña están ocupados, reservados y libres, cuántas personas esperan, y cuánto
 * dura la reserva de esa campaña. Solo cuenta; no decide nada.
 *
 * <p>Bajo {@code /api/admin}: es lo administrativo y es lo que el proxy protege con la sesión de la consola.
 */
@RestController
@RequestMapping("/api/admin/campanas/{campanaId}/cupos")
public class CuposController {

    private final Cupos cupos;
    private final Clock reloj;

    public CuposController(Cupos cupos, Clock reloj) {
        this.cupos = cupos;
        this.reloj = reloj;
    }

    @GetMapping
    public Cupos.Resumen resumen(@PathVariable UUID campanaId) {
        return cupos.resumen(campanaId, reloj.instant());
    }

    /** {@code null} en un campo = el valor por defecto de la configuración. */
    public record Reserva(Integer minutosLink, Integer minutosCip) {
    }

    @PutMapping("/reserva")
    public ResponseEntity<Void> reserva(@PathVariable UUID campanaId, @RequestBody Reserva reserva) {
        for (Integer m : new Integer[] {reserva.minutosLink(), reserva.minutosCip()}) {
            if (m != null && (m < 1 || m > 1440)) {
                return ResponseEntity.badRequest().build();
            }
        }
        cupos.configurarReserva(campanaId, reserva.minutosLink(), reserva.minutosCip());
        return ResponseEntity.noContent().build();
    }
}
