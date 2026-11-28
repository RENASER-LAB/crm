package com.renaser.crm.renaser_crm.testimonios.dominio;

import java.time.Instant;
import java.util.UUID;

/**
 * Un testimonio del banco (spec 044, G7, G8). <b>No tiene teléfono</b>: la persona se identifica por la referencia de su conversación. El anónimo
 * nunca lleva nombre. {@code permisoEvidencia} guarda lo que la persona dijo, cuándo y la versión de la pregunta (JSON).
 */
public record Testimonio(UUID id, UUID marcaId, UUID campanaId, String programa, UUID asistenteId, String conversacionRef,
                         String nombrePublico, PermisoDeTestimonio permiso, String permisoEvidencia, Instant permisoEn,
                         EstadoDeTestimonio estado, String resumen, String archivoClave, String archivoMime, Long archivoBytes,
                         String transcripcion, String transcripcionOrigen, Instant creadoEn, Instant actualizadoEn, Instant revocaEn,
                         Instant borrarArchivoAntesDe, long revision) {

    /** Se puede mostrar en el banco: con permiso y sin revocar. */
    public boolean visible() {
        return permiso != null && permiso.otorga() && estado != EstadoDeTestimonio.REVOCADO;
    }

    public boolean tieneArchivo() {
        return archivoClave != null;
    }

    /** Guarda el resumen (solo lo pone si aún no tiene). */
    public Testimonio conResumen(String nuevoResumen, Instant ahora) {
        return nueva(nombrePublico, permiso, permisoEvidencia, permisoEn, estado, nuevoResumen, archivoClave, archivoMime, archivoBytes,
                transcripcion, transcripcionOrigen, ahora, revocaEn, borrarArchivoAntesDe);
    }

    /**
     * Cambia el permiso con su evidencia, el nombre público (nulo si es anónimo) y el estado que resulta; {@code revoca} y {@code borrarAntes} son
     * las fechas de retiro y de borrado del archivo (las actuales si no se retira).
     */
    public Testimonio conPermiso(String nombre, PermisoDeTestimonio nuevoPermiso, String evidencia, Instant ahora, EstadoDeTestimonio nuevoEstado,
                                 Instant revoca, Instant borrarAntes) {
        return nueva(nombre, nuevoPermiso, evidencia, ahora, nuevoEstado, resumen, archivoClave, archivoMime, archivoBytes,
                transcripcion, transcripcionOrigen, ahora, revoca, borrarAntes);
    }

    /** Marca la revocación: pierde el nombre y fija cuándo se retiró y cuándo debe borrarse el archivo (nulo si no hay). */
    public Testimonio revocado(Instant ahora, Instant borrarAntes) {
        return nueva(null, permiso, permisoEvidencia, permisoEn, EstadoDeTestimonio.REVOCADO, resumen, archivoClave, archivoMime, archivoBytes,
                transcripcion, transcripcionOrigen, ahora, ahora, borrarAntes);
    }

    public Testimonio conTranscripcion(String texto, String origen, Instant ahora) {
        return nueva(nombrePublico, permiso, permisoEvidencia, permisoEn, estado, resumen, archivoClave, archivoMime, archivoBytes,
                texto, origen, ahora, revocaEn, borrarArchivoAntesDe);
    }

    public Testimonio conArchivo(String clave, String mime, long bytes, Instant ahora) {
        return nueva(nombrePublico, permiso, permisoEvidencia, permisoEn, EstadoDeTestimonio.CON_ARCHIVO, resumen, clave, mime, bytes,
                transcripcion, transcripcionOrigen, ahora, revocaEn, borrarArchivoAntesDe);
    }

    /** Siguiente revisión con los campos que cambian; lo demás se conserva. */
    private Testimonio nueva(String nombre, PermisoDeTestimonio nuevoPermiso, String evidencia, Instant nuevoPermisoEn, EstadoDeTestimonio nuevoEstado,
                             String nuevoResumen, String clave, String mime, Long bytes, String texto, String origen, Instant actualizado,
                             Instant revoca, Instant borrarAntes) {
        return new Testimonio(id, marcaId, campanaId, programa, asistenteId, conversacionRef, nombre, nuevoPermiso, evidencia, nuevoPermisoEn,
                nuevoEstado, nuevoResumen, clave, mime, bytes, texto, origen, creadoEn, actualizado, revoca, borrarAntes, revision + 1);
    }
}
