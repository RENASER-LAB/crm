package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.util.List;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.AlcanceFormato;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Conversaciones;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.CrecimientoSeguidores;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.PuntoSerie;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Publicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Totales;

/**
 * Todo lo de una cuenta en un periodo: lo que devuelve {@code buildDashboard} del tablero de partida
 * (specs/006, data-model «ResumenCuenta» y el esquema del mismo nombre en el contrato).
 *
 * @param copia                 {@code true} si es la última copia guardada porque Meta falló (research R3)
 * @param copiaMotivo           lo que dijo Meta, sin la clave
 * @param anterior              los totales del periodo anterior; nulo si Meta no los dio
 * @param crecimientoSeguidores nulo con menos de 100 seguidores
 */
public record ResumenCuenta(
        Instant generadoEn,
        boolean copia,
        String copiaMotivo,
        Periodo periodo,
        Cuenta cuenta,
        Totales totales,
        Totales anterior,
        CrecimientoSeguidores crecimientoSeguidores,
        List<PuntoSerie> serieAlcance,
        List<AlcanceFormato> alcancePorFormato,
        List<Publicacion> publicaciones,
        Conversaciones conversaciones) {

    public record Periodo(int dias, Instant desde, Instant hasta) {
    }

    /** @param foto URL firmada del CDN de Meta; caduca (research R7) */
    public record Cuenta(String igId, String paginaId, String paginaNombre, String usuario, String nombre,
                         Long seguidores, Long publicaciones, String foto) {
    }

    /** La misma, marcada como copia guardada: la enseña la caché cuando Meta falla (FR-013). */
    public ResumenCuenta comoCopia(String motivo) {
        return new ResumenCuenta(generadoEn, true, motivo, periodo, cuenta, totales, anterior, crecimientoSeguidores,
                serieAlcance, alcancePorFormato, publicaciones, conversaciones);
    }
}
