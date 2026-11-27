package com.renaser.crm.renaser_crm.testimonios.aplicacion;

import com.renaser.crm.renaser_crm.shared.ArchivosPermitidos;
import com.renaser.crm.renaser_crm.shared.ConflictoConActualException;
import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.TestimoniosDelBot;
import com.renaser.crm.renaser_crm.testimonios.dominio.EstadoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.PermisoDeTestimonio;
import com.renaser.crm.renaser_crm.testimonios.dominio.Testimonio;
import com.renaser.crm.renaser_crm.testimonios.infraestructura.TestimoniosJdbc;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registrar, otorgar, revocar y completar testimonios (spec 044, G7, G8, C-11, C-12). Todo es <b>idempotente</b>: la entrega del bot se reintenta
 * hasta un 2xx, así que repetirla no duplica ni cambia nada. Reglas: el anónimo nunca guarda nombre; un permiso que otorga exige su evidencia
 * (qué dijo, cuándo, qué pregunta); el video solo se guarda mientras hay permiso; revocar lo oculta ya y fija a 7 días el borrado del archivo.
 */
@Service
public class GestionTestimonios implements TestimoniosDelBot {

    static final String ACTOR = "consola";
    public static final Duration DIAS_PARA_BORRAR = Duration.ofDays(7);
    public static final long MAX_VIDEO_BYTES = 16 * ArchivosPermitidos.MB;

