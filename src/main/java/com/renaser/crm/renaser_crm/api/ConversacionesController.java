package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.api.dto.ConversacionPage;
import com.renaser.crm.renaser_crm.api.dto.EnvioConsola;
import com.renaser.crm.renaser_crm.api.dto.MensajeConsola;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Las conversaciones de WhatsApp desde la consola: leerlas y contestarlas.
 *
 * <p>Existe porque un número en la Cloud API de Meta <b>no tiene bandeja de entrada</b>: no sale en
 * WhatsApp Manager ni en Business Suite, y la app de WhatsApp Business no puede instalarse sin
 * sacar el número de la API. Los mensajes se guardaban bien desde el principio; nadie podía verlos.
 *
 * <p><b>Contestar es texto libre y nada más.</b> El POST pasa por {@link RespuestaConsola}, que
 * sale por {@code MensajeriaSaliente} y su gate: con la ventana de 24 h cerrada el gate lo rechaza
 * y se devuelve el motivo en palabras de la consola. Escribir con la ventana cerrada exige una
 * plantilla aprobada, y eso sería otra entrega.
 *
 * <p><b>Detrás de la clave del panel.</b> Estas rutas muestran teléfonos y conversaciones de
 * personas reales —y ahora escriben a esas personas—, y van en el mismo {@code basic_auth} de
 * Caddy que {@code /asistentes} y {@code /metricas}: el matcher {@code /api/conversaciones*} es de
 * prefijo, así que cubre también {@code /{id}/mensajes}. Sin esa entrada quedarían abiertas en
 * Internet.
 */
@RestController
@RequestMapping("/api/conversaciones")
public class ConversacionesController {

    private final ConversacionConsultaService consultas;
    private final RespuestaConsola respuestas;

    public ConversacionesController(ConversacionConsultaService consultas, RespuestaConsola respuestas) {
        this.consultas = consultas;
        this.respuestas = respuestas;
    }

    /**
     * El panel izquierdo: conversaciones ordenadas por actividad más reciente.
     *
     * <p>Todos los filtros son opcionales y se combinan. {@code pendientes=true} sigue valiendo y
     * equivale a {@code atencion=CUALQUIERA}. Ver {@link FiltroConversaciones}.
     */
    @GetMapping
    public ConversacionPage listar(@RequestParam(required = false) String q,
                                   @RequestParam(defaultValue = "false") boolean pendientes,
                                   @RequestParam(required = false) UUID eventoId,
                                   @RequestParam(required = false) String atencion,
                                   @RequestParam(required = false) Boolean sinLeer,
                                   @RequestParam(required = false) String ultimo,
                                   @RequestParam(required = false) String ventana,
                                   @RequestParam(required = false) String temperatura,
                                   @RequestParam(required = false) String etiqueta,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "50") int size) {
        return consultas.filtrar(FiltroConversaciones.desde(q, pendientes, eventoId, atencion, sinLeer, ultimo,
                ventana, temperatura, etiqueta), page, size);
    }

    /** El hilo completo, en orden cronológico ascendente. */
    @GetMapping("/{id}")
    public ConversacionDetalle detalle(@PathVariable UUID id) {
        return consultas.detalle(id);
    }

    /**
     * Contesta desde la consola. {@code 200} con el resultado aunque el gate diga que no: el
     * intento queda en el hilo con su motivo, y la consola enseña el porqué.
     */
    @PostMapping("/{id}/mensajes")
    public EnvioConsola responder(@PathVariable UUID id, @Valid @RequestBody MensajeConsola mensaje) {
        return respuestas.enviar(id, mensaje.texto());
    }
}
