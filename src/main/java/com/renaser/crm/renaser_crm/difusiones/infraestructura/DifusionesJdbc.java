package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL de la difusión con plantilla (V78) y lo que este módulo lee de otros por SQL sin importarlos: las bajas. Sin reglas:
 * solo leer y escribir.
 */
@Repository
public class DifusionesJdbc {

    /** Una persona de la lista tal como se guarda; {@code fechaAceptacion} es nula si no vino. */
    public record PersonaGuardada(String telefono, String nombre, boolean acepto, int fila, String fechaAceptacion) {
    }

    /** Una fila de una lista importada con lo que hace falta para citar su permiso. */
    public record PersonaDeLista(UUID listaId, String archivo, String importadoPor, Instant importadoEn, String telefono,
                                 String nombre, boolean acepto, int fila, String fechaAceptacion) {
    }

    /** Un inscrito de un evento con su consentimiento vigente (el más reciente). */
    public record Inscrito(UUID asistenteId, String telefono, String nombre, String textoVersion, String textoAceptado,
                           Instant otorgadoEn) {
    }

    /** Una difusión tal como se guarda: {@code variables} y {@code fuentes} son texto JSON. */
    public record DifusionDatos(UUID id, UUID marcaId, UUID cuentaId, String plantilla, String idioma, String variables,
                                String respaldoNombre, String fuentes, Instant creadoEn) {
    }

    /** Un envío por persona listo para guardar; el permiso queda congelado en la fila. */
    public record EnvioNuevo(UUID id, String telefono, String nombre, String origen, String evidencia, String permisoTexto,
                             String permisoVersion, Instant permisoAceptadoEn) {
    }

    /** Un envío que le toca salir, con lo de su difusión para armar el cuerpo. */
    public record Pendiente(UUID id, UUID difusionId, String telefono, String nombre, String origen, String evidencia,
                            String permisoTexto, String permisoVersion, Instant permisoAceptadoEn, UUID cuentaId,
                            String plantilla, String idioma, String variables, String respaldoNombre, UUID eventoId,
                            String campanaCodigo) {
    }

    /** Una difusión con sus cifras ({@code respondieron} es nulo si no hay un evento con botón ligado): {@code enEspera} es todo lo que sigue PENDIENTE (en la tanda o esperando el calendario). */
    public record DifusionResumen(UUID id, String plantilla, Instant creadoEn, int publico, int enviados, int noEnviados,
                                  int enEspera, Integer respondieron) {
    }

    public record ListaResumen(UUID id, String nombre, String archivo, int aceptaron, Instant creadoEn) {
    }

    private final JdbcClient jdbc;
    private final boolean postgres;

    public DifusionesJdbc(JdbcClient jdbc, javax.sql.DataSource origen) throws java.sql.SQLException {
        this.jdbc = jdbc;
        try (var con = origen.getConnection()) {
            postgres = con.getMetaData().getDatabaseProductName().equals("PostgreSQL");
        }
    }

    // ------------------------------------------------------------------ quién queda fuera

    /** Baja en el CRM: en cualquier evento ({@code asistente.estado = BAJA}) o la lista global. */
    public Set<String> bajas() {
        Set<String> bajas = new HashSet<>(jdbc.sql("select telefono_normalizado from crm.asistente where estado = 'BAJA'")
                .query(String.class).list());
        bajas.addAll(jdbc.sql("select telefono_normalizado from crm.supresion_global").query(String.class).list());
        return bajas;
    }

    // ------------------------------------------------------------------ listas importadas

    public void crearLista(UUID id, UUID marcaId, String nombre, String archivo, int filas, int aceptaron, String creadoPor,
                           Instant ahora) {
        jdbc.sql("""
                insert into crm.lista_importada (id, marca_id, nombre, archivo, filas, aceptaron, creado_por, creado_en)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """).params(id, marcaId, nombre, archivo, filas, aceptaron, creadoPor, Timestamp.from(ahora)).update();
    }

    public void agregarPersonas(UUID listaId, List<PersonaGuardada> personas) {
        for (PersonaGuardada p : personas) {
            jdbc.sql("""
                    insert into crm.persona_importada (lista_id, telefono_normalizado, nombre, acepto, fila, fecha_aceptacion)
                    values (?, ?, ?, ?, ?, ?)
                    """).params(listaId, p.telefono(), p.nombre(), p.acepto(), p.fila(), p.fechaAceptacion()).update();
        }
    }

