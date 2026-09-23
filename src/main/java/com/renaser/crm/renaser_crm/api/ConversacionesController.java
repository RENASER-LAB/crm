package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.api.dto.ConversacionPage;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lectura de las conversaciones de WhatsApp desde la consola.
 *
 * <p>Existe porque un número en la Cloud API de Meta <b>no tiene bandeja de entrada</b>: no sale en
 * WhatsApp Manager ni en Business Suite, y la app de WhatsApp Business no puede instalarse sin
 * sacar el número de la API. Los mensajes se guardaban bien desde el principio; nadie podía verlos.
 *
 * <p><b>Sólo GET, a propósito.</b> Responder desde aquí obliga a respetar la ventana de 24 h y, ya
 * cerrada, a usar una plantilla aprobada. Añadir un POST sin eso mandaría mensajes que Meta rechaza
 * y que nadie recibe.
 *
 * <p><b>Detrás de la clave del panel.</b> Estas rutas muestran teléfonos y conversaciones de
 * personas reales, y van en el mismo {@code basic_auth} de Caddy que {@code /asistentes} y
 * {@code /metricas}. Sin esa entrada en el matcher, quedarían abiertas en Internet.
 */
@RestController
@RequestMapping("/api/conversaciones")
public class ConversacionesController {

    private final ConversacionConsultaService consultas;

    public ConversacionesController(ConversacionConsultaService consultas) {
        this.consultas = consultas;
    }

    /** El panel izquierdo: conversaciones ordenadas por actividad más reciente. */
    @GetMapping
    public ConversacionPage listar(@RequestParam(required = false) String q,
                                   @RequestParam(defaultValue = "false") boolean pendientes,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "50") int size) {
        return consultas.listar(q, pendientes, page, size);
    }

    /** El hilo completo, en orden cronológico ascendente. */
    @GetMapping("/{id}")
    public ConversacionDetalle detalle(@PathVariable UUID id) {
        return consultas.detalle(id);
    }
}
