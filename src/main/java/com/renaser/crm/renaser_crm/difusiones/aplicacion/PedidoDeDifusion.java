package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import java.util.Map;
import java.util.UUID;

/**
 * Lo que el operador arma para una difusión: la marca, el número de salida ({@code cuentaId} nulo = el principal), la
 * plantilla aprobada con su idioma, lo que va en cada variable ({@code "1"}, {@code "2"}…: texto fijo o {@code {nombre}}),
 * el texto de respaldo para quien no tiene nombre, las fuentes del público y, solo para la plantilla
 * {@code invitacion_evento}, el evento al que se invita ({@code eventoId}).
 */
public record PedidoDeDifusion(UUID marcaId, UUID cuentaId, String plantilla, String idioma, Map<String, String> variables,
                               String respaldoNombre, Fuentes fuentes, UUID eventoId) {

    /** Sin evento: lo normal. Solo la plantilla {@code invitacion_evento} lo necesita. */
    public PedidoDeDifusion(UUID marcaId, UUID cuentaId, String plantilla, String idioma, Map<String, String> variables,
                            String respaldoNombre, Fuentes fuentes) {
        this(marcaId, cuentaId, plantilla, idioma, variables, respaldoNombre, fuentes, null);
    }
}
