package com.renaser.crm.renaser_crm.interesados.aplicacion;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Ventana deslizante en memoria: cuántas peticiones acepta una clave (una IP, un celular) en la ventana. Frena el abuso del
 * endpoint público (AC-15); con varias instancias cada una cuenta las suyas, que para frenar abuso alcanza.
 */
@Component
public class LimiteDePeticiones {

    /** Se limpia cuando hay tantas claves distintas, para que la memoria no crezca sin fin. */
    private static final int CLAVES_PARA_LIMPIAR = 10_000;

    private final Map<String, Deque<Instant>> porClave = new ConcurrentHashMap<>();
    private final InteresadosProperties propiedades;
    private final Clock reloj;

    public LimiteDePeticiones(InteresadosProperties propiedades, Clock reloj) {
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /** @return {@code false} si esa IP ya pidió demasiado en la ventana; si no, cuenta esta petición */
    public boolean permiteIp(String ip) {
        return admitir("ip:" + ip, propiedades.limiteIp());
    }

    public boolean permiteCelular(String telefono) {
        return admitir("tel:" + telefono, propiedades.limiteCelular());
    }

    private boolean admitir(String clave, int maximo) {
        Instant ahora = reloj.instant();
        Instant desde = ahora.minus(propiedades.ventanaLimites());
        if (porClave.size() > CLAVES_PARA_LIMPIAR) {
            porClave.values().removeIf(v -> sinVigentes(v, desde));
        }
        Deque<Instant> marcas = porClave.computeIfAbsent(clave, k -> new ArrayDeque<>());
        synchronized (marcas) {
            while (!marcas.isEmpty() && !marcas.peekFirst().isAfter(desde)) {
                marcas.pollFirst();
            }
            if (marcas.size() >= maximo) {
                return false;
            }
            marcas.addLast(ahora);
            return true;
        }
    }

    private static boolean sinVigentes(Deque<Instant> marcas, Instant desde) {
        synchronized (marcas) {
            return marcas.isEmpty() || !marcas.peekLast().isAfter(desde);
        }
    }
}
