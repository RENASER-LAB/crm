package com.renaser.crm.renaser_crm.agente.aplicacion;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Lo que el módulo necesita de {@code lead_calificacion}. Lo implementa {@code infraestructura.CalificacionesJdbc}. */
public interface RepositorioDeCalificaciones {

    record Fila(String nombre, String negocio, String temperatura, String dolor, String notas, String origen) {
    }

    Optional<Fila> de(UUID marcaId, String telefono);

    /** Inserta o reemplaza la fila de la persona en la marca. */
    void guardar(UUID marcaId, String telefono, Fila fila, Instant ahora);
}
