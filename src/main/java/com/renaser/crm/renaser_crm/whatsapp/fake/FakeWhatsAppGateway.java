package com.renaser.crm.renaser_crm.whatsapp.fake;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;

/**
 * Gateway falso para desarrollo y CP1. Loguea la línea {@code [FAKE WA]} y devuelve un
 * {@code providerMessageId} ficticio único.
 *
 * <p><b>El teléfono siempre va enmascarado</b> y nunca se imprime un secreto: un fake que
 * filtra PII en el log es un fake que no se puede usar delante de nadie.
 *
 * <p>Se activa por {@code renaser.canal.proveedor=fake}; no hay que tocar Java para cambiar
 * a real.
 */
public class FakeWhatsAppGateway implements WhatsAppGateway {

    private static final Logger log = LoggerFactory.getLogger(FakeWhatsAppGateway.class);

    /** Cuántos menús recuerda. Acotado: en dev el fake vive días y no puede crecer sin fin. */
    private static final int MAX_INTERACTIVOS = 50;

    private final AtomicLong secuencia = new AtomicLong();
    private final Deque<InteractivoEnviado> interactivos = new ArrayDeque<>();

    /** Un menú que habría salido, con su {@code providerMessageId} ficticio. */
    public record InteractivoEnviado(String to, MensajeInteractivo mensaje, String providerMessageId) {
    }

    @Override
    public String sendTemplate(String to, String plantilla, List<String> params) {
        log.info("[FAKE WA] -> {} | {} | {}", Telefono.enmascarar(to), plantilla, params);
        return id();
    }

    @Override
    public String sendTemplateConImagen(String to, String plantilla, List<String> params, MediaAdjunto imagen) {
        int bytes = imagen == null || imagen.contenido() == null ? 0 : imagen.contenido().length;
        log.info("[FAKE WA] -> {} | {} | {} | imagen={}B", Telefono.enmascarar(to), plantilla, params, bytes);
        return id();
    }

    @Override
    public String sendText(String to, String texto) {
        log.info("[FAKE WA] -> {} | texto | {}", Telefono.enmascarar(to), recortar(texto));
        return id();
    }

    @Override
    public String sendImage(String to, byte[] png, String caption) {
        log.info("[FAKE WA] -> {} | imagen | {}B | {}", Telefono.enmascarar(to),
                png == null ? 0 : png.length, recortar(caption));
        return id();
    }

    @Override
    public String sendMedio(String to, MedioPorEnlace medio, String pie) {
        log.info("[FAKE WA] -> {} | {} | {} | {}", Telefono.enmascarar(to), medio.tipo(), medio.mime(), recortar(pie));
        return id();
    }

    @Override
    public String sendTemplateConMedio(String to, String plantilla, List<String> params, MedioPorEnlace medio) {
        log.info("[FAKE WA] -> {} | {} | {} | encabezado={}", Telefono.enmascarar(to), plantilla, params, medio.tipo());
        return id();
    }

    @Override
    public String sendLocation(String to, double lat, double lng, String nombre) {
        log.info("[FAKE WA] -> {} | ubicacion | {},{} | {}", Telefono.enmascarar(to), lat, lng, nombre);
        return id();
    }

    /**
     * Además del log, se guarda: un menú no cabe en una línea de log legible, y las pruebas
     * necesitan afirmar qué opciones se ofrecieron, no sólo que algo salió.
     */
    @Override
    public String sendInteractive(String to, MensajeInteractivo mensaje) {
        List<MensajeInteractivo.Opcion> opciones = mensaje.esLista() ? mensaje.filas() : mensaje.botones();
        log.info("[FAKE WA] -> {} | {} | {} | {}", Telefono.enmascarar(to),
                mensaje.esLista() ? "lista" : "botones", recortar(mensaje.texto()),
                opciones.stream().map(MensajeInteractivo.Opcion::id).toList());
        String id = id();
        synchronized (interactivos) {
            if (interactivos.size() == MAX_INTERACTIVOS) {
                interactivos.removeFirst();
            }
            interactivos.addLast(new InteractivoEnviado(to, mensaje, id));
        }
        return id;
    }

    /** Los últimos menús enviados, del más antiguo al más reciente. */
    public List<InteractivoEnviado> interactivosEnviados() {
        synchronized (interactivos) {
            return List.copyOf(interactivos);
        }
    }

    private String id() {
        return "fake." + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                + "." + secuencia.incrementAndGet();
    }

    private static String recortar(String texto) {
        if (texto == null) {
            return "";
        }
        return texto.length() <= 80 ? texto : texto.substring(0, 80) + "...";
    }
}
