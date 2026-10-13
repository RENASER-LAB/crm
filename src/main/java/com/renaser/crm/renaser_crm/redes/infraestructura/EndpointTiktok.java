package com.renaser.crm.renaser_crm.redes.infraestructura;

import org.springframework.http.HttpMethod;

/**
 * Los cinco destinos de TikTok a los que el CRM puede llamar, y ninguno más (specs/007, research R1;
 * FR-017). {@link ClienteTiktok} solo acepta uno de estos: no hay forma de pedirle otra ruta.
 *
 * <p>Ninguno escribe en la cuenta de TikTok. No todos son GET porque TikTok no lo permite:
 * <ul>
 *   <li>{@link #USUARIO} es la única lectura con GET [F3];</li>
 *   <li>{@link #VIDEOS} es una lectura que TikTok hace por POST, con el cursor en el cuerpo [F4];</li>
 *   <li>{@link #CANJE}, {@link #RENOVACION} y {@link #RETIRADA} son POST a {@code /v2/oauth/…} [F2], que solo
 *       tocan el permiso del CRM.</li>
 * </ul>
 * {@code /v2/video/query/} [F5] queda fuera a propósito: {@code video/list} ya trae los contadores.
 */
public enum EndpointTiktok {

    /** Canjear el código de la vuelta ({@code grant_type=authorization_code}). */
    CANJE(HttpMethod.POST, "/v2/oauth/token/", Cuerpo.FORMULARIO),
    /** Renovar con el permiso de renovación ({@code grant_type=refresh_token}). */
    RENOVACION(HttpMethod.POST, "/v2/oauth/token/", Cuerpo.FORMULARIO),
    /** Retirar el permiso del CRM al desconectar. */
    RETIRADA(HttpMethod.POST, "/v2/oauth/revoke/", Cuerpo.FORMULARIO),
    /** El perfil y sus cifras. */
    USUARIO(HttpMethod.GET, "/v2/user/info/", Cuerpo.NINGUNO),
    /** Los vídeos públicos recientes. */
    VIDEOS(HttpMethod.POST, "/v2/video/list/", Cuerpo.JSON);

    /** Dónde vive la API de TikTok. */
    public static final String API = "https://open.tiktokapis.com";

    /**
     * La página de autorización de Login Kit Web [F1]. <b>No es un destino</b>: el servidor nunca la llama;
     * la visita el navegador de quien conecta.
     */
    public static final String URL_AUTORIZACION = "https://www.tiktok.com/v2/auth/authorize/";

    /** Cómo viaja el cuerpo: {@code /v2/oauth/*} pide un formulario [F2]; {@code video/list}, JSON [F4]. */
    public enum Cuerpo { NINGUNO, FORMULARIO, JSON }

    private final HttpMethod metodo;
    private final String ruta;
    private final Cuerpo cuerpo;

    EndpointTiktok(HttpMethod metodo, String ruta, Cuerpo cuerpo) {
        this.metodo = metodo;
        this.ruta = ruta;
        this.cuerpo = cuerpo;
    }

    public HttpMethod metodo() {
        return metodo;
    }

    public String ruta() {
        return ruta;
    }

    public Cuerpo cuerpo() {
        return cuerpo;
    }

    /** Los de {@code /v2/oauth/}: llevan la clave de cliente y el secreto en el cuerpo, no un permiso. */
    public boolean esOauth() {
        return cuerpo == Cuerpo.FORMULARIO;
    }
}
