package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.RedactarRespuestaBot;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * «✨ Redactar con IA» en {@code /bot}: de una línea («el precio y que se paga el día del
 * evento») a título, disparadores, texto y botones.
 *
 * <p><b>No guarda nada.</b> Devuelve un borrador que llena el formulario; la persona lo revisa,
 * completa los {@code [COMPLETAR …]} y guarda con el botón de siempre, que pasa por las reglas de
 * {@code RespuestasDelBot}.
 *
 * <p>Mismas condiciones que {@link BotAdminController}: detrás de {@code /api/admin*} en Caddy y
 * apagado sin {@code RENASER_GESTION_EVENTOS}. Si la IA no contesta: {@code 503} amable.
 */
@RestController
@RequestMapping("/api/admin/bot")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class BotRedaccionController {

    private final AsistenteIaService ia;

    public BotRedaccionController(AsistenteIaService ia) {
        this.ia = ia;
    }

    @PostMapping("/redactar")
    public AsistenteEquipo.RespuestaRedactada redactar(@RequestBody RedactarRespuestaBot peticion) {
        return ia.redactar(peticion.descripcion(), peticion.eventoId(), peticion.tono());
    }
}
