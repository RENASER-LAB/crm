package com.renaser.crm.renaser_crm.redes.web;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok.Resultado;
import com.renaser.crm.renaser_crm.redes.aplicacion.ConexionesTiktok.Vuelta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FotoDiariaTiktok;

/**
 * La dirección de vuelta de TikTok (specs/007, T028, research R2; FR-004): {@code GET /api/redes/tiktok/callback}.
 *
 * <p><b>Es pública a propósito</b>: TikTok devuelve aquí al navegador con una navegación normal, sin la clave del
 * panel, y bajo {@code /api/admin*} el {@code basic_auth} de Caddy la rechazaría. Por eso vive fuera, donde el
 * Caddyfile ya la deja pasar sin cambiar nada. Lo que la protege es el {@code state}: solo vale uno que el CRM
 * creó para alguien con la clave del panel, una vez y durante 10 minutos. Sin él no se canjea nada.
 *
 * <p>La ruta sale de {@code renaser.redes.tiktok.redirect-uri}: si cambia el dominio o la ruta, cambia la
 * variable, no el código. Con el mismo interruptor que el resto de Redes sociales.
 *
 * <p>Siempre responde <b>302</b> a {@code /redes?red=tiktok&tiktok=<resultado>}, con {@code Cache-Control:
 * no-store} y {@code Referrer-Policy: no-referrer}: ni el código ni ningún permiso van en esa URL, y el código no
 * se registra nunca (tampoco el {@code state} ni {@code error_description}). Si conecta, toma la foto del día si
 * aún no la hay (T036).
 */
@RestController
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class TiktokVueltaController {

    private static final Logger log = LoggerFactory.getLogger(TiktokVueltaController.class);

    /** La ruta de {@code redirect-uri}; vacía, la de por defecto ({@code /api/redes/tiktok/callback}). */
    static final String RUTA = "#{T(com.renaser.crm.renaser_crm.redes.TiktokProperties)"
            + ".rutaDe(environment.getProperty('renaser.redes.tiktok.redirect-uri'))}";
    /** A dónde vuelve la persona, en la consola. */
    static final String CONSOLA = "/redes?red=tiktok&tiktok=";

    private final ConexionesTiktok conexiones;
    private final FotoDiariaTiktok fotoDiaria;

    public TiktokVueltaController(ConexionesTiktok conexiones, FotoDiariaTiktok fotoDiaria) {
        this.conexiones = conexiones;
        this.fotoDiaria = fotoDiaria;
    }

    @GetMapping(RUTA)
    public ResponseEntity<Void> vuelta(@RequestParam(required = false) String code,
                                       @RequestParam(required = false) String state,
                                       @RequestParam(required = false) String scopes,
                                       @RequestParam(required = false) String error) {
        Resultado resultado;
        try {
            resultado = conexiones.conectar(new Vuelta(state, code, scopes, error));
        } catch (RuntimeException e) {
            // Solo la clase: un mensaje podría llevar algo de la petición.
            log.warn("redes.tiktok.vuelta falló al guardar la conexión: {}", e.getClass().getSimpleName());
            resultado = Resultado.FALLO;
        }
        if (resultado == Resultado.CONECTADA) {
            try {
                fotoDiaria.tomarSiFalta();
            } catch (RuntimeException e) {
                log.warn("redes.tiktok.vuelta conectada, sin la foto del día: {}", e.getClass().getSimpleName());
            }
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(CONSOLA + resultado.valor()))
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .build();
    }
}
