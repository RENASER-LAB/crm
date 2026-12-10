package com.renaser.crm.renaser_crm.difusiones;

import com.renaser.crm.renaser_crm.difusiones.infraestructura.DifusionesJdbc;
import java.time.Clock;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/**
 * La puerta del módulo para los demás: lo único que {@code conversationclient} necesita para anotar si la persona dijo
 * «Sí, inscribirme» o «Ahora no» a una difusión con la plantilla {@code invitacion_evento} (FR-015, FR-018). Es el mismo
 * mecanismo de {@code RespuestasDeInvitacion}: el bot informa con el aviso {@code interes.respuesta} y el
 * {@code interes_mensaje_id} es el id del envío (la {@code Idempotency-Key} con que se pidió).
 */
@Component
public class RespuestasDeDifusion {

    public enum Resultado { NO_ES_DIFUSION, APLICADO, IGNORADO }

    private final DifusionesJdbc jdbc;
    private final Clock reloj;

    public RespuestasDeDifusion(DifusionesJdbc jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    /**
     * @param telefonoDelSujeto quien contestó según el canal (E.164 con «+»); si no es la persona del envío, se ignora
     * @param version           la {@code entity_version} del aviso: gana la más alta
     * @param alcanza           los eventos que la credencial del bot puede tocar
     */
    public Resultado responder(UUID envioId, String telefonoDelSujeto, boolean dijoSi, Predicate<UUID> alcanza, long version) {
        var envio = jdbc.paraResponder(envioId);
        if (envio.isEmpty()) {
            return Resultado.NO_ES_DIFUSION;
        }
        var e = envio.get();
        if (e.eventoId() == null || !e.telefono().equals(telefonoDelSujeto) || !alcanza.test(e.eventoId())
                || (e.version() != null && version <= e.version())) {
            return Resultado.IGNORADO;
        }
        jdbc.anotarRespuesta(envioId, dijoSi ? "SI" : "NO", version, reloj.instant());
        return Resultado.APLICADO;
    }
}
