package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.FuenteDeCifras;
import com.renaser.crm.renaser_crm.agentes.aplicacion.FuenteDeCifrasDeMarca;
import com.renaser.crm.renaser_crm.agentes.dominio.Acceso;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.Fila;
import com.renaser.crm.renaser_crm.shared.ports.KpisDeEvento;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Las cifras del reporte de una marca (spec 032, FR-002). <b>Las calcula el CRM</b>:
 *
 * <ul>
 *   <li>El embudo suma, evento por evento, el puerto {@link KpisDeEvento} (el mismo de la pantalla de KPIs):
 *       {@code interesados}, {@code inscritos}, {@code confirmados}, {@code asistieron}; {@code conversionPct} sale de esas
 *       sumas.</li>
 *   <li>Por SQL: {@code interesadosLanding}, {@code visitasLanding} (visitas distintas a las landings de la marca) y
 *       {@code registros}: las personas que se registraron en un evento de la marca, cada una una vez (su primera
 *       atribución, spec 029). {@code registrosDeOtrasMarcas} son las que trajo una cuenta de Meta de <b>otra</b> marca.</li>
 *   <li>Si algún evento es de pago o mixto: {@code ingresosPen}, {@code pagosPagados} y {@code pagosPendientes}. Una
 *       marca solo con eventos gratuitos <b>no trae</b> ninguna cifra de dinero.</li>
 *   <li>El desglose trae los registros por cuenta que anunció (sin datos personales ni dígitos en la etiqueta) y los
 *       inscritos por día de la semana.</li>
 * </ul>
 */
@Component
class CifrasDeMarca implements FuenteDeCifrasDeMarca {

    private static final int MAX_CUENTAS = 8;
    private static final String[] DIAS = {"Lunes", "Martes", "Miércoles", "Jueves", "Viernes", "Sábado", "Domingo"};

    private final JdbcClient jdbc;
    private final KpisDeEvento kpis;
    private final ZoneId zona;

    CifrasDeMarca(JdbcClient jdbc, KpisDeEvento kpis, ZoneId zona) {
        this.jdbc = jdbc;
        this.kpis = kpis;
        this.zona = zona;
    }

