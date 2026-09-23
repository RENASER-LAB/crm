package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La configuración de un evento, venga de donde venga. Es la {@link EventConfigSource} que usa
 * toda la aplicación.
 *
 * <p>Tres casos, en este orden:
 * <ol>
 *   <li><b>Configurado en el CRM</b> ({@link Evento#isConfigEnCrm()}): mandan las columnas del
 *       evento; lo que no se fijó toma el valor por defecto.</li>
 *   <li><b>Evento de antes, con nota</b>: manda {@code vault/eventos/<slug>.md}, como siempre.</li>
 *   <li><b>En la base pero sin nota</b>: antes esto no programaba ni un WhatsApp —el registro
 *       funcionaba y la persona no recibía nada—. Ahora sale de la base con los valores por
 *       defecto.</li>
 * </ol>
 *
 * <p>Las plantillas no se editan en el CRM: sus nombres atan a lo aprobado en Meta. Salen de la
 * nota si existe y, si no, de {@link PlantillasEvento#porDefecto()}.
 */
@Service
@Primary
public class ConfiguracionDeEventos implements EventConfigSource {

    /** Los de RENASER WEEK: recordatorio 24 h y 2 h antes, entrada 24 h antes, encuesta 2 h después. */
    public static final List<Integer> RECORDATORIOS_POR_DEFECTO = List.of(1440, 120);
    public static final int QR_POR_DEFECTO = 1440;
    public static final int ENCUESTA_POR_DEFECTO = 120;

    private static final Logger log = LoggerFactory.getLogger(ConfiguracionDeEventos.class);

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final VaultEventConfigSource vault;

    public ConfiguracionDeEventos(EventoRepository eventos, DiaEventoRepository dias,
                                  VaultEventConfigSource vault) {
        this.eventos = eventos;
        this.dias = dias;
        this.vault = vault;
    }

    @Override
    @Transactional(readOnly = true)
    public EventConfig load(String slug) {
        Optional<Evento> evento = eventos.findBySlug(slug);
        if (evento.isPresent() && evento.get().isConfigEnCrm()) {
            return desdeLaBase(evento.get(), plantillasDelVault(slug));
        }
        try {
            return vault.load(slug);
        } catch (IllegalArgumentException sinNota) {
            Evento enLaBase = evento.orElseThrow(() -> sinNota);
            log.info("evento.sin_nota slug={} - se usa la base con valores por defecto", slug);
            return desdeLaBase(enLaBase, PlantillasEvento.porDefecto());
        }
    }

    /** De dónde sale hoy la configuración de este evento; lo muestra la pantalla de gestión. */
    public Origen origenDe(Evento evento) {
        if (evento.isConfigEnCrm()) {
            return Origen.CRM;
        }
        try {
            vault.load(evento.getSlug());
            return Origen.VAULT;
        } catch (IllegalArgumentException sinNota) {
            return Origen.DEFECTO;
        }
    }

    public enum Origen {
        CRM,
        VAULT,
        DEFECTO
    }

    private EventConfig desdeLaBase(Evento evento, PlantillasEvento plantillas) {
        List<DiaConfig> diasConfig = dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                .map(d -> new DiaConfig(d.getFecha(), d.getInicio(), d.getFin()))
                .toList();
        List<Integer> recordatorios = evento.getRecordatoriosMin().isEmpty()
                ? RECORDATORIOS_POR_DEFECTO : evento.getRecordatoriosMin();
        return new EventConfig(evento.getSlug(), evento.getNombre(), evento.getSede(), evento.getLat(),
                evento.getLng(), diasConfig, recordatorios,
                evento.getQrMin() == null ? QR_POR_DEFECTO : evento.getQrMin(),
                evento.getEncuestaPostMin() == null ? ENCUESTA_POR_DEFECTO : evento.getEncuestaPostMin(),
                evento.getTopeMensajesDia(), evento.getCierreRegistroMin(), plantillas);
    }

    private PlantillasEvento plantillasDelVault(String slug) {
        try {
            return vault.load(slug).plantillas();
        } catch (IllegalArgumentException sinNota) {
            return PlantillasEvento.porDefecto();
        }
    }
}
