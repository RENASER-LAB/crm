package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * «✨ Resumir» en el detalle de una conversación: resumen, intención, siguiente paso y un
 * borrador de respuesta que la persona puede copiar.
 *
 * <p><b>No envía nada.</b> Es {@code POST} porque cada llamada cuesta una consulta al modelo y no
 * debe cachearse, no porque cambie algo. {@link ConversacionesController} sigue siendo solo GET.
 *
 * <p>Detrás de la clave del panel por el mismo {@code /api/conversaciones*} de Caddy. Si la IA no
 * contesta: {@code 503} con un mensaje amable.
 */
@RestController
@RequestMapping("/api/conversaciones")
public class ResumenIaController {

    private final AsistenteIaService ia;

    public ResumenIaController(AsistenteIaService ia) {
        this.ia = ia;
    }

    @PostMapping("/{id}/resumen-ia")
    public AsistenteEquipo.ResumenConversacion resumir(@PathVariable UUID id) {
        return ia.resumir(id);
    }
}
