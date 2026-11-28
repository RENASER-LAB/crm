package com.renaser.crm.renaser_crm.testimonios.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.testimonios.dominio.EstadoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.Testimonio;
import com.renaser.crm.renaser_crm.testimonios.infraestructura.TestimoniosJdbc;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * El banco de testimonios para la consola (spec 044, G8, C-12). <b>Nunca expone teléfonos</b> (la tabla no los tiene) y <b>por defecto solo muestra los que
 * tienen permiso</b>. Ver los que no lo tienen ({@code permiso=SIN_PERMISO} o {@code TODOS}) exige poder verlos: {@code puedeVerSinPermiso}, que la consola
 * lee para ocultar ese filtro. Un testimonio revocado no se lista ni se descarga. El enlace del archivo vence a los 15 minutos.
 */
@Service
public class ConsultarBanco {

    public static final Duration VIGENCIA_ENLACE = Duration.ofMinutes(15);

    /** Lo que ve la consola de cada testimonio. */
    public record Vista(UUID id, UUID marcaId, String marcaNombre, UUID campanaId, String campanaNombre, String programa, String permiso,
                        String estado, String nombrePublico, String resumen, String transcripcion, boolean tieneArchivo, String archivoMime,
                        long revision) {
    }

    public record Banco(boolean puedeVerSinPermiso, List<Vista> items) {
    }

    public record Enlace(String url, Instant venceEn) {
    }

    private final TestimoniosJdbc repositorio;
    private final EnlacesDeArchivos enlaces;
    private final Clock reloj;
    private final boolean puedeVerSinPermiso;

    public ConsultarBanco(TestimoniosJdbc repositorio, EnlacesDeArchivos enlaces, Clock reloj,
                          @Value("${renaser.testimonios.ver-sin-permiso:false}") boolean puedeVerSinPermiso) {
        this.repositorio = repositorio;
        this.enlaces = enlaces;
        this.reloj = reloj;
        this.puedeVerSinPermiso = puedeVerSinPermiso;
    }

    public Banco listar(UUID marcaId, String permiso, String programa, UUID campanaId, String estado) {
        String pedido = permiso == null || permiso.isBlank() ? null : permiso.strip().toUpperCase(java.util.Locale.ROOT);
        boolean sinPermiso = "SIN_PERMISO".equals(pedido) || "TODOS".equals(pedido);
        if (sinPermiso && !puedeVerSinPermiso) {
            throw new RechazoConCodigoException(403, "sin_permiso_para_ver",
                    "Ver los testimonios sin permiso exige administrar la marca: aquí solo se muestran los que sí lo dieron.");
        }
        List<String> permisos = pedido == null ? List.of("CON_NOMBRE", "ANONIMO")
                : "TODOS".equals(pedido) ? List.of() : List.of(pedido);
        if (pedido != null && !sinPermiso && !List.of("CON_NOMBRE", "ANONIMO").contains(pedido)) {
            throw new RechazoConCodigoException(400, "permiso_invalido", "El permiso es CON_NOMBRE, ANONIMO, SIN_PERMISO o TODOS.");
        }
        var filtro = new TestimoniosJdbc.Filtro(marcaId, permisos, vacioANulo(programa), campanaId, vacioANulo(estado));
        List<Vista> items = repositorio.listar(filtro).stream().filter(t -> t.estado() != EstadoDeTestimonio.REVOCADO).map(this::vista).toList();
        return new Banco(puedeVerSinPermiso, items);
    }

    /** Un testimonio visible; los revocados y los sin permiso (sin poder verlos) son «no existe». */
    public Vista uno(UUID id) {
        return vista(visible(id));
    }

    public Enlace enlaceDelArchivo(UUID id) {
        Testimonio t = visible(id);
        if (!t.tieneArchivo()) {
            throw new RecursoNoEncontradoException("Ese testimonio no tiene video.");
        }
        Instant vence = reloj.instant().plus(VIGENCIA_ENLACE);
        return new Enlace(enlaces.enlace(t.archivoClave(), t.archivoMime(), vence), vence);
    }

    private Testimonio visible(UUID id) {
        Testimonio t = repositorio.buscar(id).orElseThrow(() -> new RecursoNoEncontradoException("Ese testimonio ya no existe."));
        if (t.estado() == EstadoDeTestimonio.REVOCADO || !t.visible() && !puedeVerSinPermiso) {
            throw new RecursoNoEncontradoException("Ese testimonio ya no existe.");
        }
        return t;
    }

    /** Cómo ve la consola un testimonio que acaba de cambiar (también uno recién revocado). */
    public Vista vistaDe(Testimonio t) {
        return vista(t);
    }

    private Vista vista(Testimonio t) {
        return new Vista(t.id(), t.marcaId(), repositorio.nombreDeMarca(t.marcaId()).orElse(""), t.campanaId(),
                t.campanaId() == null ? null : repositorio.nombreDeCampana(t.campanaId()).orElse(null), t.programa(),
                t.permiso() == null ? null : t.permiso().name(), t.estado().name(), t.nombrePublico(), t.resumen(), t.transcripcion(),
                t.tieneArchivo(), t.archivoMime(), t.revision());
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
