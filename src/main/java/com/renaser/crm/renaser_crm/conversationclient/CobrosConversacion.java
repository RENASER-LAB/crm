package com.renaser.crm.renaser_crm.conversationclient;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.Cobros;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code POST /cobros}: la instrucción de pago de una persona inscrita, para el botón de pago del bot (specs/018).
 * Igual que una operación: solo con un vínculo vigente y para un registro de ese mismo teléfono.
 */
@Service
public class CobrosConversacion {

    private final JsonContrato c;
    private final ConsultasConversacion consultas;
    private final AsistenteRepository asistentes;
    private final Cobros cobros;

    public CobrosConversacion(JsonContrato c, ConsultasConversacion consultas, AsistenteRepository asistentes,
                              Cobros cobros) {
        this.c = c;
        this.consultas = consultas;
        this.asistentes = asistentes;
        this.cobros = cobros;
    }

    @Transactional
    public JsonNode instruccion(IntegracionCredenciales.Permiso p, JsonNode n) {
        JsonNode s = n.path("subject_ref");
        String telefono = consultas.exigirVinculo(p, c.id(s, "account_id", true), c.id(s, "conversation_id", true),
                c.id(n, "vinculo_id", true), "OPERACION");
        UUID registro = c.id(n, "registro_id", false);
        Asistente a = asistentes.findById(registro).filter(x -> x.getTelefonoNormalizado().equals(telefono))
                .orElseThrow(() -> new ErrorIntegracion(404, "registro_no_visible"));
        p.evento(a.getEventoId());
        // Con varias ofertas distintas la persona elige una (specs/021); sin elección, la que resuelve el CRM.
        // Cómo va a pagar decide cuánto dura su reserva (specs/023): LINK = Yape o tarjeta, CIP = PagoEfectivo.
        Cupos.Medio medio = n.hasNonNull("medio_pago") ? medio(n.path("medio_pago").asString()) : Cupos.Medio.LINK;
        Cobros.InstruccionDePago i = n.hasNonNull("campana_id")
                ? cobros.instruccionPara(registro, c.id(n, "campana_id", false), medio)
                : cobros.instruccionPara(registro, medio);
        ObjectNode r = c.json.createObjectNode().put("estado", i.estado());
        if (i.lista()) {
            r.put("codigo", i.codigo()).put("texto", i.texto()).put("vence_en", i.venceEn().toString())
                    .put("monto", i.monto().toPlainString()).put("moneda", i.moneda());
        }
        if ("SIN_CUPO".equals(i.estado())) {
            // El bot arma el mensaje con esto: nombre, campaña llena y otras campañas del evento con lugar.
            r.put("nombre", i.nombre()).put("campana", i.campana()).put("primera", i.primera());
            var alternativas = r.putArray("alternativas");
            i.alternativas().forEach(alternativas::add);
        }
        return r;
    }

    private static Cupos.Medio medio(String valor) {
        try {
            return Cupos.Medio.valueOf(valor);
        } catch (IllegalArgumentException e) {
            throw new ErrorIntegracion(422, "medio_pago_invalido");
        }
    }
}