    public List<ListaResumen> listas(UUID marcaId) {
        return jdbc.sql("""
                select id, nombre, archivo, aceptaron, creado_en from crm.lista_importada
                where marca_id = :m order by creado_en desc, id
                """).param("m", marcaId)
                .query((rs, n) -> new ListaResumen(rs.getObject("id", UUID.class), rs.getString("nombre"),
                        rs.getString("archivo"), rs.getInt("aceptaron"), rs.getTimestamp("creado_en").toInstant())).list();
    }

    /** Cuántas de esas listas son de la marca: sirve para rechazar una lista ajena o que no existe. */
    public int listasDeLaMarca(UUID marcaId, List<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbc.sql("select count(*) from crm.lista_importada where marca_id = :m and id in (:ids)")
                .param("m", marcaId).param("ids", ids).query(Integer.class).single();
    }

    /** Las personas de esas listas, en el orden en que se pidieron las listas y luego por fila. */
    public List<PersonaDeLista> personasDeListas(List<UUID> ids) {
        List<PersonaDeLista> todas = new java.util.ArrayList<>();
        for (UUID id : ids) {
            todas.addAll(jdbc.sql("""
                    select l.id, l.archivo, l.creado_por, l.creado_en, p.telefono_normalizado, p.nombre, p.acepto, p.fila,
                           p.fecha_aceptacion
                    from crm.persona_importada p join crm.lista_importada l on l.id = p.lista_id
                    where l.id = :id order by p.fila
                    """).param("id", id)
                    .query((rs, n) -> new PersonaDeLista(rs.getObject("id", UUID.class), rs.getString("archivo"),
                            rs.getString("creado_por"), rs.getTimestamp("creado_en").toInstant(),
                            rs.getString("telefono_normalizado"), rs.getString("nombre"), rs.getBoolean("acepto"),
                            rs.getInt("fila"), rs.getString("fecha_aceptacion"))).list());
        }
        return todas;
    }

    /**
     * Los asistentes de eventos de la marca con un consentimiento aceptado y sin revocar, del más reciente al más antiguo.
     * Incluye a quien tiene la baja: el público la cuenta aparte.
     */
    public List<Inscrito> inscritosConConsentimiento(UUID marcaId) {
        return jdbc.sql("""
                select a.id, a.telefono_normalizado, a.nombre, c.texto_version, c.texto_aceptado, c.otorgado_en
                from crm.asistente a
                join crm.evento e on e.id = a.evento_id
                join crm.consentimiento c on c.asistente_id = a.id
                where e.marca_id = :m and c.aceptado = true and c.revocado_en is null
                order by c.otorgado_en desc, a.id
                """).param("m", marcaId)
                .query((rs, n) -> new Inscrito(rs.getObject("id", UUID.class), rs.getString("telefono_normalizado"),
                        rs.getString("nombre"), rs.getString("texto_version"), rs.getString("texto_aceptado"),
                        rs.getTimestamp("otorgado_en").toInstant())).list();
    }

    // ------------------------------------------------------------------ difusiones

    public Optional<DifusionDatos> difusionPorClave(String clave) {
        return jdbc.sql("""
                select id, marca_id, cuenta_id, plantilla, idioma, variables, respaldo_nombre, fuentes, creado_en
                from crm.difusion where clave = :c
                """).param("c", clave).query(this::difusion).optional();
    }

