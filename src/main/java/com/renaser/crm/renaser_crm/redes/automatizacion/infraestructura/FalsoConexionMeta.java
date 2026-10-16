package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Meta de mentira para dev y pruebas (principio VI): no sale a la red. Un token es válido salvo que empiece por
 * {@code invalido} (o se haya marcado con {@link #invalidar}). Un token de System User que empieza por {@code sin}
 * no ve ninguna cuenta; cualquier otro ve dos Páginas, la primera con Instagram vinculado.
 */
public class FalsoConexionMeta implements ConexionMeta {

    private final Set<String> invalidas = ConcurrentHashMap.newKeySet();
    private final Set<String> suscritas = ConcurrentHashMap.newKeySet();

    public void invalidar(String credencial) {
        invalidas.add(credencial);
    }

    /** Para las pruebas: olvida lo invalidado y lo suscrito. */
    public void restablecer() {
        invalidas.clear();
        suscritas.clear();
    }

    /** Ids de las Páginas a las que se suscribió la app. */
    public Set<String> suscritas() {
        return new HashSet<>(suscritas);
    }

    @Override
    public List<CuentaDelToken> cuentas(String red, String tokenSistema) {
        if (tokenSistema == null || tokenSistema.startsWith("invalido") || invalidas.contains(tokenSistema)) {
            throw new FalloMeta("Meta dice que el token venció o ya no tiene permiso (190). Pega uno nuevo.");
        }
        if (tokenSistema.startsWith("sin")) return List.of();
        CuentaDelToken ig = new CuentaDelToken("INSTAGRAM", "17841400000000001", "renaser_ig", "1055550000000001",
                "Renaser Consulting", "pagina-1-xxxxxxxxxxxxxxxx");
        CuentaDelToken fb1 = new CuentaDelToken("FACEBOOK", "1055550000000001", "Renaser Consulting",
                "1055550000000001", "Renaser Consulting", "pagina-1-xxxxxxxxxxxxxxxx");
        CuentaDelToken fb2 = new CuentaDelToken("FACEBOOK", "1055550000000002", "Escuela Renaser", "1055550000000002",
                "Escuela Renaser", "pagina-2-xxxxxxxxxxxxxxxx");
        return "INSTAGRAM".equals(red) ? List.of(ig) : List.of(fb1, fb2);
    }

    /** Un token que empieza por {@code lectura} no tiene permisos de mensajería; uno que empieza por {@code mudo}, no dice nada. */
    @Override
    public Optional<List<String>> permisos(String tokenSistema) {
        if (tokenSistema.startsWith("mudo")) return Optional.empty();
        if (tokenSistema.startsWith("lectura")) return Optional.of(List.of("instagram_basic", "pages_show_list"));
        return Optional.of(List.of("instagram_basic", "instagram_manage_comments", "instagram_manage_messages",
                "pages_show_list", "pages_read_engagement", "pages_manage_metadata", "pages_messaging",
                "pages_manage_engagement"));
    }

    @Override
    public EstadoToken verificar(String red, String idExterno, String tokenPagina) {
        if (invalidas.contains(tokenPagina) || tokenPagina.startsWith("invalido")) {
            return new EstadoToken(false, "Meta dice que el token ya no sirve (190).");
        }
        return new EstadoToken(true, null);
    }

    @Override
    public boolean suscribirWebhooks(String paginaId, String tokenPagina) {
        suscritas.add(paginaId);
        return true;
    }
}
