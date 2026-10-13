package com.renaser.crm.renaser_crm.redes.web;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.RespuestasTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenesTiktok;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * {@code /api/admin/redes/tiktok}: TikTok en la sección Redes sociales (specs/007, T027, T039 y T044;
 * contracts/redes-tiktok-api.yaml). Detrás del {@code basic_auth} de Caddy, que protege toda
 * {@code /api/admin*}, y con el mismo interruptor que {@link RedesAdminController}.
 *
 * <p>Ninguna respuesta lleva el secreto de la app, un permiso de la cuenta, el código de autorización ni el
 * {@code open_id} (FR-003, SC-004). Los fallos de TikTok los responde {@link ManejadorRedes}: 503 sin la app,
 * 409 sin conexión o para reconectar, 502 si TikTok no respondió; siempre que no haya foto que enseñar.
 *
 * <p>La dirección de vuelta de TikTok no está aquí: es pública y vive en {@link TiktokVueltaController}.
 */
@RestController
@RequestMapping("/api/admin/redes/tiktok")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class TiktokAdminController {

    /** El cuerpo de {@code POST /conexion}: quién conecta, para la auditoría. */
    public record Conectar(@NotBlank @Size(max = 120) String staffUsuario) {
    }

    /** La URL de TikTok (o, en el falso, la propia dirección de vuelta) a la que la consola manda al navegador. */
    public record Autorizacion(String urlAutorizacion) {
    }

    private final ConexionesTiktok conexiones;
    private final ResumenesTiktok resumenes;

    public TiktokAdminController(ConexionesTiktok conexiones, ResumenesTiktok resumenes) {
        this.conexiones = conexiones;
        this.resumenes = resumenes;
    }

    /** El modo, si la app está lista y el estado de la conexión. No llama a TikTok. */
    @GetMapping("/estado")
    public RespuestasTiktok.Estado estado() {
        return conexiones.estado();
    }

    /** Empezar a conectar: crea el {@code state} de un solo uso (10 minutos) y devuelve la URL de TikTok. */
    @PostMapping("/conexion")
    public Autorizacion conectar(@Valid @RequestBody Conectar peticion) {
        return new Autorizacion(conexiones.iniciar(peticion.staffUsuario()));
    }

    /** Desconectar: retira el permiso en TikTok y lo borra de la base. Idempotente; las fotos se quedan. */
    @DeleteMapping("/conexion")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desconectar(@RequestParam String staffUsuario) {
        conexiones.desconectar(staffUsuario);
    }

    /** Las cifras de ahora, su cambio en el periodo y la serie de seguidores (historia 2). */
    @GetMapping("/resumen")
    public RespuestasTiktok.Resumen resumen(@RequestParam(defaultValue = "30") int dias,
                                            @RequestParam(defaultValue = "false") boolean actualizar) {
        return resumenes.resumen(dias, actualizar);
    }

    /** Los vídeos recientes de más a menos vistas, con las ganadas en el periodo (historia 3). */
    @GetMapping("/videos")
    public RespuestasTiktok.Videos videos(@RequestParam(defaultValue = "30") int dias,
                                          @RequestParam(defaultValue = "false") boolean actualizar) {
        return resumenes.videos(dias, actualizar);
    }
}
