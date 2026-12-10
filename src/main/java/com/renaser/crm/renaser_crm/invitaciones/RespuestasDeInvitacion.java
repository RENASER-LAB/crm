package com.renaser.crm.renaser_crm.invitaciones;

import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * La puerta del módulo para los demás: lo único que {@code conversationclient} necesita para anotar si la persona dijo
 * «Sí, inscribirme» o «Ahora no» a una invitación (AC-05). El bot informa esa respuesta con el mismo aviso de la spec 026
 * ({@code interes.respuesta}); el {@code interes_mensaje_id} de una invitación es el id de la invitación.
 */
@Component
public class RespuestasDeInvitacion {

    public enum Resultado { NO_ES_INVITACION, APLICADO, IGNORADO }

    private final InvitacionesJdbc jdbc;
    private final Clock reloj;

    public RespuestasDeInvitacion(InvitacionesJdbc jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    /**
     * @param telefonoDelSujeto quien contestó según el canal (E.164 con «+»); si no es el invitado, se ignora
     * @param version           la {@code entity_version} del aviso: gana la más alta
     * @param alcanza           los eventos que la credencial del bot puede tocar
     */
    public Resultado responder(UUID invitacionId, String telefonoDelSujeto, boolean dijoSi, Predicate<UUID> alcanza,
                               long version) {
        var invitacion = jdbc.paraResponder(invitacionId);
        if (invitacion.isEmpty()) {
            return Resultado.NO_ES_INVITACION;
        }
        var i = invitacion.get();
        if (!i.telefono().equals(telefonoDelSujeto) || !alcanza.test(i.eventoId())
                || (i.version() != null && version <= i.version())) {
            return Resultado.IGNORADO;
        }
        jdbc.anotarRespuesta(invitacionId, dijoSi ? "SI" : "NO", version, reloj.instant());
        return Resultado.APLICADO;
    }
}
