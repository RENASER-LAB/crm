package com.renaser.crm.renaser_crm.grupos.aplicacion;

import com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.dominio.PublicacionDeGrupo;
import com.renaser.crm.renaser_crm.grupos.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.grupos.infraestructura.PublicacionesJdbc;
import com.renaser.crm.renaser_crm.shared.ConflictoConActualException;
import com.renaser.crm.renaser_crm.shared.ErroresPorCampoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * El calendario de publicaciones de grupo de una campaña (spec 044, G1; contrato {@code /api/admin/campanas/{id}/publicaciones-grupo}).
 *
 * <ul>
 *   <li><b>Crear es idempotente</b>: la {@code Idempotency-Key} (UUIDv7) es el id. Repetir con el mismo cuerpo devuelve la misma
 *   publicación; con otro, 409 {@code clave_reutilizada}.</li>
 *   <li><b>Editar exige la revisión que se vio</b> (409 {@code revision_obsoleta}) y solo sirve mientras no salió hacia la
 *   administradora (409 {@code publicacion_ya_entregada}).</li>
 *   <li>Un grupo sin administradora deja la publicación en {@code SIN_ADMIN}; al cargarla, vuelve a {@code PROGRAMADA}
 *   ({@link AdministradoresDeGrupo}).</li>
 *   <li>El grupo tiene que existir y estar activo; la imagen o el audio, ser una pieza activa de la marca de la campaña.</li>
 * </ul>
 *
 * <p>Cada paso queda en la auditoría de solo inserción, sin el texto de la publicación.
 */
@Service
public class GestionPublicaciones {

    static final String ACTOR = "consola";
    static final String ENTIDAD = "PUBLICACION_GRUPO";

    /** Lo que llega de la consola. */
    public record Cuerpo(UUID grupoId, Instant programadaPara, TipoDePublicacion tipo, List<String> redacciones, UUID materialId) {
        boolean mismoContenido(PublicacionDeGrupo p) {
            return p.grupoId().equals(grupoId) && p.programadaPara().equals(programadaPara) && p.tipo() == tipo
                    && p.redacciones().equals(redacciones) && java.util.Objects.equals(p.materialId(), materialId);
        }
    }

    /** El interruptor de la campaña y los grupos del calendario que no tienen administradora. */
    public record EstadoDelPublicador(boolean activo, List<UUID> gruposSinAdministradora) {
    }

