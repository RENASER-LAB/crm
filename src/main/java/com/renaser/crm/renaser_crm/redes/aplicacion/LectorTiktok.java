package com.renaser.crm.renaser_crm.redes.aplicacion;

import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PaginaVideos;
import com.renaser.crm.renaser_crm.redes.aplicacion.TiposTiktok.PerfilTiktok;

/**
 * Lo que el CRM lee de la cuenta de TikTok conectada (specs/007, research R5, R8 y R9). Solo lectura: no
 * hay ninguna operación que publique, comente o cambie algo en TikTok (FR-017). Real ({@code TiktokApi}),
 * falso ({@code TiktokFalso}) o sin app ({@code TiktokSinApp}), según {@code renaser.redes.tiktok.modo}.
 *
 * <p>Cada operación recibe el permiso de acceso vigente, en claro y solo en memoria: lo da
 * {@code ConexionesTiktok}, que lo renueva si hace falta. Un permiso que TikTok ya no acepta es
 * {@link FalloTiktok.Reconectar} con {@code access_token_invalid}: quien llama renueva una vez y repite.
 */
public interface LectorTiktok {

    /** El perfil con sus cifras de ahora ({@code GET /v2/user/info/}). */
    PerfilTiktok perfil(String acceso);

    /**
     * Una página de los vídeos públicos, de más nuevo a más viejo ({@code POST /v2/video/list/}).
     *
     * @param cursor nulo para la primera página; si no, el {@link PaginaVideos#cursor()} de la anterior
     * @param maximo cuántos en esta página; TikTok no da más de 20 [F4]
     */
    PaginaVideos videos(String acceso, Long cursor, int maximo);
}
