package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

/**
 * El {@code state} del inicio de sesión con TikTok (specs/007, T023, research R2): lo único que protege la
 * dirección de vuelta pública, {@code /api/redes/tiktok/callback}.
 *
 * <ul>
 *   <li>se crea cuando alguien pulsa «Conectar TikTok» en la consola, detrás de la clave del panel: 32 bytes
 *       aleatorios en base64url, con quién lo pidió y a qué hora;</li>
 *   <li>es de <b>un solo uso</b>: {@link #consumir} lo borra, valga o no;</li>
 *   <li>vive {@link #VIDA 10 minutos};</li>
 *   <li>hay como mucho {@value #MAXIMO} a la vez: al crear uno se borran los caducados y, si aun así no cabe,
 *       el más viejo.</li>
 * </ul>
 *
 * <p>En memoria: la aplicación corre en una sola instancia (como {@link CacheRedes}). Un reinicio en esos 10
 * minutos solo obliga a pulsar «Conectar» otra vez. El {@code state} no es un secreto de TikTok, pero tampoco
 * se registra ni sale en {@link #toString()}: quien lo tenga puede terminar una conexión.
 */
@Component
public class EstadosDeVuelta {

    /** FR-004. */
    public static final Duration VIDA = Duration.ofMinutes(10);
    /** Como mucho estos a la vez (research R2). */
    public static final int MAXIMO = 20;
    static final int BYTES = 32;

    /**
     * Lo guardado con cada {@code state} (data-model §6).
     *
     * @param staffUsuario quién pulsó «Conectar»; va a la auditoría como {@code consola:<staffUsuario>}
     */
    public record EstadoVuelta(String staffUsuario, Instant creadoEn) {
    }

    private final Clock reloj;
    private final SecureRandom azar = new SecureRandom();
    /** En el orden en que se crearon: el primero es el más viejo. */
    private final Map<String, EstadoVuelta> estados = new LinkedHashMap<>();

    public EstadosDeVuelta(Clock reloj) {
        this.reloj = reloj;
    }

    /** Un {@code state} nuevo para {@code staffUsuario}. */
    public synchronized String crear(String staffUsuario) {
        Instant ahora = reloj.instant();
        estados.values().removeIf(e -> caducado(e, ahora));
        Iterator<String> masViejos = estados.keySet().iterator();
        while (estados.size() >= MAXIMO && masViejos.hasNext()) {
            masViejos.next();
            masViejos.remove();
        }
        byte[] bytes = new byte[BYTES];
        azar.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        estados.put(state, new EstadoVuelta(staffUsuario, ahora));
        return state;
    }

    /**
     * Lo guardado con ese {@code state}, si lo creó el CRM y no ha caducado. Siempre lo borra: un {@code state}
     * no se puede usar dos veces, ni siquiera si la primera vez había caducado.
     */
    public synchronized Optional<EstadoVuelta> consumir(String state) {
        if (state == null || state.isEmpty()) return Optional.empty();
        EstadoVuelta estado = estados.remove(state);
        if (estado == null || caducado(estado, reloj.instant())) return Optional.empty();
        return Optional.of(estado);
    }

    /** Cuántos hay guardados, caducados incluidos. Para las pruebas. */
    synchronized int guardados() {
        return estados.size();
    }

    private static boolean caducado(EstadoVuelta estado, Instant ahora) {
        return !ahora.isBefore(estado.creadoEn().plus(VIDA));
    }

    /** Sin ningún {@code state}. */
    @Override
    public String toString() {
        return "EstadosDeVuelta[vida=" + VIDA + ", maximo=" + MAXIMO + "]";
    }
}
