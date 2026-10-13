package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoInfoRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.LugarDeDia;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Catálogo que el CRM publica para el bot: eventos y campañas ya resueltos (CRM + vault), con
 * fuente, entidad externa, revisión y vigencia, y sus retiradas.
 *
 * <p><b>Solo lee el CRM.</b> Lo único que escribe es su propio registro de revisiones
 * ({@code conversacion_publicacion}): al consultar el feed se resuelve el catálogo vigente y, si
 * una entidad cambió o dejó de publicarse, se anota una revisión nueva con secuencia creciente.
 * El cursor recorre esas secuencias, así que un consumidor que se cayó recupera lo omitido.
 *
 * <p>Una entidad publicada que ya no lo está (evento despublicado o borrado, campaña archivada,
 * fechas pasadas) produce una revisión {@code retired=true}: el bot deja de confirmarla. De cada
 * entidad el feed entrega solo su última revisión posterior al cursor. {@code next_cursor} apunta
 * siempre tras el último ítem entregado (o repite el recibido si no hubo nada): el consumidor lo
 * guarda y deja de pedir cuando {@code items} llega vacío.
 */
@Service
public class PublicacionesConversacion {
    static final String FUENTE = "crm";
    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final EventoInfoRepository info;
    private final EventConfigSource configuracion;
    private final Clock reloj;

