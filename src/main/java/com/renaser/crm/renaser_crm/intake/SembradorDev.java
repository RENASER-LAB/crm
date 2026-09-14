package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.shared.RenaserProperties;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sembrado del perfil {@code dev}: crea el evento desde {@code vault/eventos/<slug>.md} con sus
 * días y tres asistentes de ejemplo para que P3 tenga datos desde el primer arranque.
 *
 * <p><b>Idempotente</b>: el evento se busca por {@code slug}, los días por fecha y los asistentes
 * pasan por el intake real, que ya es idempotente por teléfono + evento. Reiniciar no duplica nada.
 */
@Component
@ConditionalOnProperty(prefix = "renaser.seed", name = "enabled", havingValue = "true")
public class SembradorDev implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SembradorDev.class);

    private static final List<String[]> EJEMPLOS = List.of(
            new String[] {"Ana Quispe", "+51999888777", "ana@example.com"},
            new String[] {"Bruno Salas", "51999888778", "bruno@example.com"},
            new String[] {"Carla Mamani", "999888779", null});

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final IntakeService intake;
    private final EventConfigSource configuracion;
    private final RenaserProperties propiedades;
    private final ZoneId zona;
    private final Clock reloj;

    public SembradorDev(EventoRepository eventos, DiaEventoRepository dias, IntakeService intake,
                        EventConfigSource configuracion, RenaserProperties propiedades,
                        ZoneId zona, Clock reloj) {
        this.eventos = eventos;
        this.dias = dias;
        this.intake = intake;
        this.configuracion = configuracion;
        this.propiedades = propiedades;
        this.zona = zona;
        this.reloj = reloj;
    }

    @Override
    public void run(ApplicationArguments args) {
        String slug = propiedades.seed().slug();
        EventConfig config;
        try {
            config = configuracion.load(slug);
        } catch (RuntimeException e) {
            log.warn("Sembrado omitido: no se pudo leer la nota de '{}' ({})", slug, e.getMessage());
            return;
        }
        UUID eventoId = sembrarEvento(slug, config);
        sembrarAsistentes(slug);
        log.info("Sembrado de desarrollo listo para el evento {} ({})", slug, eventoId);
    }

    @Transactional
    public UUID sembrarEvento(String slug, EventConfig config) {
        Evento evento = eventos.findBySlug(slug)
                .map(existente -> {
                    existente.actualizarDesdeVault(config.nombre(), config.sede(), config.lat(),
                            config.lng(), config.cierreRegistroMin(), config.topeMensajesDia());
                    return existente;
                })
                .orElseGet(() -> eventos.save(new Evento(UUID.randomUUID(), slug, config.nombre(),
                        config.sede(), config.lat(), config.lng(), config.cierreRegistroMin(),
                        config.topeMensajesDia(), zona.getId(), reloj.instant())));

        for (DiaConfig dia : config.dias()) {
            dias.findByEventoIdAndFecha(evento.getId(), dia.fecha())
                    .ifPresentOrElse(
                            existente -> existente.ajustarHorario(dia.inicio(), dia.fin()),
                            () -> dias.save(new DiaEvento(UUID.randomUUID(), evento.getId(),
                                    dia.fecha(), dia.inicio(), dia.fin())));
        }
        return evento.getId();
    }

    private void sembrarAsistentes(String slug) {
        for (String[] ejemplo : EJEMPLOS) {
            try {
                ResultadoIntake resultado = intake.registrar(new SolicitudIntake(slug, ejemplo[0],
                        ejemplo[1], ejemplo[2], List.of(),
                        new SolicitudIntake.DatosConsentimiento(true, "v1",
                                "Acepto recibir mensajes por WhatsApp sobre este evento.",
                                "127.0.0.1", CanalOrigen.LANDING),
                        "seed", null));
                log.debug("Asistente de ejemplo {} → {} ({})", ejemplo[0], resultado.asistenteId(),
                        resultado.creado() ? "nuevo" : "ya existía");
            } catch (RuntimeException e) {
                log.warn("No se pudo sembrar '{}': {}", ejemplo[0], e.getMessage());
            }
        }
    }
}
