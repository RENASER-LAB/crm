package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.KpisResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * KPIs de ventas y del bot para la consola ({@code /kpis}). Sólo lectura.
 *
 * <p>Bajo {@code /api/admin} y no junto a {@code /api/eventos/{id}/metricas} a propósito: dice
 * cuánta gente escribe, qué pide y por qué no le llegan los mensajes, y {@code /api/admin*} ya va
 * en el {@code basic_auth} de Caddy. Una ruta nueva fuera de ahí quedaría abierta hasta que alguien
 * tocara el Caddyfile del servidor, que el despliegue automático no cambia. Por lo mismo se
 * enciende con {@code RENASER_GESTION_EVENTOS}, como {@link EventosAdminController}.
 */
@RestController
@RequestMapping("/api/admin/kpis")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class KpisController {

    private final KpisService kpis;

    public KpisController(KpisService kpis) {
        this.kpis = kpis;
    }

    /**
     * @param eventoId sin él, todos los eventos
     * @param desde    fecha de Lima, incluida; por defecto, 29 días antes de {@code hasta}
     * @param hasta    fecha de Lima, incluida; por defecto, hoy
     */
    @GetMapping
    public KpisResponse kpis(@RequestParam(required = false) UUID eventoId,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return kpis.calcular(eventoId, desde, hasta);
    }
}
