package com.renaser.crm.renaser_crm.agentes.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.agentes.aplicacion.PropuestaDeMejoraVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.PropuestaDeMejoraVista.ResultadoVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.RepositorioDePropuestas;
import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.TipoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.Veredicto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.ResultadoPrevio;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de las propuestas de mejora y su medición (V61). Sin reglas de negocio: eso vive en {@code dominio} y {@code aplicacion}. */
@Repository
class PropuestasJdbc implements RepositorioDePropuestas {

    private static final String SELECT = """
            select m.id, m.tarea_id, m.propuesta_id, m.marca_id, ma.nombre as marca, t.desde, t.hasta, m.tipo, m.cambio,
                   m.dato_cifra, m.dato_valor, m.cifra_objetivo, m.resultado_esperado, m.poca_evidencia, m.validacion,
                   m.regla, m.detalle, m.estado, m.responsable, m.fecha_limite, m.decidida_por, m.decidida_en, m.hecha_en,
                   m.linea_base_valor, m.linea_base_desde, m.linea_base_hasta, m.creada_en
            from crm.agente_mejora m
            join crm.marca ma on ma.id = m.marca_id
            join crm.agente_tarea t on t.id = m.tarea_id""";

    private final JdbcClient jdbc;

    PropuestasJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime ts(Instant i) {
        return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    @Override
    public void guardar(Nueva n) {
        jdbc.sql("""
                insert into crm.agente_mejora (id, tarea_id, propuesta_id, marca_id, tipo, cambio, dato_cifra, dato_valor,
                  cifra_objetivo, resultado_esperado, poca_evidencia, validacion, regla, detalle, estado, creada_en,
                  actualizada_en)
                values (:id, :tarea, :propuesta, :marca, :tipo, :cambio, :cifra, :valor, :objetivo, :esperado, :poca,
                  :validacion, :regla, :detalle, 'PENDIENTE', :ahora, :ahora)
                """).param("id", n.id()).param("tarea", n.tareaId()).param("propuesta", n.propuestaId())
                .param("marca", n.marcaId()).param("tipo", n.tipo()).param("cambio", n.cambio())
                .param("cifra", n.datoCifra()).param("valor", n.datoValor()).param("objetivo", n.cifraObjetivo())
                .param("esperado", n.resultadoEsperado()).param("poca", n.pocaEvidencia())
                .param("validacion", n.validacion().name()).param("regla", n.regla()).param("detalle", n.detalle())
                .param("ahora", ts(n.ahora())).update();
    }

    @Override
    public int descartarPendientesDeLaTarea(UUID tareaId, String quien, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set estado = 'DESCARTADA', decidida_por = :quien, decidida_en = :ahora,"
                + " actualizada_en = :ahora where tarea_id = :t and estado = 'PENDIENTE'")
                .param("quien", quien).param("ahora", ts(ahora)).param("t", tareaId).update();
    }

    // ------------------------------------------------------------------ lectura


