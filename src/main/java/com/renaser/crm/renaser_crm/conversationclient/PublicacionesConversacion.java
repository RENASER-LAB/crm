package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.campanas.FraseEfectiva;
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
import com.renaser.crm.renaser_crm.shared.events.EventoEliminado;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Catálogo que el CRM publica para el bot: eventos y campañas ya resueltos (CRM + vault), con
 * fuente, entidad externa, revisión y vigencia, y sus retiradas. Desde la spec 011 también «lo que el
 * bot sabe en general» ({@code crm.conocimiento_faq}, leído por SQL) como {@code faq:<id>}: sin
 * caducidad y para cualquier credencial, porque no es de un evento.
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
    /**
     * {@code evento_id} de lo que no es de un evento (las preguntas frecuentes). La columna es NOT NULL
     * desde V28 y no tiene clave ajena: un id que ningún evento usa evita otra migración.
     */
    static final UUID SIN_EVENTO = new UUID(0L, 0L);
    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final EventoInfoRepository info;
    private final EventConfigSource configuracion;
    private final Clock reloj;
    private final FactsDeMarca factsDeMarca;

    public PublicacionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion, EventoRepository eventos,
            DiaEventoRepository dias, EventoInfoRepository info, EventConfigSource configuracion, Clock reloj,
            FactsDeMarca factsDeMarca) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.eventos = eventos;
        this.dias = dias; this.info = info; this.configuracion = configuracion; this.reloj = reloj;
        this.factsDeMarca = factsDeMarca;
    }

    /**
     * Lo que hoy debe estar publicado de una entidad, o su retirada. {@code validoHasta} es nulo en lo
     * que no caduca (las preguntas frecuentes) y en las retiradas.
     */
    private record Vigente(String entidad, UUID eventoId, ObjectNode contenido, Instant validoHasta, String aprobadaPor,
                           boolean retirada) { }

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
                }).list().stream().filter(f -> visible(p, f.evento()))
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
            if (e == null || !e.isDisponible()) continue; // publicado y no archivado (spec 030)
            List<DiaEvento> proximos = dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                    .filter(d -> d.finEn(e.getZona()).isAfter(ahora))
                    .sorted(Comparator.comparing(DiaEvento::getFecha).thenComparing(DiaEvento::getInicio)).toList();
            if (proximos.isEmpty()) continue;
            Instant hasta = proximos.stream().map(d -> d.finEn(e.getZona())).max(Comparator.naturalOrder()).orElseThrow();
            vigentes.put("evento:" + eventoId, new Vigente("evento:" + eventoId, eventoId, evento(e, proximos), hasta,
                    "crm:evento-publicado", false));
            campanas(e, proximos).forEach(v -> vigentes.put(v.entidad(), v));
            recorridos(e, proximos).forEach(v -> vigentes.put(v.entidad(), v));
        }
        faqs().forEach(v -> vigentes.put(v.entidad(), v));
        grupos().forEach(v -> vigentes.put(v.entidad(), v));
        marcas().forEach(v -> vigentes.put(v.entidad(), v));
        // Spec 041: los documentos del segundo cerebro de las marcas con agente.
        factsDeMarca.documentos().forEach(d -> vigentes.put(d.entidad(), new Vigente(d.entidad(), SIN_EVENTO, d.contenido(), null, "crm:agente", false)));
        // Entidades ya publicadas de eventos visibles que hoy no aparecen: se retiran.
        jdbc.sql("""
                select p.entidad_externa, p.evento_id, p.contenido_json from crm.conversacion_publicacion p
                where p.ambito = ? and p.fuente = ? and p.retirada = false
                and not exists (select 1 from crm.conversacion_publicacion q where q.ambito = p.ambito and q.fuente = p.fuente
                                and q.entidad_externa = p.entidad_externa and q.revision > p.revision)
                order by p.secuencia
                """).params(p.ambito(), FUENTE).query((rs, i) -> new Vigente(rs.getString(1), rs.getObject(2, UUID.class),
                        (ObjectNode) c.json.readTree(rs.getString(3)), null, null, false)).list().stream()
                .filter(v -> visible(p, v.eventoId()) && !vigentes.containsKey(v.entidad()))
                .forEach(v -> vigentes.put(v.entidad(), new Vigente(v.entidad(), v.eventoId(), retirada(v.contenido()), null,
                        "crm:retirada", true)));
        long secuencia = jdbc.sql("select coalesce(max(secuencia), 0) from crm.conversacion_publicacion where ambito = ?")
                .param(p.ambito()).query(Long.class).single();
        for (Vigente v : vigentes.values()) {
            boolean retirada = v.retirada();
            ObjectNode huella = c.json.createObjectNode();
            huella.set("content", v.contenido());
            huella.put("retired", retirada).put("approved_by", v.aprobadaPor())
                    .put("valid_until", retirada || v.validoHasta() == null ? null : v.validoHasta().toString());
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
                            retirada || v.validoHasta() == null ? null : JsonContrato.jdbcFecha(v.validoHasta())).update();
        }
    }

    /**
     * Un evento eliminado (spec 030) ya no existe para el feed, así que no podría retirar lo que publicó: se anotan aquí,
     * en la misma transacción de quien lo borra, las retiradas de todo lo suyo (el evento, sus campañas y recorridos).
     * Llevan {@code SIN_EVENTO} para que las vea cualquier credencial; el bot las aplica por su entidad externa.
     */
    @EventListener
    public void retirarDelEventoEliminado(EventoEliminado eliminado) {
        Instant ahora = reloj.instant();
        var vigentes = jdbc.sql("""
                select p.ambito, p.entidad_externa, p.revision, p.contenido_json from crm.conversacion_publicacion p
                where p.fuente = ? and p.evento_id = ? and p.retirada = false
                and not exists (select 1 from crm.conversacion_publicacion q where q.ambito = p.ambito and q.fuente = p.fuente
                                and q.entidad_externa = p.entidad_externa and q.revision > p.revision)
                """).params(FUENTE, eliminado.eventoId())
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4)}).list();
        for (Object[] v : vigentes) {
            ObjectNode contenido = retirada(c.json.readTree((String) v[3]));
            ObjectNode huella = c.json.createObjectNode();
            huella.set("content", contenido);
            huella.put("retired", true).put("approved_by", "crm:retirada").put("valid_until", (String) null);
            long secuencia = jdbc.sql("select coalesce(max(secuencia), 0) from crm.conversacion_publicacion where ambito = ?")
                    .param(v[0]).query(Long.class).single() + 1;
            jdbc.sql("""
                    insert into crm.conversacion_publicacion (id, ambito, fuente, entidad_externa, revision, secuencia, evento_id, retirada,
                    contenido_json, contenido_hash, aprobada_por, published_at, valid_until) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(Uuid7.nuevo(reloj), v[0], FUENTE, v[1], (Long) v[2] + 1, secuencia, SIN_EVENTO, true,
                            c.json.writeValueAsString(contenido), c.hash(huella), "crm:retirada", JsonContrato.jdbcFecha(ahora), null)
                    .update();
        }
    }

    /** Lo de un evento, si la credencial lo ve; lo general (las preguntas frecuentes), siempre. */
    private static boolean visible(IntegracionCredenciales.Permiso p, UUID eventoId) {
        return SIN_EVENTO.equals(eventoId) || p.alcanza(eventoId);
    }

    /**
     * Las preguntas frecuentes aprobadas y no retiradas (spec 011, T026), con {@code "publico": "POSTULANTES"} las que son
     * solo para postulantes de EX (spec 014). Una retirada no entra: el
     * barrido de arriba la retira con un tombstone porque ya no está entre lo vigente. Se leen por SQL:
     * {@code conocimiento} no se importa desde aquí (es él quien pregunta {@link #faqEntregada}).
     */
    private List<Vigente> faqs() {
        return jdbc.sql("""
                select id, pregunta, palabras, respuesta, revision, aprobada_por, publico, marca_id from crm.conocimiento_faq
                where retirada = false and aprobada_por is not null order by id
                """).query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    ObjectNode contenido = c.json.createObjectNode().put("type", "FAQ");
                    // Spec 014: solo las de postulantes llevan «publico»; las GENERAL no cambian su contenido (ni su
                    // hash), así que no se republican.
                    if ("POSTULANTES".equals(rs.getString("publico"))) contenido.put("publico", "POSTULANTES");
                    ArrayNode palabras = contenido.putArray("palabras");
                    java.sql.Array arreglo = rs.getArray("palabras");
                    if (arreglo != null) {
                        for (Object o : (Object[]) arreglo.getArray()) if (o != null) palabras.add(o.toString());
                    }
                    contenido.put("respuesta", recortar(rs.getString("respuesta")));
                    var facts = contenido.putObject("facts").put("faq_id", id.toString()).put("pregunta", rs.getString("pregunta"))
                            .put("faq_revision", rs.getLong("revision"));
                    // Spec 038: la pregunta de una marca dice de cuál (su cerebro). Las generales no llevan la clave, así
                    // que su contenido y su hash no cambian y no se republican.
                    UUID marca = rs.getObject("marca_id", UUID.class);
                    if (marca != null) facts.put("marca_id", marca.toString());
                    return new Vigente("faq:" + id, SIN_EVENTO, contenido, null, rs.getString("aprobada_por"), false);
                }).list();
    }

    /**
     * El catálogo de grupos de WhatsApp activos (specs/013): una sola publicación {@code grupos:catalogo}, sin
     * caducidad y para cualquier credencial, porque la ciudad de la persona decide antes que la campaña. Sin grupos
     * activos no hay catálogo y el barrido de arriba retira el que hubiera. Se lee por SQL: {@code grupos} no se
     * importa desde aquí.
     */
    private List<Vigente> grupos() {
        ObjectNode contenido = c.json.createObjectNode().put("type", "GRUPOS");
        contenido.putArray("palabras");
        ArrayNode lista = contenido.putObject("facts").putArray("grupos");
        jdbc.sql("""
                select id, nombre, enlace, ciudades, fuera_del_peru from crm.grupo_whatsapp
                where activo = true order by lower(nombre), id
                """).query((rs, i) -> {
                    ObjectNode g = lista.addObject().put("id", rs.getObject("id", UUID.class).toString())
                            .put("nombre", rs.getString("nombre")).put("enlace", rs.getString("enlace"));
                    ArrayNode ciudades = g.putArray("ciudades");
                    java.sql.Array arreglo = rs.getArray("ciudades");
                    if (arreglo != null) {
                        for (Object o : (Object[]) arreglo.getArray()) if (o != null) ciudades.add(o.toString());
                    }
                    g.put("fuera_del_peru", rs.getBoolean("fuera_del_peru"));
                    return Boolean.TRUE;
                }).list();
        if (lista.isEmpty()) return List.of();
        contenido.put("respuesta", "Grupos de WhatsApp (" + lista.size() + ").");
        return List.of(new Vigente("grupos:catalogo", SIN_EVENTO, contenido, null, "crm:grupos", false));
    }

    /**
     * Las marcas activas (spec 038): una publicación {@code marca:<id>} por marca, sin caducidad y para cualquier credencial,
     * con su voz y los números del bot que tiene asignados ({@code facts.cuentas}, ids de {@code cuenta_marca}). El barrido
     * de {@link #resolver} compara con lo ya publicado: reasignar un número o cambiar la voz republica sola, sin cambios no
     * anota nada, y una marca archivada ya no está aquí, así que se retira con un tombstone. Se lee por SQL: {@code marcas}
     * no se importa desde aquí.
     */
    private List<Vigente> marcas() {
        Map<UUID, List<String>> cuentas = new java.util.HashMap<>();
        jdbc.sql("select cuenta_id, marca_id from crm.cuenta_marca").query((rs, i) -> {
            cuentas.computeIfAbsent(rs.getObject("marca_id", UUID.class), k -> new java.util.ArrayList<>())
                    .add(rs.getObject("cuenta_id", UUID.class).toString());
            return Boolean.TRUE;
        }).list();
        return jdbc.sql("select id, nombre, slug, voz from crm.marca where archivada_en is null order by id").query((rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            ObjectNode contenido = c.json.createObjectNode().put("type", "MARCA");
            contenido.putArray("palabras");
            // El contrato exige una respuesta no vacía; el bot no la usa para contestar: lee voz y cuentas de «facts».
            contenido.put("respuesta", recortar(rs.getString("nombre")));
            ObjectNode facts = contenido.putObject("facts").put("marca_id", id.toString()).put("nombre", rs.getString("nombre"))
                    .put("slug", rs.getString("slug"));
            String voz = rs.getString("voz");
            if (voz == null) facts.putNull("voz"); else facts.put("voz", voz);
            ArrayNode lista = facts.putArray("cuentas");
            cuentas.getOrDefault(id, List.of()).stream().sorted().forEach(lista::add);
            // Spec 040: material, agendas y mensaje para clientes; cada campo solo si hay algo (el hash de una marca sin nada no cambia).
            factsDeMarca.completar(id, facts);
            return new Vigente("marca:" + id, SIN_EVENTO, contenido, null, "crm:marca", false);
        }).list();
    }

    /**
     * ¿El bot ya tiene esta pregunta tal como está ahora? Lo dice la fila que este feed anota cuando el
     * bot lo consulta (cada 60 s): una vigente la tiene si la última revisión de {@code faq:<id>} en
     * algún ámbito es la del CRM; una retirada ya no se usa cuando ningún ámbito la tiene sin su
     * tombstone (o nunca se llegó a publicar). La consola lo muestra como «El bot ya la conoce»
     * (spec 011, research R5 y R8).
     */
    public boolean faqEntregada(UUID faqId, long revisionCrm, boolean retirada) {
        record Ultima(boolean retirada, long revision) { }
        List<Ultima> ultimas = jdbc.sql("""
                select p.retirada, p.contenido_json from crm.conversacion_publicacion p
                where p.fuente = ? and p.entidad_externa = ?
                and not exists (select 1 from crm.conversacion_publicacion q where q.ambito = p.ambito and q.fuente = p.fuente
                                and q.entidad_externa = p.entidad_externa and q.revision > p.revision)
                """).params(FUENTE, "faq:" + faqId).query((rs, i) -> new Ultima(rs.getBoolean(1),
                        c.json.readTree(rs.getString(2)).path("facts").path("faq_revision").asLong(-1))).list();
        return retirada ? ultimas.stream().allMatch(Ultima::retirada)
                : ultimas.stream().anyMatch(u -> !u.retirada() && u.revision() == revisionCrm);
    }

    private ObjectNode evento(Evento e, List<DiaEvento> proximos) {
        int cierre = e.getCierreRegistroMin();
        try { cierre = configuracion.load(e.getSlug()).cierreRegistroMin(); }
        catch (RuntimeException ignorado) { /* Mismo respaldo que IntakeService: el del evento. */ }
        var lugar = LugarDeDia.principal(e, proximos);
        ObjectNode contenido = c.json.createObjectNode().put("type", "EVENTO");
        palabras(contenido, e.getNombre(), e.getSlug());
        // Spec 047, B5: dónde y cuándo en palabras y una sola vez («💻 Es virtual: … 📅 Jueves 10 y viernes 11 de diciembre…»).
        List<TextoDeLugarYFechas.Tramo> tramos = proximos.stream().map(d -> new TextoDeLugarYFechas.Tramo(d.getFecha(), d.getInicio(),
                d.getFin(), d.tieneLugarPropio() ? descripcion(LugarDeDia.de(d, e)) : null)).toList();
        String dondeYCuando = TextoDeLugarYFechas.armar(esVirtual(e, lugar), conGrupo(e), lugar, tramos, e.getZona());
        StringBuilder texto = new StringBuilder(e.getNombre());
        if (!dondeYCuando.isEmpty()) texto.append(". ").append(dondeYCuando);
        contenido.put("respuesta", recortar(texto.toString()));
        ObjectNode hechos = contenido.putObject("facts").put("evento_id", e.getId().toString()).put("slug", e.getSlug())
                .put("nombre", e.getNombre()).put("zona", e.getZona().getId()).put("inscripcion_whatsapp", e.isInscripcionWhatsapp())
                .put("cierre_registro_min", cierre);
        if (e.getDescripcion() != null) hechos.put("descripcion", e.getDescripcion());
        // Un evento sin ninguna campaña (ni activa ni pausada) no cobra: es gratuito (R0 solo exige pago a quien se
        // inscribe en algo de pago). Con campañas, el precio sale de ellas (specs/021).
        Long campanas = jdbc.sql("select count(*) from crm.campana where evento_id = ? and estado <> 'ARCHIVADA'")
                .param(e.getId()).query(Long.class).single();
        if (campanas == 0) hechos.put("acceso", "GRATIS");
        // El mismo consentimiento versionado que presenta la inscripción por WhatsApp: el bot nuevo lo
        // muestra literal y el CRM lo vuelve a exigir al inscribir.
        hechos.putObject("consentimiento")
                .put("texto", com.renaser.crm.renaser_crm.intake.ConsentimientoWhatsApp.TEXTO)
                .put("version", com.renaser.crm.renaser_crm.intake.ConsentimientoWhatsApp.VERSION);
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
        numeros(hechos, e.getId());
        return contenido;
    }

    /**
     * Los números de WhatsApp que atienden el evento (spec 025, R10), en el orden elegido; el bot recorta lo que ve cada
     * turno con ellos. Un evento sin números es del principal y no lleva la clave, así que lo que ya estaba publicado
     * no cambia de contenido (ni de revisión). Elegir otros números sí cambia el contenido: nace una revisión nueva.
     */
    private void numeros(ObjectNode hechos, UUID eventoId) {
        List<ObjectNode> filas = jdbc.sql("""
                select cuenta_id, numero_visible, nombre from crm.evento_numero where evento_id = ? order by orden
                """).params(eventoId).query((rs, i) -> c.json.createObjectNode()
                        .put("cuenta_id", rs.getObject("cuenta_id", UUID.class).toString())
                        .put("numero", rs.getString("numero_visible")).put("nombre", rs.getString("nombre"))).list();
        if (filas.isEmpty()) return;
        ArrayNode lista = hechos.putArray("numeros");
        filas.forEach(lista::add);
    }

    /**
     * Campañas activas del evento, leídas por SQL: {@code campanas} no se importa desde aquí. Desde V37
     * (spec 011, T038) los hechos llevan también lo que la gente pregunta de la campaña: ciudad, cómo
     * llegar, si es gratis o de pago (con precio, moneda y enlace) y quién dirige (el de la campaña o,
     * si no cambia, el del evento). Lo que no se escribió no viaja: el bot no inventa un dato vacío.
     */
    private List<Vigente> campanas(Evento e, List<DiaEvento> proximos) {
        var resultado = new ArrayList<Vigente>();
        jdbc.sql("""
                select c.id, c.nombre, c.codigo, c.ruta_activa, c.saludo_wa, c.ciudad, c.como_llegar, c.acceso, c.precio, c.moneda,
                       c.enlace_pago, c.modo_cobro, coalesce(c.quien_dirige, ev.quien_dirige) as quien_dirige,
                       coalesce(gc.id, ge.id) as grupo_id,
                       case when gc.id is not null then 'CAMPANA' when ge.id is not null then 'EVENTO' end as grupo_origen
                from crm.campana c join crm.evento ev on ev.id = c.evento_id
                left join crm.grupo_whatsapp gc on gc.id = c.grupo_whatsapp_id and gc.activo = true
                left join crm.grupo_whatsapp ge on ge.id = ev.grupo_whatsapp_id and ge.activo = true
                where c.evento_id = ? and c.estado = 'ACTIVA' and c.playbook is null order by c.id
                """)
                .param(e.getId()).query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    ObjectNode contenido = c.json.createObjectNode().put("type", "CAMPANA");
                    palabras(contenido, rs.getString("nombre"), rs.getString("codigo"));
                    contenido.put("respuesta", recortar(rs.getString("nombre") + " (" + e.getNombre() + ")."));
                    ObjectNode hechos = contenido.putObject("facts").put("campana_id", id.toString())
                            .put("evento_id", e.getId().toString()).put("nombre", rs.getString("nombre"))
                            .put("codigo", rs.getString("codigo")).put("ruta_activa", rs.getBoolean("ruta_activa"));
                    hechos.put("saludo_wa", FraseEfectiva.de(rs.getString("saludo_wa"), rs.getString("nombre")));
                    for (String columna : List.of("ciudad", "como_llegar", "quien_dirige")) {
                        String valor = rs.getString(columna);
                        if (valor != null && !valor.isBlank()) hechos.put(columna, valor);
                    }
                    // Specs/013: el grupo de WhatsApp que le toca (el suyo, o el del evento), solo si está encendido.
                    if (rs.getObject("grupo_id") != null) {
                        hechos.put("grupo_whatsapp_id", rs.getObject("grupo_id", UUID.class).toString())
                                .put("grupo_origen", rs.getString("grupo_origen"));
                    }
                    String acceso = rs.getString("acceso");
                    hechos.put("acceso", acceso == null ? "GRATIS" : acceso);
                    if ("PAGO".equals(acceso)) {
                        var precio = rs.getBigDecimal("precio");
                        if (precio != null) hechos.put("precio", precio.toPlainString());
                        hechos.put("moneda", rs.getString("moneda") == null ? "PEN" : rs.getString("moneda"));
                        if (rs.getString("enlace_pago") != null) hechos.put("enlace_pago", rs.getString("enlace_pago"));
                        // Specs/018: cada persona recibe su propia orden; el bot la pide con el botón de pago.
                        if ("CRM".equals(rs.getString("modo_cobro"))) hechos.put("cobra_el_crm", true);
                    }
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
                    resultado.add(new Vigente("campana:" + fila.getKey(), e.getId(), fila.getValue(), hasta, "crm:campana-activa",
                            false));
                    variantesActivas(fila.getKey(), fila.getValue()).forEach(v -> resultado.add(
                            new Vigente(v.entidad(), e.getId(), v.contenido(), hasta, "crm:campana-activa", false)));
                });
        return resultado;
    }

    /**
     * R3 (spec 037): cada variante ACTIVA de una campaña activa se publica como una publicación {@code CAMPANA} más
     * ({@code variante:<id>}): copia de los hechos de su campaña con su propio {@code codigo} (el del enlace del
     * anuncio) y su propia frase de entrada ({@code saludo_wa} de /variantes/:id; sin frase, la efectiva por defecto con el
     * nombre de la campaña, como la muestra la consola: no hereda la frase de la campaña). Conserva {@code campana_id}, así que el bot resuelve el código de la
     * variante a su campaña ({@code campana_del_codigo}) y la frase a ese código, y suma {@code variante_id} y
     * {@code variante}. Una variante archivada no sale, y el barrido de {@link #resolver} retira la que ya estaba.
     */
    private List<Vigente> variantesActivas(UUID campanaId, ObjectNode campana) {
        var resultado = new ArrayList<Vigente>();
        jdbc.sql("""
                select id, nombre, codigo, saludo_wa from crm.campana_variante
                where campana_id = ? and estado = 'ACTIVA' order by creado_en, id
                """).param(campanaId).query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    ObjectNode contenido = campana.deepCopy();
                    ObjectNode hechos = (ObjectNode) contenido.path("facts");
                    hechos.put("codigo", rs.getString("codigo")).put("variante_id", rs.getString("id"))
                            .put("variante", rs.getString("nombre"));
                    hechos.remove("saludo_wa");
                    hechos.put("saludo_wa", FraseEfectiva.de(rs.getString("saludo_wa"), campana.path("facts").path("nombre").asString("")));
                    contenido.put("respuesta", recortar(rs.getString("nombre") + " · " + campana.path("respuesta").asString("")));
                    contenido.remove("palabras");
                    palabras(contenido, rs.getString("nombre"), rs.getString("codigo"));
                    resultado.add(new Vigente("variante:" + rs.getString("id"), null, contenido, null, "crm:campana-activa", false));
                });
        return resultado;
    }

    /**
     * La conversación propia de cada campaña activa del evento (spec 012): solo la versión que hoy usa el bot
     * ({@code version_vigente_id}), no el borrador. Leída por SQL, como {@code campanas}: {@code recorridos} no se
     * importa desde aquí. Una campaña archivada, sin días próximos o a la que se le quitó la conversación deja de
     * estar entre lo vigente y el barrido de {@link #resolver} la retira con un tombstone. «Volver a la versión
     * anterior» cambia {@code facts.version} y la huella, así que sale como revisión nueva del feed: el bot
     * se guía por {@code facts.version}, no por el número de revisión del feed, que solo crece.
     */
    private List<Vigente> recorridos(Evento e, List<DiaEvento> proximos) {
        var resultado = new ArrayList<Vigente>();
        jdbc.sql("""
                select c.id, c.nombre, c.codigo, f.tipo, v.numero, v.huella, v.definicion, v.aprobada_por
                from crm.campana c join crm.recorrido_flujo f on f.campana_id = c.id
                join crm.recorrido_version v on v.id = f.version_vigente_id
                where c.evento_id = ? and c.estado = 'ACTIVA' and c.playbook is null order by c.id
                """).param(e.getId()).query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    ObjectNode contenido = c.json.createObjectNode().put("type", "RECORRIDO");
                    contenido.putArray("palabras");
                    contenido.put("respuesta", recortar("Conversación de la campaña " + rs.getString("nombre") + " (" + e.getNombre()
                            + "), versión " + rs.getInt("numero") + "."));
                    contenido.putObject("facts").put("campana_id", id.toString()).put("codigo", rs.getString("codigo"))
                            .put("tipo", rs.getString("tipo")).put("version", rs.getInt("numero"))
                            .put("huella", rs.getString("huella")).set("definicion", c.json.readTree(rs.getString("definicion")));
                    return Map.entry(id, new Object[] {contenido, rs.getString("aprobada_por")});
                }).list().forEach(fila -> {
                    List<UUID> propios = jdbc.sql("select dia_evento_id from crm.campana_dia where campana_id = ?")
                            .param(fila.getKey()).query(UUID.class).list();
                    List<DiaEvento> vigentes = propios.isEmpty() ? proximos
                            : proximos.stream().filter(d -> propios.contains(d.getId())).toList();
                    if (vigentes.isEmpty()) return;
                    Instant hasta = vigentes.stream().map(d -> d.finEn(e.getZona())).max(Comparator.naturalOrder()).orElseThrow();
                    resultado.add(new Vigente("recorrido:" + fila.getKey(), e.getId(), (ObjectNode) fila.getValue()[0], hasta,
                            (String) fila.getValue()[1], false));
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

    /**
     * Un evento es virtual si todas sus campañas vigentes lo son o, sin campañas, si su sede se llama «Online» o «Virtual».
     * Con una presencial o mixta entre ellas, se cuenta como presencial: sin saber por cuál preguntan, no se le niega la sede.
     */
    private boolean esVirtual(Evento e, com.renaser.crm.renaser_crm.shared.ports.Lugar lugar) {
        var modalidades = jdbc.sql("select modalidad from crm.campana where evento_id = ? and estado <> 'ARCHIVADA'")
                .param(e.getId()).query(String.class).list();
        if (!modalidades.isEmpty()) return modalidades.stream().allMatch("VIRTUAL"::equals);
        String sede = lugar.sede() == null ? "" : lugar.sede().strip().toLowerCase(java.util.Locale.ROOT);
        return sede.equals("online") || sede.equals("virtual");
    }

    /** El evento o alguna de sus campañas vigentes tiene un grupo de WhatsApp encendido: solo así se habla de «el grupo». */
    private boolean conGrupo(Evento e) {
        return jdbc.sql("""
                select count(*) from crm.grupo_whatsapp g where g.activo = true
                and (g.id in (select ev.grupo_whatsapp_id from crm.evento ev where ev.id = ?)
                     or g.id in (select ca.grupo_whatsapp_id from crm.campana ca where ca.evento_id = ? and ca.estado <> 'ARCHIVADA'))
                """).params(e.getId(), e.getId()).query(Long.class).single() > 0;
    }

    private static String descripcion(com.renaser.crm.renaser_crm.shared.ports.Lugar l) {
        return l.texto();
    }

    private static void lugar(ObjectNode n, com.renaser.crm.renaser_crm.shared.ports.Lugar l) {
        if (l.sede() != null) n.put("sede", l.sede()); else n.putNull("sede");
        if (l.direccion() != null) n.put("direccion", l.direccion()); else n.putNull("direccion");
        if (l.mapsUrl() != null) n.put("maps_url", l.mapsUrl()); else n.putNull("maps_url");
        // Solo si hay: sin enlace el JSON (y su hash) es el de antes de la spec 039.
        if (l.tieneEnlaceVirtual()) n.put("enlace_virtual", l.enlaceVirtual().strip());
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