    private static OffsetDateTime ts(Instant i) {
        return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    @Override
    public Optional<DatosDeMarca> marca(UUID marcaId) {
        return jdbc.sql("select id, nombre, slug from crm.marca where id = :id").param("id", marcaId)
                .query((rs, n) -> new DatosDeMarca(rs.getObject("id", UUID.class), rs.getString("nombre"),
                        rs.getString("slug")))
                .optional();
    }

    @Override
    public List<UUID> marcasConEventos() {
        return jdbc.sql("select m.id from crm.marca m where m.archivada_en is null"
                + " and exists (select 1 from crm.evento e where e.marca_id = m.id and not exists (select 1 from crm.campana c"
                + " where c.evento_id = e.id and c.playbook is not null)) order by m.nombre")
                .query(UUID.class).list();
    }

    @Override
    public Optional<FuenteDeCifras.Cifras> deMarca(UUID marcaId, LocalDate desde, LocalDate hasta) {
        Optional<DatosDeMarca> marca = marca(marcaId);
        if (marca.isEmpty()) {
            return Optional.empty();
        }
        Instant ini = desde.atStartOfDay(zona).toInstant();
        Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();
        Acceso acceso = acceso(marcaId);

        long interesados = 0;
        long inscritos = 0;
        long confirmados = 0;
        long asistieron = 0;
        Map<DayOfWeek, Long> porDia = new EnumMap<>(DayOfWeek.class);
        for (UUID eventoId : jdbc.sql("select id from crm.evento e where marca_id = :m and not exists (select 1 from crm.campana c"
                + " where c.evento_id = e.id and c.playbook is not null)").param("m", marcaId)
                .query(UUID.class).list()) {
            KpisDeEvento.Kpis k;
            try {
                k = kpis.calcular(eventoId, desde, hasta);
            } catch (RecursoNoEncontradoException e) {
                continue;
            }
            interesados += k.interesados();
            inscritos += k.inscritos();
            confirmados += k.confirmados();
            asistieron += k.asistieron();
            k.serie().forEach(d -> porDia.merge(d.fecha().getDayOfWeek(), d.inscritos(), Long::sum));
        }

        Map<String, BigDecimal> c = new LinkedHashMap<>();
        c.put("interesados", BigDecimal.valueOf(interesados));
        c.put("inscritos", BigDecimal.valueOf(inscritos));
        c.put("confirmados", BigDecimal.valueOf(confirmados));
        c.put("asistieron", BigDecimal.valueOf(asistieron));
        if (interesados > 0) {
            c.put("conversionPct", BigDecimal.valueOf(inscritos).multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(interesados), 1, RoundingMode.HALF_UP));
        }
        c.put("interesadosLanding", BigDecimal.valueOf(contar("select count(*) from crm.interesado_landing i"
                + " join crm.evento e on e.id = i.evento_id where e.marca_id = :m and i.creado_en >= :ini"
                + " and i.creado_en < :fin", marcaId, ini, fin)));
        c.put("visitasLanding", BigDecimal.valueOf(contar("select count(distinct t.visita) from crm.campana_etapa t"
                + " join crm.campana_variante v on v.id = t.variante_id join crm.campana ca on ca.id = v.campana_id"
                + " join crm.evento e on e.id = ca.evento_id where e.marca_id = :m and t.creado_en >= :ini"
                + " and t.creado_en < :fin", marcaId, ini, fin)));

        List<FilaDeCuenta> cuentas = registrosPorCuenta(marcaId, ini, fin);
        long registros = cuentas.stream().mapToLong(FilaDeCuenta::registros).sum();
        long deOtras = cuentas.stream().filter(f -> f.cuentaMarcaId() != null && !f.cuentaMarcaId().equals(marcaId))
                .mapToLong(FilaDeCuenta::registros).sum();
        c.put("registros", BigDecimal.valueOf(registros));
        c.put("registrosDeOtrasMarcas", BigDecimal.valueOf(deOtras));

        if (acceso.hablaDeIngresos()) {
            c.put("ingresosPen", jdbc.sql("select coalesce(sum(o.monto), 0) from crm.orden_pago o join crm.evento e"
                    + " on e.id = o.evento_id where e.marca_id = :m and o.estado = 'PAGADA' and o.moneda = 'PEN'"
                    + " and o.pagada_en >= :ini and o.pagada_en < :fin")
                    .param("m", marcaId).param("ini", ts(ini)).param("fin", ts(fin)).query(BigDecimal.class).single());
            c.put("pagosPagados", BigDecimal.valueOf(contar("select count(*) from crm.orden_pago o join crm.evento e"
                    + " on e.id = o.evento_id where e.marca_id = :m and o.estado = 'PAGADA' and o.pagada_en >= :ini"
                    + " and o.pagada_en < :fin", marcaId, ini, fin)));
            c.put("pagosPendientes", BigDecimal.valueOf(contar("select count(*) from crm.orden_pago o join crm.evento e"
                    + " on e.id = o.evento_id where e.marca_id = :m and o.estado = 'PENDIENTE' and o.creada_en < :fin",
                    marcaId, ini, fin)));
        }

        List<Fila> desglose = new ArrayList<>(filasDeCuentas(cuentas));
        for (DayOfWeek d : DayOfWeek.values()) {
            Long n = porDia.get(d);
            if (n != null && n > 0) {
                desglose.add(new Fila(DIAS[d.getValue() - 1], Map.of("inscritos", BigDecimal.valueOf(n))));
            }
        }
        return Optional.of(new FuenteDeCifras.Cifras(marca.get().nombre(), acceso, c, desglose));
    }

