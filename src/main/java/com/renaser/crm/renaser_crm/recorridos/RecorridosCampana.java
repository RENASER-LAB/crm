package com.renaser.crm.renaser_crm.recorridos;

import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * La conversación del bot de cada campaña (spec 012): crear el borrador desde una plantilla, guardarlo, revisarlo,
 * publicarlo como versión inmutable y, si hace falta, volver a una versión anterior o quitarla.
 *
 * <ul>
 *   <li><b>El CRM es la autoridad.</b> Publicar crea una fila en {@code recorrido_version} que nunca cambia (lo
 *   impide un trigger en Postgres) y mueve el puntero {@code version_vigente_id}. Volver a una versión anterior
 *   <i>solo</i> mueve ese puntero: no copia ni toca ninguna versión. El feed de publicaciones lleva al bot la
 *   vigente en menos de un minuto.</li>
 *   <li><b>Nada se hace dos veces</b>: cada escritura trae su {@code Idempotency-Key}; repetirla con la misma clave
 *   devuelve lo mismo sin otra versión ni otra fila de auditoría.</li>
 *   <li><b>Quién y por qué queda escrito</b>: toda acción deja una fila en {@code recorrido_auditoria} (solo
 *   inserción) y otra en la auditoría general.</li>
 * </ul>
 */
@Service
public class RecorridosCampana {
    /** La consola no tiene usuario por persona: aprueba «consola», como el resto de sus acciones. */
    static final String ACTOR = "consola";
    static final int MOTIVO_MAX = 300;

    /** Lo que ve la consola de la conversación de una campaña. */
    public record Vista(UUID campanaId, String tipo, String tipoSugerido, JsonNode borrador, long borradorRevision,
                        List<Falta> avisos, Integer versionVigente, List<VersionVista> versiones, List<Conteo> conteoPorEstado) {
    }

    public record VersionVista(int numero, String huella, String aprobadaPor, Instant aprobadaEn, String motivo, boolean vigente,
                               JsonNode definicion) {
    }

    public record Conteo(String estado, long abiertos, long total) {
    }

    public record Validacion(boolean lista, boolean conConversacionPropia, List<Falta> faltas) {
    }

    /** 422: la forma del borrador no es válida (no se guardó nada), o falta el motivo. */
    public static class Invalida extends RuntimeException {
        private final transient List<Falta> faltas;

        public Invalida(String mensaje, List<Falta> faltas) {
            super(mensaje);
            this.faltas = List.copyOf(faltas);
        }

        public List<Falta> faltas() {
            return faltas;
        }
    }

    /** 422 no_listo: el borrador no se puede publicar todavía; trae lo que falta. */
    public static class NoListo extends RuntimeException {
        private final transient Validacion validacion;

        public NoListo(Validacion validacion) {
            super("Todavía no se puede publicar: " + validacion.faltas().size() + " cosa(s) por arreglar.");
            this.validacion = validacion;
        }

        public Validacion validacion() {
            return validacion;
        }
    }

    /** 409 con su código ({@code ya_existe}, {@code revision_obsoleta}, {@code sin_cambios}…) y, si la hay, la vista actual. */
    public static class EnConflicto extends RuntimeException {
        private final String codigo;
        private final transient Vista actual;

