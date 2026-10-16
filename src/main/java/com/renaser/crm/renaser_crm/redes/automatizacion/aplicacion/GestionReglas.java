package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Regla;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Crear, cambiar, encender, apagar y borrar las reglas de comentario y mensaje (specs/014; contrato
 * {@code /api/admin/redes/automatizaciones/reglas}). Una regla nace <b>apagada</b>; cada cambio sube su
 * {@code version} y la {@code revision} del catálogo, que el portero lee en ≤ 60 s.
 *
 * <p>Validaciones (422 con un mensaje en llano por campo): palabras no vacías, modo, variaciones (hasta 10),
 * campaña existente, cuenta existente y una acción por lo menos.
 */
@Service
public class GestionReglas {

    static final String ACTOR = "consola";
    static final String ENTIDAD = "RED_REGLA";
    static final Set<String> ALCANCES = Set.of("PUBLICACION", "TODAS", "PROXIMO", "ANUNCIO");
    static final Set<String> DISPARADORES_DE_PALABRAS = Set.of("PALABRA_EN_COMENTARIO", "PALABRA_EN_DM");
    /** Los que entiende el motor del portero, en comentarios, mensajes directos, historias y derivación a una persona. */
    static final Set<String> DISPARADORES = Set.of("PALABRA_EN_COMENTARIO", "CUALQUIER_COMENTARIO", "PALABRA_EN_DM", "CUALQUIER_DM",
            "MENCION_EN_HISTORIA", "RESPUESTA_A_HISTORIA", "PALABRA_DE_DERIVACION");
    static final Set<String> MODOS = Set.of("PALABRA_EXACTA", "CONTIENE", "FRASE");
    static final Set<String> ACCIONES = Set.of("RESPONDER_PUBLICO", "ENVIAR_DM", "PASAR_A_WHATSAPP", "ETIQUETAR", "IGNORAR",
            "DERIVAR_HUMANO");
    static final int VARIACIONES_MAX = 10;
    static final int PALABRAS_MAX = 30;

    public record Accion(String tipo, String texto, String etiqueta) {
    }

    /** {@code RedReglaEntrada} del contrato. */
    public record Entrada(UUID cuentaId, String alcance, String publicacionExterna, String publicacionTitulo, String disparador,
                          List<String> palabras, String modo, List<String> excluir, List<Accion> acciones, Integer prioridad,
                          UUID campanaId, String etiqueta, List<String> variaciones, Instant vigenteDesde,
                          Instant vigenteHasta, String campanaModo) {
    }

    /** {@code RedRegla} del contrato. */
    public record Vista(UUID id, UUID cuentaId, String alcance, String publicacionExterna, String publicacionTitulo,
                        String disparador, List<String> palabras, String modo, List<String> excluir, List<Accion> acciones,
                        int prioridad, UUID campanaId, String etiqueta, List<String> variaciones, Instant vigenteDesde,
                        Instant vigenteHasta, boolean activa, long version, long revision, String campanaNombre,
                        String campanaModo) {
    }

