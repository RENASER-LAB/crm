package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Lo que el servicio de conversación necesita del calendario de grupos (spec 044, G2). Lo implementa {@code grupos}; lo consume
 * {@code conversationclient} en la ruta de integración. El teléfono de la administradora viaja solo por aquí.
 */
public interface PublicadorDeGrupos {

    /** Las publicaciones que el publicador atiende ya: {@code PROGRAMADA} vencidas y {@code ENTREGADA} (para recordar y avisar). */
    List<Vencida> vencidas(Instant hasta);

    /** Registra el avance que el bot informa. Idempotente por {@code (publicacion, estado)}. */
    ResultadoDeEstado registrarEstado(UUID publicacionId, String estado, Instant ocurrioEn, String publicadaPor);

    /**
     * @param redaccion      la elegida para este grupo, estable (la misma siempre para la misma publicación)
     * @param enlaceArchivo  firmado y vigente; {@code null} en un texto
     * @param administradora quien publica (puesto 1) y, si lo hay, el segundo administrador (puesto 2)
     */
    record Vencida(UUID id, UUID campanaId, UUID marcaId, UUID grupoId, String grupoNombre, String estado, Instant programadaPara,
                   String tipo, String redaccion, String enlaceArchivo, String mimeArchivo, Instant entregadaEn,
                   Instant recordadaEn, Instant avisadaJefeEn, int minutosRecordatorio, int minutosJefe,
                   List<Administrador> administradores) {
    }

    record Administrador(int puesto, String nombre, String telefono) {
    }

    enum ResultadoDeEstado { APLICADO, YA_REGISTRADO }

    /** El estado que el bot informa no cabe en el que tiene la publicación: 409 {@code transicion_invalida}. */
    class TransicionInvalida extends RuntimeException {
        public TransicionInvalida(String mensaje) {
            super(mensaje);
        }
    }

    /** La publicación no existe: 404. */
    class PublicacionNoExiste extends RuntimeException {
        public PublicacionNoExiste(UUID id) {
            super("No existe la publicación " + id);
        }
    }
}
