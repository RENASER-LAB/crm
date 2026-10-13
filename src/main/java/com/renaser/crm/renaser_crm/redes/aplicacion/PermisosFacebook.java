package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.util.List;

/**
 * Los permisos de la clave que hacen falta para leer las páginas de Facebook (specs/008, research R5;
 * lista cerrada en T008 con el sondeo). Si falta alguno, la sección lo dice por su nombre y el dueño lo
 * añade en Meta (FR-020); Instagram sigue igual.
 *
 * <ul>
 *   <li>{@code pages_show_list}: la lista de páginas ({@code me/accounts});</li>
 *   <li>{@code pages_read_engagement}: las publicaciones, sus reacciones y comentarios, y la clave de cada
 *       página;</li>
 *   <li>{@code read_insights}: las estadísticas de las publicaciones y de la página;</li>
 *   <li>{@code pages_read_user_content}: la documentación de Meta lo pide para {@code /{pagina}/posts}. La
 *       clave nueva lo tiene y el sondeo no pudo probar la arista sin él (V6), así que se queda.</li>
 * </ul>
 *
 * <p>La clave de producción de hoy no tiene {@code read_insights} ni {@code pages_read_user_content}
 * (sondeo V1): con ella faltan esos dos. Los permisos de más ({@code instagram_content_publish},
 * {@code pages_manage_posts}, {@code ads_read}) no se comprueban aquí (research R1).
 */
public final class PermisosFacebook {

    /** En el orden en que se enseñan. */
    public static final List<String> NECESARIOS = List.of("pages_show_list", "pages_read_engagement",
            "read_insights", "pages_read_user_content");

    private PermisosFacebook() {
    }

    /**
     * Los de {@link #NECESARIOS} que no están en {@code permisos}, en su orden. Si no se saben los permisos
     * ({@code null}: falta la clave, no vale, o Meta no dio la lista), ninguno: de eso ya avisa el estado de
     * la clave, y decir que faltan los cuatro confundiría.
     */
    public static List<String> faltan(List<String> permisos) {
        if (permisos == null) return List.of();
        return NECESARIOS.stream().filter(p -> !permisos.contains(p)).toList();
    }
}
