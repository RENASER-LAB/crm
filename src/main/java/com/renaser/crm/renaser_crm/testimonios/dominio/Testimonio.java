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
}
