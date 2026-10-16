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
import tools.jackson.databind.node.ObjectNode;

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
    private final GestionPropositos propositos;

    public ConsultasRedes(RepositorioRedes repositorio, ConexionCuentas cuentas, PorteroApi portero, JdbcClient jdbc,
                          ObjectMapper json, Clock reloj, GestionPropositos propositos) {
        this.propositos = propositos;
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
        JsonNode respuesta;
        try {
            respuesta = portero.simular(cuerpo);
        } catch (PorteroApi.NoDisponible e) {
            throw new ErroresRedes.NoDisponible("El simulador no está disponible ahora. Reintenta en un momento.");
        }
        if (respuesta instanceof ObjectNode o) agregarPorCuenta(o, cuerpo.path("regla"));
        return respuesta;
    }

    /**
     * Lo que el portero no sabe y el CRM sí (specs/016): en cada cuenta a la que aplica la regla, qué campaña ofrecería
     * y de dónde sale (de la regla o de la cuenta), con un aviso en llano si no coincide con lo que la cuenta hace;
     * y qué pasa en esa cuenta con un mensaje directo que ninguna regla atiende.
     */
    private void agregarPorCuenta(ObjectNode respuesta, JsonNode regla) {
        String modo = regla.path("campanaModo").asString("");
        UUID campanaId = regla.path("campanaId").isString() ? UUID.fromString(regla.path("campanaId").asString()) : null;
        if (modo.isBlank()) modo = campanaId != null ? ResolucionDeFlujo.MODO_EXPLICITA : ResolucionDeFlujo.MODO_NINGUNA;
        UUID cuentaRegla = regla.path("cuentaId").isString() ? UUID.fromString(regla.path("cuentaId").asString()) : null;
        String codigoExplicito = null;
        if (ResolucionDeFlujo.MODO_EXPLICITA.equals(modo) && campanaId != null
                && "ACTIVA".equals(repositorio.estadoDeCampana(campanaId).orElse(null))) {
            codigoExplicito = repositorio.codigoDeCampana(campanaId).orElse(null);
        }
        var elegidos = propositos.elegidos();
        var porCuenta = respuesta.putArray("porCuenta");
        var mensajeDirecto = respuesta.putArray("mensajeDirecto");
        for (Cuenta c : repositorio.cuentas(false)) {
            if ("TIKTOK".equals(c.red())) continue;
            if (cuentaRegla != null && !cuentaRegla.equals(c.id())) continue;
            var p = elegidos.getOrDefault(c.id(), GestionPropositos.sinElegir());
            var cuentaProp = p.paraResolver();
            var flujo = ResolucionDeFlujo.flujoDeCuenta(cuentaProp);
            var efectiva = ResolucionDeFlujo.campanaEfectiva(new ResolucionDeFlujo.ReglaCampana(modo, codigoExplicito), cuentaProp);

            ObjectNode fila = porCuenta.addObject();
            fila.put("cuentaId", c.id().toString()).put("usuario", c.usuario()).put("red", c.red().toLowerCase());
            fila.put("propositoTipo", flujo.tipo());
            fila.set("ofrece", ofrece(efectiva == null ? null : efectiva.codigo(), efectiva == null ? null : efectiva.origen()));
            String aviso = avisoDeCampana(c, modo, efectiva, flujo, p);
            if (aviso == null) fila.putNull("aviso"); else fila.put("aviso", aviso);

            ObjectNode directo = mensajeDirecto.addObject();
            directo.put("cuentaId", c.id().toString()).put("usuario", c.usuario()).put("red", c.red().toLowerCase());
            directo.put("propositoTipo", flujo.tipo());
            directo.put("queHace", queHace(flujo, p));
            directo.set("ofrece", ofrece(flujo.campana(), flujo.campana() == null ? null : ResolucionDeFlujo.DE_CUENTA));
        }
    }

    private JsonNode ofrece(String codigo, String origen) {
        if (codigo == null) return json.nullNode();
        ObjectNode n = json.createObjectNode();
        n.put("codigo", codigo).put("origen", origen);
        var nombre = repositorio.campanaPorCodigoOId(codigo).flatMap(repositorio::nombreDeCampana);
        if (nombre.isPresent()) n.put("nombre", nombre.get()); else n.putNull("nombre");
        return n;
    }

    private String nombreDe(String codigo) {
        return repositorio.campanaPorCodigoOId(codigo).flatMap(repositorio::nombreDeCampana).orElse(codigo);
    }

    private String avisoDeCampana(Cuenta c, String modo, ResolucionDeFlujo.Campana efectiva, ResolucionDeFlujo.Flujo flujo,
                                  GestionPropositos.Vista p) {
        String quien = "@" + c.usuario();
        if (ResolucionDeFlujo.MODO_CUENTA.equals(modo) && efectiva == null) {
            return "En " + quien + " no hay campaña: la regla contestará sin ofrecer ningún evento"
                    + (p.valido() ? "." : " (" + p.motivo() + ")");
        }
        if (ResolucionDeFlujo.MODO_EXPLICITA.equals(modo) && efectiva != null) {
            if (ResolucionDeFlujo.EVENTO.equals(flujo.tipo()) && flujo.campana() != null && !flujo.campana().equals(efectiva.codigo())) {
                return quien + " es de «" + nombreDe(flujo.campana()) + "», pero esta regla ofrecerá «" + nombreDe(efectiva.codigo()) + "».";
            }
            if (!ResolucionDeFlujo.EVENTO.equals(flujo.tipo())) {
                return "En " + quien + " esta regla ofrecerá «" + nombreDe(efectiva.codigo()) + "" + "» aunque la cuenta " + frase(flujo.tipo()) + ".";
            }
        }
        return null;
    }

    private static String frase(String tipo) {
        return switch (tipo) {
            case ResolucionDeFlujo.GENERICO -> "responde con su propia guía";
            case ResolucionDeFlujo.SOLO_ENLACE -> "solo manda el enlace a WhatsApp";
            case ResolucionDeFlujo.HUMANO -> "pasa los mensajes a una persona";
            default -> "todavía no tiene un propósito elegido";
        };
    }

    private String queHace(ResolucionDeFlujo.Flujo flujo, GestionPropositos.Vista p) {
        return switch (flujo.tipo()) {
            case ResolucionDeFlujo.EVENTO -> "Habla solo de «" + nombreDe(flujo.campana()) + "».";
            case ResolucionDeFlujo.GENERICO -> "Contesta solo con la guía y las preguntas frecuentes de la cuenta; si no sabe, pasa a una persona.";
            case ResolucionDeFlujo.SOLO_ENLACE -> "Manda un mensaje fijo con el botón a WhatsApp, una vez cada 24 horas.";
            case ResolucionDeFlujo.HUMANO -> "Pasa la conversación a una persona del equipo.";
            default -> p.valido() ? "No contesta: la cuenta todavía no tiene un propósito elegido. El mensaje queda en el Registro."
                    : "No contesta: " + p.motivo() + " El mensaje queda en el Registro.";
        };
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
