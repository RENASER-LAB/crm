package com.renaser.crm.renaser_crm.agentes.aplicacion;

/** Las instrucciones del analista ({@code vault/agentes/analista-proyecto.md}) con su versión. */
public interface FuenteDeInstrucciones {

    /** @param version huella corta del texto: si cambian las instrucciones, cambia la huella del contexto */
    record Instrucciones(String texto, String version) {
    }

    Instrucciones actuales();
}
