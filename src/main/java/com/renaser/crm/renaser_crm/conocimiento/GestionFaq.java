package com.renaser.crm.renaser_crm.conocimiento;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Crear, cambiar y retirar lo que el bot sabe en general (spec 011, T025; contrato
 * {@code contracts/openapi-crm.yaml}, {@code /api/admin/conocimiento/faq}).
 *
 * <ul>
 *   <li><b>Crear es idempotente</b>: la {@code Idempotency-Key} (un UUIDv7 del navegador) es el id de la
 *   pregunta. Repetir con el mismo cuerpo devuelve la misma; con otro cuerpo, 409
 *   {@code clave_reutilizada}. Así un doble clic o una respuesta perdida nunca crean dos.</li>
 *   <li><b>Cambiar exige la revisión que se vio</b>: si otra persona guardó antes, 409
 *   {@code revision_obsoleta} con la vigente. Repetir un cambio que ya entró lo devuelve sin otra
 *   revisión.</li>
 *   <li><b>Retirar no borra</b>: marca {@code retirada}, sube la revisión y el feed manda el tombstone.</li>
 * </ul>
 *
 * <p>Cada publicación y retirada queda en la auditoría de solo inserción con quién aprobó (principio VII).
 */
@Service
public class GestionFaq {

    /** La consola no tiene usuario por persona: aprueba «consola», como el resto de sus acciones. */
    static final String ACTOR = "consola";
    static final String FAQ_PUBLICADA = "FAQ_PUBLICADA";
    static final String FAQ_RETIRADA = "FAQ_RETIRADA";

    /**
     * Lo que llega de la consola (FaqNueva / FaqCambio del contrato). {@code publico} («Para quién», spec 014) es
     * opcional: sin él, {@code GENERAL}, como todas las que existían.
     */
    public record Cuerpo(String pregunta, List<String> palabras, String respuesta, String publico, UUID marcaId) {

        public Cuerpo(String pregunta, List<String> palabras, String respuesta) {
            this(pregunta, palabras, respuesta, null, null);
        }

        public Cuerpo(String pregunta, List<String> palabras, String respuesta, String publico) {
            this(pregunta, palabras, respuesta, publico, null);
        }
    }

    /** Lo que ve la consola. {@code elBotLaConoce}: el bot ya consultó el feed con esta revisión. */
    public record Vista(UUID id, String pregunta, List<String> palabras, String respuesta, String publico, long revision,
                        boolean retirada, String aprobadaPor, Instant aprobadaEn, Boolean elBotLaConoce, UUID marcaId) {

        static Vista de(ConocimientoFaq f, Boolean elBotLaConoce) {
            return new Vista(f.id(), f.pregunta(), f.palabras(), f.respuesta(), f.publico(), f.revision(), f.retirada(),
                    f.aprobadaPor(), f.aprobadaEn(), elBotLaConoce, f.marcaId());
        }
    }

    /** 422 con un mensaje en llano por campo: no se guardó nada. */
    public static class FaqInvalida extends RuntimeException {
        private final Map<String, String> campos;

        FaqInvalida(Map<String, String> campos) {
            super("Revisa lo marcado: no se guardó nada.");
            this.campos = Map.copyOf(campos);
        }

        public Map<String, String> campos() {
            return campos;
        }
    }

    /** 409 con su código y, si la hay, la pregunta como está ahora. */
    public static class FaqEnConflicto extends RuntimeException {
        private final String codigo;
        private final transient Vista actual;

