package com.renaser.crm.renaser_crm.grupos;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * Crear, cambiar y quitar los grupos de WhatsApp (specs/013; contrato {@code /api/admin/grupos-whatsapp}).
 *
 * <ul>
 *   <li><b>Crear es idempotente</b>: la {@code Idempotency-Key} (UUIDv7 del navegador) es el id del grupo.
 *   Repetir con el mismo cuerpo devuelve el mismo; con otro cuerpo, 409 {@code clave_reutilizada}.</li>
 *   <li><b>Cambiar exige la revisión que se vio</b>: si otra persona guardó antes, 409 {@code revision_obsoleta}.</li>
 *   <li><b>Quitar</b> borra el grupo si nadie lo usa; si una campaña o un evento lo tiene, solo lo desactiva.</li>
 *   <li>Entre los grupos <b>activos</b> una ciudad es de un solo grupo, el enlace no se repite y a lo más uno es
 *   «fuera del Perú».</li>
 * </ul>
 *
 * <p>Cada paso queda en la auditoría de solo inserción.
 */
@Service
public class GestionGrupos {

    /** La consola no tiene usuario por persona: actúa «consola», como el resto de sus acciones. */
    static final String ACTOR = "consola";
    static final String ENTIDAD = "GRUPO_WHATSAPP";

    /** Lo que llega de la consola (GrupoNuevo / GrupoCambio del contrato). */
    public record Cuerpo(String nombre, String enlace, List<String> ciudades, Boolean fueraDelPeru) {
    }

    public enum Resultado { BORRADO, DESACTIVADO }

    /** Lo que ve la consola. {@code ciudades} son las escritas por el equipo. */
    public record Vista(UUID id, String nombre, String enlace, List<String> ciudades, boolean fueraDelPeru, boolean activo,
                        long revision, EnUso enUso) {
        static Vista de(GrupoWhatsapp g, GruposRepository.EnUso uso) {
            return new Vista(g.id(), g.nombre(), g.enlace(), g.ciudadesTexto(), g.fueraDelPeru(), g.activo(), g.revision(),
                    new EnUso(uso.campanas(), uso.eventos()));
        }
    }

    public record EnUso(long campanas, long eventos) {
    }

    /** 422 con un mensaje en llano por campo: no se guardó nada. */
    public static class GrupoInvalido extends RuntimeException {
        private final Map<String, String> campos;

        GrupoInvalido(Map<String, String> campos) {
            super("Revisa lo marcado: no se guardó nada.");
            this.campos = Map.copyOf(campos);
        }

        public Map<String, String> campos() {
            return campos;
        }
    }

    /** 409 con su código y, si lo hay, el grupo como está ahora. */
    public static class GrupoEnConflicto extends RuntimeException {
        private final String codigo;
        private final transient Vista actual;

        GrupoEnConflicto(String codigo, String mensaje, Vista actual) {
            super(mensaje);
            this.codigo = codigo;
            this.actual = actual;
        }

        public String codigo() {
            return codigo;
        }

        public Vista actual() {
            return actual;
        }
    }

