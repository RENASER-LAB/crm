package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/** El {@code state} de un solo uso de la vuelta de OAuth: 10 minutos, en memoria, ligado a la red. */
@Component
public class EstadosOAuth {

    static final Duration VIGENCIA = Duration.ofMinutes(10);

    private record Pendiente(String red, Instant hasta) {
    }

    private final Map<String, Pendiente> pendientes = new ConcurrentHashMap<>();
    private final SecureRandom azar = new SecureRandom();
    private final Clock reloj;

    public EstadosOAuth(Clock reloj) {
        this.reloj = reloj;
    }

    public String nuevo(String red) {
        limpiar();
        byte[] bytes = new byte[24];
        azar.nextBytes(bytes);
        String estado = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        pendientes.put(estado, new Pendiente(red, reloj.instant().plus(VIGENCIA)));
        return estado;
    }

    /** La red a la que pertenece, y lo gasta: un {@code state} no sirve dos veces. */
    public Optional<String> gastar(String estado) {
        if (estado == null) return Optional.empty();
        Pendiente p = pendientes.remove(estado);
        if (p == null || reloj.instant().isAfter(p.hasta())) return Optional.empty();
        return Optional.of(p.red());
    }

    private void limpiar() {
        Instant ahora = reloj.instant();
        pendientes.values().removeIf(p -> ahora.isAfter(p.hasta()));
    }
}
