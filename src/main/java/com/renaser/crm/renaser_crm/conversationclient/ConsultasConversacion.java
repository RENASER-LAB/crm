package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Identidad atestada por el canal y lecturas mínimas; no busca por nombre ni marca presencia. */
@Service
public class ConsultasConversacion {
    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final AsistenteRepository asistentes;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final PagosConfirmados pagos;

    public ConsultasConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            AsistenteRepository asistentes, AuditoriaService auditoria, Clock reloj, PagosConfirmados pagos) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion;
        this.asistentes = asistentes; this.auditoria = auditoria; this.reloj = reloj; this.pagos = pagos;
    }

    @Transactional
    public JsonNode resolver(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        c.campos(n, Set.of("subject_ref", "proposito"), Set.of());
        JsonNode s = n.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        String proposito = c.texto(n, "proposito", 32);
        if (!Set.of("OPERACION", "CONSULTAR_REGISTRO", "CONSULTAR_ASISTENCIA").contains(proposito)) {
            throw new ErrorIntegracion(422, "proposito_invalido");
        }
        if (!("identidad:" + c.hash(n)).equals(clave)) throw new ErrorIntegracion(409, "clave_identidad_incoherente");
        String telefono = "+" + c.texto(s, "interlocutor", 20);
        coordinacion.bloquear(p.ambito());
        ObjectNode r = c.json.createObjectNode().put("estado", "NO_VINCULADA"); r.set("subject_ref", s);
        if (asistentes.findByTelefonoNormalizado(telefono).stream().noneMatch(a -> p.eventos().contains(a.getEventoId()))) return r;
        UUID contacto = contacto(p, telefono);
        UUID conversacion = c.id(s, "conversation_id", true);
        var vigente = jdbc.sql("""
                select id, revision, evidence_json from crm.conversacion_vinculo
                where ambito = ? and account_id = ? and conversation_id = ? and contacto_id = ? and proposito = ?
                """).params(p.ambito(), cuenta, conversacion, contacto, proposito)
                .query((rs, i) -> new Vinculo(rs.getObject("id", UUID.class), rs.getLong("revision"), rs.getString("evidence_json"))).optional();
        UUID id = vigente.map(Vinculo::id).orElseGet(() -> Uuid7.nuevo(reloj));
        long revision = vigente.map(Vinculo::revision).orElse(1L);
        var expira = reloj.instant().plusSeconds(86400);
        if (vigente.isEmpty()) {
            jdbc.sql("""
                    insert into crm.conversacion_vinculo
                    (id, ambito, account_id, conversation_id, contacto_id, proposito, evidence_json, expires_at, creado_en, actualizado_en)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(id, p.ambito(), cuenta, conversacion, contacto, proposito, c.json.writeValueAsString(s),
                            JsonContrato.jdbcFecha(expira), JsonContrato.jdbcFecha(reloj.instant()), JsonContrato.jdbcFecha(reloj.instant())).update();
        } else if (!c.hash(c.json.readTree(vigente.get().evidencia())).equals(c.hash(s))) {
            jdbc.sql("""
                    update crm.conversacion_vinculo set evidence_json = ?, expires_at = ?,
                    revision = revision + 1, actualizado_en = ? where id = ?
                    """).params(c.json.writeValueAsString(s), JsonContrato.jdbcFecha(expira), JsonContrato.jdbcFecha(reloj.instant()), id).update();
            revision++;
        }
        if (vigente.isEmpty() || revision != vigente.get().revision()) {
            auditoria.registrar(p.actor(), "CONVERSACION_IDENTIDAD_VERIFICADA", "VINCULO", id, proposito,
                    "message_id=" + s.path("message_id").asString() + ";evidence_hash=" + s.path("evidence_hash").asString());
        }
        // Id público opaco del contacto (UUIDv3 de IndiceContactos), el mismo que ven la consola y
        // las observaciones. contacto (conversacion_contacto) sigue siendo la clave interna del vínculo.
        r.put("estado", "VINCULADA").put("crm_contact_id", JsonContrato.contactoPublico(telefono).toString()).put("vinculo_id", id.toString()).put("revision", revision);
        return r;
    }

    private record Vinculo(UUID id, long revision, String evidencia) { }

    private UUID contacto(IntegracionCredenciales.Permiso p, String telefono) {
        var existente = jdbc.sql("select id from crm.conversacion_contacto where ambito = ? and telefono_normalizado = ?")
                .params(p.ambito(), telefono).query(UUID.class).optional();
        if (existente.isPresent()) return existente.get();
        UUID id = Uuid7.nuevo(reloj);
        jdbc.sql("""
                insert into crm.conversacion_contacto (id, ambito, telefono_normalizado, creado_en, actualizado_en)
                values (?, ?, ?, ?, ?)
                """).params(id, p.ambito(), telefono, JsonContrato.jdbcFecha(reloj.instant()), JsonContrato.jdbcFecha(reloj.instant())).update();
        return id;
    }

    public String exigirVinculo(IntegracionCredenciales.Permiso p, UUID cuenta, UUID conversacion, UUID vinculo, String proposito) {
        p.cuenta(cuenta);
        return jdbc.sql("""
                select c.telefono_normalizado from crm.conversacion_vinculo v
                join crm.conversacion_contacto c on c.id = v.contacto_id and c.ambito = v.ambito
                where v.id = ? and v.ambito = ? and v.account_id = ? and v.conversation_id = ?
                  and v.proposito = ? and v.expires_at > ?
                """).params(vinculo, p.ambito(), cuenta, conversacion, proposito, JsonContrato.jdbcFecha(reloj.instant()))
                .query(String.class).optional().orElseThrow(() -> new ErrorIntegracion(403, "vinculo_no_autorizado"));
    }

    @Transactional
    public JsonNode listar(IntegracionCredenciales.Permiso p, UUID cuenta, UUID conversacion, UUID vinculo,
            UUID evento, int limit, String cursor, boolean asistencia) {
        if (limit < 1 || limit > 100 || (cursor != null && cursor.length() > 2048)) throw new ErrorIntegracion(422, "paginacion_invalida");
        if (evento != null) p.evento(evento);
        String telefono = exigirVinculo(p, cuenta, conversacion, vinculo, asistencia ? "CONSULTAR_ASISTENCIA" : "CONSULTAR_REGISTRO");
        String contexto = p.ambito() + ":" + cuenta + ":" + vinculo + ":" + evento + ":" + asistencia;
        String despues = cursor == null ? "" : decodificar(cursor, contexto, p.huella());
        var resultados = c.json.createArrayNode();
        List<Asistente> visibles = asistentes.findByTelefonoNormalizado(telefono).stream()
                .filter(a -> p.eventos().contains(a.getEventoId()) && (evento == null || evento.equals(a.getEventoId())))
                .sorted(Comparator.comparing(a -> a.getId().toString())).toList();
        var filas = new java.util.ArrayList<Fila>();
        Set<UUID> sinMensajes = asistencia ? Set.of()
                : sinMensajes(visibles.stream().map(Asistente::getId).toList());
        for (Asistente a : visibles) {
            if (!asistencia) {
                ObjectNode item = c.json.createObjectNode().put("registro_id", a.getId().toString())
                        .put("evento_id", a.getEventoId().toString()).put("estado", a.getEstado().name())
                        .put("business_version", a.getVersionConversacion()).put("as_of", reloj.instant().toString());
                Boolean pago = pagoConfirmado(a.getId());
                if (pago != null) item.put("pago_confirmado", pago);
                // Spec 022: hay una orden esperando el pago (en plazo). Una imagen de la persona nunca la confirma.
                if (pagos.tienePagoPendiente(a.getId())) item.put("pago_pendiente", true);
                // Inscrita «sin recibir mensajes» (specs/021): el bot le ofrece ACEPTO para sumarse después.
                if (sinMensajes.contains(a.getId())) item.put("sin_mensajes", true);
                var dias = item.putArray("dias");
                jdbc.sql("select dia_evento_id from crm.inscripcion_dia where asistente_id = ? order by dia_evento_id")
                        .param(a.getId()).query(UUID.class).list().forEach(id -> dias.add(id.toString()));
                filas.add(new Fila(a.getId().toString(), item));
            } else {
                var detalles = jdbc.sql("""
                        select i.id, i.dia_evento_id, max(e.escaneado_en) verificada from crm.inscripcion_dia i
                        left join crm.escaneo e on e.asistente_id = i.asistente_id and e.dia_evento_id = i.dia_evento_id
                        where i.asistente_id = ? group by i.id, i.dia_evento_id order by i.id
                        """).param(a.getId()).query((rs, idx) -> {
                            var f = rs.getObject("verificada", OffsetDateTime.class);
                            ObjectNode item = c.json.createObjectNode().put("registro_id", a.getId().toString())
                                    .put("dia_id", rs.getObject("dia_evento_id", UUID.class).toString())
                                    .put("presente", f != null).put("as_of", reloj.instant().toString());
                            if (f == null) item.putNull("verified_at"); else item.put("verified_at", f.toInstant().toString());
                            return new Fila(rs.getObject("id", UUID.class).toString(), item);
                        }).list();
                filas.addAll(detalles);
            }
        }
        List<Fila> pagina = filas.stream().sorted(Comparator.comparing(Fila::clave))
                .filter(f -> f.clave().compareTo(despues) > 0).limit(limit + 1L).toList();
        pagina.stream().limit(limit).forEach(f -> resultados.add(f.item()));
        ObjectNode r = c.json.createObjectNode(); r.set("items", resultados);
        if (pagina.size() > limit) r.put("next_cursor", codificar(pagina.get(limit - 1).clave(), contexto, p.huella()));
        else r.putNull("next_cursor");
        auditoria.registrar(p.actor(), "CONVERSACION_LECTURA", "VINCULO", vinculo, asistencia ? "ASISTENCIA" : "REGISTRO", null);
        return r;
    }

    /**
     * Quiénes de estas personas se inscribieron «sin recibir mensajes» (specs/021): tienen un consentimiento no
     * aceptado y ninguno aceptado y vigente. Una sola consulta para todas, no una por registro.
     */
    private Set<UUID> sinMensajes(List<UUID> asistentes) {
        if (asistentes.isEmpty()) {
            return Set.of();
        }
        return new java.util.HashSet<>(jdbc.sql("""
                select asistente_id from crm.consentimiento where asistente_id in (:ids)
                group by asistente_id
                having sum(case when aceptado = false then 1 else 0 end) > 0
                   and sum(case when aceptado = true and revocado_en is null then 1 else 0 end) = 0
                """).param("ids", asistentes).query(UUID.class).list());
    }

    /**
     * Lo que dicen los pagos de este registro, de Hotmart o del CRM (spec 012, FR-012; spec 018): {@code true} si alguno está confirmado;
     * {@code false} si no y alguna fue anulada (reembolso, contracargo, cancelación); {@code null} (el campo no
     * viaja) si el registro no viene de una compra o está pendiente: un gratuito nunca lo lleva. Es un hecho del
     * CRM que el bot lee para fijar PAGO_CONFIRMADO (o volver a CHECKOUT); la IA no lo decide.
     */
    private Boolean pagoConfirmado(UUID asistente) {
        return pagos.hechoDePago(asistente).orElse(null);
    }

    private record Fila(String clave, JsonNode item) { }
    private String codificar(String clave, String contexto, String secreto) {
        String firma = JsonContrato.sha256(secreto + ":" + contexto + ":" + clave);
        return Base64.getUrlEncoder().withoutPadding().encodeToString((clave + ":" + firma).getBytes(StandardCharsets.UTF_8));
    }
    private String decodificar(String cursor, String contexto, String secreto) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] partes = raw.split(":", -1);
            if (partes.length != 2 || !UUID.fromString(partes[0]).toString().equals(partes[0])) throw new IllegalArgumentException();
            String firma = JsonContrato.sha256(secreto + ":" + contexto + ":" + partes[0]);
            if (!MessageDigest.isEqual(firma.getBytes(StandardCharsets.UTF_8), partes[1].getBytes(StandardCharsets.UTF_8))) throw new IllegalArgumentException();
            return partes[0];
        } catch (IllegalArgumentException e) { throw new ErrorIntegracion(422, "cursor_invalido"); }
    }
}
