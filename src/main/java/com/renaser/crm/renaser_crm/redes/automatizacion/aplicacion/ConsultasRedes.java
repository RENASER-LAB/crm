package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.FilaEmbudo;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.PorteroApi;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lo que la consola lee: el registro de interacciones con su motivo, el embudo por publicación, el panel de
 * salud por cuenta y el tablero mínimo de «Registro» (specs/014).
 *
 * <p>El embudo une dos fuentes: los agregados diarios del portero (comentario, DM, pasó a WhatsApp) y, para
 * inscripción y asistencia, los contactos de red <b>vinculados</b> por el código de WhatsApp, cruzados por su
 * teléfono con los inscritos del CRM.
 */
@Service
public class ConsultasRedes {

    static final List<String> ETAPAS = List.of("COMENTARIO", "DM", "WHATSAPP", "INSCRIPCION", "ASISTENCIA");
    static final ZoneId LIMA = ZoneId.of("America/Lima");

    public record Interaccion(UUID id, UUID cuentaId, UUID reglaId, String publicacionExterna, String publicacionTitulo,
                              String tipo, String resultado, String motivo, String texto, String usuario,
                              String piernaPublica, String piernaPrivada, Instant ocurrioEn) {
    }

    public record Etapa(String etapa, long personas, Double porcentajeDelAnterior) {
    }

    public record Publicacion(String publicacionExterna, String titulo, List<Etapa> etapas) {
    }

    public record Embudo(List<Publicacion> publicaciones) {
    }

    public record Cupo(Integer privada_h, Integer dm_h, Integer publica_h) {
    }

    /** Cómo salió la última importación de conversaciones (nulo si nunca se hizo). El aviso va en lenguaje simple. */
    public record Historial(String estado, Instant en, int conversaciones, int mensajes, String aviso) {
    }

    public record Salud(UUID cuentaId, String estado, Boolean tokenValido, Instant tokenVenceEn, boolean webhookSuscrito,
                        Instant ultimoEventoEn, int cola, Map<String, Object> cupo, Map<String, Object> cupoUsado,
                        String ultimoError, Instant ultimoErrorEn, Instant latidoPorteroEn, String fuente,
                        Instant reanudaEn, Historial historial) {
    }

    private final RepositorioRedes repositorio;
    private final ConexionCuentas cuentas;
    private final PorteroApi portero;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock reloj;

