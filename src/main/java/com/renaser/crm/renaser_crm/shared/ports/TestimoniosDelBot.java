package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Lo que el bot entrega al banco de testimonios (spec 044, G7, G8). Lo implementa {@code testimonios}; lo usa {@code conversationclient}. Nada lleva
 * teléfono: la persona se identifica por la referencia de su conversación.
 */
public interface TestimoniosDelBot {

    /** Registra una entrega recuperable. Idempotente por {@code (conversacionRef, campanaId)} y tipo: repetirla no duplica ni cambia nada. */
    Resultado entregar(Entrega entrega);

    /** El video de un testimonio con permiso (≤ 16 MB, mp4 o 3gp). Devuelve la clave del almacén. */
    String subirArchivo(UUID testimonioId, String mime, byte[] contenido);

    /**
     * @param tipo           {@code RESUMEN}, {@code PERMISO} o {@code REVOCACION}
     * @param evidenciaJson  lo que la persona dijo, cuándo y la versión de la pregunta; obligatoria con un permiso que otorga
     */
    record Entrega(String tipo, String conversacionRef, UUID marcaId, UUID campanaId, String programa, String resumen, String permiso,
                   String nombrePublico, String evidenciaJson) {
    }

    record Resultado(UUID id, String estado, boolean nuevo) {
    }

    /** La entrega no cabe en el estado del testimonio (por ejemplo, un video sin permiso): 409. */
    class Rechazada extends RuntimeException {
        private final String codigo;

        public Rechazada(String codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }

        public String codigo() {
            return codigo;
        }
    }

    class NoExiste extends RuntimeException {
        public NoExiste(UUID id) {
            super("No existe el testimonio " + id);
        }
    }
}
