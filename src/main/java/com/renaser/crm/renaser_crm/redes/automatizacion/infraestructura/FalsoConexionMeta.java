package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Meta de mentira para dev y pruebas (principio VI): no sale a la red. Una credencial es válida salvo que
 * empiece por {@code invalida} (o se haya marcado con {@link #invalidar}); una que empieza por {@code corta}
 * vence en 3 días, para probar la renovación.
 */
public class FalsoOAuthMeta implements OAuthMeta {

    private final Clock reloj;
    private final Set<String> invalidas = ConcurrentHashMap.newKeySet();
    private final Set<String> suscritas = ConcurrentHashMap.newKeySet();

    public FalsoOAuthMeta(Clock reloj) {
        this.reloj = reloj;
    }

    public void invalidar(String credencial) {
        invalidas.add(credencial);
    }

    public Set<String> suscritas() {
        return new HashSet<>(suscritas);
    }

    @Override
    public String urlAutorizacion(String red, String estado) {
        return "https://meta.falso/oauth/" + red.toLowerCase() + "?state=" + estado;
    }

    @Override
    public List<CuentaAutorizada> canjear(String red, String codigo) {
        if (codigo == null || codigo.isBlank() || codigo.startsWith("malo")) throw new FalloOAuth("Meta no aceptó el permiso.");
        return List.of(new CuentaAutorizada(red, "fake-" + red.toLowerCase() + "-" + codigo, "cuenta_" + codigo,
                "larga-" + codigo + "-xxxxxxxxxxxxxxxx", reloj.instant().plus(Duration.ofDays(58))));
    }

    @Override
    public CuentaAutorizada ampliar(String red, String idExterno, String usuario, String credencial) {
        return new CuentaAutorizada(red, idExterno, usuario, "ampliada-" + credencial, reloj.instant().plus(Duration.ofDays(58)));
    }

    @Override
    public EstadoToken depurar(String red, String credencial) {
        if (invalidas.contains(credencial) || credencial.startsWith("invalida")) {
            return new EstadoToken(false, null, List.of(), "Meta dice que la clave ya no sirve (190).");
        }
        var vence = credencial.startsWith("corta") ? reloj.instant().plus(Duration.ofDays(3))
                : reloj.instant().plus(Duration.ofDays(50));
        return new EstadoToken(true, vence,
                List.of("instagram_manage_comments", "instagram_manage_messages", "pages_messaging"), null);
    }

    @Override
    public boolean suscribirWebhooks(String red, String idExterno, String credencial) {
        suscritas.add(red + ":" + idExterno);
        return true;
    }
}
