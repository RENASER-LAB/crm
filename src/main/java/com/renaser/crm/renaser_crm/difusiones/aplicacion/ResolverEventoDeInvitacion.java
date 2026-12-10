package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import com.renaser.crm.renaser_crm.invitaciones.OfertaDeInvitacion;
import com.renaser.crm.renaser_crm.invitaciones.OfertaDeInvitacion.Oferta;
import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * La plantilla {@code invitacion_evento} invita a un evento: pide el evento (409 {@code evento_requerido} si falta) y que
 * tenga campaña ACTIVA con código y un día por delante, con las mismas reglas y mensajes de las invitaciones (spec 034).
 * Con cualquier otra plantilla no hace nada.
 */
@Service
public class ResolverEventoDeInvitacion {

    private final OfertaDeInvitacion ofertas;
    private final Clock reloj;

    public ResolverEventoDeInvitacion(OfertaDeInvitacion ofertas, Clock reloj) {
        this.ofertas = ofertas;
        this.reloj = reloj;
    }

    public static boolean esInvitacion(String plantilla) {
        return TextoDeInvitacion.PLANTILLA.equals(plantilla);
    }

    /**
     * @return la oferta del evento si la plantilla es {@code invitacion_evento}; vacío si es otra
     * @throws RechazoConCodigoException    409 {@code evento_requerido}, {@code sin_campana_activa} o {@code sin_dia}
     * @throws RecursoNoEncontradoException 404 si el evento no existe
     */
    public Optional<Oferta> de(PedidoDeDifusion pedido) {
        if (!esInvitacion(pedido.plantilla())) {
            return Optional.empty();
        }
        if (pedido.eventoId() == null) {
            throw new RechazoConCodigoException(409, "evento_requerido",
                    "La plantilla " + TextoDeInvitacion.PLANTILLA + " invita a un evento: elige cuál.");
        }
        try {
            return Optional.of(ofertas.de(pedido.eventoId(), null, reloj.instant()));
        } catch (OfertaDeInvitacion.SinOferta e) {
            if (e.codigo().equals("evento_no_encontrado")) {
                throw new RecursoNoEncontradoException("Evento no encontrado");
            }
            throw new RechazoConCodigoException(409, e.codigo(), e.getMessage());
        }
    }
}