    private PropuestaDeMejoraVista mapear(ResultSet rs, int n) throws SQLException {
        return new PropuestaDeMejoraVista(rs.getObject("id", UUID.class), rs.getObject("tarea_id", UUID.class),
                rs.getObject("propuesta_id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getString("marca"),
                rs.getObject("desde", LocalDate.class), rs.getObject("hasta", LocalDate.class), rs.getString("tipo"),
                rs.getString("cambio"), rs.getString("dato_cifra"), rs.getBigDecimal("dato_valor"),
                rs.getString("cifra_objetivo"), rs.getString("resultado_esperado"), rs.getBoolean("poca_evidencia"),
                ResultadoValidacion.valueOf(rs.getString("validacion")), rs.getString("regla"), rs.getString("detalle"),
                EstadoDePropuesta.valueOf(rs.getString("estado")), rs.getString("responsable"),
                rs.getObject("fecha_limite", LocalDate.class), rs.getString("decidida_por"), instante(rs, "decidida_en"),
                instante(rs, "hecha_en"), rs.getBigDecimal("linea_base_valor"),
                rs.getObject("linea_base_desde", LocalDate.class), rs.getObject("linea_base_hasta", LocalDate.class),
                List.of(), instante(rs, "creada_en"));
    }

    /** Le suma a cada propuesta sus resultados, con una sola consulta. */
    private List<PropuestaDeMejoraVista> conResultados(List<PropuestaDeMejoraVista> vistas) {
        if (vistas.isEmpty()) {
            return vistas;
        }
        Map<UUID, List<ResultadoVista>> porPropuesta = new java.util.HashMap<>();
        jdbc.sql("select mejora_id, plazo_dias, medido_el, veredicto, mejora_pct, valor_antes, valor_despues"
                + " from crm.agente_resultado where mejora_id in (:ids) order by plazo_dias")
                .param("ids", vistas.stream().map(PropuestaDeMejoraVista::id).toList())
                .query((rs, n) -> {
                    porPropuesta.computeIfAbsent(rs.getObject("mejora_id", UUID.class), k -> new ArrayList<>())
                            .add(new ResultadoVista(rs.getInt("plazo_dias"), rs.getObject("medido_el", LocalDate.class),
                                    Veredicto.valueOf(rs.getString("veredicto")), rs.getBigDecimal("mejora_pct"),
                                    rs.getBigDecimal("valor_antes"), rs.getBigDecimal("valor_despues")));
                    return 0;
                }).list();
        List<PropuestaDeMejoraVista> salida = new ArrayList<>();
        for (PropuestaDeMejoraVista v : vistas) {
            salida.add(new PropuestaDeMejoraVista(v.id(), v.tareaId(), v.propuestaId(), v.marcaId(), v.marca(),
                    v.semanaDesde(), v.semanaHasta(), v.tipo(), v.cambio(), v.datoCifra(), v.datoValor(),
                    v.cifraObjetivo(), v.resultadoEsperado(), v.pocaEvidencia(), v.validacion(), v.regla(), v.detalle(),
                    v.estado(), v.responsable(), v.fechaLimite(), v.decididaPor(), v.decididaEn(), v.hechaEn(),
                    v.lineaBaseValor(), v.lineaBaseDesde(), v.lineaBaseHasta(),
                    List.copyOf(porPropuesta.getOrDefault(v.id(), List.of())), v.creadaEn()));
        }
        return salida;
    }

    @Override
    public Optional<PropuestaDeMejoraVista> propuesta(UUID id) {
        var lista = jdbc.sql(SELECT + " where m.id = :id").param("id", id).query(this::mapear).list();
        return conResultados(lista).stream().findFirst();
    }

    @Override
    public List<PropuestaDeMejoraVista> deLaMarca(UUID marcaId, EstadoDePropuesta estado) {
        String sql = SELECT + " where m.marca_id = :marca" + (estado == null ? "" : " and m.estado = :estado")
                + " order by m.creada_en desc, m.id limit 200";
        var consulta = jdbc.sql(sql).param("marca", marcaId);
        if (estado != null) {
            consulta = consulta.param("estado", estado.name());
        }
        return conResultados(consulta.query(this::mapear).list());
    }

    @Override
    public List<PropuestaDeMejoraVista> hechas() {
        return conResultados(jdbc.sql(SELECT + " where m.estado = 'HECHA' order by m.hecha_en limit 500")
                .query(this::mapear).list());
    }

    @Override
    public Optional<String> contextoDe(UUID id) {
        return jdbc.sql("select c.contenido from crm.agente_mejora m join crm.agente_propuesta p on p.id = m.propuesta_id"
                + " join crm.agente_contexto c on c.id = p.contexto_id where m.id = :id")
                .param("id", id).query(String.class).optional();
    }

    // ------------------------------------------------------------------ cambios

    @Override
    public boolean editar(UUID id, String cambio, String resultadoEsperado, ResultadoValidacion validacion, String regla,
                          String detalle, boolean pocaEvidencia, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set cambio = :cambio, resultado_esperado = :esperado,"
                + " validacion = :validacion, regla = :regla, detalle = :detalle, poca_evidencia = :poca,"
                + " actualizada_en = :ahora where id = :id and estado = 'PENDIENTE'")
                .param("cambio", cambio).param("esperado", resultadoEsperado).param("validacion", validacion.name())
                .param("regla", regla).param("detalle", detalle).param("poca", pocaEvidencia).param("ahora", ts(ahora))
                .param("id", id).update() == 1;
    }