        FaqEnConflicto(String codigo, String mensaje, Vista actual) {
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

    private final ConocimientoFaqRepository repositorio;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public GestionFaq(ConocimientoFaqRepository repositorio, AuditoriaService auditoria, ObjectMapper json, Clock reloj,
                      PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    /** Las generales: las que no son de ninguna marca. */
    public List<ConocimientoFaq> todas() {
        return repositorio.todas();
    }

    /** El cerebro de una marca (spec 038). */
    public List<ConocimientoFaq> deLaMarca(UUID marcaId) {
        return repositorio.deLaMarca(marcaId);
    }

    /** La pregunta como está, o 404. */
    public ConocimientoFaq una(UUID id) {
        return repositorio.buscar(id).orElseThrow(() -> new RecursoNoEncontradoException("Esa pregunta ya no existe."));
    }

    public ConocimientoFaq crear(String clave, Cuerpo cuerpo) {
        UUID id = idDesdeClave(clave);
        Cuerpo limpio = validar(cuerpo);
        try {
            return tx.execute(estado -> {
                var previa = repositorio.buscar(id);
                if (previa.isPresent()) return repeticion(previa.get(), limpio);
                exigirMarcaActiva(limpio.marcaId());
                ConocimientoFaq nueva = new ConocimientoFaq(id, limpio.pregunta(), limpio.palabras(), limpio.respuesta(), 1,
                        false, ACTOR, ahora(), null, limpio.publico(), limpio.marcaId());
                repositorio.insertar(nueva);
                auditar(FAQ_PUBLICADA, nueva);
                return nueva;
            });
        } catch (DuplicateKeyException carrera) {
            // La misma clave llegó dos veces a la vez y la otra ganó: se responde lo que ella guardó.
            return tx.execute(estado -> repeticion(una(id), limpio));
        }
    }

    public ConocimientoFaq cambiar(UUID id, Cuerpo cuerpo, Long revisionVista) {
        if (revisionVista == null || revisionVista < 1) {
            throw new FaqInvalida(Map.of("expectedRevision", "Falta la revisión que se estaba viendo. Recarga la página."));
        }
        Cuerpo limpio = validar(cuerpo);
        return tx.execute(estado -> {
            ConocimientoFaq actual = repositorio.bloquear(id)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Esa pregunta ya no existe."));
            if (actual.retirada()) {
                throw new FaqEnConflicto("faq_retirada",
                        "Esta pregunta está retirada: el bot ya no la usa. Si hace falta, créala de nuevo.", Vista.de(actual, null));
            }
            boolean igual = actual.mismoContenido(limpio.pregunta(), limpio.palabras(), limpio.respuesta(), limpio.publico());
            if (actual.revision() != revisionVista) {
                // Repetir un cambio que ya entró (se perdió la respuesta) no es un conflicto.
                if (igual && actual.revision() == revisionVista + 1) return actual;
                throw new FaqEnConflicto("revision_obsoleta",
                        "Otra persona cambió esta pregunta mientras la editabas. Mira cómo quedó antes de guardar.",
                        Vista.de(actual, null));
            }
            if (igual) return actual;
            ConocimientoFaq nueva = new ConocimientoFaq(id, limpio.pregunta(), limpio.palabras(), limpio.respuesta(),
                    actual.revision() + 1, false, ACTOR, ahora(), actual.importadaDe(), limpio.publico(), actual.marcaId());
            if (!repositorio.actualizar(nueva, actual.revision())) {
                throw new FaqEnConflicto("revision_obsoleta", "Otra persona cambió esta pregunta. Recarga para ver sus cambios.", null);
            }
            auditar(FAQ_PUBLICADA, nueva);
            return nueva;
        });
    }

    /** Retirar dos veces no hace nada la segunda. */
    public void retirar(UUID id) {
        tx.executeWithoutResult(estado -> {
            ConocimientoFaq actual = repositorio.bloquear(id)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Esa pregunta ya no existe."));
            if (actual.retirada()) return;
            ConocimientoFaq retirada = new ConocimientoFaq(id, actual.pregunta(), actual.palabras(), actual.respuesta(),
                    actual.revision() + 1, true, ACTOR, ahora(), actual.importadaDe(), actual.publico(), actual.marcaId());
            repositorio.actualizar(retirada, actual.revision());
            auditar(FAQ_RETIRADA, retirada);
        });
    }

    /** Al microsegundo, como lo guarda la base: lo devuelto al crear y al repetir es idéntico. */
    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private ConocimientoFaq repeticion(ConocimientoFaq previa, Cuerpo limpio) {
        if (previa.mismoContenido(limpio.pregunta(), limpio.palabras(), limpio.respuesta(), limpio.publico(), limpio.marcaId())) {
            return previa;
        }
        throw new FaqEnConflicto("clave_reutilizada",
                "Esa solicitud ya se usó con otros datos. Vuelve a pulsar «Guardar».", null);
    }

    /** Una pregunta de marca solo se crea en una marca que existe (404) y no está archivada (409). */
    private void exigirMarcaActiva(UUID marcaId) {
        if (marcaId == null) return;
        boolean archivada = repositorio.marcaArchivada(marcaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa marca no existe."));
        if (archivada) {
            throw new RechazoConCodigoException(409, "marca_archivada",
                    "La marca está archivada: restáurala para agregarle preguntas.");
        }
    }

    private void auditar(String accion, ConocimientoFaq f) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("revision", f.revision());
        detalle.put("pregunta", f.pregunta());
        detalle.put("publico", f.publico());
        if (f.marcaId() != null) detalle.put("marcaId", f.marcaId().toString());
        detalle.put("aprobadaPor", f.aprobadaPor());
        auditoria.registrar(f.aprobadaPor(), accion, "FAQ", f.id(), null, json.writeValueAsString(detalle));
    }

    // ------------------------------------------------------------------ reglas

    static final int PREGUNTA_MIN = 5, PREGUNTA_MAX = 300;
    static final int PALABRAS_MAX = 100, PALABRA_MIN = 2, PALABRA_MAX = 60;
    static final int RESPUESTA_MIN = 5, RESPUESTA_MAX = 2000;

    /**
     * Limpia y valida lo escrito. Las palabras se recortan, se juntan los espacios de más y se quitan
     * las repetidas (sin distinguir mayúsculas): así «Dónde» y «dónde » cuentan una vez.
     */
    static Cuerpo validar(Cuerpo cuerpo) {
        if (cuerpo == null) throw new FaqInvalida(Map.of("pregunta", "Escribe la pregunta."));
        Map<String, String> errores = new LinkedHashMap<>();
        String pregunta = cuerpo.pregunta() == null ? "" : cuerpo.pregunta().strip();
        String respuesta = cuerpo.respuesta() == null ? "" : cuerpo.respuesta().strip();
        Map<String, String> unicas = new LinkedHashMap<>();
        for (String p : cuerpo.palabras() == null ? List.<String>of() : cuerpo.palabras()) {
            if (p == null) continue;
            String limpia = p.strip().replaceAll("\\s+", " ");
            if (!limpia.isEmpty()) unicas.putIfAbsent(limpia.toLowerCase(Locale.ROOT), limpia);
        }
        List<String> palabras = List.copyOf(unicas.values());

        int largoPregunta = largo(pregunta);
        if (largoPregunta < PREGUNTA_MIN || largoPregunta > PREGUNTA_MAX) {
            errores.put("pregunta", largoPregunta < PREGUNTA_MIN
                    ? "Escribe la pregunta como la diría alguien (al menos 5 letras)."
                    : "La pregunta es muy larga: hasta 300 letras.");
        }
        if (palabras.isEmpty()) {
            errores.put("palabras", "Escribe al menos una palabra o frase con que la gente lo pregunta.");
        } else if (palabras.size() > PALABRAS_MAX) {
            errores.put("palabras", "Son demasiadas: hasta 100 palabras o frases.");
        } else {
            palabras.stream().filter(p -> largo(p) < PALABRA_MIN || largo(p) > PALABRA_MAX).findFirst()
                    .ifPresent(p -> errores.put("palabras", largo(p) < PALABRA_MIN
                            ? "«" + p + "» es muy corta: cada una necesita al menos 2 letras."
                            : "«" + p.substring(0, p.offsetByCodePoints(0, 20)) + "…» es muy larga: cada una, hasta 60 letras."));
        }
        int largoRespuesta = largo(respuesta);
        if (largoRespuesta < RESPUESTA_MIN || largoRespuesta > RESPUESTA_MAX) {
            errores.put("respuesta", largoRespuesta < RESPUESTA_MIN
                    ? "Escribe la respuesta que dará el bot (al menos 5 letras)."
                    : "La respuesta es muy larga: hasta 2000 letras.");
        }
        String publico = cuerpo.publico() == null || cuerpo.publico().isBlank() ? ConocimientoFaq.GENERAL
                : cuerpo.publico().strip().toUpperCase(Locale.ROOT);
        if (!ConocimientoFaq.GENERAL.equals(publico) && !ConocimientoFaq.POSTULANTES.equals(publico)) {
            errores.put("publico", "Elige para quién es: «Todos» o «Postulantes de EX».");
        }
        if (!errores.isEmpty()) throw new FaqInvalida(errores);
        return new Cuerpo(pregunta, palabras, respuesta, publico, cuerpo.marcaId());
    }

    /** Letras como las cuenta la base ({@code char_length}), no unidades UTF-16. */
    private static int largo(String s) {
        return s.codePointCount(0, s.length());
    }

    /** La clave es el id de la pregunta: tiene que ser un UUIDv7, como todo id nuevo. */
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
