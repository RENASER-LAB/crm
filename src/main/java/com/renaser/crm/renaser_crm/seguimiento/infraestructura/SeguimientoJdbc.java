package com.renaser.crm.renaser_crm.seguimiento.infraestructura;

import com.renaser.crm.renaser_crm.seguimiento.aplicacion.RepositorioDeSeguimiento;
import com.renaser.crm.renaser_crm.seguimiento.aplicacion.SeguimientoProperties;
import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL de las tablas de seguimiento (V63) y las lecturas de solo lectura de interesados, eventos, pagos, cupos y bajas. Sin
 * reglas de negocio: eso vive en {@code dominio} y {@code aplicacion}.
 */
@Repository
public class SeguimientoJdbc implements RepositorioDeSeguimiento {

    private static final String[] DIAS = {"lun", "mar", "mié", "jue", "vie", "sáb", "dom"};

    /** «Sigue vigente para la bandeja»: ofrecido, o inscrito con el pago sin pagar; sin baja ni supresión (principio II). */
    private static final String VIGENTE = """
            i.estado in ('OFRECIDO', 'INSCRITO')
            and not exists (select 1 from crm.supresion_global s where s.telefono_normalizado = i.telefono_normalizado)
            and not exists (select 1 from crm.asistente b where b.telefono_normalizado = i.telefono_normalizado and b.estado = 'BAJA')
            and (i.estado = 'OFRECIDO' or (
                 exists (select 1 from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                         where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                           and o.estado in ('PENDIENTE', 'VENCIDA'))
                 and not exists (select 1 from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                         where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                           and o.estado = 'PAGADA')))""";

    private static final String CANDIDATO = """
            select i.id, i.telefono_normalizado, i.nombre, i.evento_id, ev.nombre as evento_nombre, ev.marca_id,
              ma.nombre as marca_nombre, i.estado, i.etapa, i.ultima_actividad, i.campana_codigo,
              m.debido_en as mensaje_en, m.cuenta_id, m.respuesta,
              i.consentimiento_version, i.consentimiento_texto, i.consentimiento_en,
              (select count(*) from crm.supresion_global s where s.telefono_normalizado = i.telefono_normalizado) as suprimido,
              (select count(*) from crm.asistente b where b.telefono_normalizado = i.telefono_normalizado and b.estado = 'BAJA') as baja,
              (select count(*) from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                 where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                   and o.estado in ('PENDIENTE', 'VENCIDA')) as pendientes,
              (select count(*) from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                 where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                   and o.estado = 'PAGADA') as pagadas,
              (select count(*) from crm.asistente a where a.telefono_normalizado = i.telefono_normalizado
                 and a.estado = 'ASISTIO' and a.evento_id <> i.evento_id) as asistio_antes,
              (select sum(c.cupos) from crm.campana c where c.evento_id = i.evento_id and c.estado = 'ACTIVA'
                 and c.cupos is not null) as cupos_total,
              (select count(*) from crm.cupo cu join crm.campana c on c.id = cu.campana_id
                 where c.evento_id = i.evento_id and c.estado = 'ACTIVA' and c.cupos is not null
                   and cu.estado in ('OCUPADO', 'RESERVADO')) as cupos_usados,
              (select count(*) from crm.campana c where c.evento_id = i.evento_id and c.estado = 'ACTIVA'
                 and c.acceso = 'PAGO') as campanas_pago,
              (select count(*) from crm.interesado_landing x where x.campana_codigo = i.campana_codigo) as camp_total,
              (select count(*) from crm.interesado_landing x where x.campana_codigo = i.campana_codigo
                 and x.estado = 'INSCRITO') as camp_inscritos
            from crm.interesado_landing i
            join crm.evento ev on ev.id = i.evento_id
            join crm.marca ma on ma.id = ev.marca_id
            join crm.interes_mensaje m on m.id = i.interes_mensaje_id and m.estado = 'ENVIADO'
            where i.estado in ('OFRECIDO', 'INSCRITO')""";