    private final GruposRepository repositorio;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public GestionGrupos(GruposRepository repositorio, AuditoriaService auditoria, ObjectMapper json, Clock reloj,
                         PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    public List<Vista> todos() {
        return repositorio.todos().stream().map(g -> Vista.de(g, repositorio.enUso(g.id()))).toList();
    }

    public Vista uno(UUID id) {
        return vista(buscar(id));
    }

    private GrupoWhatsapp buscar(UUID id) {
        return repositorio.buscar(id).orElseThrow(() -> new RecursoNoEncontradoException("Ese grupo ya no existe."));
    }

    private Vista vista(GrupoWhatsapp g) {
        return Vista.de(g, repositorio.enUso(g.id()));
    }

    public Vista crear(String clave, Cuerpo cuerpo) {
        UUID id = idDesdeClave(clave);
        Limpio limpio = limpiar(cuerpo);
        try {
            return tx.execute(estado -> {
                var previo = repositorio.buscar(id);
                if (previo.isPresent()) return repeticion(previo.get(), limpio);
                List<GrupoWhatsapp> todos = repositorio.bloquearTodos();
                comprobarUnicidad(todos, id, limpio, true);
                Instant ahora = ahora();
                GrupoWhatsapp nuevo = new GrupoWhatsapp(id, limpio.nombre, limpio.enlace, limpio.claves(),
                        limpio.textos(), limpio.fuera, true, 1, ACTOR, ahora, ahora);
                repositorio.insertar(nuevo);
                auditar(Acciones.GRUPO_CREADO, nuevo);
                return vista(nuevo);
            });
        } catch (DuplicateKeyException carrera) {
            return tx.execute(estado -> repeticion(buscar(id), limpio));
        }
    }

    public Vista cambiar(UUID id, Cuerpo cuerpo, Boolean activo, Long revisionVista) {
        if (revisionVista == null || revisionVista < 1) {
            throw new GrupoInvalido(Map.of("expectedRevision", "Falta la revisión que se estaba viendo. Recarga la página."));
        }
        Limpio limpio = limpiar(cuerpo);
        return tx.execute(estado -> {
            List<GrupoWhatsapp> todos = repositorio.bloquearTodos();
            GrupoWhatsapp actual = todos.stream().filter(g -> g.id().equals(id)).findFirst()
                    .orElseThrow(() -> new RecursoNoEncontradoException("Ese grupo ya no existe."));
            boolean seraActivo = activo == null ? actual.activo() : activo;
            boolean igual = actual.mismoContenido(limpio.nombre, limpio.enlace, limpio.textos(), limpio.fuera)
                    && seraActivo == actual.activo();
            if (actual.revision() != revisionVista) {
                if (igual && actual.revision() == revisionVista + 1) return vista(actual);
                throw new GrupoEnConflicto("revision_obsoleta",
                        "Otra persona cambió este grupo mientras lo editabas. Mira cómo quedó antes de guardar.", vista(actual));
            }
            if (igual) return vista(actual);
            comprobarUnicidad(todos, id, limpio, seraActivo);
            GrupoWhatsapp nuevo = new GrupoWhatsapp(id, limpio.nombre, limpio.enlace, limpio.claves(), limpio.textos(),
                    limpio.fuera, seraActivo, actual.revision() + 1, actual.creadoPor(), actual.creadoEn(), ahora());
            if (!repositorio.actualizar(nuevo, actual.revision())) {
                throw new GrupoEnConflicto("revision_obsoleta", "Otra persona cambió este grupo. Recarga para ver sus cambios.", null);
            }
            String accion = actual.activo() == seraActivo ? Acciones.GRUPO_CAMBIADO
                    : seraActivo ? Acciones.GRUPO_REACTIVADO : Acciones.GRUPO_DESACTIVADO;
            auditar(accion, nuevo);
            return vista(nuevo);
        });
    }

    /** Quitar un grupo en uso lo apaga; sin uso, lo borra. Repetirlo no hace nada la segunda vez. */
    public Resultado quitar(UUID id) {
        return tx.execute(estado -> {
            List<GrupoWhatsapp> todos = repositorio.bloquearTodos();
            GrupoWhatsapp actual = todos.stream().filter(g -> g.id().equals(id)).findFirst()
                    .orElseThrow(() -> new RecursoNoEncontradoException("Ese grupo ya no existe."));
            if (repositorio.enUso(id).alguno()) {
                if (actual.activo()) {
                    GrupoWhatsapp apagado = new GrupoWhatsapp(id, actual.nombre(), actual.enlace(), actual.ciudades(),
                            actual.ciudadesTexto(), actual.fueraDelPeru(), false, actual.revision() + 1, actual.creadoPor(),
                            actual.creadoEn(), ahora());
                    repositorio.actualizar(apagado, actual.revision());
                    auditar(Acciones.GRUPO_DESACTIVADO, apagado);
                }
                return Resultado.DESACTIVADO;
            }
            repositorio.borrar(id);
            auditar(Acciones.GRUPO_BORRADO, actual);
            return Resultado.BORRADO;
        });
    }

    /** Al microsegundo, como lo guarda la base. */
    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private Vista repeticion(GrupoWhatsapp previo, Limpio limpio) {
        if (previo.mismoContenido(limpio.nombre, limpio.enlace, limpio.textos(), limpio.fuera)) return vista(previo);
        throw new GrupoEnConflicto("clave_reutilizada", "Esa solicitud ya se usó con otros datos. Vuelve a pulsar «Guardar».", null);
    }

    private void auditar(String accion, GrupoWhatsapp g) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("revision", g.revision());
        detalle.put("nombre", g.nombre());
        detalle.put("enlace", g.enlace());
        detalle.put("ciudades", g.ciudadesTexto());
        detalle.put("fueraDelPeru", g.fueraDelPeru());
        detalle.put("activo", g.activo());
        auditoria.registrar(ACTOR, accion, ENTIDAD, g.id(), null, json.writeValueAsString(detalle));
    }