    private final TestimoniosJdbc repositorio;
    private final AlmacenDeArchivos almacen;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public GestionTestimonios(TestimoniosJdbc repositorio, AlmacenDeArchivos almacen, AuditoriaService auditoria, Clock reloj,
                              PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    @Override
    public Resultado entregar(Entrega e) {
        validar(e);
        try {
            return tx.execute(t -> aplicar(e));
        } catch (DuplicateKeyException carrera) {
            return tx.execute(t -> aplicar(e));
        }
    }

    private Resultado aplicar(Entrega e) {
        Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        var existente = repositorio.buscarDeLaConversacion(e.conversacionRef(), e.campanaId());
        if ("REVOCACION".equals(e.tipo())) {
            Testimonio t = existente.orElseThrow(() -> new Rechazada("testimonio_no_encontrado", "No hay testimonio que revocar."));
            return new Resultado(t.id(), revocar(t, ahora).estado().name(), false);
        }
        boolean nuevo = existente.isEmpty();
        Testimonio actual = existente.orElseGet(() -> crear(e, ahora));
        if (actual.estado() == EstadoDeTestimonio.REVOCADO) {
            return new Resultado(actual.id(), actual.estado().name(), false);
        }
        Testimonio nuevoEstado = "RESUMEN".equals(e.tipo()) ? conResumen(actual, e, ahora) : conPermiso(actual, e, ahora);
        if (!nuevoEstado.equals(actual)) {
            repositorio.actualizar(nuevoEstado, actual.revision());
            if (nuevoEstado.estado() == EstadoDeTestimonio.REVOCADO) {
                auditoria.registrar(ACTOR, Acciones.TESTIMONIO_REVOCADO, "TESTIMONIO", actual.id(), null,
                        "{\"borrarArchivoAntesDe\":\"" + nuevoEstado.borrarArchivoAntesDe() + "\"}");
            }
            if ("PERMISO".equals(e.tipo()) && nuevoEstado.permiso() != null && nuevoEstado.permiso().otorga()) {
                auditoria.registrar(ACTOR, Acciones.TESTIMONIO_PERMISO_OTORGADO, "TESTIMONIO", actual.id(), null,
                        "{\"permiso\":\"" + nuevoEstado.permiso() + "\"}");
            }
        }
        return new Resultado(actual.id(), nuevoEstado.estado().name(), nuevo);
    }

    private Testimonio crear(Entrega e, Instant ahora) {
        Testimonio nuevo = new Testimonio(Uuid7.nuevo(), e.marcaId(), e.campanaId(), e.programa(), null, e.conversacionRef(), null, null, null,
                null, EstadoDeTestimonio.RESUMEN, null, null, null, null, null, null, ahora, ahora, null, null, 1);
        repositorio.insertar(nuevo);
        auditoria.registrar(ACTOR, Acciones.TESTIMONIO_REGISTRADO, "TESTIMONIO", nuevo.id(), null, "{\"marca\":\"" + e.marcaId() + "\"}");
        return nuevo;
    }

    private Testimonio conResumen(Testimonio t, Entrega e, Instant ahora) {
        if (t.resumen() != null) {
            return t;
        }
        return copia(t, t.nombrePublico(), t.permiso(), t.permisoEvidencia(), t.permisoEn(), t.estado(), e.resumen(), t.archivoClave(), t.archivoMime(),
                t.archivoBytes(), t.transcripcion(), t.transcripcionOrigen(), ahora, t.revocaEn(), t.borrarArchivoAntesDe());
    }

    private Testimonio conPermiso(Testimonio t, Entrega e, Instant ahora) {
        PermisoDeTestimonio permiso = PermisoDeTestimonio.valueOf(e.permiso());
        if (permiso == t.permiso()) {
            return t;
        }
        String nombre = permiso == PermisoDeTestimonio.CON_NOMBRE ? e.nombrePublico().strip() : null;
        // Quien dio permiso, subió su video y ahora dice «no» retira su testimonio: es una revocación y el video se borra a los 7 días.
        boolean retira = !permiso.otorga() && t.tieneArchivo();
        EstadoDeTestimonio estado = retira ? EstadoDeTestimonio.REVOCADO : !permiso.otorga() ? EstadoDeTestimonio.RESUMEN
                : t.tieneArchivo() ? EstadoDeTestimonio.CON_ARCHIVO : EstadoDeTestimonio.CON_PERMISO;
        return copia(t, nombre, permiso, e.evidenciaJson(), ahora, estado, t.resumen(), t.archivoClave(),
                t.archivoMime(), t.archivoBytes(), t.transcripcion(), t.transcripcionOrigen(), ahora, retira ? ahora : t.revocaEn(),
                retira ? ahora.plus(DIAS_PARA_BORRAR) : t.borrarArchivoAntesDe());
    }

    /** Revocar oculta ya el testimonio y deja el archivo para borrarse a los 7 días. Repetirlo no cambia nada. */
    public Testimonio revocar(UUID id) {
        return tx.execute(t -> revocar(repositorio.buscarBloqueando(id).orElseThrow(() -> new RecursoNoEncontradoException("Ese testimonio ya no existe.")),
                reloj.instant().truncatedTo(ChronoUnit.MICROS)));
    }

    private Testimonio revocar(Testimonio t, Instant ahora) {
        if (t.estado() == EstadoDeTestimonio.REVOCADO) {
            return t;
        }
        Testimonio revocado = copia(t, null, t.permiso(), t.permisoEvidencia(), t.permisoEn(), EstadoDeTestimonio.REVOCADO, t.resumen(),
                t.archivoClave(), t.archivoMime(), t.archivoBytes(), t.transcripcion(), t.transcripcionOrigen(), ahora, ahora,
                t.tieneArchivo() ? ahora.plus(DIAS_PARA_BORRAR) : null);
        repositorio.actualizar(revocado, t.revision());
        auditoria.registrar(ACTOR, Acciones.TESTIMONIO_REVOCADO, "TESTIMONIO", t.id(), null,
                "{\"borrarArchivoAntesDe\":" + (revocado.borrarArchivoAntesDe() == null ? "null" : "\"" + revocado.borrarArchivoAntesDe() + "\"") + "}");
        return revocado;
    }

    /** La transcripción manual (la automática está apagada hasta el OK de Ricardo). Exige la revisión que se vio. */
    public Testimonio transcribir(UUID id, String texto, Long revisionVista) {
        if (revisionVista == null || revisionVista < 1) {
            throw new ErroresPorCampoException(Map.of("expectedRevision", "Falta la revisión que se estaba viendo. Recarga la página."));
        }
        if (texto == null || texto.length() > 8000) {
            throw new ErroresPorCampoException(Map.of("texto", "La transcripción va hasta 8 000 letras."));
        }
        return tx.execute(t -> {
            Testimonio actual = repositorio.buscarBloqueando(id).orElseThrow(() -> new RecursoNoEncontradoException("Ese testimonio ya no existe."));
            if (actual.revision() != revisionVista) {
                throw new ConflictoConActualException("revision_obsoleta", "Otra persona cambió este testimonio. Recarga para ver sus cambios.", null);
            }
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            Testimonio nuevo = copia(actual, actual.nombrePublico(), actual.permiso(), actual.permisoEvidencia(), actual.permisoEn(), actual.estado(),
                    actual.resumen(), actual.archivoClave(), actual.archivoMime(), actual.archivoBytes(), texto.strip(), "MANUAL", ahora,
                    actual.revocaEn(), actual.borrarArchivoAntesDe());
            repositorio.actualizar(nuevo, actual.revision());
            auditoria.registrar(ACTOR, Acciones.TESTIMONIO_TRANSCRIPCION, "TESTIMONIO", id, null, "{\"origen\":\"MANUAL\"}");
            return nuevo;
        });
    }

    @Override
    public String subirArchivo(UUID testimonioId, String mime, byte[] contenido) {
        String tipo = ArchivosPermitidos.exigir(mime, contenido, ArchivosPermitidos.VIDEOS, MAX_VIDEO_BYTES, "el testimonio");
        Testimonio actual = repositorio.buscar(testimonioId).orElseThrow(() -> new NoExiste(testimonioId));
        if (!actual.visible()) {
            throw new Rechazada("sin_permiso", "El video solo se guarda mientras la persona dé su permiso.");
        }
        String clave = "marcas/" + actual.marcaId() + "/testimonios/" + testimonioId + "-" + UUID.randomUUID();
        almacen.guardar(clave, contenido, tipo);
        return tx.execute(t -> {
            Testimonio vigente = repositorio.buscarBloqueando(testimonioId).orElseThrow(() -> new NoExiste(testimonioId));
            if (!vigente.visible()) {
                almacen.borrar(clave);
                throw new Rechazada("sin_permiso", "El permiso se revocó mientras se subía el video.");
            }
            String anterior = vigente.archivoClave();
            Instant ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
            repositorio.actualizar(copia(vigente, vigente.nombrePublico(), vigente.permiso(), vigente.permisoEvidencia(), vigente.permisoEn(),
                    EstadoDeTestimonio.CON_ARCHIVO, vigente.resumen(), clave, tipo, (long) contenido.length, vigente.transcripcion(),
                    vigente.transcripcionOrigen(), ahora, vigente.revocaEn(), vigente.borrarArchivoAntesDe()), vigente.revision());
            if (anterior != null) {
                almacen.borrar(anterior);
            }
            return clave;
        });
    }

    private static void validar(Entrega e) {
        Map<String, String> errores = new LinkedHashMap<>();
        if (e.conversacionRef() == null || e.conversacionRef().isBlank()) {
            errores.put("conversacion_ref", "Falta la referencia de la conversación.");
        }
        if (e.marcaId() == null) {
            errores.put("marca_id", "Falta la marca.");
        }
        if ("PERMISO".equals(e.tipo())) {
            PermisoDeTestimonio permiso = null;
            try {
                permiso = PermisoDeTestimonio.valueOf(e.permiso());
            } catch (IllegalArgumentException | NullPointerException ex) {
                errores.put("permiso", "El permiso es CON_NOMBRE, ANONIMO o SIN_PERMISO.");
            }
            if (permiso == PermisoDeTestimonio.CON_NOMBRE && (e.nombrePublico() == null || e.nombrePublico().isBlank() || e.nombrePublico().length() > 80)) {
                errores.put("nombre_publico", "Con nombre hace falta el nombre, hasta 80 letras.");
            }
            if (permiso != null && permiso.otorga() && (e.evidenciaJson() == null || e.evidenciaJson().isBlank())) {
                errores.put("evidencia", "Un permiso se guarda con su evidencia: qué dijo, cuándo y qué pregunta se le hizo.");
            } else if (permiso != null && permiso.otorga() && !tieneVersionDePregunta(e.evidenciaJson())) {
                errores.put("evidencia", "La evidencia del permiso lleva la versión de la pregunta que se hizo (version_pregunta).");
            }
        } else if ("RESUMEN".equals(e.tipo())) {
            if (e.resumen() == null || e.resumen().isBlank() || e.resumen().length() > 4000) {
                errores.put("resumen", "El resumen va de 1 a 4 000 letras.");
            }
        } else if (!"REVOCACION".equals(e.tipo())) {
            errores.put("tipo", "El tipo es RESUMEN, PERMISO o REVOCACION.");
        }
        if (!errores.isEmpty()) {
            throw new ErroresPorCampoException(errores);
        }
    }

    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    private static boolean tieneVersionDePregunta(String evidenciaJson) {
        try {
            return !JSON.readTree(evidenciaJson).path("version_pregunta").asString("").isBlank();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Testimonio copia(Testimonio t, String nombre, PermisoDeTestimonio permiso, String evidencia, Instant permisoEn,
                                    EstadoDeTestimonio estado, String resumen, String clave, String mime, Long bytes, String transcripcion,
                                    String origen, Instant actualizado, Instant revoca, Instant borrarAntes) {
        return new Testimonio(t.id(), t.marcaId(), t.campanaId(), t.programa(), t.asistenteId(), t.conversacionRef(), nombre, permiso, evidencia,
                permisoEn, estado, resumen, clave, mime, bytes, transcripcion, origen, t.creadoEn(), actualizado, revoca, borrarAntes,
                t.revision() + 1);
    }
}
