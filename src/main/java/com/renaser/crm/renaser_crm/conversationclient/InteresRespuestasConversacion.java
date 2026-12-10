package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.difusiones.RespuestasDeDifusion;
import com.renaser.crm.renaser_crm.interesados.RespuestasDeInteres;
import com.renaser.crm.renaser_crm.interesados.RespuestasDeInteres.Respuesta;
import com.renaser.crm.renaser_crm.interesados.RespuestasDeInteres.Resultado;
import com.renaser.crm.renaser_crm.invitaciones.RespuestasDeInvitacion;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo que la persona contestó al mensaje de interés de la landing (specs/026), informado por el servicio de conversación
 * por la cola ordenada de integración: {@code type interes.respuesta}, {@code SI} o {@code NO}. Recibe, valida el sobre y
 * deduplica por {@code event_id} (el resultado se guarda con el efecto, como las atribuciones); la regla es de
 * {@link RespuestasDeInteres}.
 */
@Service
public class InteresRespuestasConversacion {
    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final RespuestasDeInteres respuestas;
    private final RespuestasDeInvitacion invitaciones;
    private final RespuestasDeDifusion difusiones;
    private final Clock reloj;

    public InteresRespuestasConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            RespuestasDeInteres respuestas, RespuestasDeInvitacion invitaciones, RespuestasDeDifusion difusiones,
            Clock reloj) {
        this.difusiones = difusiones;
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.respuestas = respuestas;
        this.invitaciones = invitaciones; this.reloj = reloj;
    }

    @Transactional
    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        if (!n.path("type").asString().equals("interes.respuesta") || !n.path("entity_type").asString().equals("interes_mensaje")) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        JsonNode d = n.path("payload");
        c.campos(d, Set.of("subject_ref", "interes_mensaje_id", "respuesta"), Set.of("evento_id"));
        JsonNode s = d.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        UUID mensaje = c.id(d, "interes_mensaje_id", true);
        if (!mensaje.equals(c.id(n, "entity_id", true))) throw new ErrorIntegracion(422, "entidad_incoherente");
        Respuesta respuesta = respuestaDe(c.texto(d, "respuesta", 2));
        // El bot serializa «sin evento» como evento_id: null (el contrato lo declara opcional): null es ausente.
        if (d.hasNonNull("evento_id")) p.evento(c.id(d, "evento_id", true));

        coordinacion.bloquear(p.ambito());
        String hash = c.hash(n);
        var guardado = jdbc.sql("select request_hash, resultado_json, account_id from crm.interes_respuesta_evento where ambito = ? and event_id = ?")
                .params(p.ambito(), evento).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
        if (guardado.isPresent()) return guardado.get();

        // Una invitación a un evento (spec 034) usa este mismo aviso: su id es el interes_mensaje_id.
        String telefono = c.telefono(s, "interlocutor");
        long version = c.revision(n, "entity_version");
        Resultado resultado = switch (invitaciones.responder(mensaje, telefono, respuesta == Respuesta.SI, p::alcanza, version)) {
            case APLICADO -> Resultado.APLICADO;
            case IGNORADO -> Resultado.IGNORADO;
            case NO_ES_INVITACION -> switch (difusiones.responder(mensaje, telefono, respuesta == Respuesta.SI, p::alcanza, version)) {
                // Una difusión con evento (spec 046) usa este mismo aviso: su id es el id del envío.
                case APLICADO -> Resultado.APLICADO;
                case IGNORADO -> Resultado.IGNORADO;
                case NO_ES_DIFUSION -> respuestas.responder(mensaje, telefono, respuesta, p::alcanza, version);
            };
        };
        // El bot valida esta respuesta con el contrato de las observaciones (APLICADO|RECHAZADO|CONFLICTO|INTERVENCION y
        // una revisión): un aviso que no cambió nada (mensaje desconocido, de otro celular o de una versión vieja) también
        // es «aplicado», con la razón «ignorado», para que el bot lo dé por entregado y no lo reintente.
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString()).put("estado", "APLICADO")
                .put("revision", c.revision(n, "entity_version"));
        if (resultado == Resultado.IGNORADO) r.put("reason", "ignorado");
        jdbc.sql("""
                insert into crm.interes_respuesta_evento (ambito, event_id, account_id, request_hash, interes_mensaje_id,
                respuesta, estado, resultado_json, creado_en) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(p.ambito(), evento, cuenta, hash, mensaje, respuesta.name(), resultado.name(),
                        c.json.writeValueAsString(r), JsonContrato.jdbcFecha(reloj.instant())).update();
        return r;
    }

    @Transactional(readOnly = true)
    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID evento, UUID cuenta) {
        p.cuenta(cuenta);
        return jdbc.sql("select resultado_json from crm.interes_respuesta_evento where ambito = ? and event_id = ? and account_id = ?")
                .params(p.ambito(), evento, cuenta).query((rs, i) -> c.json.readTree(rs.getString(1)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "respuesta_no_visible"));
    }

    private static Respuesta respuestaDe(String texto) {
        try {
            return Respuesta.valueOf(texto);
        } catch (IllegalArgumentException e) {
            throw new ErrorIntegracion(422, "contrato_invalido");
        }
    }
}
