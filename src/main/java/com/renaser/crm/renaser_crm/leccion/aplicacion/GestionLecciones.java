package com.renaser.crm.renaser_crm.leccion.aplicacion;

import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.dominio.TipoDeLeccion;
import com.renaser.crm.renaser_crm.leccion.dominio.ValidadorDeLeccion;
import com.renaser.crm.renaser_crm.leccion.infraestructura.LeccionesJdbc;
import com.renaser.crm.renaser_crm.shared.ConflictoConActualException;
import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Crear, cambiar y quitar las lecciones de una campaña y encender o apagar su interruptor (spec 044, G5, C-07; contrato
 * {@code /api/admin/campanas/{id}/lecciones}). Crear es idempotente por {@code Idempotency-Key} (UUIDv7 = id); cambiar exige la revisión
 * vista (409 {@code revision_obsoleta}); el orden es único por campaña (409 {@code orden_repetido}). Lo ya programado sale con el texto de hoy:
 * el envío lee la lección cuando su fila despierta, no cuando se programó.
 */
@Service
public class GestionLecciones {

    static final String ACTOR = "consola";

    /** Lo que llega de la consola. {@code dia} son los días después de la inscripción. */
    public record Cuerpo(int orden, int dia, String hora, TipoDeLeccion tipo, String titulo, List<String> redacciones, String pregunta,
                         UUID materialId, String plantillaRespaldo, Boolean activa) {
    }

