package com.renaser.crm.renaser_crm.whatsapp.application;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.whatsapp.config.CanalProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.NumeroWhatsAppEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.NumeroWhatsAppRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;

/**
 * {@link ChannelPolicy} real: responde con el estado del canal guardado, sin llamar a Meta en
 * cada mensaje.
 *
 * <p>Tres reglas, todas conservadoras:
 * <ul>
 *   <li>una plantilla que no está en la tabla es {@code DESCONOCIDA}, nunca {@code APROBADA};</li>
 *   <li>una conversación sin ventana registrada está cerrada;</li>
 *   <li>si no hay fila del número, se usa el tier por defecto de configuración, no «sin límite».</li>
 * </ul>
 *
 * <p>Informa; no decide. Quien decide es {@code PolicyGate} (P2).
 */
public class PersistentChannelPolicy implements ChannelPolicy {

    private final ConversacionService conversaciones;
    private final PlantillaRepository plantillas;
    private final NumeroWhatsAppRepository numeros;
    private final WhatsAppOutboxRepository outbox;
    private final CanalProperties canal;
    private final MetaProperties meta;

    public PersistentChannelPolicy(ConversacionService conversaciones,
                                   PlantillaRepository plantillas,
                                   NumeroWhatsAppRepository numeros,
                                   WhatsAppOutboxRepository outbox,
                                   CanalProperties canal,
                                   MetaProperties meta) {
        this.conversaciones = conversaciones;
        this.plantillas = plantillas;
        this.numeros = numeros;
        this.outbox = outbox;
        this.canal = canal;
        this.meta = meta;
    }

    @Override
    public boolean ventanaAbierta(UUID conversacionId) {
        return conversaciones.ventanaAbierta(conversacionId);
    }

    @Override
    public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
        return conversaciones.ventanaAbiertaPorTelefono(telefonoE164);
    }

    @Override
    @Transactional(readOnly = true)
    public EstadoPlantilla estadoDe(String plantilla) {
        if (plantilla == null || plantilla.isBlank()) {
            return EstadoPlantilla.DESCONOCIDA;
        }
        return plantillas.findByNombreAndIdioma(plantilla, meta.idiomaPlantillas())
                .map(PlantillaEntity::getEstado)
                .orElse(EstadoPlantilla.DESCONOCIDA);
    }

    /**
     * {@code destinatariosHoy} lo pasa quien llama; cuando viene 0 se calcula desde el outbox,
     * que es donde está la verdad de a cuánta gente se alcanzó en las últimas 24 h.
     */
    @Override
    @Transactional(readOnly = true)
    public boolean tierPermite(int destinatariosHoy) {
        int alcanzados = destinatariosHoy > 0
                ? destinatariosHoy
                : (int) outbox.destinatariosUnicosDesde(Instant.now().minus(Duration.ofHours(24)));
        return alcanzados < tierActual();
    }

    /**
     * El límite del número emisor, o el de configuración si no hay fila.
     *
     * <p>Se lee {@code limite_diario} y no {@code tier}: {@code tier} es la etiqueta de Meta
     * ({@code TIER_250}) y el número de destinatarios que permite va en la otra columna. Si la
     * fila existe pero no declara límite, tampoco se inventa uno: manda la configuración.
     */
    private int tierActual() {
        if (meta.phoneNumberId() == null || meta.phoneNumberId().isBlank()) {
            return canal.tierPorDefecto();
        }
        return numeros.findByPhoneNumberId(meta.phoneNumberId())
                .map(NumeroWhatsAppEntity::getLimiteDiario)
                .orElse(canal.tierPorDefecto());
    }
}