    private final RepositorioRedes repositorio;
    private final Revisiones revisiones;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public GestionReglas(RepositorioRedes repositorio, Revisiones revisiones, AuditoriaService auditoria, ObjectMapper json,
                         Clock reloj) {
        this.repositorio = repositorio;
        this.revisiones = revisiones;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lectura

    public List<Vista> reglas(UUID cuenta, String publicacion) {
        return repositorio.reglas(false, cuenta, publicacion).stream().map(this::vista).toList();
    }

    public Vista regla(UUID id) {
        return vista(buscar(id));
    }

    private Regla buscar(UUID id) {
        return repositorio.regla(id).filter(r -> !r.tombstone())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa regla ya no existe."));
    }

    Vista vista(Regla r) {
        Map<String, Object> parametros = leerMapa(r.parametros());
        return new Vista(r.id(), r.cuentaId(), r.alcance(), r.publicacionExterna(), r.publicacionTitulo(), r.disparador(),
                lista(parametros.get("palabras")), (String) parametros.get("modo"), lista(parametros.get("excluir")),
                leerAcciones(r.acciones()), r.prioridad(), r.campanaId(), r.etiqueta(), repositorio.variaciones(r.id()),
                r.vigenteDesde(), r.vigenteHasta(), r.activa(), r.version(), r.revision(),
                r.campanaId() == null ? null : repositorio.nombreDeCampana(r.campanaId()).orElse(null), r.campanaModo());
    }

    @SuppressWarnings("unchecked")
    private static List<String> lista(Object o) {
        return o instanceof List<?> l ? (List<String>) l : List.of();
    }

    private Map<String, Object> leerMapa(String texto) {
        return json.readValue(texto == null || texto.isBlank() ? "{}" : texto, new TypeReference<Map<String, Object>>() { });
    }

    List<Accion> leerAcciones(String texto) {
        return json.readValue(texto == null || texto.isBlank() ? "[]" : texto, new TypeReference<List<Accion>>() { });
    }

    // ------------------------------------------------------------------ escritura

    /** Idempotente: la {@code Idempotency-Key} (UUIDv7 del navegador) es el id de la regla. */
    public Vista crear(String claveSolicitud, Entrada e) {
        UUID id = idDe(claveSolicitud);
        Limpia limpia = validar(e);
        var previa = repositorio.regla(id);
        if (previa.isPresent()) {
            Vista v = vista(previa.get());
            if (mismoContenido(v, limpia)) return v;
            throw new ErroresRedes.Conflicto("clave_reutilizada", "Esa solicitud ya se usó con otros datos. Vuelve a pulsar «Guardar».");
        }
        return revisiones.cambio(revision -> {
            Instant ahora = ahora();
            Regla r = new Regla(id, e.cuentaId(), limpia.alcance, limpia.publicacion, limpia.titulo, limpia.disparador,
                    limpia.parametros, limpia.acciones, limpia.prioridad, limpia.campanaId, limpia.etiqueta, false, 1, revision,
                    e.vigenteDesde(), e.vigenteHasta(), false, ACTOR, ahora, ahora, limpia.campanaModo);
            repositorio.insertar(r);
            repositorio.guardarVariaciones(id, limpia.variaciones);
            auditar(Acciones.RED_REGLA_CREADA, r);
            return vista(r);
        });
    }

    public Vista cambiar(UUID id, Entrada e) {
        Limpia limpia = validar(e);
        return revisiones.cambio(revision -> {
            Regla actual = buscar(id);
            Instant ahora = ahora();
            Regla r = new Regla(id, e.cuentaId(), limpia.alcance, limpia.publicacion, limpia.titulo, limpia.disparador,
                    limpia.parametros, limpia.acciones, limpia.prioridad, limpia.campanaId, limpia.etiqueta, actual.activa(),
                    actual.version() + 1, revision, e.vigenteDesde(), e.vigenteHasta(), false, actual.creadoPor(),
                    actual.creadaEn(), ahora, limpia.campanaModo);
            repositorio.actualizar(r);
            repositorio.guardarVariaciones(id, limpia.variaciones);
            auditar(Acciones.RED_REGLA_CAMBIADA, r);
            return vista(r);
        });
    }

    public Vista activar(UUID id) {
        Regla actual = buscar(id);
        // Para encenderla tiene que estar completa: se revalida lo guardado.
        Vista v = vista(actual);
        validar(new Entrada(v.cuentaId(), v.alcance(), v.publicacionExterna(), v.publicacionTitulo(), v.disparador(),
                v.palabras(), v.modo(), v.excluir(), v.acciones(), v.prioridad(), v.campanaId(), v.etiqueta(), v.variaciones(),
                v.vigenteDesde(), v.vigenteHasta(), v.campanaModo()));
        return encender(id, true, Acciones.RED_REGLA_ACTIVADA);
    }

    public Vista desactivar(UUID id) {
        return encender(id, false, Acciones.RED_REGLA_DESACTIVADA);
    }

    private Vista encender(UUID id, boolean activa, String accion) {
        return revisiones.cambio(revision -> {
            Regla a = buscar(id);
            if (a.activa() == activa) return vista(a);
            Regla r = new Regla(a.id(), a.cuentaId(), a.alcance(), a.publicacionExterna(), a.publicacionTitulo(), a.disparador(),
                    a.parametros(), a.acciones(), a.prioridad(), a.campanaId(), a.etiqueta(), activa, a.version() + 1, revision,
                    a.vigenteDesde(), a.vigenteHasta(), false, a.creadoPor(), a.creadaEn(), ahora(), a.campanaModo());
            repositorio.actualizar(r);
            auditar(accion, r);
            return vista(r);
        });
    }

    /** Tombstone: el portero la quita en su próxima lectura del catálogo. */
    public void borrar(UUID id) {
        revisiones.<Void>cambio(revision -> {
            Regla a = buscar(id);
            Regla r = new Regla(a.id(), a.cuentaId(), a.alcance(), a.publicacionExterna(), a.publicacionTitulo(), a.disparador(),
                    a.parametros(), a.acciones(), a.prioridad(), a.campanaId(), a.etiqueta(), false, a.version() + 1, revision,
                    a.vigenteDesde(), a.vigenteHasta(), true, a.creadoPor(), a.creadaEn(), ahora(), a.campanaModo());
            repositorio.actualizar(r);
            auditar(Acciones.RED_REGLA_BORRADA, r);
            return null;
        });
    }

    // ------------------------------------------------------------------ validación

    private record Limpia(String alcance, String publicacion, String titulo, String disparador, String parametros,
                          String acciones, int prioridad, String etiqueta, List<String> variaciones,
                          List<String> palabras, String modo, List<String> excluir, List<Accion> listaAcciones,
                          UUID campanaId, String campanaModo) {
    }

    private Limpia validar(Entrada e) {
        if (e == null) throw new ErroresRedes.Invalido("alcance", "Falta la regla.");
        Map<String, String> err = new LinkedHashMap<>();
        if (e.alcance() == null || !ALCANCES.contains(e.alcance())) err.put("alcance", "Elige dónde vale la regla.");
        String publicacion = e.publicacionExterna() == null ? null : e.publicacionExterna().strip();
        if ("PUBLICACION".equals(e.alcance()) && (publicacion == null || publicacion.isEmpty())) {
            err.put("publicacionExterna", "Elige la publicación a la que responde.");
        }
        if (e.cuentaId() != null && repositorio.cuenta(e.cuentaId()).filter(c -> !c.tombstone()).isEmpty()) {
            err.put("cuentaId", "Esa cuenta ya no existe.");
        }
        if (e.disparador() == null || !DISPARADORES.contains(e.disparador())) err.put("disparador", "Elige cuándo se dispara.");
        List<String> palabras = limpiar(e.palabras());
        List<String> excluir = limpiar(e.excluir());
        String modo = e.modo();
        if (e.disparador() != null && DISPARADORES_DE_PALABRAS.contains(e.disparador())) {
            if (palabras.isEmpty()) err.put("palabras", "Escribe al menos una palabra.");
            if (modo == null || !MODOS.contains(modo)) err.put("modo", "Elige cómo se compara: palabra exacta, contiene o frase.");
        }
        if (palabras.size() > PALABRAS_MAX || palabras.stream().anyMatch(p -> p.length() > 60)) {
            err.put("palabras", "Son demasiadas o muy largas: hasta 30 palabras de 60 letras.");
        }
        List<String> variaciones = limpiar(e.variaciones());
        if (variaciones.size() > VARIACIONES_MAX) err.put("variaciones", "Hasta 10 respuestas distintas.");
        if (variaciones.stream().anyMatch(v -> v.length() > 500)) err.put("variaciones", "Cada respuesta, hasta 500 letras.");
        List<Accion> acciones = e.acciones() == null ? List.of() : e.acciones();
        if (acciones.isEmpty() || acciones.size() > 5) {
            err.put("acciones", "Elige entre 1 y 5 cosas que hace la regla.");
        } else {
            for (Accion a : acciones) {
                if (a == null || a.tipo() == null || !ACCIONES.contains(a.tipo())) {
                    err.put("acciones", "Hay una acción que no existe.");
                    break;
                }
                boolean pideTexto = Set.of("RESPONDER_PUBLICO", "ENVIAR_DM").contains(a.tipo());
                boolean tieneTexto = a.texto() != null && !a.texto().isBlank();
                if (pideTexto && !tieneTexto && !("RESPONDER_PUBLICO".equals(a.tipo()) && !variaciones.isEmpty())) {
                    err.put("acciones", "Escribe qué se contesta.");
                    break;
                }
                if (tieneTexto && a.texto().length() > 1000) {
                    err.put("acciones", "Una respuesta es muy larga: hasta 1000 letras.");
                    break;
                }
                if ("ETIQUETAR".equals(a.tipo()) && (a.etiqueta() == null || a.etiqueta().isBlank())
                        && (e.etiqueta() == null || e.etiqueta().isBlank())) {
                    err.put("acciones", "Escribe la etiqueta que se pone.");
                    break;
                }
            }
        }
        // La campaña de la regla: «la de la cuenta», «una en especial» o «ninguna». Sin modo (clientes anteriores): con
        // campaña es una en especial; sin ella, ninguna. Solo «una en especial» guarda la campaña.
        String campanaModo = e.campanaModo() == null || e.campanaModo().isBlank()
                ? (e.campanaId() != null ? ResolucionDeFlujo.MODO_EXPLICITA : ResolucionDeFlujo.MODO_NINGUNA)
                : e.campanaModo().strip().toUpperCase(java.util.Locale.ROOT);
        if (!Set.of(ResolucionDeFlujo.MODO_CUENTA, ResolucionDeFlujo.MODO_EXPLICITA, ResolucionDeFlujo.MODO_NINGUNA).contains(campanaModo)) {
            err.put("campanaModo", "Elige de qué campaña es: la de cada cuenta, una en especial o ninguna.");
        } else if (ResolucionDeFlujo.MODO_EXPLICITA.equals(campanaModo)) {
            if (e.campanaId() == null) err.put("campanaId", "Elige la campaña.");
            else if (repositorio.codigoDeCampana(e.campanaId()).isEmpty()) err.put("campanaId", "Esa campaña ya no existe.");
        }
        UUID campanaId = ResolucionDeFlujo.MODO_EXPLICITA.equals(campanaModo) ? e.campanaId() : null;
        if (e.etiqueta() != null && e.etiqueta().length() > 60) err.put("etiqueta", "La etiqueta es muy larga: hasta 60 letras.");
        if (e.vigenteDesde() != null && e.vigenteHasta() != null && e.vigenteHasta().isBefore(e.vigenteDesde())) {
            err.put("vigenteHasta", "Termina antes de empezar.");
        }
        if (!err.isEmpty()) throw new ErroresRedes.Invalido(err);

        Map<String, Object> parametros = new LinkedHashMap<>();
        parametros.put("palabras", palabras);
        if (modo != null) parametros.put("modo", modo);
        parametros.put("excluir", excluir);
        String etiqueta = e.etiqueta() == null || e.etiqueta().isBlank() ? null : e.etiqueta().strip();
        return new Limpia(e.alcance(), publicacion == null || publicacion.isEmpty() ? null : publicacion,
                e.publicacionTitulo() == null || e.publicacionTitulo().isBlank() ? null : e.publicacionTitulo().strip(),
                e.disparador(), json.writeValueAsString(parametros), json.writeValueAsString(acciones),
                e.prioridad() == null ? 100 : e.prioridad(), etiqueta, variaciones, palabras, modo, excluir, acciones,
                campanaId, campanaModo);
    }

    private static List<String> limpiar(List<String> textos) {
        List<String> salida = new ArrayList<>();
        if (textos == null) return salida;
        for (String t : textos) {
            if (t == null) continue;
            String limpio = t.strip().replaceAll("\\s+", " ");
            if (!limpio.isEmpty() && !salida.contains(limpio)) salida.add(limpio);
        }
        return salida;
    }

    private static boolean mismoContenido(Vista v, Limpia l) {
        return v.alcance().equals(l.alcance) && v.disparador().equals(l.disparador) && v.palabras().equals(l.palabras)
                && v.acciones().equals(l.listaAcciones) && v.variaciones().equals(l.variaciones)
                && v.campanaModo().equals(l.campanaModo) && java.util.Objects.equals(v.campanaId(), l.campanaId);
    }

    private UUID idDe(String clave) {
        try {
            return UUID.fromString(clave);
        } catch (RuntimeException e) {
            throw new ErroresRedes.Invalido("Idempotency-Key", "Falta la clave de la solicitud. Recarga la página.");
        }
    }

    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private void auditar(String accion, Regla r) {
        Map<String, Object> detalle = new LinkedHashMap<>();
        detalle.put("alcance", r.alcance());
        detalle.put("disparador", r.disparador());
        detalle.put("activa", r.activa());
        detalle.put("version", r.version());
        detalle.put("revision", r.revision());
        auditoria.registrar(ACTOR, accion, ENTIDAD, r.id(), null, json.writeValueAsString(detalle));
    }
}
