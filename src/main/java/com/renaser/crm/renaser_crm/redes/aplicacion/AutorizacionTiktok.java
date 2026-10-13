package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.util.List;

import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.TokensTiktok;

/**
 * El inicio de sesión con TikTok y los permisos de la cuenta (specs/007, research R2, R3 y R5). Real
 * ({@code TiktokApi}, sobre {@code ClienteTiktok}), falso ({@code TiktokFalso}) o sin app
 * ({@code TiktokSinApp}), según {@code renaser.redes.tiktok.modo}.
 *
 * <p>Ninguna operación toca la cuenta de TikTok: solo el permiso que tiene el CRM (FR-017). Los fallos son
 * {@link FalloTiktok}, sin secretos en el mensaje.
 */
public interface AutorizacionTiktok {

    /** Los cuatro permisos que pide el CRM, y ninguno más (FR-002). */
    List<String> PERMISOS = List.of("user.info.basic", "user.info.profile", "user.info.stats", "video.list");

    /**
     * Si se puede hablar con TikTok (real o falso). Sin la app, o con {@code modo=apagado}, {@code false}: el
     * estado dice {@code app: FALTA} y nada intenta conectar (FR-013). No llama a TikTok.
     */
    default boolean disponible() {
        return true;
    }

    /**
     * La URL a la que la consola manda al navegador para autorizar: la de TikTok con {@code client_key},
     * los {@link #PERMISOS}, {@code redirect_uri}, {@code state} y {@code response_type=code} [F1]. En el
     * falso, la propia dirección de vuelta con un código ficticio.
     */
    String urlAutorizacion(String state);

    /** Canjea el código de la vuelta por los permisos de la cuenta ({@code grant_type=authorization_code}). */
    TokensTiktok canjear(String codigo);

    /**
     * Renueva el permiso de acceso con el de renovación ({@code grant_type=refresh_token}). El de renovación
     * que devuelve puede ser otro: hay que guardar siempre el nuevo [F2].
     *
     * @throws FalloTiktok.Reconectar si TikTok rechaza el de renovación (caducó o se retiró)
     */
    TokensTiktok renovar(String renovacion);

    /** Retira en TikTok el permiso del CRM ({@code /v2/oauth/revoke/}), al desconectar. */
    void retirar(String acceso);
}