    public ConsultasRedes(RepositorioRedes repositorio, ConexionCuentas cuentas, PorteroApi portero, JdbcClient jdbc,
                          ObjectMapper json, Clock reloj) {
        this.repositorio = repositorio;
        this.cuentas = cuentas;
        this.portero = portero;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ registro

    public List<Interaccion> interacciones(UUID cuenta, String publicacion, String q, String resultado, int limite) {
        return repositorio.resumenes(cuenta, publicacion, q, resultado, limite).stream()
                .map(f -> new Interaccion(f.id(), f.cuentaId(), f.reglaId(), f.publicacion(),
                        f.publicacion() == null ? null : repositorio.tituloDePublicacion(f.publicacion()).orElse(null),
                        f.tipo(), f.resultado(), motivoLlano(f.resultado(), f.motivo()), f.texto(), f.usuario(),
                        f.piernaPublica(), f.piernaPrivada(), f.cuando()))
                .toList();
    }

    private static String motivoLlano(String resultado, String motivo) {
        if (motivo != null && !motivo.isBlank()) return motivo;
        return switch (resultado == null ? "" : resultado) {
            case "COINCIDIO" -> "Coincidió con una regla.";
            case "NO_COINCIDIO" -> "No coincidió con ninguna regla.";
            case "IGNORADO" -> "Se ignoró.";
            case "DERIVADO" -> "Se pasó a una persona del equipo.";
            default -> null;
        };
    }

    // ------------------------------------------------------------------ embudo

    public Embudo embudo(String publicacion, UUID cuenta, LocalDate desde, LocalDate hasta) {
        LocalDate fin = hasta != null ? hasta : LocalDate.now(reloj.withZone(LIMA));
        LocalDate ini = desde != null ? desde : fin.minusDays(30);
        Map<String, Map<String, Long>> porPublicacion = new LinkedHashMap<>();
        for (FilaEmbudo f : repositorio.embudo(publicacion, cuenta, ini, fin)) {
            porPublicacion.computeIfAbsent(f.publicacion(), k -> new LinkedHashMap<>()).merge(f.etapa(), f.personas(), Long::sum);
        }
        List<Publicacion> salida = new ArrayList<>();
        for (var e : porPublicacion.entrySet()) {
            Map<String, Long> etapas = e.getValue();
            etapas.put("INSCRIPCION", vinculadosQue(e.getKey(), cuenta, false));
            etapas.put("ASISTENCIA", vinculadosQue(e.getKey(), cuenta, true));
            List<Etapa> lista = new ArrayList<>();
            Long anterior = null;
            for (String etapa : ETAPAS) {
                long n = etapas.getOrDefault(etapa, 0L);
                Double pct = anterior == null || anterior == 0 ? null
                        : BigDecimal.valueOf(n * 100.0 / anterior).setScale(1, RoundingMode.HALF_UP).doubleValue();
                lista.add(new Etapa(etapa, n, pct));
                anterior = n;
            }
            salida.add(new Publicacion(e.getKey(), titulo(e.getKey()), lista));
        }
        return new Embudo(salida);
    }

    private String titulo(String publicacion) {
        return jdbc.sql("select publicacion_titulo from crm.red_regla where publicacion_externa = ? and publicacion_titulo is not null")
                .param(publicacion).query(String.class).list().stream().findFirst().orElse(null);
    }

    /** Contactos de red vinculados de esa publicación que ya están inscritos (o que asistieron). */
    private long vinculadosQue(String publicacion, UUID cuenta, boolean asistieron) {
        String sql = "select count(distinct c.id) from crm.contacto_red c join crm.asistente a on a.telefono_normalizado = c.telefono_normalizado"
                + " where c.publicacion_externa = ? and c.revocado_en is null"
                + (cuenta != null ? " and c.cuenta_id = ?" : "") + (asistieron ? " and a.estado = 'ASISTIO'" : "");
        var consulta = jdbc.sql(sql).param(publicacion);
        if (cuenta != null) consulta = consulta.param(cuenta);
        return consulta.query(Long.class).single();
    }

    // ------------------------------------------------------------------ salud

    /** Salud de una cuenta: lo que dice el portero y, si no responde, lo último que guardó el CRM. */
    public Salud salud(UUID id) {
        Cuenta c = repositorio.cuenta(id).filter(x -> !x.tombstone())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta ya no existe."));
        Map<String, Object> cupo = cuentas.limites(c.limites());
        Boolean tokenValido = "REQUIERE_RECONEXION".equals(c.estado()) ? Boolean.FALSE
                : c.saludVerificadaEn() == null ? null : Boolean.TRUE;
        try {
            JsonNode p = portero.salud(c.sourceId());
            Map<String, Object> usado = p.path("cupo_usado").isObject()
                    ? json.convertValue(p.path("cupo_usado"), new tools.jackson.core.type.TypeReference<Map<String, Object>>() { })
                    : Map.of();
            return new Salud(c.id(), c.estado(), tokenValido, c.venceEn(), p.path("webhook_suscrito").asBoolean(c.webhookSuscrito()),
                    instante(p.path("ultimo_evento_en")), p.path("cola").asInt(0), cupo, usado,
                    p.path("ultimo_error").isString() ? p.path("ultimo_error").asString() : c.ultimoError(),
                    instante(p.path("ultimo_error_en")), instante(p.path("latido_en")), "PORTERO",
                    instante(p.path("reanuda_en")), historial(p.path("historial")));
        } catch (PorteroApi.NoDisponible e) {
            return new Salud(c.id(), c.estado(), tokenValido, c.venceEn(), c.webhookSuscrito(), null, 0, cupo, Map.of(),
                    c.ultimoError(), null, null, "CRM", null, null);
        }
    }

    private static Historial historial(JsonNode h) {
        if (!h.isObject()) return null;
        return new Historial(h.path("estado").asString(null), instante(h.path("en")), h.path("conversaciones").asInt(0),
                h.path("mensajes").asInt(0), h.path("aviso").isString() ? h.path("aviso").asString() : null);
    }

    private static Instant instante(JsonNode n) {
        try {
            return n.isString() ? Instant.parse(n.asString()) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ simulador

    /** El simulador del portero con canal falso: nada se envía. */
    public JsonNode simular(JsonNode cuerpo) {
        try {
            return portero.simular(cuerpo);
        } catch (PorteroApi.NoDisponible e) {
            throw new ErroresRedes.NoDisponible("El simulador no está disponible ahora. Reintenta en un momento.");
        }
    }

    // ------------------------------------------------------------------ medición (tablero mínimo de «Registro»)

    public record PorRed(String red, long contactos, long pasaronAWhatsapp, long inscritos) {
    }

    public record Medicion(String mes, long contactosDeRed, long pasaronAWhatsapp, long inscritosAtribuidos, List<PorRed> porOrigen) {
    }

    /** Del mes (Lima) de {@code mes} ({@code yyyy-MM}) o del actual. */
    public Medicion medicion(String mes) {
        java.time.YearMonth ym = mes == null || mes.isBlank() ? java.time.YearMonth.now(reloj.withZone(LIMA))
                : java.time.YearMonth.parse(mes);
        Instant desde = ym.atDay(1).atStartOfDay(LIMA).toInstant();
        Instant hasta = ym.plusMonths(1).atDay(1).atStartOfDay(LIMA).toInstant();
        List<PorRed> filas = new ArrayList<>();
        long contactos = 0, vinculados = 0, inscritos = 0;
        for (String red : List.of("INSTAGRAM", "FACEBOOK", "TIKTOK")) {
            long c = jdbc.sql("select count(*) from crm.contacto_red where red = ? and primera_vez >= ? and primera_vez < ?")
                    .params(red, java.sql.Timestamp.from(desde), java.sql.Timestamp.from(hasta)).query(Long.class).single();
            long v = jdbc.sql("""
                    select count(*) from crm.contacto_red where red = ? and primera_vez >= ? and primera_vez < ?
                    and telefono_normalizado is not null and revocado_en is null""")
                    .params(red, java.sql.Timestamp.from(desde), java.sql.Timestamp.from(hasta)).query(Long.class).single();
            long i = jdbc.sql("""
                    select count(distinct c.id) from crm.contacto_red c join crm.asistente a
                    on a.telefono_normalizado = c.telefono_normalizado where c.red = ? and c.primera_vez >= ? and c.primera_vez < ?
                    and c.revocado_en is null""")
                    .params(red, java.sql.Timestamp.from(desde), java.sql.Timestamp.from(hasta)).query(Long.class).single();
            if (c > 0) filas.add(new PorRed(red, c, v, i));
            contactos += c;
            vinculados += v;
            inscritos += i;
        }
        return new Medicion(ym.toString(), contactos, vinculados, inscritos, filas);
    }
}
