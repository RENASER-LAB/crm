package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;

/**
 * La credencial de servicio con que el portero llama al CRM ({@code PORTERO_SERVICIO_TOKEN} en el portero,
 * {@code renaser.redes.automatizacion.servicio-token} aquí). Comparación en tiempo constante; sin credencial
 * configurada, el catálogo y el sobre quedan cerrados.
 */
@Component
public class CredencialPortero {

    private final byte[] esperada;

    public CredencialPortero(AutomatizacionProperties propiedades) {
        String t = propiedades.servicioToken();
        this.esperada = t == null || t.isBlank() ? null : t.strip().getBytes(StandardCharsets.UTF_8);
    }

    /** @throws ErroresRedes.NoAutorizado 401 si no hay cabecera; 403 si no vale o el CRM no tiene credencial. */
    public void exigir(String cabecera) {
        if (cabecera == null || !cabecera.regionMatches(true, 0, "Bearer ", 0, 7)) throw new ErroresRedes.NoAutorizado(401);
        if (esperada == null) throw new ErroresRedes.NoAutorizado(403);
        byte[] dada = cabecera.substring(7).strip().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(esperada, dada)) throw new ErroresRedes.NoAutorizado(403);
    }
}
