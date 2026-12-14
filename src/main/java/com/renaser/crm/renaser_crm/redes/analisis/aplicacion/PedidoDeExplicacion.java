package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Lo que se le va a mandar a la IA, guardado con la explicación: las cifras ya calculadas, el texto recortado y la dirección de
 * la imagen (las imágenes mismas se descargan al momento de generar, no se guardan). La {@code ref} (P1 a P6) es lo que la IA
 * ve; el {@code publicacionId} es el de Meta, para que la consola enlace cada punto con su publicación.
 */
public record PedidoDeExplicacion(String cuenta, LocalDate desde, LocalDate hasta, Map<String, BigDecimal> medianas,
                                  List<PublicacionDelPedido> publicaciones) {

    public PedidoDeExplicacion {
        // Ordenadas por nombre: la huella de las cifras no puede depender del orden de un Map.copyOf, que cambia en cada arranque.
        medianas = java.util.Collections.unmodifiableSortedMap(new java.util.TreeMap<>(medianas));
        publicaciones = List.copyOf(publicaciones);
    }

    public record PublicacionDelPedido(String ref, String publicacionId, String grupo, LocalDate fecha, String texto,
                                       Map<String, BigDecimal> cifras, String imagenUrl) {
        public PublicacionDelPedido {
            cifras = java.util.Collections.unmodifiableSortedMap(new java.util.TreeMap<>(cifras));
        }
    }

    /**
     * Todos los números que la IA puede citar, los mismos que admite el agent-service (agents/analisis_contenido/guards.py): los de
     * las cifras y las medianas; el día, el mes y el año de las fechas del periodo y de cada publicación; y los números que ya traen
     * los textos enviados (un precio, un cupo). Cualquier otro es inventado.
     */
    public List<BigDecimal> numerosPermitidos() {
        List<BigDecimal> numeros = new java.util.ArrayList<>(medianas.values());
        for (LocalDate fecha : java.util.Arrays.asList(desde, hasta)) agregarFecha(numeros, fecha);
        for (PublicacionDelPedido p : publicaciones) {
            numeros.addAll(p.cifras().values());
            agregarFecha(numeros, p.fecha());
            var coincidencias = java.util.regex.Pattern.compile("\\d+").matcher(p.texto() == null ? "" : p.texto());
            while (coincidencias.find()) numeros.add(new BigDecimal(coincidencias.group()));
        }
        return numeros;
    }

    private static void agregarFecha(List<BigDecimal> numeros, LocalDate fecha) {
        if (fecha == null) return;
        numeros.add(BigDecimal.valueOf(fecha.getDayOfMonth()));
        numeros.add(BigDecimal.valueOf(fecha.getMonthValue()));
        numeros.add(BigDecimal.valueOf(fecha.getYear()));
    }

    public List<String> refs() {
        return publicaciones.stream().map(PublicacionDelPedido::ref).toList();
    }
}