    private static final String COLUMNAS_CASO = """
            c.interesado_id, c.estado, c.borrador, c.modalidad, c.verificar_pago, c.evento_ofrecido_id, c.validacion,
            c.regla, c.detalle, c.motivo_bloqueo, c.tomado_por, c.tomado_en, c.decidido_por, c.decidido_en,
            c.texto_final, c.huella_aprobada, c.envio_resultado, c.envio_motivo, c.envio_en, c.envio_id,
            c.analisis_pedido_en, c.analizado_en""";

    private static final String COLUMNAS_PUNTAJE = """
            p.interesado_id as p_interesado_id, p.marca_id as p_marca_id, p.evento_id as p_evento_id,
            p.puntaje_base, p.desglose, p.ajuste_ia, p.motivo_ajuste, p.etiquetas, p.huella, p.huella_lectura,
            p.calculado_en, p.leido_en""";

    private static final String FILA = """
            select i.id, i.nombre, i.telefono_normalizado, ev.marca_id, ma.nombre as marca_nombre, i.evento_id,
              ev.nombre as evento_nombre, i.etapa, i.ultima_actividad, m.debido_en as mensaje_en,
              (select count(*) from crm.campana k where k.evento_id = i.evento_id and k.estado = 'ACTIVA'
                 and k.acceso = 'PAGO') as campanas_pago,
              %s, %s
            from crm.seguimiento_puntaje p
            join crm.seguimiento_caso c on c.interesado_id = p.interesado_id
            join crm.interesado_landing i on i.id = p.interesado_id
            join crm.evento ev on ev.id = i.evento_id
            join crm.marca ma on ma.id = ev.marca_id
            left join crm.interes_mensaje m on m.id = i.interes_mensaje_id
            """.formatted(COLUMNAS_PUNTAJE, COLUMNAS_CASO);

    private final JdbcClient jdbc;
    private final SeguimientoProperties propiedades;

    public SeguimientoJdbc(JdbcClient jdbc, SeguimientoProperties propiedades) {
        this.jdbc = jdbc;
        this.propiedades = propiedades;
    }

    // ------------------------------------------------------------------ interesados

    @Override
    public List<Candidato> candidatos() {
        return jdbc.sql(CANDIDATO).query(this::mapearCandidato).list();
    }

    @Override
    public List<Candidato> candidatosDelTelefono(String telefono) {
        return jdbc.sql(CANDIDATO + " and i.telefono_normalizado = :t").param("t", telefono)
                .query(this::mapearCandidato).list();
    }

    @Override
    public Optional<Candidato> candidato(UUID interesadoId) {
        return jdbc.sql(CANDIDATO + " and i.id = :id").param("id", interesadoId).query(this::mapearCandidato).optional();
    }

