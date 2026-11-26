package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;

/**
 * Rechazar una captura con un motivo corto (spec 042, R22, A-Q7): la orden no cambia y el bot le pide a la persona otra captura o los datos del
 * pago. Queda quién la rechazó y por qué.
 */
@Service
public class RechazarCapturaDePago {

    static final int MOTIVO_MAXIMO = 200;

    private final CapturasDelBot capturas;
    private final AuditoriaService auditoria;

    public RechazarCapturaDePago(CapturasDelBot capturas, AuditoriaService auditoria) {
        this.capturas = capturas;
        this.auditoria = auditoria;
    }

    public ValidarCapturaDePago.Validacion rechazar(UUID capturaId, String motivo, String operador, String clave) {
        String limpio = motivo == null ? "" : motivo.strip();
        if (limpio.isEmpty() || limpio.length() > MOTIVO_MAXIMO) {
            throw new RechazoConCodigoException(422, "motivo_invalido", "El motivo es obligatorio y tiene hasta " + MOTIVO_MAXIMO + " caracteres.");
        }
        var captura = capturas.obtener(capturaId)
                .orElseThrow(() -> new RechazoConCodigoException(404, "captura_no_existe", "Esa captura no existe."));
        if (captura.estado() != CapturasDelBot.Estado.PENDIENTE) {
            return new ValidarCapturaDePago.Validacion(ValidarCapturaDePago.Resultado.YA_RESUELTA, null);
        }
        capturas.resolver(capturaId, CapturasDelBot.Estado.RECHAZADA, operador, limpio, clave);
        auditoria.registrar(operador, Acciones.PAGO_CAPTURA_RECHAZADA, "CAPTURA_PAGO", capturaId, limpio, "{\"captura\":\"" + capturaId + "\"}");
        return new ValidarCapturaDePago.Validacion(ValidarCapturaDePago.Resultado.RECHAZADA, null);
    }
}