    private final LeccionesJdbc repositorio;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public GestionLecciones(LeccionesJdbc repositorio, AuditoriaService auditoria, Clock reloj, PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    public List<Leccion> listar(UUID campanaId) {
        campana(campanaId);
        return repositorio.listar(campanaId);
    }

    public boolean activas(UUID campanaId) {
        return campana(campanaId).leccionesActivas();
    }

    public boolean fijarActivas(UUID campanaId, boolean activas) {
        return tx.execute(t -> {
            var campana = campana(campanaId);
            if (campana.leccionesActivas() != activas) {
                repositorio.fijarActivas(campanaId, activas);
                auditoria.registrar(ACTOR, Acciones.LECCIONES_CAMBIADAS, "CAMPANA", campanaId, null, "{\"activas\":" + activas + "}");
            }
            return activas;
        });
    }

    /** La pregunta que lleva guardado un pedido de resumen: la consola no la pide, porque el texto del pedido ya es la pregunta. */
    public static final String PREGUNTA_DEL_PEDIDO = "¿Qué fue lo que más te movió hoy?";

    private static Cuerpo conPreguntaDelPedido(Cuerpo c) {
        if (c.tipo() != TipoDeLeccion.PEDIDO_RESUMEN) {
            return c;
        }
        return new Cuerpo(c.orden(), c.dia(), c.hora(), c.tipo(), c.titulo(), c.redacciones(), PREGUNTA_DEL_PEDIDO, c.materialId(),
                c.plantillaRespaldo(), c.activa());
    }

    public Leccion crear(UUID campanaId, String clave, Cuerpo cuerpo) {
        Cuerpo c = conPreguntaDelPedido(cuerpo);
        UUID id = idDesdeClave(clave);
        try {
            return tx.execute(t -> {
                var previa = repositorio.buscar(id);
                if (previa.isPresent()) {
                    return repeticion(previa.get(), c);
                }
                var campana = campana(campanaId);
                Leccion nueva = armar(id, campanaId, c, campana.marcaId(), 1, reloj.instant().truncatedTo(ChronoUnit.MICROS));
                exigirOrdenLibre(campanaId, nueva.orden(), id);
                repositorio.insertar(nueva);
                auditoria.registrar(ACTOR, Acciones.LECCION_CREADA, "LECCION", id, null, detalle(nueva));
                return nueva;
            });
        } catch (DuplicateKeyException carrera) {
            return tx.execute(t -> repeticion(repositorio.buscar(id).orElseThrow(), c));
        }
    }

    public Leccion cambiar(UUID id, Cuerpo cuerpo, Long revisionVista) {
        Cuerpo c = conPreguntaDelPedido(cuerpo);
        if (revisionVista == null || revisionVista < 1) {
            throw new ErroresPorCampoException(Map.of("expectedRevision", "Falta la revisión que se estaba viendo. Recarga la página."));
        }
        return tx.execute(t -> {
            Leccion actual = repositorio.buscar(id).orElseThrow(this::noExiste);
            var campana = campana(actual.campanaId());
            if (actual.revision() != revisionVista) {
                throw new ConflictoConActualException("revision_obsoleta",
                        "Otra persona cambió esta lección mientras la editabas. Mira cómo quedó antes de guardar.", actual);
            }
            Leccion nueva = armar(id, actual.campanaId(), c, campana.marcaId(), actual.revision() + 1, actual.creadaEn());
            if (nueva.equals(new Leccion(id, actual.campanaId(), actual.orden(), actual.diasDespues(), actual.hora(), actual.tipo(),
                    actual.titulo(), actual.redacciones(), actual.pregunta(), actual.materialId(), actual.plantillaRespaldo(),
                    actual.activa(), actual.creadaEn(), nueva.revision()))) {
                return actual;
            }
            exigirOrdenLibre(actual.campanaId(), nueva.orden(), id);
            repositorio.actualizar(nueva, actual.revision());
            auditoria.registrar(ACTOR, Acciones.LECCION_CAMBIADA, "LECCION", id, null, detalle(nueva));
            return nueva;
        });
    }

    public void quitar(UUID id) {
        tx.executeWithoutResult(t -> {
            Leccion actual = repositorio.buscar(id).orElseThrow(this::noExiste);
            repositorio.borrar(id);
            auditoria.registrar(ACTOR, Acciones.LECCION_QUITADA, "LECCION", id, null, detalle(actual));
        });
    }

    /** Busca por id o, como la consola, por el orden dentro de la campaña. */
    public Leccion buscar(UUID campanaId, String referencia) {
        try {
            return repositorio.buscar(UUID.fromString(referencia)).filter(l -> l.campanaId().equals(campanaId)).orElseThrow(this::noExiste);
        } catch (IllegalArgumentException esOrden) {
            try {
                return repositorio.buscarPorOrden(campanaId, Integer.parseInt(referencia)).orElseThrow(this::noExiste);
            } catch (NumberFormatException e) {
                throw noExiste();
            }
        }
    }

    // ------------------------------------------------------------------ piezas

    private Leccion armar(UUID id, UUID campanaId, Cuerpo c, UUID marcaId, long revision, java.time.Instant creadaEn) {
        LocalTime hora = hora(c.hora());
        Map<String, String> errores = new LinkedHashMap<>(
                ValidadorDeLeccion.errores(c.orden(), c.dia(), hora, c.titulo(), c.redacciones(), c.pregunta()));
        if (c.materialId() != null) {
            var pieza = repositorio.pieza(c.materialId(), marcaId).orElse(null);
            if (pieza == null) {
                errores.put("materialId", "Esa pieza no existe, está apagada o es de otra marca.");
            } else if (!ValidadorDeLeccion.piezaValida(pieza.tipo())) {
                errores.put("materialId", "La pieza de una lección es un audio, un video, un PDF o una imagen.");
            }
        }
        if (!errores.isEmpty()) {
            throw new ErroresPorCampoException(errores);
        }
        String plantilla = c.plantillaRespaldo() == null || c.plantillaRespaldo().isBlank() ? null : c.plantillaRespaldo().strip();
        return new Leccion(id, campanaId, c.orden(), c.dia(), hora, c.tipo() == null ? TipoDeLeccion.LECCION : c.tipo(), c.titulo().strip(),
                c.redacciones().stream().map(String::strip).toList(), c.pregunta().strip(), c.materialId(), plantilla,
                c.activa() == null || c.activa(), creadaEn, revision);
    }

    private static LocalTime hora(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(texto.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw new ErroresPorCampoException(Map.of("hora", "Escribe la hora así: 09:00."));
        }
    }

    private void exigirOrdenLibre(UUID campanaId, int orden, UUID id) {
        repositorio.buscarPorOrden(campanaId, orden).filter(otra -> !otra.id().equals(id)).ifPresent(otra -> {
            throw new ConflictoConActualException("orden_repetido", "Ya hay una lección en el lugar " + orden + ": elige otro orden.", null);
        });
    }

    private Leccion repeticion(Leccion previa, Cuerpo c) {
        if (previa.orden() == c.orden() && previa.pregunta().equals(c.pregunta() == null ? null : c.pregunta().strip())
                && previa.titulo().equals(c.titulo() == null ? null : c.titulo().strip())) {
            return previa;
        }
        throw new ConflictoConActualException("clave_reutilizada", "Esa solicitud ya se usó con otros datos. Vuelve a pulsar «Guardar».", null);
    }

    private LeccionesJdbc.CampanaRef campana(UUID id) {
        return repositorio.campana(id).orElseThrow(() -> new RecursoNoEncontradoException("Esa campaña ya no existe."));
    }

    private RecursoNoEncontradoException noExiste() {
        return new RecursoNoEncontradoException("Esa lección ya no existe.");
    }

    private static String detalle(Leccion l) {
        return "{\"orden\":" + l.orden() + ",\"dia\":" + l.diasDespues() + ",\"tipo\":\"" + l.tipo() + "\",\"revision\":" + l.revision() + "}";
    }

    static UUID idDesdeClave(String clave) {
        try {
            UUID id = UUID.fromString(clave == null ? "" : clave.strip());
            if (id.version() == 7) {
                return id;
            }
        } catch (IllegalArgumentException ignorado) {
            // Se responde abajo, con palabras de la consola.
        }
        throw new IllegalArgumentException("La cabecera Idempotency-Key debe ser un UUIDv7.");
    }
}
