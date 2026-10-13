package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Lo que el CRM entiende de TikTok, sin persistencia (specs/007, data-model §6). Los traducen de las
 * respuestas de TikTok {@code TiktokApi} (después del sondeo, T017) y {@code TiktokFalso}.
 *
 * <p>Las cifras son {@code Long} o {@code Integer} y pueden ser nulas: nula quiere decir que TikTok no la
 * dio, nunca cero (FR-015).
 */
public final class TiposTiktok {

    private TiposTiktok() {
    }

    /**
     * El perfil de la cuenta y sus cifras de ahora ({@code GET /v2/user/info/} [F3]).
     *
     * @param openId     identifica la cuenta en esta app; no se enseña ni se registra
     * @param usuario    {@code username}, sin @ ({@code user.info.profile})
     * @param nombre     {@code display_name} ({@code user.info.basic})
     * @param foto       {@code avatar_url}; firmada por TikTok y caduca
     * @param seguidores {@code follower_count} ({@code user.info.stats}); el resto, igual
     */
    public record PerfilTiktok(
            String openId,
            String usuario,
            String nombre,
            String foto,
            Long seguidores,
            Long seguidos,
            Long meGusta,
            Long videos) {
    }

    /**
     * Un vídeo público de la cuenta ({@code POST /v2/video/list/} [F4][F11]).
     *
     * @param publicadoEn {@code create_time}
     * @param titulo      {@code title} o, si falta, {@code video_description}. Texto plano
     * @param duracionS   {@code duration}, en segundos
     * @param enlace      {@code share_url}
     * @param portada     {@code cover_image_url}; caduca a las 6 horas, así que no se guarda
     */
    public record VideoTiktok(
            String id,
            Instant publicadoEn,
            String titulo,
            Integer duracionS,
            String enlace,
            String portada,
            Long vistas,
            Long meGusta,
            Long comentarios,
            Long compartidos) {
    }

    /**
     * Una página de vídeos, de más nuevo a más viejo.
     *
     * @param cursor el de la página siguiente (TikTok lo da como un instante en milisegundos [F4]); nulo
     *               si no hay más
     * @param hayMas {@code has_more}
     */
    public record PaginaVideos(List<VideoTiktok> videos, Long cursor, boolean hayMas) {

        public PaginaVideos {
            videos = videos == null ? List.of() : List.copyOf(videos);
        }
    }

    /**
     * Los permisos de la cuenta que da el canje o la renovación ({@code /v2/oauth/token/} [F2]). Solo viven
     * en memoria hasta que {@code ConexionesTiktok} los cifra: {@link #toString()} no los enseña.
     *
     * @param openId            la cuenta
     * @param permisos          los concedidos ({@code scope}), en el orden en que llegan
     * @param acceso            {@code access_token}. Secreto
     * @param accesoVenceEn     ahora + {@code expires_in}
     * @param renovacion        {@code refresh_token}. Secreto; TikTok puede rotarlo en cada renovación
     * @param renovacionVenceEn ahora + {@code refresh_expires_in}
     */
    public record TokensTiktok(
            String openId,
            List<String> permisos,
            String acceso,
            Instant accesoVenceEn,
            String renovacion,
            Instant renovacionVenceEn) {

        public TokensTiktok {
            permisos = permisos == null ? List.of() : List.copyOf(permisos);
        }

        /** Los de {@code requeridos} que no se concedieron, en el orden de {@code requeridos}. */
        public List<String> faltan(Collection<String> requeridos) {
            return requeridos.stream().filter(p -> !permisos.contains(p)).toList();
        }

        /** Sin los dos permisos ni la cuenta (SC-004). */
        @Override
        public String toString() {
            return "TokensTiktok[permisos=" + permisos + ", acceso=***, accesoVenceEn=" + accesoVenceEn
                    + ", renovacion=***, renovacionVenceEn=" + renovacionVenceEn + "]";
        }
    }
}
