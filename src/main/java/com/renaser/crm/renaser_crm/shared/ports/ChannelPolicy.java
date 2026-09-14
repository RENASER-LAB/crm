package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Información del canal. Implementa P1 · consume P2 {@code policy}.
 *
 * <p><b>Informa, no decide.</b> La decisión legal la toma {@link PolicyGate} (P2) componiendo
 * consentimiento + supresión + tope con lo que este puerto reporta.
 */
public interface ChannelPolicy {

    /** Ventana de servicio de 24 h abierta por el último entrante de esa conversación. */
    boolean ventanaAbierta(UUID conversacionId);

    /**
     * EXTENSIÓN P1 sobre el contrato §2.4.
     *
     * <p>Motivo: {@code PolicyGate.evaluar} recibe {@code SolicitudEnvio{telefono,...}} y no un
     * {@code conversacionId}; la tabla {@code conversacion} es de P1 y P2 no puede leerla.
     * Sin este método P2 no puede ejecutar el paso 4 de su gate. Aditivo: no cambia
     * {@link #ventanaAbierta(UUID)}.
     */
    boolean ventanaAbiertaPorTelefono(String telefonoE164);

    EstadoPlantilla estadoDe(String plantilla);

    boolean tierPermite(int destinatariosHoy);
}
