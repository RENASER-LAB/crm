package com.renaser.crm.renaser_crm.leccion.web;

import com.renaser.crm.renaser_crm.leccion.aplicacion.GestionLecciones;
import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.dominio.TipoDeLeccion;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Las lecciones de una campaña en la consola (spec 044, G5; tag {@code grupos-clases}). Como el resto de {@code /api/admin*}: detrás de la clave
 * del panel y apagado sin {@code RENASER_GESTION_EVENTOS}. Una lección se nombra por su id o por su orden dentro de la campaña (la consola usa el orden).
 * No hay lógica aquí: cada ruta llama a {@link GestionLecciones}.
 */
@RestController
@RequestMapping("/api/admin/campanas/{campanaId}/lecciones")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class LeccionesAdminController {

    /** Lo que ve la consola (sin ids internos de la campaña). */
    public record Vista(UUID id, int orden, int dia, String hora, TipoDeLeccion tipo, String titulo, List<String> redacciones, String pregunta,
                        UUID materialId, String plantillaRespaldo, boolean activa, long revision) {
        static Vista de(Leccion l) {
            return new Vista(l.id(), l.orden(), l.diasDespues(), l.hora().toString(), l.tipo(), l.titulo(), l.redacciones(), l.pregunta(),
                    l.materialId(), l.plantillaRespaldo(), l.activa(), l.revision());
        }
    }

    public record Lecciones(boolean activas, List<Vista> lecciones) {
    }

    /** El cuerpo de crear más la revisión que se vio al cambiar. */
    public record Entrada(int orden, int dia, String hora, TipoDeLeccion tipo, String titulo, List<String> redacciones, String pregunta,
                          UUID materialId, String plantillaRespaldo, Boolean activa, Long expectedRevision) {
        GestionLecciones.Cuerpo cuerpo() {
            return new GestionLecciones.Cuerpo(orden, dia, hora, tipo, titulo, redacciones, pregunta, materialId, plantillaRespaldo, activa);
        }
    }

    /** La consola manda {@code activas}; {@code activo} se acepta igual. */
    public record Interruptor(Boolean activas, Boolean activo) {
        boolean valor() {
            return activas != null ? activas : Boolean.TRUE.equals(activo);
        }
    }

    private final GestionLecciones gestion;

    public LeccionesAdminController(GestionLecciones gestion) {
        this.gestion = gestion;
    }

    @GetMapping
    public Lecciones listar(@PathVariable UUID campanaId) {
        return new Lecciones(gestion.activas(campanaId), gestion.listar(campanaId).stream().map(Vista::de).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Vista crear(@PathVariable UUID campanaId, @RequestHeader("Idempotency-Key") String clave, @RequestBody Entrada e) {
        return Vista.de(gestion.crear(campanaId, clave, e.cuerpo()));
    }

    @PutMapping("/{referencia}")
    public Vista cambiar(@PathVariable UUID campanaId, @PathVariable String referencia, @RequestBody Entrada e) {
        Leccion actual = gestion.buscar(campanaId, referencia);
        return Vista.de(gestion.cambiar(actual.id(), e.cuerpo(), e.expectedRevision()));
    }

    @DeleteMapping("/{referencia}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitar(@PathVariable UUID campanaId, @PathVariable String referencia) {
        gestion.quitar(gestion.buscar(campanaId, referencia).id());
    }

    @PutMapping("/activas")
    public Interruptor activas(@PathVariable UUID campanaId, @RequestBody Interruptor cuerpo) {
        boolean activas = gestion.fijarActivas(campanaId, cuerpo.valor());
        return new Interruptor(activas, activas);
    }
}
