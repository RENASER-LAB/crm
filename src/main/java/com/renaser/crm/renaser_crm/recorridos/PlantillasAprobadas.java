package com.renaser.crm.renaser_crm.recorridos;

/** Pregunta si una plantilla de WhatsApp existe y está aprobada por Meta: lo único que vale fuera de la ventana de 24 h. */
@FunctionalInterface
public interface PlantillasAprobadas {
    boolean aprobada(String nombre);
}
