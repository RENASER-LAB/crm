package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Reglas propias del canal WhatsApp: ventana de servicio de 24 h, estado de la plantilla en Meta
 * y límite del tier del número.
 *
 * <p>Implementa <b>P1</b> ({@code whatsapp/}: {@code FakeChannelPolicy} en {@code dev},
 * {@code PersistentChannelPolicy} con el proveedor real).
 * Consume <b>P2</b> {@code policy/} en los pasos 4, 5 y 6 del {@link PolicyGate}.
 *
 * <p>Mientras P1 no publique su bean, el {@code PolicyGate} lo inyecta como opcional: en perfil
 * {@code dev} deja pasar esos tres pasos auditando {@code SIN_CHANNEL_POLICY}; fuera de {@code dev}
 * devuelve {@code DIFERIDO}.
 */
public interface ChannelPolicy {

    /** ¿Hay ventana de servicio de 24 h abierta en esa conversación? */
    boolean ventanaAbierta(UUID conversacionId);

    /**
     * ¿Hay ventana abierta para ese teléfono?
     *
     * <p>Existe porque {@link PolicyGate#evaluar} recibe {@code SolicitudEnvio{telefono,...}} y no
     * un {@code conversacionId}: la tabla {@code conversacion} es de P1 y P2 no puede leerla. Sin
     * esta firma, el paso 4 del gate obligaba a P2 a consultar una tabla ajena.
     *
     * <p>Acordado entre P1 y P2 el 15/09/2026. Con esto desaparece {@code ConversacionLookup}.
     */
    boolean ventanaAbiertaPorTelefono(String telefonoE164);

    /** Estado en Meta de la plantilla, por nombre exacto de {@code contracts/templates.md}. */
    EstadoPlantilla estadoDe(String plantilla);

    /** ¿El tier del número admite un destinatario más hoy? */
    boolean tierPermite(int destinatariosHoy);
}
