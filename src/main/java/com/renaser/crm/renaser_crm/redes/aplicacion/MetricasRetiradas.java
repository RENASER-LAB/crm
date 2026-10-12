package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.util.List;
import java.util.Set;

/**
 * Las métricas que Meta retiró y que el CRM no pide nunca (specs/008, FR-033 y SC-010; la lista sale del
 * anexo de la spec, con la documentación oficial consultada el 12/10/2026). Pedir una retirada no da un 0:
 * Meta rechaza la llamada entera, y con ella las demás cifras del grupo.
 *
 * <p>{@code MetricasRetiradasTest} comprueba que ningún lector las pide. La única excepción escrita es la de
 * {@code profile_views} y {@code website_clicks} del Resumen de Instagram de la 006 (research R13), que esta
 * spec no toca a propósito.
 *
 * <p>Algunas familias enteras están retiradas ({@code page_impressions*}, {@code page_fans*}…): van como
 * prefijos, porque Meta retiró también todas sus variantes pagadas, virales y por edad o ciudad.
 */
public final class MetricasRetiradas {

    /**
     * Instagram, por publicación y por cuenta: {@code impressions} (lo publicado desde el 2/7/2024),
     * {@code video_views}, {@code plays}, {@code clips_replays_count} e
     * {@code ig_reels_aggregated_all_plays_count}, sustituidas por {@code views}; y, según el registro de
     * cambios de Instagram, {@code profile_views} y {@code website_clicks} de la cuenta (research R13).
     */
    public static final Set<String> INSTAGRAM = Set.of("impressions", "video_views", "plays", "clips_replays_count",
            "ig_reels_aggregated_all_plays_count", "profile_views", "website_clicks");

    /**
     * Facebook, por publicación (v25.0; todas las versiones desde el 15/6/2026): las impresiones y las
     * personas únicas de las publicaciones y de sus videos. Sustituidas por {@code post_media_view} y
     * {@code post_total_media_view_unique}. {@code post_impressions} da el código 100 (sondeo V5).
     */
    public static final Set<String> FACEBOOK_PUBLICACION = Set.of("post_impressions", "post_impressions_unique",
            "post_impressions_paid_unique", "post_impressions_fan_unique", "post_impressions_organic_unique",
            "post_impressions_viral_unique", "post_impressions_nonviral_unique", "post_video_views_unique",
            "post_video_views_organic_unique", "post_video_views_paid_unique");

    /**
     * Facebook, por página: las retiradas en 2024 (14/3/2024) que nombra el anexo, y las de después
     * ({@code page_fans}, {@code page_impressions} y {@code page_impressions_unique} dan el código 100,
     * sondeo V15). Las familias van en {@link #PREFIJOS_FACEBOOK_PAGINA}.
     */
    public static final Set<String> FACEBOOK_PAGINA = Set.of("page_engaged_users", "page_consumptions",
            "page_follows_gender_age", "page_fans_gender_age", "page_views_by_age_gender_logged_in_unique",
            "page_views_logged_in_total", "page_impressions_unique", "page_impressions_paid_unique",
            "page_impressions_viral_unique", "page_impressions_nonviral_unique", "page_video_views_unique",
            "page_fans", "page_fans_locale", "page_fans_city", "page_fans_country", "page_impressions",
            "page_impressions_paid", "page_impressions_viral", "page_impressions_nonviral");

    /**
     * Las familias retiradas enteras: cualquier métrica que empiece así. Ninguna métrica vigente que pida el
     * CRM empieza por uno de estos prefijos ({@code post_video_views} y {@code page_video_views} siguen
     * vigentes, por eso las suyas van por nombre).
     */
    public static final List<String> PREFIJOS_FACEBOOK_PAGINA = List.of("page_positive_feedback",
            "page_posts_impressions", "page_fan_adds", "page_fan_removes", "page_fans", "page_impressions");

    private MetricasRetiradas() {
    }

    /** Si Meta retiró esta métrica, en cualquiera de las dos redes. */
    public static boolean retirada(String metrica) {
        if (metrica == null) return false;
        String m = metrica.trim();
        return INSTAGRAM.contains(m) || FACEBOOK_PUBLICACION.contains(m) || FACEBOOK_PAGINA.contains(m)
                || PREFIJOS_FACEBOOK_PAGINA.stream().anyMatch(m::startsWith);
    }
}
