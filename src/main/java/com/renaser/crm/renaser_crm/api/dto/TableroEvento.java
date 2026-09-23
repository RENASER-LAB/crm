package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** El evento visto como tablero: personas por estado y la secuencia de mensajes con sus números. */
public record TableroEvento(List<Columna> columnas, List<Paso> secuencia) {

    public record Columna(String estado, String etiqueta, List<Persona> personas) {
    }

    /** @param telefono ya enmascarado */
    public record Persona(UUID id, String nombre, String telefono, UltimoMensaje ultimoMensaje,
                          ProximoEnvio proximoEnvio) {
    }

    public record UltimoMensaje(String texto, String direccion, String estado, Instant cuando) {
    }

    public record ProximoEnvio(String etiqueta, Instant cuando) {
    }

    public record Paso(String plantilla, String etiqueta, int offsetMin, long pendientes, long enviados,
                       long fallidos, long suprimidos, long cancelados) {
    }
}
