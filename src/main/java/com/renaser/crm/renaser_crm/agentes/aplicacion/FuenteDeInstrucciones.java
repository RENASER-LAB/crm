package com.renaser.crm.renaser_crm.agentes.aplicacion;

/**
 * Las instrucciones del analista ({@code vault/agentes/analista-proyecto.md}) con su versión, y las de cada marca
 * ({@code vault/marcas/<slug>.md}, spec 032).
 */
public interface FuenteDeInstrucciones {

    /** @param version huella corta del texto: si cambian las instrucciones, cambia la huella del contexto */
    record Instrucciones(String texto, String version) {
    }

    Instrucciones actuales();

    /**
     * Las genéricas más las de la marca. Si el archivo de la marca no existe, está vacío o sigue como borrador sin aprobar
     * ({@code estado: borrador}), solo las genéricas.
     */
    Instrucciones deMarca(String slug);
}