    /** Solo eventos de pago, {@code PAGO}; de pago y gratuitos, {@code MIXTO}; si no, {@code GRATIS}. */
    private Acceso acceso(UUID marcaId) {
        List<String> accesos = jdbc.sql("select distinct c.acceso from crm.campana c join crm.evento e on e.id = c.evento_id"
                + " where e.marca_id = :m and c.playbook is null").param("m", marcaId).query(String.class).list();
        boolean pago = accesos.contains("PAGO");
        boolean gratis = accesos.contains("GRATIS");
        if (pago && gratis) {
            return Acceso.MIXTO;
        }
        return pago ? Acceso.PAGO : Acceso.GRATIS;
    }

    private record FilaDeCuenta(UUID cuentaId, String red, UUID cuentaMarcaId, String cuentaMarca, long registros) {
    }

    /** Cada persona una vez (su primera atribución), por la cuenta que la trajo; {@code cuentaId} nulo = sin cuenta. */
    private List<FilaDeCuenta> registrosPorCuenta(UUID marcaId, Instant ini, Instant fin) {
        return jdbc.sql("""
                select rc.id as cuenta_id, rc.red, rc.marca_id as cuenta_marca_id, m.nombre as cuenta_marca,
                       count(distinct a.asistente_id) as registros
                from crm.campana_atribucion a
                join crm.campana c on c.id = a.campana_id
                join crm.evento e on e.id = c.evento_id
                left join crm.campana_variante v on v.id = a.variante_id
                left join crm.red_cuenta rc on rc.id = v.red_cuenta_id
                left join crm.marca m on m.id = rc.marca_id
                where e.marca_id = :m and a.primera = true and a.creado_en >= :ini and a.creado_en < :fin
                group by rc.id, rc.red, rc.marca_id, m.nombre
                order by registros desc, rc.id""")
                .param("m", marcaId).param("ini", ts(ini)).param("fin", ts(fin))
                .query((rs, n) -> new FilaDeCuenta(rs.getObject("cuenta_id", UUID.class), rs.getString("red"),
                        rs.getObject("cuenta_marca_id", UUID.class), rs.getString("cuenta_marca"), rs.getLong("registros")))
                .list();
    }

    /**
     * Una fila por cuenta, con una etiqueta sin dígitos ni nombres de usuario («Instagram de Escuela Renaser»; si hay dos
     * iguales se distinguen con una letra) para que el texto del reporte nunca tenga que repetir un número que no es cifra.
     */
    private static List<Fila> filasDeCuentas(List<FilaDeCuenta> cuentas) {
        List<Fila> filas = new ArrayList<>();
        Map<String, Integer> repetidas = new LinkedHashMap<>();
        long sinCuenta = 0;
        for (FilaDeCuenta f : cuentas) {
            if (f.cuentaId() == null) {
                sinCuenta += f.registros();
                continue;
            }
            if (filas.size() >= MAX_CUENTAS) {
                continue;
            }
            String base = nombreDeRed(f.red()) + " de " + (f.cuentaMarca() == null ? "una cuenta sin marca" : f.cuentaMarca());
            int veces = repetidas.merge(base, 1, Integer::sum);
            String etiqueta = veces == 1 ? base : base + " (" + (char) ('A' + veces - 1) + ")";
            filas.add(new Fila(etiqueta, Map.of("registros", BigDecimal.valueOf(f.registros()))));
        }
        if (sinCuenta > 0) {
            filas.add(new Fila("Sin cuenta registrada", Map.of("registros", BigDecimal.valueOf(sinCuenta))));
        }
        return filas;
    }

    private static String nombreDeRed(String red) {
        if (red == null || red.isBlank()) {
            return "Cuenta";
        }
        String r = red.toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(r.charAt(0)) + r.substring(1);
    }

    private long contar(String sql, UUID marcaId, Instant ini, Instant fin) {
        var consulta = jdbc.sql(sql).param("m", marcaId);
        if (sql.contains(":ini")) {
            consulta = consulta.param("ini", ts(ini));
        }
        return consulta.param("fin", ts(fin)).query(Long.class).single();
    }
}
