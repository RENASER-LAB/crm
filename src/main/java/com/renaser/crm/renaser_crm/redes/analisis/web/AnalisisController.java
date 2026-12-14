package com.renaser.crm.renaser_crm.redes.analisis.web;

import java.util.Map;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ConsultasDeAnalisis;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LanzarLectura;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.DetalleCuenta;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Vistas.Tablero;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * {@code /api/admin/redes/analisis}: el análisis de videos y flyers (spec 050, plan «API»). Detrás del {@code basic_auth} de
 * Caddy, como toda {@code /api/admin*}. Con el módulo apagado todo es 404 salvo {@code /estado}, que dice que está apagado.
 * Las formas son las de {@code contracts/consola.ts}. Abrir la pantalla nunca consulta a Meta: sale de lo guardado.
 */
@RestController
@RequestMapping("/api/admin/redes/analisis")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class AnalisisController {

    public record Estado(boolean habilitado) {
    }

    private final AnalisisProperties propiedades;
    private final ConsultasDeAnalisis consultas;
    private final LanzarLectura lanzar;

    public AnalisisController(AnalisisProperties propiedades, ConsultasDeAnalisis consultas, LanzarLectura lanzar) {
        this.propiedades = propiedades;
        this.consultas = consultas;
        this.lanzar = lanzar;
    }

    @GetMapping("/estado")
    public Estado estado() {
        return new Estado(propiedades.habilitado());
    }

    @GetMapping
    public Tablero tablero(@RequestParam(defaultValue = "365") int dias, @RequestParam(required = false) UUID marcaId) {
        exigirEncendido();
        return consultas.tablero(Dias.de(dias), marcaId);
    }

    @GetMapping("/cuentas/{red}/{cuentaId}")
    public DetalleCuenta detalle(@PathVariable String red, @PathVariable String cuentaId,
                                 @RequestParam(defaultValue = "365") int dias) {
        exigirEncendido();
        return consultas.detalle(Red.de(red), cuentaId, Dias.de(dias))
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta todavía no se ha leído."));
    }

    /** «Actualizar ahora»: 202 si la lanza, 409 {@code lectura_en_curso} si ya hay una. */
    @PostMapping("/lecturas")
    public ResponseEntity<Map<String, UUID>> actualizarAhora() {
        exigirEncendido();
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("lecturaId", lanzar.lanzar()));
    }

    private void exigirEncendido() {
        if (!propiedades.habilitado()) throw new RecursoNoEncontradoException("El análisis de contenido está apagado.");
    }
}
