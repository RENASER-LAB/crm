package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.AltaCampana;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * El alta en una pantalla: evento (o uno existente) + campaña + primera landing (specs/011,
 * {@code POST /api/admin/altas}). 201 al crear; 200 si es un reintento con la misma clave y el mismo cuerpo.
 * Detrás de la clave del panel, como toda {@code /api/admin*}, y con el interruptor de la gestión de eventos.
 */
@RestController
@RequestMapping("/api/admin/altas")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AltasAdminController {

    private final AltaCampana altas;

    public AltasAdminController(AltaCampana altas) {
        this.altas = altas;
    }

    @PostMapping
    public ResponseEntity<AltaCampana.AltaCreada> crear(@RequestHeader("Idempotency-Key") UUID clave,
                                                        @RequestBody AltaCampana.Alta alta) {
        AltaCampana.AltaCreada creada = altas.crear(clave, alta);
        return ResponseEntity.status(creada.repetida() ? HttpStatus.OK : HttpStatus.CREATED).body(creada);
    }
}
