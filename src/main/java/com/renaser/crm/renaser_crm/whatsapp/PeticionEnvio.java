package com.renaser.crm.renaser_crm.whatsapp;

import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;

/**
 * Un envío ya resuelto: quién, a qué número, con qué contenido.
 *
 * <p>Quien construye esto ya hizo el trabajo de contexto (nombre, evento, fecha). El canal
 * no vuelve a consultar nada: recibe exactamente lo que va a salir.
 *
 * @param ubicacion adjunto opcional. {@code ubicacion_evento} es, por contrato, plantilla
 *                  <i>seguida de</i> {@code sendLocation}: son dos mensajes del proveedor
 *                  bajo una sola decisión del gate.
 */
public record PeticionEnvio(
        UUID asistenteId,
        String telefono,
        Tipo tipo,
        String plantilla,
        List<String> params,
        MediaAdjunto imagen,
        Ubicacion ubicacion,
        String texto,
        OrigenEnvio origen) {

    public enum Tipo {
        PLANTILLA,
        PLANTILLA_CON_IMAGEN,
        TEXTO
    }

    public record Ubicacion(double lat, double lng, String nombre) {
    }

    public static PeticionEnvio plantilla(UUID asistenteId, String telefono, String plantilla,
                                          List<String> params, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA, plantilla, params,
                null, null, null, origen);
    }

    public static PeticionEnvio plantillaConUbicacion(UUID asistenteId, String telefono, String plantilla,
                                                      List<String> params, Ubicacion ubicacion,
                                                      OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA, plantilla, params,
                null, ubicacion, null, origen);
    }

    public static PeticionEnvio plantillaConImagen(UUID asistenteId, String telefono, String plantilla,
                                                   List<String> params, MediaAdjunto imagen,
                                                   OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.PLANTILLA_CON_IMAGEN, plantilla, params,
                imagen, null, null, origen);
    }

    /** Texto seguido del pin de ubicación, que WhatsApp dibuja como un mapa. */
    public static PeticionEnvio textoConUbicacion(UUID asistenteId, String telefono, String texto,
                                                  Ubicacion ubicacion, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.TEXTO, null, null, null, ubicacion, texto, origen);
    }

    public static PeticionEnvio texto(UUID asistenteId, String telefono, String texto, OrigenEnvio origen) {
        return new PeticionEnvio(asistenteId, telefono, Tipo.TEXTO, null, null, null, null, texto, origen);
    }
}
