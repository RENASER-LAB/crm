package com.renaser.crm.renaser_crm.interesados.web;

import com.renaser.crm.renaser_crm.interesados.aplicacion.GuardarInteresado;
import com.renaser.crm.renaser_crm.interesados.aplicacion.LimiteDePeticiones;
import com.renaser.crm.renaser_crm.interesados.aplicacion.RetirarInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code PUT} y {@code DELETE /api/interesados}: lo que la landing informa mientras la persona escribe (specs/026). Público,
 * como {@code POST /api/intake} (Caddy lo deja fuera de la clave del panel). Solo valida la forma y delega; el límite por
 * IP se cuenta aquí porque la IP es del protocolo, y el del celular en el caso de uso, que ya lo normalizó.
 */
@RestController
@RequestMapping("/api/interesados")
public class InteresadosController {

    private final GuardarInteresado guardar;
    private final RetirarInteresado retirar;
    private final LimiteDePeticiones limites;

    public InteresadosController(GuardarInteresado guardar, RetirarInteresado retirar, LimiteDePeticiones limites) {
        this.guardar = guardar;
        this.retirar = retirar;
        this.limites = limites;
    }

    @PutMapping
    public ResponseEntity<Map<String, String>> guardar(@Valid @RequestBody InteresadoRequest peticion,
                                                       HttpServletRequest http) {
        String ip = ipDe(http);
        exigirCupoDeIp(ip);
        var c = peticion.consentimiento();
        var o = peticion.origen();
        String clave = guardar.guardar(new GuardarInteresado.Peticion(peticion.eventoSlug(), peticion.nombre(),
                peticion.telefono(), peticion.etapa(), peticion.dia(),
                c != null && Boolean.TRUE.equals(c.aceptado()), c == null ? null : c.textoVersion(),
                c == null ? null : c.textoAceptado(), ip,
                new Interesado.Origen(o == null ? null : o.utmSource(), o == null ? null : o.utmCampaign(),
                        o == null ? null : o.utmContent(), o == null ? null : o.ctwaClid()),
                o == null ? null : o.campana(), peticion.clave()));
        return ResponseEntity.accepted().body(Map.of("clave", clave));
    }

    @DeleteMapping("/{clave}")
    public ResponseEntity<Void> retirar(@PathVariable String clave, HttpServletRequest http) {
        exigirCupoDeIp(ipDe(http));
        retirar.retirar(clave);
        return ResponseEntity.noContent().build();
    }

    private void exigirCupoDeIp(String ip) {
        if (!limites.permiteIp(ip)) {
            throw new RechazoConCodigoException(429, "demasiadas_peticiones", "Demasiadas peticiones desde esta IP.");
        }
    }

    /** Detrás de Caddy, la IP de la persona es la primera de {@code X-Forwarded-For}; sin proxy, la de la conexión. */
    static String ipDe(HttpServletRequest http) {
        String reenviada = http.getHeader("X-Forwarded-For");
        if (reenviada != null && !reenviada.isBlank()) {
            return reenviada.split(",")[0].strip();
        }
        return http.getRemoteAddr();
    }
}
