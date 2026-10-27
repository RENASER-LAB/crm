package com.renaser.crm.renaser_crm.integracion;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * Gateway de pruebas que <b>graba</b> lo que habría salido. Equivale al
 * {@code FakeWhatsAppGateway}, pero permite afirmar sobre el orden exacto de los envíos: es lo
 * que hace verificable CP1 sin leer el log a ojo.
 */
public class GatewayGrabador implements WhatsAppGateway {

    private final List<Envio> envios = new CopyOnWriteArrayList<>();
    private final AtomicLong secuencia = new AtomicLong();
    /** Cuántos archivos por enlace fallan antes de que el canal vuelva a responder (specs/019, AC-06). */
    private final java.util.concurrent.atomic.AtomicInteger mediosQueFallan = new java.util.concurrent.atomic.AtomicInteger();

    public record Envio(String tipo, String to, String plantilla, List<String> params) {
    }

    public List<Envio> envios() {
        return List.copyOf(envios);
    }

    public List<String> plantillasEnOrden() {
        return envios.stream().map(Envio::plantilla).filter(java.util.Objects::nonNull).toList();
    }

    public void limpiar() {
        envios.clear();
    }

    /** Los próximos {@code veces} archivos por enlace fallan como un 500 de Meta (reintentable). */
    public void fallarMedios(int veces) {
        mediosQueFallan.set(veces);
    }

    @Override
    public String sendTemplate(String to, String plantilla, List<String> params) {
        envios.add(new Envio("PLANTILLA", to, plantilla, params));
        return id();
    }

    @Override
    public String sendTemplateConImagen(String to, String plantilla, List<String> params, MediaAdjunto imagen) {
        envios.add(new Envio("PLANTILLA_IMAGEN", to, plantilla, params));
        return id();
    }

    @Override
    public String sendText(String to, String texto) {
        envios.add(new Envio("TEXTO", to, null, List.of(texto)));
        return id();
    }

    @Override
    public String sendImage(String to, byte[] png, String caption) {
        envios.add(new Envio("IMAGEN", to, null, List.of()));
        return id();
    }

    @Override
    public String sendLocation(String to, double lat, double lng, String nombre) {
        envios.add(new Envio("UBICACION", to, null, List.of(String.valueOf(lat), String.valueOf(lng))));
        return id();
    }

    /** {@code params} son los ids de las opciones, en orden. */
    @Override
    public String sendInteractive(String to, MensajeInteractivo mensaje) {
        List<MensajeInteractivo.Opcion> opciones = mensaje.esLista() ? mensaje.filas() : mensaje.botones();
        envios.add(new Envio("INTERACTIVO", to, null,
                opciones.stream().map(MensajeInteractivo.Opcion::id).toList()));
        return id();
    }

    /** {@code tipo} es {@code MEDIO_<IMAGEN|VIDEO|DOCUMENTO>}; {@code params}, el enlace y el pie. */
    @Override
    public String sendMedio(String to, MedioPorEnlace medio, String pie) {
        if (mediosQueFallan.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaApiException("500 de prueba", 500, true);
        }
        envios.add(new Envio("MEDIO_" + medio.tipo(), to, null, java.util.Arrays.asList(medio.enlace(), pie)));
        return id();
    }

    @Override
    public String sendTemplateConMedio(String to, String plantilla, List<String> params, MedioPorEnlace medio) {
        envios.add(new Envio("PLANTILLA_MEDIO_" + medio.tipo(), to, plantilla, params));
        return id();
    }

    /**
     * Id unico globalmente, no solo dentro de la ejecucion: la base de pruebas persiste entre
     * corridas y `whatsapp_outbox.provider_message_id` es UNIQUE, como en produccion.
     */
    private String id() {
        return "test.wamid." + UUID.randomUUID().toString().replace("-", "").substring(0, 16)
                + "." + secuencia.incrementAndGet();
    }
}