    private final PublicacionesJdbc repositorio;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public GestionPublicaciones(PublicacionesJdbc repositorio, AuditoriaService auditoria, ObjectMapper json, Clock reloj,
                                PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    public List<PublicacionDeGrupo> listar(UUID campanaId, Instant desde, Instant hasta, UUID grupoId) {
        campana(campanaId);
        return repositorio.listar(campanaId, desde, hasta, grupoId);
    }

    public boolean publicadorActivo(UUID campanaId) {
        return campana(campanaId).publicadorActivo();
    }

    public String nombreDelGrupo(UUID grupoId) {
        return repositorio.nombreDelGrupo(grupoId);
    }

    public PublicacionDeGrupo crear(UUID campanaId, String clave, Cuerpo cuerpo) {
        UUID id = idDesdeClave(clave);
        try {
            return tx.execute(estado -> {
                var previa = repositorio.buscar(id);
                if (previa.isPresent()) {
                    return repeticion(previa.get(), cuerpo);
                }
                return insertar(id, campanaId, cuerpo);
            });
        } catch (DuplicateKeyException carrera) {
            return tx.execute(estado -> repeticion(buscar(id), cuerpo));
        }
    }

    public PublicacionDeGrupo cambiar(UUID id, Cuerpo cuerpo, Long revisionVista) {
        if (revisionVista == null || revisionVista < 1) {
            throw new ErroresPorCampoException(Map.of("expectedRevision", "Falta la revisión que se estaba viendo. Recarga la página."));
        }
        return tx.execute(estado -> {
            PublicacionDeGrupo actual = repositorio.buscarBloqueando(id).orElseThrow(this::noExiste);
            boolean igual = cuerpo.mismoContenido(actual);
            if (actual.revision() != revisionVista) {
                if (igual && actual.revision() == revisionVista + 1) {
                    return actual;
                }
                throw new ConflictoConActualException("revision_obsoleta",
                        "Otra persona cambió esta publicación mientras la editabas. Mira cómo quedó antes de guardar.", actual);
            }
            exigirEditable(actual);
            if (igual) {
                return actual;
            }
            var campana = campana(actual.campanaId());
            validar(cuerpo, campana.marcaId());
            PublicacionDeGrupo nueva = con(actual, cuerpo, estadoSegunAdministradora(cuerpo.grupoId()), actual.revision() + 1);
            if (!repositorio.actualizar(nueva, actual.revision())) {
                throw new ConflictoConActualException("revision_obsoleta", "Otra persona cambió esta publicación. Recarga.", null);
            }
            auditar(Acciones.PUBLICACION_GRUPO_CAMBIADA, nueva);
            return nueva;
        });
    }

    /** Cancelar no borra: queda {@code CANCELADA}. Repetirlo no hace nada la segunda vez. */
    public PublicacionDeGrupo cancelar(UUID id) {
        return tx.execute(estado -> {
            PublicacionDeGrupo actual = repositorio.buscarBloqueando(id).orElseThrow(this::noExiste);
            if (actual.estado() == EstadoDePublicacion.CANCELADA) {
                return actual;
            }
            exigirEditable(actual);
            PublicacionDeGrupo cancelada = copia(actual, EstadoDePublicacion.CANCELADA, actual.revision() + 1);
            repositorio.actualizar(cancelada, actual.revision());
            auditar(Acciones.PUBLICACION_GRUPO_CANCELADA, cancelada);
            return cancelada;
        });
    }

    /** La misma publicación a otra hora; nace programada (o sin administradora) como cualquier alta. */
    public PublicacionDeGrupo duplicar(UUID id, String clave, Instant programadaPara) {
        PublicacionDeGrupo origen = buscar(id);
        return crear(origen.campanaId(), clave,
                new Cuerpo(origen.grupoId(), programadaPara, origen.tipo(), origen.redacciones(), origen.materialId()));
    }

    /** Enciende o apaga el publicador de la campaña (nace apagado) y avisa qué grupos no tienen administradora. */
    public EstadoDelPublicador fijarPublicador(UUID campanaId, boolean activo) {
        return tx.execute(estado -> {
            var campana = campana(campanaId);
            if (campana.publicadorActivo() != activo) {
                repositorio.fijarPublicador(campanaId, activo);
                auditoria.registrar(ACTOR, Acciones.PUBLICADOR_CAMBIADO, "CAMPANA", campanaId, null, "{\"activo\":" + activo + "}");
            }
            return new EstadoDelPublicador(activo, repositorio.gruposSinAdministradora(campanaId));
        });
    }

    // ------------------------------------------------------------------ piezas

    private PublicacionDeGrupo insertar(UUID id, UUID campanaId, Cuerpo cuerpo) {
        var campana = campana(campanaId);
        validar(cuerpo, campana.marcaId());
        PublicacionDeGrupo nueva = new PublicacionDeGrupo(id, campanaId, cuerpo.grupoId(), cuerpo.programadaPara(), cuerpo.tipo(),
                cuerpo.redacciones(), cuerpo.materialId(), estadoSegunAdministradora(cuerpo.grupoId()), null, null, null, null,
                null, ACTOR, 1);
        repositorio.insertar(nueva);
        auditar(Acciones.PUBLICACION_GRUPO_CREADA, nueva);
        return nueva;
    }

    /** Lo que no vale en el cuerpo, dicho por campo, antes de tocar nada. */
    private void validar(Cuerpo cuerpo, UUID marcaId) {
        Map<String, String> errores = new LinkedHashMap<>(
                PublicacionDeGrupo.errores(cuerpo.tipo(), cuerpo.redacciones(), cuerpo.materialId(), cuerpo.programadaPara()));
        if (cuerpo.grupoId() == null || !repositorio.grupoActivo(cuerpo.grupoId())) {
            errores.put("grupoId", "Elige un grupo del catálogo que esté encendido.");
        }
        if (cuerpo.materialId() != null && cuerpo.tipo() != null && !errores.containsKey("materialId")) {
            String tipo = repositorio.tipoDeMaterial(cuerpo.materialId(), marcaId).orElse(null);
            if (tipo == null) {
                errores.put("materialId", "Esa pieza no existe, está apagada o es de otra marca.");
            } else if (!tipo.equals(cuerpo.tipo().name())) {
                errores.put("materialId", "La pieza elegida no es " + (cuerpo.tipo() == TipoDePublicacion.IMAGEN ? "una imagen" : "un audio") + ".");
            }
        }
        if (!errores.isEmpty()) {
            throw new ErroresPorCampoException(errores);
        }
    }

    private EstadoDePublicacion estadoSegunAdministradora(UUID grupoId) {
        return repositorio.tieneAdministradora(grupoId) ? EstadoDePublicacion.PROGRAMADA : EstadoDePublicacion.SIN_ADMIN;
    }

    private static void exigirEditable(PublicacionDeGrupo p) {
        if (!p.estado().editable()) {
            throw new ConflictoConActualException("publicacion_ya_entregada",
                    p.estado() == EstadoDePublicacion.CANCELADA ? "Esa publicación ya está cancelada."
                            : "Esa publicación ya salió hacia la administradora: ya no se puede cambiar.", p);
        }
    }

    private PublicacionesJdbc.CampanaRef campana(UUID id) {
        return repositorio.campana(id).orElseThrow(() -> new RecursoNoEncontradoException("Esa campaña ya no existe."));
    }

    private PublicacionDeGrupo buscar(UUID id) {
        return repositorio.buscar(id).orElseThrow(this::noExiste);
    }

    private RecursoNoEncontradoException noExiste() {
        return new RecursoNoEncontradoException("Esa publicación ya no existe.");
    }

    private PublicacionDeGrupo repeticion(PublicacionDeGrupo previa, Cuerpo cuerpo) {
        if (cuerpo.mismoContenido(previa)) {
            return previa;
        }
        throw new ConflictoConActualException("clave_reutilizada", "Esa solicitud ya se usó con otros datos. Vuelve a pulsar «Guardar».", null);
    }

    private static PublicacionDeGrupo con(PublicacionDeGrupo p, Cuerpo c, EstadoDePublicacion estado, long revision) {
        return new PublicacionDeGrupo(p.id(), p.campanaId(), c.grupoId(), c.programadaPara(), c.tipo(), c.redacciones(), c.materialId(),
                estado, p.entregadaEn(), p.recordadaEn(), p.avisadaJefeEn(), p.publicadaEn(), p.publicadaPor(), p.creadaPor(), revision);
    }

    private static PublicacionDeGrupo copia(PublicacionDeGrupo p, EstadoDePublicacion estado, long revision) {
        return new PublicacionDeGrupo(p.id(), p.campanaId(), p.grupoId(), p.programadaPara(), p.tipo(), p.redacciones(), p.materialId(),
                estado, p.entregadaEn(), p.recordadaEn(), p.avisadaJefeEn(), p.publicadaEn(), p.publicadaPor(), p.creadaPor(), revision);
    }

    private void auditar(String accion, PublicacionDeGrupo p) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("revision", p.revision());
        detalle.put("campana", p.campanaId());
        detalle.put("grupo", p.grupoId());
        detalle.put("programadaPara", p.programadaPara());
        detalle.put("tipo", p.tipo());
        detalle.put("estado", p.estado());
        auditoria.registrar(ACTOR, accion, ENTIDAD, p.id(), null, json.writeValueAsString(detalle));
    }

    /** La clave es el id de la publicación: tiene que ser un UUIDv7, como todo id nuevo. */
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