    private Candidato mapearCandidato(ResultSet rs, int n) throws SQLException {
        long total = rs.getLong("camp_total");
        boolean convierte = total >= propiedades.muestraConversion() && BigDecimal.valueOf(rs.getLong("camp_inscritos"))
                .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP).compareTo(propiedades.umbralConversion()) >= 0;
        BigDecimal cuposTotal = rs.getBigDecimal("cupos_total");
        Integer libres = cuposTotal == null ? null
                : Math.max(0, cuposTotal.intValue() - (int) rs.getLong("cupos_usados"));
        return new Candidato(rs.getObject("id", UUID.class), rs.getString("telefono_normalizado"), rs.getString("nombre"),
                rs.getObject("evento_id", UUID.class), rs.getString("evento_nombre"), rs.getObject("marca_id", UUID.class),
                rs.getString("marca_nombre"), rs.getString("estado"), rs.getString("etapa"),
                instante(rs, "ultima_actividad"), rs.getString("campana_codigo"), instante(rs, "mensaje_en"),
                rs.getObject("cuenta_id", UUID.class), rs.getString("respuesta"),
                rs.getLong("suprimido") > 0 || rs.getLong("baja") > 0,
                rs.getLong("pendientes") > 0 && rs.getLong("pagadas") == 0, rs.getLong("asistio_antes") > 0, libres,
                convierte, rs.getLong("campanas_pago") > 0 ? "PAGO" : "GRATIS", rs.getString("consentimiento_version"),
                rs.getString("consentimiento_texto"), instante(rs, "consentimiento_en"));
    }

    @Override
    public Optional<EventoParaMensaje> eventoParaMensaje(UUID eventoId, String campanaCodigo, LocalDate hoy) {
        Optional<String> nombre = jdbc.sql("select nombre from crm.evento where id = :e").param("e", eventoId)
                .query(String.class).optional();
        return nombre.map(n -> armar(eventoId, n, campanaCodigo, hoy));
    }

    @Override
    public List<EventoParaMensaje> otrosEventosOfrecibles(UUID marcaId, UUID eventoActual, String telefono, LocalDate hoy) {
        List<Object[]> filas = new ArrayList<>();
        jdbc.sql("""
                select e.id, e.nombre from crm.evento e
                where e.marca_id = :marca and e.id <> :actual and e.publicado = true and e.archivado_en is null
                  and exists (select 1 from crm.dia_evento d where d.evento_id = e.id and d.fecha >= :hoy)
                  and not exists (select 1 from crm.interesado_landing x where x.telefono_normalizado = :t and x.evento_id = e.id)
                  and not exists (select 1 from crm.asistente a where a.telefono_normalizado = :t and a.evento_id = e.id)
                  and not exists (select 1 from crm.seguimiento_caso c join crm.interesado_landing x on x.id = c.interesado_id
                                  where x.telefono_normalizado = :t and c.evento_ofrecido_id = e.id)
                order by e.nombre, e.id
                """).param("marca", marcaId).param("actual", eventoActual).param("hoy", hoy).param("t", telefono)
                .query((rs, n) -> {
                    filas.add(new Object[] {rs.getObject("id", UUID.class), rs.getString("nombre")});
                    return 0;
                }).list();
        return filas.stream().map(f -> armar((UUID) f[0], (String) f[1], null, hoy)).toList();
    }

    private EventoParaMensaje armar(UUID id, String nombre, String codigoPreferido, LocalDate hoy) {
        String codigo = codigoPreferido == null ? "" : codigoPreferido;
        Optional<Object[]> campana = jdbc.sql("""
                select c.codigo, c.acceso, c.precio, c.moneda from crm.campana c
                where c.evento_id = :e and c.estado = 'ACTIVA'
                order by case when c.codigo = :p or exists (select 1 from crm.campana_variante v
                                 where v.campana_id = c.id and v.codigo = :p) then 0 else 1 end, c.creado_en
                limit 1
                """).param("e", id).param("p", codigo)
                .query((rs, n) -> new Object[] {rs.getString("codigo"), rs.getString("acceso"),
                        rs.getBigDecimal("precio"), rs.getString("moneda")}).optional();
        String precio = null;
        String codigoCampana = null;
        if (campana.isPresent()) {
            Object[] c = campana.get();
            codigoCampana = (String) c[0];
            if ("PAGO".equals(c[1]) && c[2] != null) {
                String moneda = c[3] == null ? "PEN" : ((String) c[3]).strip();
                precio = ("PEN".equals(moneda) ? "S/ " : moneda + " ") + ((BigDecimal) c[2]).setScale(2, RoundingMode.HALF_UP).toPlainString();
            }
        }
        List<Object[]> dia = new ArrayList<>();
        jdbc.sql("select fecha, inicio from crm.dia_evento where evento_id = :e and fecha >= :hoy order by fecha limit 1")
                .param("e", id).param("hoy", hoy)
                .query((rs, n) -> {
                    dia.add(new Object[] {rs.getObject("fecha", LocalDate.class), rs.getObject("inicio", java.time.LocalTime.class)});
                    return 0;
                }).list();
        String texto = null;
        if (!dia.isEmpty()) {
            LocalDate f = (LocalDate) dia.get(0)[0];
            java.time.LocalTime h = (java.time.LocalTime) dia.get(0)[1];
            texto = "%s %d/%02d %02d:%02d".formatted(DIAS[f.getDayOfWeek().getValue() - 1], f.getDayOfMonth(),
                    f.getMonthValue(), h.getHour(), h.getMinute());
        }
        return new EventoParaMensaje(id, nombre, codigoCampana, precio, texto);
    }

    @Override
    public Optional<UUID> cuentaDelEvento(UUID eventoId) {
        return jdbc.sql("select cuenta_id from crm.evento_numero where evento_id = :e and orden = 0")
                .param("e", eventoId).query(UUID.class).optional();
    }

    @Override
    public Optional<String> telefonoDelAsistente(UUID asistenteId) {
        return jdbc.sql("select telefono_normalizado from crm.asistente where id = :a").param("a", asistenteId)
                .query(String.class).optional();
    }

    // ------------------------------------------------------------------ puntajes y casos

    @Override
    public Optional<PuntajeGuardado> puntaje(UUID interesadoId) {
        return jdbc.sql("select " + COLUMNAS_PUNTAJE + " from crm.seguimiento_puntaje p where p.interesado_id = :id")
                .param("id", interesadoId).query(SeguimientoJdbc::puntajeGuardado).optional();
    }

    private static PuntajeGuardado puntajeGuardado(ResultSet rs, int n) throws SQLException {
        return new PuntajeGuardado(rs.getObject("p_interesado_id", UUID.class), rs.getObject("p_marca_id", UUID.class),
                rs.getObject("p_evento_id", UUID.class), rs.getInt("puntaje_base"), rs.getString("desglose"),
                rs.getInt("ajuste_ia"), rs.getString("motivo_ajuste"), rs.getString("etiquetas"), rs.getString("huella"),
                rs.getString("huella_lectura"), instante(rs, "calculado_en"), instante(rs, "leido_en"));
    }

    @Override
    public void guardarPuntajeBase(PuntajeGuardado p) {
        int filas = jdbc.sql("""
                update crm.seguimiento_puntaje set marca_id = :marca, evento_id = :evento, puntaje_base = :base,
                  desglose = :desglose, huella = :huella, calculado_en = :ahora where interesado_id = :id
                """).param("marca", p.marcaId()).param("evento", p.eventoId()).param("base", p.base())
                .param("desglose", p.desglose()).param("huella", p.huella()).param("ahora", ts(p.calculadoEn()))
                .param("id", p.interesadoId()).update();
        if (filas == 0) {
            jdbc.sql("""
                    insert into crm.seguimiento_puntaje (interesado_id, marca_id, evento_id, puntaje_base, desglose,
                      ajuste_ia, motivo_ajuste, etiquetas, huella, huella_lectura, calculado_en, leido_en)
                    values (:id, :marca, :evento, :base, :desglose, 0, null, '[]', :huella, null, :ahora, null)
                    """).param("id", p.interesadoId()).param("marca", p.marcaId()).param("evento", p.eventoId())
                    .param("base", p.base()).param("desglose", p.desglose()).param("huella", p.huella())
                    .param("ahora", ts(p.calculadoEn())).update();
        }
    }

    @Override
    public void guardarLectura(UUID interesadoId, int ajuste, String motivoAjuste, String etiquetas, String huellaLectura,
                               Instant ahora) {
        jdbc.sql("""
                update crm.seguimiento_puntaje set ajuste_ia = :ajuste, motivo_ajuste = :motivo, etiquetas = :etiquetas,
                  huella_lectura = :huella, leido_en = :ahora where interesado_id = :id
                """).param("ajuste", ajuste).param("motivo", motivoAjuste).param("etiquetas", etiquetas)
                .param("huella", huellaLectura).param("ahora", ts(ahora)).param("id", interesadoId).update();
    }

    @Override
    public Optional<Caso> caso(UUID interesadoId) {
        return jdbc.sql("select " + COLUMNAS_CASO + " from crm.seguimiento_caso c where c.interesado_id = :id")
                .param("id", interesadoId).query(SeguimientoJdbc::mapearCaso).optional();
    }

    private static Caso mapearCaso(ResultSet rs, int n) throws SQLException {
        return new Caso(rs.getObject("interesado_id", UUID.class), EstadoCaso.valueOf(rs.getString("estado")),
                rs.getString("borrador"), rs.getString("modalidad"), rs.getBoolean("verificar_pago"),
                rs.getObject("evento_ofrecido_id", UUID.class), rs.getString("validacion"), rs.getString("regla"),
                rs.getString("detalle"), rs.getString("motivo_bloqueo"), rs.getString("tomado_por"),
                instante(rs, "tomado_en"), rs.getString("decidido_por"), instante(rs, "decidido_en"),
                rs.getString("texto_final"), rs.getString("huella_aprobada"), rs.getString("envio_resultado"),
                rs.getString("envio_motivo"), instante(rs, "envio_en"), rs.getString("envio_id"),
                instante(rs, "analisis_pedido_en"), instante(rs, "analizado_en"));
    }

    @Override
    public Caso asegurarCaso(UUID interesadoId, Instant ahora) {
        jdbc.sql("""
                insert into crm.seguimiento_caso (interesado_id, estado, verificar_pago, creado_en, actualizado_en)
                select :id, 'SIN_ANALISIS', false, :ahora, :ahora
                where not exists (select 1 from crm.seguimiento_caso where interesado_id = :id)
                """).param("id", interesadoId).param("ahora", ts(ahora)).update();
        return caso(interesadoId).orElseThrow();
    }

    @Override
    public void guardarCaso(Caso c, Instant ahora) {
        jdbc.sql("""
                update crm.seguimiento_caso set estado = :estado, borrador = :borrador, modalidad = :modalidad,
                  verificar_pago = :verificar, evento_ofrecido_id = :ofrecido, validacion = :validacion, regla = :regla,
                  detalle = :detalle, motivo_bloqueo = :bloqueo, tomado_por = :tomadoPor, tomado_en = :tomadoEn,
                  decidido_por = :decididoPor, decidido_en = :decididoEn, texto_final = :textoFinal,
                  huella_aprobada = :huella, envio_resultado = :envioResultado, envio_motivo = :envioMotivo,
                  envio_en = :envioEn, envio_id = :envioId, analisis_pedido_en = :pedido, analisis_manual = (analisis_manual and :hayPedido), analizado_en = :analizado,
                  actualizado_en = :ahora
                where interesado_id = :id
                """).param("estado", c.estado().name()).param("borrador", c.borrador()).param("modalidad", c.modalidad())
                .param("verificar", c.verificarPago()).param("ofrecido", c.eventoOfrecidoId())
                .param("validacion", c.validacion()).param("regla", c.regla()).param("detalle", c.detalle())
                .param("bloqueo", c.motivoBloqueo()).param("tomadoPor", c.tomadoPor()).param("tomadoEn", ts(c.tomadoEn()))
                .param("decididoPor", c.decididoPor()).param("decididoEn", ts(c.decididoEn()))
                .param("textoFinal", c.textoFinal()).param("huella", c.huellaAprobada())
                .param("envioResultado", c.envioResultado()).param("envioMotivo", c.envioMotivo())
                .param("envioEn", ts(c.envioEn())).param("envioId", c.envioId()).param("pedido", ts(c.analisisPedidoEn())).param("hayPedido", c.analisisPedidoEn() != null)
                .param("analizado", ts(c.analizadoEn())).param("ahora", ts(ahora)).param("id", c.interesadoId()).update();
    }

    @Override
    public boolean reclamarEnvio(UUID interesadoId, Instant ahora, Instant vencidoAntes) {
        return jdbc.sql("update crm.seguimiento_caso set envio_resultado = 'ENVIANDO', envio_en = :ahora,"
                + " actualizado_en = :ahora where interesado_id = :id and estado = 'BORRADOR'"
                + " and (envio_resultado is null or envio_resultado <> 'ENVIANDO' or envio_en < :limite)")
                .param("ahora", ts(ahora)).param("id", interesadoId).param("limite", ts(vencidoAntes)).update() == 1;
    }

    @Override
    public void liberarEnvio(UUID interesadoId) {
        jdbc.sql("update crm.seguimiento_caso set envio_resultado = null where interesado_id = :id"
                + " and envio_resultado = 'ENVIANDO'").param("id", interesadoId).update();
    }

    @Override
    public void pedirAnalisis(UUID interesadoId, Instant ahora, boolean manual) {
        // Si ya estaba pedida por la lectura diaria y ahora la pide una persona, pasa a ser manual (va antes).
        jdbc.sql("update crm.seguimiento_caso set analisis_pedido_en = coalesce(analisis_pedido_en, :ahora),"
                + " analisis_manual = (analisis_manual or :manual), actualizado_en = :ahora"
                + " where interesado_id = :id and estado in ('SIN_ANALISIS', 'BORRADOR', 'DESCARTADO')")
                .param("ahora", ts(ahora)).param("manual", manual).param("id", interesadoId).update();
    }

    @Override
    public boolean hayTareasDeAgentesPendientes() {
        return jdbc.sql("select count(*) from crm.agente_tarea where estado = 'PENDIENTE'").query(Long.class).single() > 0;
    }

    @Override
    public List<UUID> analisisPedidos(int lote) {
        return jdbc.sql("select interesado_id from crm.seguimiento_caso where analisis_pedido_en is not null"
                + " order by analisis_manual desc, analisis_pedido_en, interesado_id limit :lote").param("lote", lote)
                .query(UUID.class).list();
    }

    @Override
    public List<UUID> topPorMarca(int n) {
        Map<UUID, List<UUID>> porMarca = new LinkedHashMap<>();
        jdbc.sql("""
                select p.interesado_id, p.marca_id from crm.seguimiento_puntaje p
                join crm.seguimiento_caso c on c.interesado_id = p.interesado_id
                join crm.interesado_landing i on i.id = p.interesado_id
                where c.estado in ('SIN_ANALISIS', 'BORRADOR') and\s""" + VIGENTE + """

                order by p.marca_id, p.puntaje_base desc, p.interesado_id
                """).query((rs, k) -> {
                    porMarca.computeIfAbsent(rs.getObject("marca_id", UUID.class), m -> new ArrayList<>())
                            .add(rs.getObject("interesado_id", UUID.class));
                    return 0;
                }).list();
        List<UUID> elegidos = new ArrayList<>();
        porMarca.values().forEach(l -> elegidos.addAll(l.subList(0, Math.min(n, l.size()))));
        return elegidos;
    }

    @Override
    public List<Fila> listar(UUID marcaId, UUID eventoId, EstadoCaso estado) {
        StringBuilder sql = new StringBuilder(FILA).append(" where p.marca_id = :marca and ").append(VIGENTE);
        if (eventoId != null) {
            sql.append(" and p.evento_id = :evento");
        }
        if (estado != null) {
            sql.append(" and c.estado = :estado");
        } else {
            sql.append(" and c.estado in ('SIN_ANALISIS', 'BORRADOR', 'BLOQUEADO')");
        }
        // El total va acotado a 0-100, igual que lo que muestra la consola.
        sql.append(" order by least(100, greatest(0, p.puntaje_base + p.ajuste_ia)) desc, m.debido_en, i.id");
        var consulta = jdbc.sql(sql.toString()).param("marca", marcaId);
        if (eventoId != null) {
            consulta = consulta.param("evento", eventoId);
        }
        if (estado != null) {
            consulta = consulta.param("estado", estado.name());
        }
        return consulta.query(SeguimientoJdbc::mapearFila).list();
    }

    @Override
    public Optional<Fila> fila(UUID interesadoId) {
        return jdbc.sql(FILA + " where p.interesado_id = :id").param("id", interesadoId)
                .query(SeguimientoJdbc::mapearFila).optional();
    }

    private static Fila mapearFila(ResultSet rs, int n) throws SQLException {
        return new Fila(rs.getObject("id", UUID.class), rs.getString("nombre"), rs.getString("telefono_normalizado"),
                rs.getObject("marca_id", UUID.class), rs.getString("marca_nombre"), rs.getObject("evento_id", UUID.class),
                rs.getString("evento_nombre"), rs.getLong("campanas_pago") > 0 ? "PAGO" : "GRATIS", rs.getString("etapa"),
                instante(rs, "mensaje_en"), instante(rs, "ultima_actividad"), puntajeGuardado(rs, n), mapearCaso(rs, n));
    }

    // ------------------------------------------------------------------ comentarios, costos y resultados

    @Override
    public void guardarComentario(UUID interesadoId, String autor, String texto, Instant ahora) {
        jdbc.sql("insert into crm.seguimiento_comentario (id, interesado_id, autor, texto, creado_en)"
                + " values (:id, :i, :autor, :texto, :ahora)")
                .param("id", UUID.randomUUID()).param("i", interesadoId).param("autor", autor).param("texto", texto)
                .param("ahora", ts(ahora)).update();
    }

    @Override
    public List<Comentario> comentarios(UUID interesadoId) {
        return jdbc.sql("select autor, texto, creado_en from crm.seguimiento_comentario where interesado_id = :i"
                + " order by creado_en, id").param("i", interesadoId)
                .query((rs, n) -> new Comentario(rs.getString("autor"), rs.getString("texto"), instante(rs, "creado_en")))
                .list();
    }

    @Override
    public void guardarCostoDeLectura(UUID interesadoId, String proveedor, String modelo, Integer tokensEntrada,
                                      Integer tokensSalida, BigDecimal costoUsd, String validacion, String regla,
                                      Instant ahora) {
        jdbc.sql("""
                insert into crm.seguimiento_lectura (id, interesado_id, proveedor, modelo, tokens_entrada, tokens_salida,
                  costo_usd, validacion, regla, creada_en)
                values (:id, :i, :proveedor, :modelo, :te, :ts, :costo, :validacion, :regla, :ahora)
                """).param("id", UUID.randomUUID()).param("i", interesadoId).param("proveedor", proveedor)
                .param("modelo", modelo).param("te", tokensEntrada).param("ts", tokensSalida)
                .param("costo", costoUsd == null ? BigDecimal.ZERO : costoUsd).param("validacion", validacion)
                .param("regla", regla).param("ahora", ts(ahora)).update();
    }

    @Override
    public BigDecimal gastoDesde(Instant desde) {
        BigDecimal reportes = jdbc.sql("select coalesce(sum(costo_usd), 0) from crm.agente_propuesta where creada_en >= :d")
                .param("d", ts(desde)).query(BigDecimal.class).single();
        BigDecimal lecturas = jdbc.sql("select coalesce(sum(costo_usd), 0) from crm.seguimiento_lectura where creada_en >= :d")
                .param("d", ts(desde)).query(BigDecimal.class).single();
        return reportes.add(lecturas);
    }

    @Override
    public int registrarResultados(Instant ahora) {
        record Fila(UUID id, UUID marca, int base, int ajuste, String etiquetas, long asistio, long pagadas,
                    long pendientes, String actual) {
        }
        List<Fila> filas = jdbc.sql("""
                select p.interesado_id, p.marca_id, p.puntaje_base, p.ajuste_ia, p.etiquetas,
                  (select count(*) from crm.asistente a where a.telefono_normalizado = i.telefono_normalizado
                     and a.evento_id = i.evento_id and a.estado = 'ASISTIO') as asistio,
                  (select count(*) from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                     where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                       and o.estado = 'PAGADA') as pagadas,
                  (select count(*) from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id
                     where a.telefono_normalizado = i.telefono_normalizado and o.evento_id = i.evento_id
                       and o.estado in ('PENDIENTE', 'VENCIDA')) as pendientes,
                  r.resultado as actual
                from crm.seguimiento_puntaje p
                join crm.interesado_landing i on i.id = p.interesado_id
                left join crm.seguimiento_resultado r on r.interesado_id = p.interesado_id
                where i.estado = 'INSCRITO'
                """).query((rs, n) -> new Fila(rs.getObject("interesado_id", UUID.class), rs.getObject("marca_id", UUID.class),
                rs.getInt("puntaje_base"), rs.getInt("ajuste_ia"), rs.getString("etiquetas"), rs.getLong("asistio"),
                rs.getLong("pagadas"), rs.getLong("pendientes"), rs.getString("actual"))).list();
        int cambios = 0;
        for (Fila f : filas) {
            if (f.pendientes() > 0 && f.pagadas() == 0) {
                continue; // se inscribió pero su pago sigue pendiente: todavía no convirtió
            }
            String nuevo = f.asistio() > 0 ? "ASISTIO" : f.pagadas() > 0 ? "PAGO" : "INSCRITO";
            if (f.actual() == null) {
                jdbc.sql("""
                        insert into crm.seguimiento_resultado (interesado_id, marca_id, puntaje_base, ajuste_ia, etiquetas,
                          resultado, registrado_en) values (:id, :marca, :base, :ajuste, :etiquetas, :resultado, :ahora)
                        """).param("id", f.id()).param("marca", f.marca()).param("base", f.base()).param("ajuste", f.ajuste())
                        .param("etiquetas", f.etiquetas()).param("resultado", nuevo).param("ahora", ts(ahora)).update();
                cambios++;
            } else if (rango(nuevo) > rango(f.actual())) {
                jdbc.sql("update crm.seguimiento_resultado set resultado = :r, registrado_en = :ahora where interesado_id = :id")
                        .param("r", nuevo).param("ahora", ts(ahora)).param("id", f.id()).update();
                cambios++;
            }
        }
        return cambios;
    }

    private static int rango(String resultado) {
        return switch (resultado) {
            case "ASISTIO" -> 3;
            case "PAGO" -> 2;
            default -> 1;
        };
    }

    @Override
    public List<Rango> acierto(UUID marcaId) {
        int[][] limites = {{0, 24}, {25, 49}, {50, 74}, {75, 100}};
        long[][] cuentas = new long[4][4];
        jdbc.sql("""
                select p.puntaje_base + p.ajuste_ia as total, r.resultado from crm.seguimiento_puntaje p
                left join crm.seguimiento_resultado r on r.interesado_id = p.interesado_id
                where p.marca_id = :m
                """).param("m", marcaId).query((rs, n) -> {
                    int total = Math.max(0, Math.min(100, rs.getInt("total")));
                    int k = total < 25 ? 0 : total < 50 ? 1 : total < 75 ? 2 : 3;
                    String r = rs.getString("resultado");
                    cuentas[k][0]++;
                    if (r != null) {
                        cuentas[k][1]++;
                        if ("PAGO".equals(r)) {
                            cuentas[k][2]++;
                        }
                        if ("ASISTIO".equals(r)) {
                            cuentas[k][3]++;
                        }
                    }
                    return 0;
                }).list();
        List<Rango> rangos = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            rangos.add(new Rango(limites[k][0], limites[k][1], cuentas[k][0], cuentas[k][1], cuentas[k][2], cuentas[k][3]));
        }
        return rangos;
    }

    // ------------------------------------------------------------------ fechas

    private static Instant instante(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.toInstant();
    }

    private static OffsetDateTime ts(Instant instante) {
        // La base guarda microsegundos y redondea hacia arriba: truncar evita que «ahora» quede antes de lo que acaba de escribir.
        return instante == null ? null : instante.truncatedTo(java.time.temporal.ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }
}