    // ------------------------------------------------------------------ reglas

    static final int NOMBRE_MIN = 2, NOMBRE_MAX = 80, CIUDADES_MAX = 50, CIUDAD_MIN = 2, CIUDAD_MAX = 60;

    /** Lo escrito, ya limpio: el enlace normalizado y las ciudades sin repetir. */
    record Limpio(String nombre, String enlace, Map<String, String> ciudades, boolean fuera) {
        List<String> claves() {
            return List.copyOf(ciudades.keySet());
        }

        List<String> textos() {
            return List.copyOf(ciudades.values());
        }
    }

    static Limpio limpiar(Cuerpo cuerpo) {
        if (cuerpo == null) throw new GrupoInvalido(Map.of("nombre", "Escribe el nombre del grupo."));
        Map<String, String> errores = new LinkedHashMap<>();
        String nombre = cuerpo.nombre() == null ? "" : cuerpo.nombre().strip().replaceAll("\\s+", " ");
        int largo = nombre.codePointCount(0, nombre.length());
        if (largo < NOMBRE_MIN || largo > NOMBRE_MAX) {
            errores.put("nombre", largo < NOMBRE_MIN ? "Escribe el nombre del grupo, por ejemplo «Arequipa»."
                    : "El nombre es muy largo: hasta 80 letras.");
        }
        String enlace = Enlace.normalizar(cuerpo.enlace()).orElse(null);
        if (enlace == null) {
            errores.put("enlace", cuerpo.enlace() == null || cuerpo.enlace().isBlank()
                    ? "Pega el enlace de invitación del grupo."
                    : "Ese no es un enlace de invitación de grupo. Debe empezar con https://chat.whatsapp.com/");
        }
        Map<String, String> ciudades = Ciudades.unicas(cuerpo.ciudades());
        if (ciudades.size() > CIUDADES_MAX) {
            errores.put("ciudades", "Son demasiadas: hasta 50 ciudades por grupo.");
        } else {
            for (String texto : ciudades.values()) {
                int n = texto.codePointCount(0, texto.length());
                if (n < CIUDAD_MIN || n > CIUDAD_MAX) {
                    errores.put("ciudades", n < CIUDAD_MIN ? "«" + texto + "» es muy corta: escribe el nombre completo."
                            : "Una ciudad es muy larga: hasta 60 letras cada una.");
                    break;
                }
            }
        }
        if (!errores.isEmpty()) throw new GrupoInvalido(errores);
        return new Limpio(nombre, enlace, ciudades, Boolean.TRUE.equals(cuerpo.fueraDelPeru()));
    }

    /** Solo cuenta entre activos: lo que se guarda como apagado nunca choca. */
    private static void comprobarUnicidad(List<GrupoWhatsapp> todos, UUID id, Limpio nuevo, boolean activo) {
        if (!activo) return;
        Map<String, String> errores = new LinkedHashMap<>();
        for (GrupoWhatsapp otro : todos) {
            if (otro.id().equals(id) || !otro.activo()) continue;
            if (otro.enlace().equals(nuevo.enlace)) {
                errores.putIfAbsent("enlace", "Ese enlace ya es del grupo «" + otro.nombre() + "».");
            }
            if (nuevo.fuera && otro.fueraDelPeru()) {
                errores.putIfAbsent("fueraDelPeru", "El grupo «" + otro.nombre() + "» ya es el de fuera del Perú. "
                        + "Solo uno puede serlo.");
            }
            for (var ciudad : nuevo.ciudades.entrySet()) {
                if (otro.ciudades().contains(ciudad.getKey())) {
                    errores.putIfAbsent("ciudades", "«" + ciudad.getValue() + "» ya la cubre el grupo «" + otro.nombre()
                            + "». Quítala de uno de los dos.");
                }
            }
        }
        if (!errores.isEmpty()) throw new GrupoInvalido(errores);
    }

    /** La clave es el id del grupo: tiene que ser un UUIDv7, como todo id nuevo. */
    static UUID idDesdeClave(String clave) {
        try {
            UUID id = UUID.fromString(clave == null ? "" : clave.strip());
            if (id.version() == 7) return id;
        } catch (IllegalArgumentException ignorado) {
            // Se responde abajo, con palabras de la consola.
        }
        throw new IllegalArgumentException("La cabecera Idempotency-Key debe ser un UUIDv7.");
    }
}
