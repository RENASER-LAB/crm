package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.whatsapp.HistorialSaliente;
import com.renaser.crm.renaser_crm.whatsapp.domain.DireccionMensaje;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.MensajeRepository;

/** Lee la tabla {@code mensaje}, la misma que enseña la consola: lo que el bot recuerda es lo que se ve. */
@Service
public class HistorialSalienteImpl implements HistorialSaliente {

    private static final Set<String> NO_SALIERON = Set.of(EstadoOutbox.FAILED.name(),
            EstadoOutbox.RECHAZADO.name(), EstadoOutbox.SUPRIMIDO.name(), EstadoOutbox.DIFERIDO.name());

    private final ConversacionRepository conversaciones;
    private final MensajeRepository mensajes;

    public HistorialSalienteImpl(ConversacionRepository conversaciones, MensajeRepository mensajes) {
        this.conversaciones = conversaciones;
        this.mensajes = mensajes;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SalienteReciente> ultimo(String telefono) {
        if (telefono == null || telefono.isBlank()) {
            return Optional.empty();
        }
        return conversaciones.findByTelefonoNormalizado(telefono)
                .flatMap(c -> mensajes.findFirstByConversacionIdAndDireccionOrderByCreadoEnDesc(
                        c.getId(), DireccionMensaje.SALIENTE))
                .map(m -> new SalienteReciente(m.getTipo(), m.getTexto(),
                        m.getEstado() == null || !NO_SALIERON.contains(m.getEstado()), m.getCreadoEn()));
    }
}
