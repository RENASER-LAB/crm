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

    /** Todos los números que la IA puede citar: los de las cifras y los de las medianas. Cualquier otro es inventado. */
    public List<BigDecimal> numerosPermitidos() {
        List<BigDecimal> numeros = new java.util.ArrayList<>(medianas.values());
        publicaciones.forEach(p -> numeros.addAll(p.cifras().values()));
        return numeros;
    }

    public List<String> refs() {
        return publicaciones.stream().map(PublicacionDelPedido::ref).toList();
    }
}