    @Override
    public boolean aprobar(UUID id, String quien, String responsable, LocalDate fechaLimite, BigDecimal lineaBase,
                           LocalDate baseDesde, LocalDate baseHasta, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set estado = 'APROBADA', responsable = :responsable,"
                + " fecha_limite = :fecha, decidida_por = :quien, decidida_en = :ahora, linea_base_valor = :base,"
                + " linea_base_desde = :desde, linea_base_hasta = :hasta, actualizada_en = :ahora"
                + " where id = :id and estado = 'PENDIENTE'")
                .param("responsable", responsable).param("fecha", fechaLimite).param("quien", quien)
                .param("ahora", ts(ahora)).param("base", lineaBase).param("desde", baseDesde).param("hasta", baseHasta)
                .param("id", id).update() == 1;
    }

    @Override
    public boolean descartar(UUID id, String quien, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set estado = 'DESCARTADA', decidida_por = :quien, decidida_en = :ahora,"
                + " actualizada_en = :ahora where id = :id and estado = 'PENDIENTE'")
                .param("quien", quien).param("ahora", ts(ahora)).param("id", id).update() == 1;
    }

    @Override
    public boolean cambiarTarea(UUID id, String responsable, LocalDate fechaLimite, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set responsable = :responsable, fecha_limite = :fecha,"
                + " actualizada_en = :ahora where id = :id and estado = 'APROBADA'")
                .param("responsable", responsable).param("fecha", fechaLimite).param("ahora", ts(ahora))
                .param("id", id).update() == 1;
    }

    @Override
    public boolean marcarHecha(UUID id, Instant ahora) {
        return jdbc.sql("update crm.agente_mejora set estado = 'HECHA', hecha_en = :ahora, actualizada_en = :ahora"
                + " where id = :id and estado = 'APROBADA'").param("ahora", ts(ahora)).param("id", id).update() == 1;
    }

    // ------------------------------------------------------------------ medición

    @Override
    public boolean guardarResultado(UUID id, UUID mejoraId, int plazoDias, LocalDate medidoEl, Veredicto veredicto,
                                    BigDecimal valorAntes, BigDecimal valorDespues, BigDecimal mejoraPct, Instant ahora) {
        // «No existe» en vez de capturar la violación de la clave única: en PostgreSQL esa excepción aborta la transacción.
        return jdbc.sql("""
                insert into crm.agente_resultado (id, mejora_id, plazo_dias, medido_el, veredicto, valor_antes,
                  valor_despues, mejora_pct, creado_en)
                select :id, :mejora, :plazo, :medido, :veredicto, :antes, :despues, :mejora_pct, :ahora
                where not exists (select 1 from crm.agente_resultado where mejora_id = :mejora and plazo_dias = :plazo)
                """).param("id", id).param("mejora", mejoraId).param("plazo", plazoDias).param("medido", medidoEl)
                .param("veredicto", veredicto.name()).param("antes", valorAntes).param("despues", valorDespues)
                .param("mejora_pct", mejoraPct).param("ahora", ts(ahora)).update() == 1;
    }

    private record Medida(UUID mejoraId, String tipo, String cambio, String veredicto, int plazo) {
    }

    /** El último resultado (el de mayor plazo) de cada propuesta de la marca, del más reciente al más antiguo. */
    private List<Medida> medidas(UUID marcaId) {
        List<Medida> todas = jdbc.sql("""
                select m.id, m.tipo, m.cambio, r.veredicto, r.plazo_dias
                from crm.agente_resultado r join crm.agente_mejora m on m.id = r.mejora_id
                where m.marca_id = :marca order by r.medido_el desc, r.plazo_dias desc, m.id limit 500""")
                .param("marca", marcaId)
                .query((rs, n) -> new Medida(rs.getObject("id", UUID.class), rs.getString("tipo"), rs.getString("cambio"),
                        rs.getString("veredicto"), rs.getInt("plazo_dias")))
                .list();
        Set<UUID> vistas = new HashSet<>();
        List<Medida> ultimas = new ArrayList<>();
        for (Medida m : todas) {
            if (vistas.add(m.mejoraId())) {
                ultimas.add(m);
            }
        }
        return ultimas;
    }

    @Override
    public List<ResultadoPrevio> resultadosPrevios(UUID marcaId, int limite) {
        return medidas(marcaId).stream().limit(limite)
                .map(m -> new ResultadoPrevio(m.tipo(), m.cambio(), m.veredicto())).toList();
    }

    @Override
    public List<AciertoPorTipo> aciertoPorTipo(UUID marcaId) {
        Map<TipoDePropuesta, int[]> cuentas = new EnumMap<>(TipoDePropuesta.class);
        for (TipoDePropuesta t : TipoDePropuesta.values()) {
            cuentas.put(t, new int[3]);
        }
        for (Medida m : medidas(marcaId)) {
            TipoDePropuesta.de(m.tipo()).ifPresent(t -> {
                int[] c = cuentas.get(t);
                switch (Veredicto.valueOf(m.veredicto())) {
                    case FUNCIONO -> c[0]++;
                    case NO_FUNCIONO -> c[1]++;
                    case SIN_EVIDENCIA -> c[2]++;
                }
            });
        }
        List<AciertoPorTipo> salida = new ArrayList<>();
        cuentas.forEach((t, c) -> {
            int conEvidencia = c[0] + c[1];
            BigDecimal acierto = conEvidencia == 0 ? null : BigDecimal.valueOf(c[0] * 100L)
                    .divide(BigDecimal.valueOf(conEvidencia), 1, RoundingMode.HALF_UP);
            salida.add(new AciertoPorTipo(t, c[0] + c[1] + c[2], c[0], c[1], c[2], acierto));
        });
        return salida;
    }
}