    public PublicacionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion, EventoRepository eventos,
            DiaEventoRepository dias, EventoInfoRepository info, EventConfigSource configuracion, Clock reloj) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.eventos = eventos;
        this.dias = dias; this.info = info; this.configuracion = configuracion; this.reloj = reloj;
    }

    /** Lo que hoy debe estar publicado de una entidad; {@code contenido == null} = retirarla. */
    private record Vigente(String entidad, UUID eventoId, ObjectNode contenido, Instant validoHasta, String aprobadaPor) { }

    private record Fila(long secuencia, UUID evento, ObjectNode item) { }

    @Transactional
    public JsonNode listar(IntegracionCredenciales.Permiso p, UUID cuenta, int limit, String cursor) {
        p.cuenta(cuenta);
        if (limit < 1 || limit > 100 || (cursor != null && cursor.length() > 2048)) throw new ErrorIntegracion(422, "paginacion_invalida");
        String contexto = "publicaciones:" + p.ambito() + ":" + cuenta;
        long despues = cursor == null ? 0 : decodificar(cursor, contexto, p.huella());
        coordinacion.bloquear(p.ambito());
        resolver(p);
        List<Fila> filas = jdbc.sql("""
                select p.* from crm.conversacion_publicacion p where p.ambito = ? and p.secuencia > ?
                and not exists (select 1 from crm.conversacion_publicacion q where q.ambito = p.ambito and q.fuente = p.fuente
                                and q.entidad_externa = p.entidad_externa and q.revision > p.revision)
                order by p.secuencia
                """).params(p.ambito(), despues).query((rs, i) -> {
                    var valido = JdbcFechas.instante(rs, "valid_until");
                    ObjectNode item = c.json.createObjectNode().put("source", rs.getString("fuente"))
                            .put("external_entity", rs.getString("entidad_externa")).put("revision", rs.getLong("revision"))
                            .put("published_at", JdbcFechas.instante(rs, "published_at").toString());
                    if (valido == null) item.putNull("valid_until"); else item.put("valid_until", valido.toString());
                    item.put("retired", rs.getBoolean("retirada"));
                    item.set("content", c.json.readTree(rs.getString("contenido_json")));
                    item.put("approved_by", rs.getString("aprobada_por"));
                    return new Fila(rs.getLong("secuencia"), rs.getObject("evento_id", UUID.class), item);
                }).list().stream().filter(f -> p.eventos().contains(f.evento()))
                .limit(limit).toList();
        ArrayNode items = c.json.createArrayNode();
        filas.forEach(f -> items.add(f.item()));
        ObjectNode r = c.json.createObjectNode(); r.set("items", items);
        // Feed de cambios: el cursor siempre queda tras lo entregado para retomar desde ahí. Sin ítems
        // nuevos se devuelve el mismo cursor (null si no se envió). Se lee hasta recibir items vacío.
        if (!filas.isEmpty()) r.put("next_cursor", codificar(filas.getLast().secuencia(), contexto, p.huella()));
        else if (cursor != null) r.put("next_cursor", cursor);
        else r.putNull("next_cursor");
        return r;
    }

    /** Compara lo vigente con la última revisión de cada entidad visible y anota los cambios. */
    private void resolver(IntegracionCredenciales.Permiso p) {
        Instant ahora = reloj.instant();
        Map<String, Vigente> vigentes = new LinkedHashMap<>();
        for (UUID eventoId : p.eventos().stream().sorted().toList()) {
            Evento e = eventos.findById(eventoId).orElse(null);
            if (e == null || !e.isPublicado()) continue;
            List<DiaEvento> proximos = dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                    .filter(d -> d.finEn(e.getZona()).isAfter(ahora))
                    .sorted(Comparator.comparing(DiaEvento::getFecha).thenComparing(DiaEvento::getInicio)).toList();
            if (proximos.isEmpty()) continue;
            Instant hasta = proximos.stream().map(d -> d.finEn(e.getZona())).max(Comparator.naturalOrder()).orElseThrow();
            vigentes.put("evento:" + eventoId, new Vigente("evento:" + eventoId, eventoId, evento(e, proximos), hasta, "crm:evento-publicado"));
            campanas(e, proximos).forEach(v -> vigentes.put(v.entidad(), v));
        }
        // Entidades ya publicadas de eventos visibles que hoy no aparecen: se retiran.
        jdbc.sql("""
                select p.entidad_externa, p.evento_id, p.contenido_json from crm.conversacion_publicacion p
                where p.ambito = ? and p.fuente = ? and p.retirada = false
                and not exists (select 1 from crm.conversacion_publicacion q where q.ambito = p.ambito and q.fuente = p.fuente
                                and q.entidad_externa = p.entidad_externa and q.revision > p.revision)
                order by p.secuencia
                """).params(p.ambito(), FUENTE).query((rs, i) -> new Vigente(rs.getString(1), rs.getObject(2, UUID.class),
                        (ObjectNode) c.json.readTree(rs.getString(3)), null, null)).list().stream()
                .filter(v -> p.eventos().contains(v.eventoId()) && !vigentes.containsKey(v.entidad()))
                .forEach(v -> vigentes.put(v.entidad(), new Vigente(v.entidad(), v.eventoId(), retirada(v.contenido()), null, "crm:retirada")));
        long secuencia = jdbc.sql("select coalesce(max(secuencia), 0) from crm.conversacion_publicacion where ambito = ?")
                .param(p.ambito()).query(Long.class).single();
        for (Vigente v : vigentes.values()) {
            boolean retirada = v.validoHasta() == null;
            ObjectNode huella = c.json.createObjectNode();
            huella.set("content", v.contenido());
            huella.put("retired", retirada).put("approved_by", v.aprobadaPor())
                    .put("valid_until", retirada ? null : v.validoHasta().toString());
            String hash = c.hash(huella);
            var ultima = jdbc.sql("""
                    select revision, contenido_hash from crm.conversacion_publicacion where ambito = ? and fuente = ? and entidad_externa = ?
                    order by revision desc
                    """).params(p.ambito(), FUENTE, v.entidad()).query((rs, i) -> new Object[] {rs.getLong(1), rs.getString(2)})
                    .list().stream().findFirst();
            if (ultima.isPresent() && hash.equals(ultima.get()[1])) continue;
            long revision = ultima.map(u -> (Long) u[0] + 1).orElse(1L);
            jdbc.sql("""
                    insert into crm.conversacion_publicacion (id, ambito, fuente, entidad_externa, revision, secuencia, evento_id, retirada,
                    contenido_json, contenido_hash, aprobada_por, published_at, valid_until) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(Uuid7.nuevo(reloj), p.ambito(), FUENTE, v.entidad(), revision, ++secuencia, v.eventoId(), retirada,
                            c.json.writeValueAsString(v.contenido()), hash, v.aprobadaPor(), JsonContrato.jdbcFecha(ahora),
                            retirada ? null : JsonContrato.jdbcFecha(v.validoHasta())).update();
        }
    }

    private ObjectNode evento(Evento e, List<DiaEvento> proximos) {
        int cierre = e.getCierreRegistroMin();
        try { cierre = configuracion.load(e.getSlug()).cierreRegistroMin(); }
        catch (RuntimeException ignorado) { /* Mismo respaldo que IntakeService: el del evento. */ }
        var lugar = LugarDeDia.principal(e, proximos);
        ObjectNode contenido = c.json.createObjectNode().put("type", "EVENTO");
        palabras(contenido, e.getNombre(), e.getSlug());
        StringBuilder texto = new StringBuilder(e.getNombre());
        if (lugar.conocido()) texto.append(". Lugar: ").append(descripcion(lugar));
        texto.append(". Fechas: ");
        texto.append(String.join("; ", proximos.stream().map(d -> d.getFecha() + " de " + d.getInicio() + " a " + d.getFin()
                + (d.tieneLugarPropio() ? " en " + descripcion(LugarDeDia.de(d, e)) : "")).toList()));
        texto.append(".");
        contenido.put("respuesta", recortar(texto.toString()));
        ObjectNode hechos = contenido.putObject("facts").put("evento_id", e.getId().toString()).put("slug", e.getSlug())
                .put("nombre", e.getNombre()).put("zona", e.getZona().getId()).put("inscripcion_whatsapp", e.isInscripcionWhatsapp())
                .put("cierre_registro_min", cierre);
        if (e.getDescripcion() != null) hechos.put("descripcion", e.getDescripcion());
        // El mismo consentimiento versionado que presenta la inscripción por WhatsApp: el bot nuevo lo
        // muestra literal y el CRM lo vuelve a exigir al inscribir.
        hechos.putObject("consentimiento")
                .put("texto", com.renaser.crm.renaser_crm.intake.InscripcionPorWhatsApp.CONSENTIMIENTO_TEXTO)
                .put("version", com.renaser.crm.renaser_crm.intake.InscripcionPorWhatsApp.CONSENTIMIENTO_VERSION);
        lugar(hechos.putObject("lugar"), lugar);
        ArrayNode lista = hechos.putArray("dias");
        for (DiaEvento d : proximos) {
            ObjectNode dia = lista.addObject().put("dia_id", d.getId().toString()).put("fecha", d.getFecha().toString())
                    .put("inicio", d.getInicio().toString()).put("fin", d.getFin().toString())
                    .put("inicio_utc", d.inicioEn(e.getZona()).toString()).put("fin_utc", d.finEn(e.getZona()).toString());
            lugar(dia.putObject("lugar"), LugarDeDia.de(d, e));
        }
        ArrayNode datos = hechos.putArray("info");
        info.findByEventoIdOrderByOrdenAsc(e.getId())
                .forEach(i -> datos.addObject().put("tipo", i.getTipo().name()).put("texto", i.getTexto()));
        return contenido;
    }

    /** Campañas activas del evento, leídas por SQL: {@code campanas} no se importa desde aquí. */
    private List<Vigente> campanas(Evento e, List<DiaEvento> proximos) {
        var resultado = new ArrayList<Vigente>();
        jdbc.sql("select id, nombre, codigo, ruta_activa, saludo_wa from crm.campana where evento_id = ? and estado = 'ACTIVA' order by id")
                .param(e.getId()).query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    ObjectNode contenido = c.json.createObjectNode().put("type", "CAMPANA");
                    palabras(contenido, rs.getString("nombre"), rs.getString("codigo"));
                    contenido.put("respuesta", recortar(rs.getString("nombre") + " (" + e.getNombre() + ")."));
                    ObjectNode hechos = contenido.putObject("facts").put("campana_id", id.toString())
                            .put("evento_id", e.getId().toString()).put("nombre", rs.getString("nombre"))
                            .put("codigo", rs.getString("codigo")).put("ruta_activa", rs.getBoolean("ruta_activa"));
                    if (rs.getString("saludo_wa") != null) hechos.put("saludo_wa", rs.getString("saludo_wa"));
                    return Map.entry(id, contenido);
                }).list().forEach(fila -> {
                    List<UUID> propios = jdbc.sql("select dia_evento_id from crm.campana_dia where campana_id = ?")
                            .param(fila.getKey()).query(UUID.class).list();
                    List<DiaEvento> vigentes = propios.isEmpty() ? proximos
                            : proximos.stream().filter(d -> propios.contains(d.getId())).toList();
                    if (vigentes.isEmpty()) return;
                    ArrayNode lista = ((ObjectNode) fila.getValue().path("facts")).putArray("dias");
                    vigentes.forEach(d -> lista.add(d.getId().toString()));
                    Instant hasta = vigentes.stream().map(d -> d.finEn(e.getZona())).max(Comparator.naturalOrder()).orElseThrow();
                    resultado.add(new Vigente("campana:" + fila.getKey(), e.getId(), fila.getValue(), hasta, "crm:campana-activa"));
                });
        return resultado;
    }

    /** Tombstone: mismo tipo, sin datos. Una revisión vieja no lo revive. */
    private ObjectNode retirada(JsonNode anterior) {
        ObjectNode contenido = c.json.createObjectNode().put("type", anterior.path("type").asString());
        contenido.putArray("palabras");
        contenido.put("respuesta", "Publicación retirada; no confirmar sus datos.");
        contenido.putObject("facts");
        return contenido;
    }

    private void palabras(ObjectNode contenido, String... valores) {
        ArrayNode lista = contenido.putArray("palabras");
        for (String v : valores) if (v != null && !v.isBlank()) lista.add(v.length() > 256 ? v.substring(0, 256) : v);
    }

    private static String descripcion(com.renaser.crm.renaser_crm.shared.ports.Lugar l) {
        return l.texto();
    }

    private static void lugar(ObjectNode n, com.renaser.crm.renaser_crm.shared.ports.Lugar l) {
        if (l.sede() != null) n.put("sede", l.sede()); else n.putNull("sede");
        if (l.direccion() != null) n.put("direccion", l.direccion()); else n.putNull("direccion");
        if (l.mapsUrl() != null) n.put("maps_url", l.mapsUrl()); else n.putNull("maps_url");
    }

    private static String recortar(String s) {
        return s.codePointCount(0, s.length()) <= 4096 ? s : s.substring(0, s.offsetByCodePoints(0, 4095)) + "…";
    }

    private static String codificar(long secuencia, String contexto, String secreto) {
        String firma = JsonContrato.sha256(secreto + ":" + contexto + ":" + secuencia);
        return Base64.getUrlEncoder().withoutPadding().encodeToString((secuencia + ":" + firma).getBytes(StandardCharsets.UTF_8));
    }

    private static long decodificar(String cursor, String contexto, String secreto) {
        try {
            String[] partes = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split(":", -1);
            long secuencia = Long.parseLong(partes[0]);
            if (partes.length != 2 || secuencia < 1) throw new IllegalArgumentException();
            String firma = JsonContrato.sha256(secreto + ":" + contexto + ":" + secuencia);
            if (!MessageDigest.isEqual(firma.getBytes(StandardCharsets.UTF_8), partes[1].getBytes(StandardCharsets.UTF_8))) {
                throw new IllegalArgumentException();
            }
            return secuencia;
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) { throw new ErrorIntegracion(422, "cursor_invalido"); }
    }
}
