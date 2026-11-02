package com.renaser.crm.renaser_crm.interesados.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Las reglas 1 a 9 de la spec 026 que dependen de datos, sin base ni Spring: recibe lo que se sabe de cada interesado y
 * devuelve la decisión. Quien llama (el caso de uso) lee los datos y aplica la decisión.
 *
 * <p>La regla 1 (un interesado por celular y evento) y la 9 (nunca dos veces el mismo evento) las da la forma de los
 * datos: una fila por par y solo {@code ESPERANDO} llega aquí.
 */
public final class ReglasDeInteres {

    private ReglasDeInteres() {
    }

    /**
     * Lo que se sabe de un interesado que espera.
     *
     * @param inscrito        ya hay un asistente de ese celular en el evento
     * @param asistenteEnBaja ese asistente pidió la baja
     * @param vigente         el evento está publicado y tiene algún día con el registro abierto
     * @param campanaCodigo   la campaña por la que se ofrece; nula si el evento no tiene una activa
     * @param precio          «S/ 30.00» o nulo si es gratuito
     * @param cuentaId        el número que atiende el evento (orden 0); nulo = el principal
     * @param inicioDelDia    el día que se dice en el mensaje (el elegido, o el próximo abierto)
     */
    public record Hechos(Interesado interesado, String eventoNombre, boolean inscrito, boolean asistenteEnBaja,
                         boolean vigente, String campanaCodigo, String precio, UUID cuentaId,
                         LocalDateTime inicioDelDia) {
    }

    /** Un interesado que sale del camino sin mensaje. */
    public record Cierre(UUID interesadoId, EstadoInteresado estado, String motivo) {
    }

    /** Todos los eventos pendientes de un mismo número: van en un solo mensaje (regla 3). */
    public record Oferta(UUID cuentaId, List<Hechos> eventos) {
    }

    public record Decision(List<Cierre> cierres, List<Oferta> ofertas) {
    }

    /** Si ya se superó el tope de un mensaje cada 24 h por persona y por número (regla 8). */
    @FunctionalInterface
    public interface Tope {
        boolean alcanzado(UUID cuentaId);
    }

    /** Regla 2: se espera al plazo desde la última actividad en cualquier landing. */
    public static boolean terminoDeLlenar(Instant ultimaActividad, Instant ahora, Duration plazo) {
        return !ultimaActividad.plus(plazo).isAfter(ahora);
    }

    public static Decision decidir(List<Hechos> filas, boolean suprimido, Tope tope) {
        List<Cierre> cierres = new ArrayList<>();
        Map<Optional<UUID>, List<Hechos>> porNumero = new LinkedHashMap<>();
        for (Hechos h : filas) {
            Optional<Cierre> cierre = cierreDe(h, suprimido);
            if (cierre.isPresent()) {
                cierres.add(cierre.get());
            } else {
                porNumero.computeIfAbsent(Optional.ofNullable(h.cuentaId()), k -> new ArrayList<>()).add(h);
            }
        }
        List<Oferta> ofertas = new ArrayList<>();
        porNumero.forEach((cuenta, eventos) -> {
            if (!tope.alcanzado(cuenta.orElse(null))) {
                ofertas.add(new Oferta(cuenta.orElse(null), eventos));
            }
        });
        return new Decision(cierres, ofertas);
    }

    /** Regla 5: quedan fuera el que ya no hace falta. Vacío = sigue pendiente. */
    private static Optional<Cierre> cierreDe(Hechos h, boolean suprimido) {
        UUID id = h.interesado().id();
        if (suprimido || h.asistenteEnBaja()) {
            return Optional.of(new Cierre(id, EstadoInteresado.SUPRIMIDO, "baja"));
        }
        if (h.inscrito()) {
            return Optional.of(new Cierre(id, EstadoInteresado.INSCRITO, "registrado"));
        }
        if (!h.vigente()) {
            return Optional.of(new Cierre(id, EstadoInteresado.VENCIDO, "evento_no_vigente"));
        }
        if (h.campanaCodigo() == null) {
            return Optional.of(new Cierre(id, EstadoInteresado.VENCIDO, "sin_campana"));
        }
        return Optional.empty();
    }
}
