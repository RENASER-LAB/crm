package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;

/**
 * La {@code Explicacion} de {@code contracts/consola.ts}. Un texto bloqueado o fallido no lleva puntos: no se muestra (AC-14).
 *
 * @param motivo dicho para personas, si está {@code FALLIDA} o {@code BLOQUEADA}
 * @param imagenesVistas cuántas de las {@code publicaciones} la IA vio con su imagen: si son menos, lo dice la pantalla (FR-036)
 */
public record ExplicacionVista(UUID id, Formato formato, int dias, EstadoExplicacion estado, String motivo, Instant generadaEn,
                               int publicaciones, int imagenesVistas, List<PuntoVista> mejores, List<PuntoVista> peores,
                               List<PuntoVista> acciones, List<String> suposiciones) {

    public record PuntoVista(String texto, List<String> publicacionIds) {
    }
}
