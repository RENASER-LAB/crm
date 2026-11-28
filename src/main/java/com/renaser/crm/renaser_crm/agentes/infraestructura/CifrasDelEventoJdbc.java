package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.FuenteDeCifras;
import com.renaser.crm.renaser_crm.agentes.dominio.Acceso;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.Fila;
import com.renaser.crm.renaser_crm.shared.ports.KpisDeEvento;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Las cifras del reporte de un evento. <b>Las calcula el CRM</b>:
 *
 * <ul>
 *   <li>El embudo sale del puerto {@link KpisDeEvento} (el mismo {@code KpisService} de la pantalla de KPIs, AC-02):
 *       {@code interesados}, {@code inscritos}, {@code confirmados}, {@code asistieron}, y {@code conversionPct}
 *       (inscritos sobre interesados, un decimal).</li>
 *   <li>Lo demás se lee por SQL, como hace {@code interesados}: {@code interesadosLanding} (dejaron sus datos en la landing
 *       en el período), {@code cuposOcupados} y {@code cuposReservados} (al momento de calcular).</li>
 *   <li>Si el evento es de pago o mixto: {@code ingresosPen} (órdenes {@code PAGADA} en soles dentro del período),
 *       {@code pagosPagados} y {@code pagosPendientes} (órdenes abiertas al momento de calcular). Un evento gratuito
 *       <b>no trae</b> ninguna cifra de dinero (spec 028, regla 8).</li>
 * </ul>
 *
 * <p>El período son fechas de Lima, ambas incluidas, como en los KPIs.
 */
@Component
class CifrasDelEventoJdbc implements FuenteDeCifras {

    private final JdbcClient jdbc;
    private final KpisDeEvento kpis;
    private final ZoneId zona;

    CifrasDelEventoJdbc(JdbcClient jdbc, KpisDeEvento kpis, ZoneId zona) {
        this.jdbc = jdbc;
        this.kpis = kpis;
        this.zona = zona;
    }

    private static OffsetDateTime ts(Instant i) {
        return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    @Override
    public Optional<String> nombreDelEvento(UUID eventoId) {
        return jdbc.sql("select nombre from crm.evento where id = :id").param("id", eventoId)
                .query(String.class).optional();
    }

    @Override
    public Optional<Cifras> deEvento(UUID eventoId, LocalDate desde, LocalDate hasta) {
        Optional<String> nombre = nombreDelEvento(eventoId);
        if (nombre.isEmpty()) {
            return Optional.empty();
        }
        KpisDeEvento.Kpis k;
        try {
            k = kpis.calcular(eventoId, desde, hasta);
        } catch (RecursoNoEncontradoException e) {
            return Optional.empty();
        }
        Instant ini = desde.atStartOfDay(zona).toInstant();
        Instant fin = hasta.plusDays(1).atStartOfDay(zona).toInstant();
        Acceso acceso = acceso(eventoId);

        Map<String, BigDecimal> c = new LinkedHashMap<>();
        c.put("interesados", BigDecimal.valueOf(k.interesados()));
        c.put("inscritos", BigDecimal.valueOf(k.inscritos()));
        c.put("confirmados", BigDecimal.valueOf(k.confirmados()));
        c.put("asistieron", BigDecimal.valueOf(k.asistieron()));
        if (k.interesados() > 0) {
            c.put("conversionPct", BigDecimal.valueOf(k.inscritos()).multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(k.interesados()), 1, RoundingMode.HALF_UP));
        }
        c.put("interesadosLanding", BigDecimal.valueOf(contar(
                "select count(*) from crm.interesado_landing where evento_id = :e and creado_en >= :ini and creado_en < :fin",
                eventoId, ini, fin)));
        c.put("cuposOcupados", BigDecimal.valueOf(cupos(eventoId, "OCUPADO")));
        c.put("cuposReservados", BigDecimal.valueOf(cupos(eventoId, "RESERVADO")));

        if (acceso.hablaDeIngresos()) {
            c.put("ingresosPen", jdbc.sql("select coalesce(sum(monto), 0) from crm.orden_pago where evento_id = :e"
                    + " and estado = 'PAGADA' and moneda = 'PEN' and pagada_en >= :ini and pagada_en < :fin")
                    .param("e", eventoId).param("ini", ts(ini)).param("fin", ts(fin)).query(BigDecimal.class).single());
            c.put("pagosPagados", BigDecimal.valueOf(contar("select count(*) from crm.orden_pago where evento_id = :e"
                    + " and estado = 'PAGADA' and pagada_en >= :ini and pagada_en < :fin", eventoId, ini, fin)));
            c.put("pagosPendientes", BigDecimal.valueOf(contar("select count(*) from crm.orden_pago where evento_id = :e"
                    + " and estado = 'PENDIENTE' and creada_en < :fin", eventoId, ini, fin)));
        }

        List<Fila> desglose = k.serie().stream()
                .map(d -> new Fila(d.fecha().toString(), Map.of("inscritos", BigDecimal.valueOf(d.inscritos()))))
                .toList();
        return Optional.of(new Cifras(nombre.get(), acceso, c, desglose));
    }

    /** Por las campañas del evento: solo de pago, {@code PAGO}; de pago y gratuitas, {@code MIXTO}; si no, {@code GRATIS}. */
    private Acceso acceso(UUID eventoId) {
        List<String> accesos = jdbc.sql("select distinct acceso from crm.campana where evento_id = :e and playbook is null")
                .param("e", eventoId).query(String.class).list();
        boolean pago = accesos.contains("PAGO");
        boolean gratis = accesos.contains("GRATIS");
        if (pago && gratis) {
            return Acceso.MIXTO;
        }
        return pago ? Acceso.PAGO : Acceso.GRATIS;
    }

    private long cupos(UUID eventoId, String estado) {
        return jdbc.sql("select count(*) from crm.cupo u join crm.campana c on c.id = u.campana_id"
                + " where c.evento_id = :e and u.estado = :estado")
                .param("e", eventoId).param("estado", estado).query(Long.class).single();
    }

    private long contar(String sql, UUID eventoId, Instant ini, Instant fin) {
        return jdbc.sql(sql).param("e", eventoId).param("ini", ts(ini)).param("fin", ts(fin))
                .query(Long.class).single();
    }
}
