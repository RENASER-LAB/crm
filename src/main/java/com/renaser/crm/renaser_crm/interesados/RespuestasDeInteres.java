package com.renaser.crm.renaser_crm.interesados;

import com.renaser.crm.renaser_crm.interesados.aplicacion.RegistrarRespuestaDeInteres;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/** La puerta del módulo para los demás: lo único que {@code conversationclient} necesita de los interesados. */
@Component
public class RespuestasDeInteres {

    /** Lo que contestó la persona al mensaje de interés. */
    public enum Respuesta { SI, NO }

    public enum Resultado { APLICADO, IGNORADO }

    private final RegistrarRespuestaDeInteres respuestas;

    public RespuestasDeInteres(RegistrarRespuestaDeInteres respuestas) {
        this.respuestas = respuestas;
    }

    /**
     * @param telefonoDelSujeto quien contestó según el canal (E.164 con «+»)
     * @param version           {@code entity_version} del aviso: crece con cada respuesta y gana la más alta
     * @param alcanza           los eventos que la credencial del bot puede tocar
     */
    public Resultado responder(UUID mensajeId, String telefonoDelSujeto, Respuesta respuesta, Predicate<UUID> alcanza,
                              long version) {
        return respuestas.registrar(mensajeId, telefonoDelSujeto, respuesta, version, alcanza);
    }
}
