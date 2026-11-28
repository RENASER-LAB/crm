package com.renaser.crm.renaser_crm.citas.infraestructura;

import com.renaser.crm.renaser_crm.citas.aplicacion.CalendarioDeResponsable;
import com.renaser.crm.renaser_crm.citas.aplicacion.CifradoDeGoogle;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

/**
 * Google Calendar apagado por defecto. {@code renaser.google.modo}: {@code apagado} (nada se conecta), {@code real} (HTTP contra Google; exige
 * {@code client-id}, {@code client-secret}, {@code redirect-uri} y {@code clave-cifrado}) o {@code fake} (pruebas y demo).
 */
@Configuration
public class GoogleConfig {

    @Bean
    CalendarioDeResponsable calendarioDeResponsable(@Value("${renaser.google.modo:apagado}") String modo,
                                                    @Value("${renaser.google.client-id:}") String clienteId,
                                                    @Value("${renaser.google.client-secret:}") String secreto,
                                                    @Value("${renaser.google.redirect-uri:}") String redirigir, ObjectMapper json) {
        return switch (modo) {
            case "fake" -> new CalendarioFalso();
            case "real" -> {
                if (clienteId.isBlank() || secreto.isBlank() || redirigir.isBlank()) {
                    throw new IllegalStateException("renaser.google.modo=real exige client-id, client-secret y redirect-uri.");
                }
                yield new GoogleCalendarHttp(clienteId, secreto, redirigir, json);
            }
            default -> new CalendarioApagado();
        };
    }

    @Bean
    CifradoDeGoogle cifradoDeGoogle(@Value("${renaser.google.clave-cifrado:}") String clave) {
        // Sin clave se usa una temporal: lo cifrado no sobrevive a un reinicio y el calendario pide reconectar.
        if (clave == null || clave.isBlank()) {
            byte[] azar = new byte[32];
            new java.security.SecureRandom().nextBytes(azar);
            return new CifradoDeGoogle(java.util.Base64.getEncoder().encodeToString(azar));
        }
        return new CifradoDeGoogle(clave);
    }
}