        public EnConflicto(String codigo, String mensaje, Vista actual) {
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

    private record Flujo(UUID id, String tipo, JsonNode borrador, long revision, UUID vigenteId) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ValidadorRecorrido validador;
    private final PlantillasRecorrido plantillas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public RecorridosCampana(JdbcClient jdbc, ObjectMapper json, ValidadorRecorrido validador, PlantillasRecorrido plantillas,
                             AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc;
        this.json = json;
        this.validador = validador;
        this.plantillas = plantillas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ lectura

    @Transactional(readOnly = true)
    public Vista ver(UUID campanaId) {
        DatosDeCampana datos = datos(campanaId);
        Flujo flujo = flujo(campanaId, false).orElse(null);
        return vista(campanaId, flujo, datos);
    }

    /** Lo que falta para publicar el borrador; sin conversación propia, nada falta y no se bloquea la lista. */
    @Transactional(readOnly = true)
    public Validacion validacion(UUID campanaId) {
        DatosDeCampana datos = datos(campanaId);
        Flujo flujo = flujo(campanaId, false).orElse(null);
        if (flujo == null) return new Validacion(true, false, List.of());
        List<Falta> faltas = validador.completo(flujo.borrador(), flujo.tipo(), datos);
        return new Validacion(faltas.isEmpty(), true, faltas);
    }

    // ------------------------------------------------------------------ escritura

    /** Crea el borrador desde la plantilla del tipo. 409 {@code ya_existe} si la campaña ya tiene conversación. */
    @Transactional
    public Vista crearDesdePlantilla(UUID campanaId, PlantillasRecorrido.Tipo tipo, String clave) {
        DatosDeCampana datos = datos(campanaId);
        clave(clave);
        Flujo existente = flujo(campanaId, true).orElse(null);
        if (existente != null) {
            if (repetida(existente.id(), clave, "BORRADOR_CREADO")) return vista(campanaId, existente, datos);
            throw new EnConflicto("ya_existe", "Esta campaña ya tiene su conversación. Edítala en lugar de empezar otra.",
                    vista(campanaId, existente, datos));
        }
        Instant ahora = ahora();
        UUID id = Uuid7.nuevo(reloj);
        JsonNode plantilla = plantillas.de(tipo);
        jdbc.sql("""
                insert into crm.recorrido_flujo (id, campana_id, tipo, borrador, borrador_revision, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 1, ?, ?, ?)
                """).params(id, campanaId, tipo.name(), json.writeValueAsString(plantilla), ACTOR, Timestamp.from(ahora),
                Timestamp.from(ahora)).update();
        auditar(id, "BORRADOR_CREADO", null, null, clave, ahora, "RECORRIDO_BORRADOR_CREADO", "tipo=" + tipo.name());
        return vista(campanaId, flujo(campanaId, false).orElseThrow(), datos);
    }

    /**
     * Guarda el borrador con el bloqueo optimista de {@code borradorRevision}: si otra persona guardó antes, 409
     * {@code revision_obsoleta} y no se cambia nada. Solo se exige la forma; lo que impide publicar sale en
     * {@code avisos}. Repetir un guardado que ya entró no es un conflicto.
     */
    @Transactional
    public Vista guardarBorrador(UUID campanaId, JsonNode definicion, Long revisionVista, String clave) {
        DatosDeCampana datos = datos(campanaId);
        clave(clave);
        Flujo flujo = flujo(campanaId, true).orElseThrow(() -> new RecursoNoEncontradoException(
                "Esta campaña todavía no tiene conversación. Empieza con una plantilla."));
        if (revisionVista == null || revisionVista < 0) {
            throw new Invalida("Falta la revisión que se estaba viendo. Recarga la página.", List.of());
        }
        if (repetida(flujo.id(), clave, "BORRADOR_GUARDADO")) return vista(campanaId, flujo, datos);
        List<Falta> forma = validador.forma(definicion, flujo.tipo());
        if (!forma.isEmpty()) throw new Invalida("Revisa lo marcado: no se guardó nada.", forma);
        boolean igual = Huella.de(definicion).equals(Huella.de(flujo.borrador()));
        if (flujo.revision() != revisionVista) {
            // Repetir un guardado que ya entró (se perdió la respuesta) no es un conflicto.
            if (igual && flujo.revision() == revisionVista + 1) return vista(campanaId, flujo, datos);
            throw new EnConflicto("revision_obsoleta",
                    "Otra persona cambió esta conversación mientras la editabas. Mira cómo quedó antes de guardar.",
                    vista(campanaId, flujo, datos));
        }
        if (igual) return vista(campanaId, flujo, datos);
        Instant ahora = ahora();
        int filas = jdbc.sql("""
                update crm.recorrido_flujo set borrador = ?, borrador_revision = borrador_revision + 1, actualizado_en = ?
                where id = ? and borrador_revision = ?
                """).params(json.writeValueAsString(definicion), Timestamp.from(ahora), flujo.id(), flujo.revision()).update();
        if (filas == 0) {
            throw new EnConflicto("revision_obsoleta", "Otra persona cambió esta conversación. Recarga para ver sus cambios.", null);
        }
        auditar(flujo.id(), "BORRADOR_GUARDADO", null, null, clave, ahora, "RECORRIDO_BORRADOR_GUARDADO",
                "revision=" + (flujo.revision() + 1));
        return vista(campanaId, flujo(campanaId, false).orElseThrow(), datos);
    }

    /**
     * Publica el borrador como versión nueva e inmutable. 422 {@link NoListo} con lo que falta si no está listo;
     * 409 {@code sin_cambios} si es igual a la que ya usa el bot. Repetir con la misma clave devuelve la misma versión.
     */
    @Transactional
    public VersionVista publicar(UUID campanaId, String motivo, String clave) {
        DatosDeCampana datos = datos(campanaId);
        clave(clave);
        exigirQueNoSeaDeFabrica(campanaId);
        String motivoLimpio = motivo(motivo, false);
        Flujo flujo = flujo(campanaId, true).orElseThrow(() -> new RecursoNoEncontradoException(
                "Esta campaña todavía no tiene conversación. Empieza con una plantilla."));
        if (repetida(flujo.id(), clave, "PUBLICADA")) {
            UUID previa = jdbc.sql("select version_id from crm.recorrido_auditoria where flujo_id = ? and clave = ?")
                    .params(flujo.id(), clave).query(UUID.class).single();
            return version(previa, flujo.vigenteId());
        }
        List<Falta> faltas = validador.completo(flujo.borrador(), flujo.tipo(), datos);
        if (!faltas.isEmpty()) throw new NoListo(new Validacion(false, true, faltas));
        String huella = Huella.de(flujo.borrador());
        if (flujo.vigenteId() != null) {
            String huellaVigente = jdbc.sql("select huella from crm.recorrido_version where id = ?").param(flujo.vigenteId())
                    .query(String.class).single();
            if (huella.equals(huellaVigente)) {
                throw new EnConflicto("sin_cambios", "No hay cambios que publicar: el bot ya usa esta misma conversación.",
                        vista(campanaId, flujo, datos));
            }
        }
        Instant ahora = ahora();
        int numero = jdbc.sql("select coalesce(max(numero), 0) + 1 from crm.recorrido_version where flujo_id = ?")
                .param(flujo.id()).query(Integer.class).single();
        UUID id = Uuid7.nuevo(reloj);
        jdbc.sql("""
                insert into crm.recorrido_version (id, flujo_id, numero, definicion, huella, aprobada_por, aprobada_en, motivo)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """).params(id, flujo.id(), numero, json.writeValueAsString(flujo.borrador()), huella, ACTOR, Timestamp.from(ahora),
                motivoLimpio).update();
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = ?, actualizado_en = ? where id = ?")
                .params(id, Timestamp.from(ahora), flujo.id()).update();
        auditar(flujo.id(), "PUBLICADA", id, motivoLimpio, clave, ahora, "RECORRIDO_PUBLICADO", "version=" + numero + ";huella=" + huella);
        return version(id, id);
    }

    /**
     * Volver a una versión anterior (FR-015): <b>solo mueve el puntero</b> {@code version_vigente_id}; no copia ni toca
     * ninguna versión. El motivo es obligatorio y queda con la clave y la hora. Si ya es la vigente, no hace nada.
     * Los recorridos que ya empezaron siguen con la versión con la que empezaron: eso lo cuida el bot.
     */
    @Transactional
    public Vista volverAVersion(UUID campanaId, Integer numero, String motivo, String clave) {
        DatosDeCampana datos = datos(campanaId);
        clave(clave);
        String motivoLimpio = motivo(motivo, true);
        Flujo flujo = flujo(campanaId, true).orElseThrow(() -> new RecursoNoEncontradoException(
                "Esta campaña no tiene conversación propia."));
        if (repetida(flujo.id(), clave, "VUELTA_ATRAS")) return vista(campanaId, flujo, datos);
        UUID destino = numero == null ? null : jdbc.sql("select id from crm.recorrido_version where flujo_id = ? and numero = ?")
                .params(flujo.id(), numero).query(UUID.class).optional().orElse(null);
        if (destino == null) throw new RecursoNoEncontradoException("Esa versión no existe.");
        if (destino.equals(flujo.vigenteId())) return vista(campanaId, flujo, datos);
        Instant ahora = ahora();
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = ?, actualizado_en = ? where id = ?")
                .params(destino, Timestamp.from(ahora), flujo.id()).update();
        auditar(flujo.id(), "VUELTA_ATRAS", destino, motivoLimpio, clave, ahora, "RECORRIDO_VUELTA_ATRAS", "version=" + numero);
        return vista(campanaId, flujo(campanaId, false).orElseThrow(), datos);
    }

    /**
     * Quitar la conversación propia: la campaña deja de tener versión vigente y el bot vuelve a responder como
     * siempre (FR-009). Las versiones y el borrador se conservan; se puede volver a una de ellas. El motivo es obligatorio.
     */
    @Transactional
    public void quitarConversacion(UUID campanaId, String motivo, String clave) {
        datos(campanaId);
        clave(clave);
        String motivoLimpio = motivo(motivo, true);
        Flujo flujo = flujo(campanaId, true).orElseThrow(() -> new RecursoNoEncontradoException(
                "Esta campaña no tiene conversación propia."));
        if (repetida(flujo.id(), clave, "RETIRADA")) return;
        if (flujo.vigenteId() == null) throw new RecursoNoEncontradoException("Esta campaña no tiene conversación propia.");
        Instant ahora = ahora();
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = null, actualizado_en = ? where id = ?")
                .params(Timestamp.from(ahora), flujo.id()).update();
        auditar(flujo.id(), "RETIRADA", flujo.vigenteId(), motivoLimpio, clave, ahora, "RECORRIDO_RETIRADO", "sin_version_vigente");
    }

    /**
     * «Aprobar y publicar» de la campaña (spec 011): si la campaña tiene conversación propia con cambios, la publica
     * también. Vacío si no tiene conversación o si el bot ya usa lo mismo. Lo llama {@code PublicarCampana} con la
     * misma {@code Idempotency-Key} de la campaña.
     */
    @Transactional
    public Optional<VersionVista> publicarBorradorSiHayCambios(UUID campanaId, String clave) {
        if (flujo(campanaId, false).isEmpty()) return Optional.empty();
        try {
            return Optional.of(publicar(campanaId, "Aprobar y publicar la campaña", clave));
        } catch (EnConflicto sinCambios) {
            if ("sin_cambios".equals(sinCambios.codigo())) return Optional.empty();
            throw sinCambios;
        }
    }

    /** El borrador de una campaña modelo tal como está y si su forma es válida (no se mira contra datos de campaña). */
    public record Modelo(String tipo, JsonNode borrador, boolean formaValida) {
    }

    /** El borrador de {@code campanaId} para ofrecerlo como playbook; vacío si no tiene conversación. */
    @Transactional(readOnly = true)
    public Optional<Modelo> modelo(UUID campanaId) {
        return flujo(campanaId, false).map(f -> new Modelo(f.tipo(), f.borrador(),
                validador.forma(f.borrador(), f.tipo()).isEmpty()));
    }

    /**
     * Copia el borrador de un playbook a una campaña nueva (spec 039, FR-12): mismo tipo y mismo borrador, revisión 1,
     * sin versión publicada. Es una copia: cambiar el modelo después no cambia lo ya creado. Si el destino ya tiene
     * conversación no hace nada (un reintento no duplica).
     */
    @Transactional
    public void copiarBorrador(UUID origenId, UUID destinoId, String clave) {
        datos(destinoId);
        clave(clave);
        Flujo origen = flujo(origenId, false).orElseThrow(() -> new RecursoNoEncontradoException(
                "El playbook no tiene conversación para copiar."));
        if (flujo(destinoId, true).isPresent()) return;
        Instant ahora = ahora();
        UUID id = Uuid7.nuevo(reloj);
        jdbc.sql("""
                insert into crm.recorrido_flujo (id, campana_id, tipo, borrador, borrador_revision, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 1, ?, ?, ?)
                """).params(id, destinoId, origen.tipo(), json.writeValueAsString(origen.borrador()), ACTOR, Timestamp.from(ahora),
                Timestamp.from(ahora)).update();
        auditar(id, "BORRADOR_CREADO", null, null, clave, ahora, "RECORRIDO_BORRADOR_CREADO",
                "tipo=" + origen.tipo() + ";copiado_de=" + origenId);
    }

    // ------------------------------------------------------------------ vista y datos

    private Vista vista(UUID campanaId, Flujo flujo, DatosDeCampana datos) {
        String sugerido = PlantillasRecorrido.sugerido(datos.acceso()).name();
        if (flujo == null) {
            return new Vista(campanaId, null, sugerido, null, 0, List.of(), null, List.of(), List.of());
        }
        List<Falta> avisos = validador.completo(flujo.borrador(), flujo.tipo(), datos);
        List<VersionVista> versiones = jdbc.sql("""
                select v.id, v.numero, v.huella, v.aprobada_por, v.aprobada_en, v.motivo, v.definicion
                from crm.recorrido_version v where v.flujo_id = ? order by v.numero desc
                """).param(flujo.id()).query((rs, i) -> new VersionVista(rs.getInt("numero"), rs.getString("huella"),
                rs.getString("aprobada_por"), JdbcFechas.instante(rs, "aprobada_en"), rs.getString("motivo"),
                flujo.vigenteId() != null && flujo.vigenteId().equals(rs.getObject("id", UUID.class)),
                json.readTree(rs.getString("definicion")))).list();
        Integer vigente = versiones.stream().filter(VersionVista::vigente).map(VersionVista::numero).findFirst().orElse(null);
        List<Conteo> conteo = jdbc.sql("""
                select estado_canonico, sum(case when abierto then 1 else 0 end) as abiertos, count(*) as total
                from crm.recorrido_persona where campana_id = ? group by estado_canonico order by estado_canonico
                """).param(campanaId).query((rs, i) -> new Conteo(rs.getString(1), rs.getLong(2), rs.getLong(3))).list();
        return new Vista(campanaId, flujo.tipo(), sugerido, flujo.borrador(), flujo.revision(), avisos, vigente, versiones, conteo);
    }

    private VersionVista version(UUID versionId, UUID vigenteId) {
        return jdbc.sql("select numero, huella, aprobada_por, aprobada_en, motivo, definicion from crm.recorrido_version where id = ?")
                .param(versionId).query((rs, i) -> new VersionVista(rs.getInt("numero"), rs.getString("huella"),
                        rs.getString("aprobada_por"), JdbcFechas.instante(rs, "aprobada_en"), rs.getString("motivo"),
                        versionId.equals(vigenteId), json.readTree(rs.getString("definicion")))).single();
    }

    private Optional<Flujo> flujo(UUID campanaId, boolean bloquear) {
        return jdbc.sql("select id, tipo, borrador, borrador_revision, version_vigente_id from crm.recorrido_flujo where campana_id = ?"
                        + (bloquear ? " for update" : ""))
                .param(campanaId).query((rs, i) -> new Flujo(rs.getObject("id", UUID.class), rs.getString("tipo"),
                        json.readTree(rs.getString("borrador")), rs.getLong("borrador_revision"),
                        rs.getObject("version_vigente_id", UUID.class))).optional();
    }

    /** La bienvenida de la campaña, o la de respaldo de su evento, tiene al menos un paso. */
    private boolean hayBienvenida(UUID campanaId, UUID eventoId) {
        return jdbc.sql("""
                select count(*) from crm.bienvenida_paso p join crm.bienvenida b on b.id = p.bienvenida_id
                where (b.dueno = 'CAMPANA' and b.dueno_id = ?) or (b.dueno = 'EVENTO' and b.dueno_id = ?)
                """).params(campanaId, eventoId).query(Long.class).single() > 0;
    }

    /** 409 {@code campana_de_fabrica}: el modelo de un playbook se edita, pero nunca se publica (spec 039, FR-15). */
    private void exigirQueNoSeaDeFabrica(UUID campanaId) {
        boolean deFabrica = jdbc.sql("select count(*) from crm.campana where id = ? and playbook is not null")
                .param(campanaId).query(Long.class).single() > 0;
        if (deFabrica) {
            throw new EnConflicto("campana_de_fabrica",
                    "Esta es la campaña modelo de un playbook de fábrica: se edita, pero no se publica.", null);
        }
    }

    /** Lo de la campaña contra lo que se revisa cada texto. 404 si la campaña no existe. */
    DatosDeCampana datos(UUID campanaId) {
        record Base(UUID eventoId, String nombre, String acceso, java.math.BigDecimal precio, String moneda, String enlace,
                    String comoLlegar, String quienDirige, Integer cupos, LocalTime horaRegistro, boolean sedeEvento,
                    boolean cobraElCrm) { }
        Base b = jdbc.sql("""
                select c.evento_id, c.nombre, c.acceso, c.precio, c.moneda, c.enlace_pago, c.como_llegar,
                       coalesce(c.quien_dirige, ev.quien_dirige) as quien_dirige, c.cupos, c.hora_registro, ev.sede,
                       c.modo_cobro
                from crm.campana c join crm.evento ev on ev.id = c.evento_id where c.id = ?
                """).param(campanaId).query((rs, i) -> new Base(rs.getObject("evento_id", UUID.class), rs.getString("nombre"),
                rs.getString("acceso"), rs.getBigDecimal("precio"), rs.getString("moneda"), rs.getString("enlace_pago"),
                rs.getString("como_llegar"), rs.getString("quien_dirige"), (Integer) rs.getObject("cupos"),
                rs.getObject("hora_registro", LocalTime.class), noVacio(rs.getString("sede")),
                "CRM".equals(rs.getString("modo_cobro")))).optional()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        List<DatosDeCampana.Dia> dias = new ArrayList<>();
        boolean[] lugarDeDia = {false};
        boolean[] enlaceDeDia = {false};
        String sql = """
                select d.fecha, d.inicio, d.fin, d.sede, d.direccion, d.enlace_virtual from crm.dia_evento d where d.evento_id = ?
                %s order by d.fecha
                """.formatted("and (not exists (select 1 from crm.campana_dia x where x.campana_id = ?) "
                + "or d.id in (select y.dia_evento_id from crm.campana_dia y where y.campana_id = ?))");
        jdbc.sql(sql).params(b.eventoId(), campanaId, campanaId).query((rs, i) -> {
            dias.add(new DatosDeCampana.Dia(rs.getObject("fecha", LocalDate.class), rs.getObject("inicio", LocalTime.class),
                    rs.getObject("fin", LocalTime.class)));
            if (noVacio(rs.getString("sede")) || noVacio(rs.getString("direccion"))) lugarDeDia[0] = true;
            if (noVacio(rs.getString("enlace_virtual"))) enlaceDeDia[0] = true;
            return null;
        }).list();
        boolean dePago = "PAGO".equals(b.acceso());
        return new DatosDeCampana(b.nombre(), b.acceso(), dePago ? b.precio() : null, dePago ? b.moneda() : null,
                dePago ? b.enlace() : null, b.comoLlegar(), b.quienDirige(), b.cupos(), b.sedeEvento() || lugarDeDia[0],
                b.horaRegistro(), dias, dePago && b.cobraElCrm(), enlaceDeDia[0], hayBienvenida(campanaId, b.eventoId()));
    }

    // ------------------------------------------------------------------ auditoría y utilidades

    private void auditar(UUID flujoId, String accion, UUID versionId, String motivo, String clave, Instant ahora,
                         String accionGeneral, String detalle) {
        jdbc.sql("""
                insert into crm.recorrido_auditoria (id, flujo_id, accion, version_id, actor, motivo, clave, en)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """).params(Uuid7.nuevo(reloj), flujoId, accion, versionId, ACTOR, motivo, clave, Timestamp.from(ahora)).update();
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("detalle", detalle);
        auditoria.registrarConClave(ACTOR, accionGeneral, "RECORRIDO", flujoId, clave, motivo, json.writeValueAsString(d));
    }

    /** Al microsegundo, como lo guarda la base. */
    private Instant ahora() {
        return reloj.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * ¿Ya se hizo esta acción con esta clave? Repetirla no la hace de nuevo. La misma clave con otra acción es un
     * error de quien llama: 409 {@code clave_reutilizada}.
     */
    boolean repetida(UUID flujoId, String clave, String accion) {
        Optional<String> previa = jdbc.sql("select accion from crm.recorrido_auditoria where flujo_id = ? and clave = ?")
                .params(flujoId, clave).query(String.class).optional();
        if (previa.isEmpty()) return false;
        if (previa.get().equals(accion)) return true;
        throw new EnConflicto("clave_reutilizada", "Esa solicitud ya se usó para otra cosa. Vuelve a intentarlo.", null);
    }

    static void clave(String clave) {
        if (clave == null || clave.isBlank() || clave.length() > 64) {
            throw new IllegalArgumentException("Falta la cabecera Idempotency-Key");
        }
    }

    /** Motivo recortado; obligatorio donde se pide (volver atrás, quitar). */
    static String motivo(String motivo, boolean obligatorio) {
        String m = motivo == null ? null : motivo.strip();
        if (m == null || m.isEmpty()) {
            if (obligatorio) throw new Invalida("Escribe el motivo: queda en el historial.", List.of());
            return null;
        }
        if (m.codePointCount(0, m.length()) > MOTIVO_MAX) {
            throw new Invalida("El motivo es muy largo: el máximo es " + MOTIVO_MAX + " letras.", List.of());
        }
        return m;
    }

    private static boolean noVacio(String s) {
        return s != null && !s.isBlank();
    }
}