    private DifusionDatos difusion(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new DifusionDatos(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class),
                rs.getObject("cuenta_id", UUID.class), rs.getString("plantilla"), rs.getString("idioma"),
                rs.getString("variables"), rs.getString("respaldo_nombre"), rs.getString("fuentes"),
                rs.getTimestamp("creado_en").toInstant());
    }

    /**
     * {@code ON CONFLICT DO NOTHING} en PostgreSQL; H2 (las pruebas) no lo entiende y ahí se inserta solo si no existe,
     * que basta sin concurrencia (la restricción UNIQUE de la clave sigue protegiendo en producción).
     *
     * @return {@code true} si se escribió; {@code false} si esa clave ya tenía su difusión
     */
    public boolean insertarDifusion(UUID id, UUID marcaId, UUID cuentaId, String plantilla, String idioma, String variables,
                                    String respaldoNombre, String fuentes, UUID eventoId, String campanaCodigo, String clave,
                                    String creadoPor, Instant ahora) {
        if (postgres) {
            return jdbc.sql("""
                    insert into crm.difusion (id, marca_id, cuenta_id, plantilla, idioma, variables, respaldo_nombre, fuentes,
                      evento_id, campana_codigo, clave, creado_por, creado_en)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (clave) do nothing
                    """).params(id, marcaId, cuentaId, plantilla, idioma, variables, respaldoNombre, fuentes, eventoId,
                    campanaCodigo, clave, creadoPor, ts(ahora)).update() > 0;
        }
        return jdbc.sql("""
                insert into crm.difusion (id, marca_id, cuenta_id, plantilla, idioma, variables, respaldo_nombre, fuentes,
                  evento_id, campana_codigo, clave, creado_por, creado_en)
                select ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ? where not exists (select 1 from crm.difusion where clave = ?)
                """).params(id, marcaId, cuentaId, plantilla, idioma, variables, respaldoNombre, fuentes, eventoId,
                campanaCodigo, clave, creadoPor, ts(ahora), clave).update() > 0;
    }

    /** Un envío PENDIENTE por persona; el UNIQUE de difusión y teléfono impide enviarle dos veces a la misma. */
    public void insertarEnvio(UUID difusionId, EnvioNuevo e, Instant ahora) {
        jdbc.sql("""
                insert into crm.difusion_envio (id, difusion_id, telefono_normalizado, nombre, origen, evidencia, permiso_texto,
                  permiso_version, permiso_aceptado_en, estado, creado_en, actualizado_en)
                select ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDIENTE', ?, ? where not exists
                  (select 1 from crm.difusion_envio where difusion_id = ? and telefono_normalizado = ?)
                """).params(e.id(), difusionId, e.telefono(), e.nombre(), e.origen(), e.evidencia(), e.permisoTexto(),
                e.permisoVersion(), ts(e.permisoAceptadoEn()), ts(ahora), ts(ahora), difusionId, e.telefono()).update();
    }

    public int cuantosEnvios(UUID difusionId) {
        return jdbc.sql("select count(*) from crm.difusion_envio where difusion_id = :d").param("d", difusionId)
                .query(Integer.class).single();
    }

    // ------------------------------------------------------------------ el envío por tandas

    /** Los PENDIENTE a los que ya les toca (sin fecha de reintento o vencida), los más antiguos primero. */
    public List<Pendiente> pendientes(Instant ahora, int limite) {
        return jdbc.sql("""
                select e.id, e.difusion_id, e.telefono_normalizado, e.nombre, e.origen, e.evidencia, e.permiso_texto,
                       e.permiso_version, e.permiso_aceptado_en, d.cuenta_id, d.plantilla, d.idioma, d.variables, d.respaldo_nombre,
                       d.evento_id, d.campana_codigo
                from crm.difusion_envio e join crm.difusion d on d.id = e.difusion_id
                where e.estado = 'PENDIENTE' and (e.reintentar_desde is null or e.reintentar_desde <= :ahora)
                order by e.creado_en, e.id limit :limite
                """).param("ahora", ts(ahora)).param("limite", limite)
                .query((rs, n) -> new Pendiente(rs.getObject("id", UUID.class), rs.getObject("difusion_id", UUID.class),
                        rs.getString("telefono_normalizado"), rs.getString("nombre"), rs.getString("origen"),
                        rs.getString("evidencia"), rs.getString("permiso_texto"), rs.getString("permiso_version"),
                        rs.getTimestamp("permiso_aceptado_en").toInstant(), rs.getObject("cuenta_id", UUID.class),
                        rs.getString("plantilla"), rs.getString("idioma"), rs.getString("variables"),
                        rs.getString("respaldo_nombre"), rs.getObject("evento_id", UUID.class),
                        rs.getString("campana_codigo"))).list();
    }

    public void enviado(UUID id, String resultado, String envioId, Instant ahora) {
        jdbc.sql("""
                update crm.difusion_envio set estado = 'ENVIADO', resultado = :r, motivo = null, envio_id = :s,
                  reintentar_desde = null, actualizado_en = :a where id = :id
                """).param("r", resultado).param("s", envioId).param("a", ts(ahora)).param("id", id).update();
    }

    public void noEnviado(UUID id, String resultado, String motivo, Instant ahora) {
        jdbc.sql("""
                update crm.difusion_envio set estado = 'NO_ENVIADO', resultado = :r, motivo = :m, reintentar_desde = null,
                  actualizado_en = :a where id = :id
                """).param("r", resultado).param("m", motivo).param("a", ts(ahora)).param("id", id).update();
    }

    /** Sigue PENDIENTE pero no antes de {@code desde} (calendario de contacto del bot). */
    public void reprogramar(UUID id, Instant desde, String motivo, Instant ahora) {
        jdbc.sql("update crm.difusion_envio set reintentar_desde = :d, motivo = :m, actualizado_en = :a where id = :id")
                .param("d", ts(desde)).param("m", motivo).param("a", ts(ahora)).param("id", id).update();
    }

    /** Cierra todo lo que sigue pendiente de esa difusión con ese motivo (la plantilla dejó de estar aprobada). */
    public int cerrarPendientes(UUID difusionId, String motivo, Instant ahora) {
        return jdbc.sql("""
                update crm.difusion_envio set estado = 'NO_ENVIADO', resultado = null, motivo = :m, reintentar_desde = null,
                  actualizado_en = :a where difusion_id = :d and estado = 'PENDIENTE'
                """).param("m", motivo).param("a", ts(ahora)).param("d", difusionId).update();
    }

    /** Los teléfonos ya inscritos en ese evento. */
    public Set<String> inscritosDelEvento(UUID eventoId) {
        return new HashSet<>(jdbc.sql("select telefono_normalizado from crm.asistente where evento_id = :e")
                .param("e", eventoId).query(String.class).list());
    }

    // ------------------------------------------------------------------ la respuesta de la persona

    public record DeLaRespuesta(UUID eventoId, String telefono, Long version) {
    }

    public Optional<DeLaRespuesta> paraResponder(UUID envioId) {
        return jdbc.sql("""
                select d.evento_id, e.telefono_normalizado, e.respuesta_version from crm.difusion_envio e
                join crm.difusion d on d.id = e.difusion_id where e.id = :id
                """).param("id", envioId).query((rs, n) -> new DeLaRespuesta(rs.getObject("evento_id", UUID.class),
                rs.getString("telefono_normalizado"), (Long) rs.getObject("respuesta_version"))).optional();
    }

    public void anotarRespuesta(UUID envioId, String respuesta, long version, Instant ahora) {
        jdbc.sql("update crm.difusion_envio set respondio = :r, respuesta_version = :v, actualizado_en = :a where id = :id")
                .param("r", respuesta).param("v", version).param("a", ts(ahora)).param("id", envioId).update();
    }

    public boolean tieneBaja(String telefono) {
        return jdbc.sql("select count(*) from crm.supresion_global where telefono_normalizado = :t").param("t", telefono)
                .query(Long.class).single() > 0
                || jdbc.sql("select count(*) from crm.asistente where telefono_normalizado = :t and estado = 'BAJA'")
                .param("t", telefono).query(Long.class).single() > 0;
    }

    private static final String CIFRAS = """
            select d.id, d.plantilla, d.creado_en, count(e.id) as publico,
              coalesce(sum(case when e.estado = 'ENVIADO' then 1 else 0 end), 0) as enviados,
              coalesce(sum(case when e.estado = 'NO_ENVIADO' then 1 else 0 end), 0) as no_enviados,
              coalesce(sum(case when e.estado = 'PENDIENTE' then 1 else 0 end), 0) as en_espera,
              coalesce(sum(case when e.respondio is not null then 1 else 0 end), 0) as respondieron, d.evento_id
            from crm.difusion d left join crm.difusion_envio e on e.difusion_id = d.id
            """;

    private DifusionResumen resumen(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new DifusionResumen(rs.getObject("id", UUID.class), rs.getString("plantilla"),
                rs.getTimestamp("creado_en").toInstant(), rs.getInt("publico"), rs.getInt("enviados"), rs.getInt("no_enviados"),
                rs.getInt("en_espera"), rs.getObject("evento_id") == null ? null : rs.getInt("respondieron"));
    }

    public List<DifusionResumen> difusiones(UUID marcaId) {
        return jdbc.sql(CIFRAS + " where d.marca_id = :m group by d.id, d.plantilla, d.creado_en, d.evento_id order by d.creado_en desc, d.id")
                .param("m", marcaId).query(this::resumen).list();
    }

    public Optional<DifusionResumen> difusionConCifras(UUID id) {
        return jdbc.sql(CIFRAS + " where d.id = :id group by d.id, d.plantilla, d.creado_en, d.evento_id").param("id", id)
                .query(this::resumen).optional();
    }

    /** Por qué no salió o espera cada envío: el motivo, o el resultado del bot si no trae motivo. */
    public java.util.Map<String, Integer> motivos(UUID difusionId) {
        java.util.Map<String, Integer> motivos = new java.util.LinkedHashMap<>();
        jdbc.sql("""
                select coalesce(motivo, resultado, 'sin_motivo') as m, count(*) as n from crm.difusion_envio
                where difusion_id = :d and (estado = 'NO_ENVIADO' or motivo is not null)
                group by coalesce(motivo, resultado, 'sin_motivo') order by n desc, m
                """).param("d", difusionId).query((rs, i) -> {
                    motivos.put(rs.getString("m"), rs.getInt("n"));
                    return null;
                }).list();
        return motivos;
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
