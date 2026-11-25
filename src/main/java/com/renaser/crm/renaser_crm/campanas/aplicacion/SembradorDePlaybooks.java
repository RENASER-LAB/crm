package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.TipoDePlaybook;
import com.renaser.crm.renaser_crm.recorridos.PlantillasRecorrido;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Siembra, al arrancar y sin repetir, los playbooks de fábrica que ya tienen contenido (spec 039, C4): un evento
 * archivado «Playbooks de fábrica» con una campaña modelo por tipo, cuya conversación sale de las dos plantillas que el
 * CRM ya trae ({@code recorridos/gratuito.json} y {@code pagado.json}). No escribe ningún texto nuevo y no toca nada que
 * ya exista: si el modelo de un tipo ya está, lo deja como lo editó el equipo.
 *
 * <p>El evento va archivado y las campañas modelo llevan {@code playbook}: así no salen en listas, KPIs, landings, feed al
 * bot ni inscripciones, y publicarlas es un 409. Se apaga con {@code renaser.playbooks.sembrar=false}.
 */
@Component
@Order(100)
public class SembradorDePlaybooks implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(SembradorDePlaybooks.class);
    static final String SLUG = "playbooks-de-fabrica";
    static final String NOMBRE = "Playbooks de fábrica";

    /** Los tipos con contenido y la plantilla de la que sale su conversación. */
    private static final Map<TipoDePlaybook, PlantillasRecorrido.Tipo> CON_CONTENIDO = Map.of(
            TipoDePlaybook.EVENTO_GRATUITO, PlantillasRecorrido.Tipo.GRATUITO,
            TipoDePlaybook.EVENTO_PAGADO, PlantillasRecorrido.Tipo.PAGADO);

    private final boolean sembrar;
    private final JdbcClient jdbc;
    private final EventoRepository eventos;
    private final GestionEventos gestionEventos;
    private final GestionCampanas gestionCampanas;
    private final RecorridosCampana recorridos;
    private final TransactionTemplate tx;

    public SembradorDePlaybooks(@Value("${renaser.playbooks.sembrar:true}") boolean sembrar, JdbcClient jdbc,
                                EventoRepository eventos, GestionEventos gestionEventos,
                                GestionCampanas gestionCampanas, RecorridosCampana recorridos,
                                PlatformTransactionManager transacciones) {
        this.sembrar = sembrar;
        this.jdbc = jdbc;
        this.eventos = eventos;
        this.gestionEventos = gestionEventos;
        this.gestionCampanas = gestionCampanas;
        this.recorridos = recorridos;
        this.tx = new TransactionTemplate(transacciones);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (sembrar) {
            sembrar();
        }
    }

    /** Idempotente: dos llamadas dejan lo mismo que una. Un fallo se registra y no impide arrancar. */
    public void sembrar() {
        for (Map.Entry<TipoDePlaybook, PlantillasRecorrido.Tipo> e : CON_CONTENIDO.entrySet()) {
            try {
                tx.executeWithoutResult(estado -> sembrarUno(e.getKey(), e.getValue()));
            } catch (RuntimeException ex) {
                LOG.warn("No se pudo sembrar el playbook {}: {}", e.getKey(), ex.getMessage());
            }
        }
    }

    private void sembrarUno(TipoDePlaybook tipo, PlantillasRecorrido.Tipo plantilla) {
        long yaEsta = jdbc.sql("select count(*) from crm.campana where playbook = ?").param(tipo.name())
                .query(Long.class).single();
        if (yaEsta > 0) {
            return;
        }
        Evento existente = eventos.findBySlug(SLUG).orElse(null);
        if (existente != null && !esDePlaybooks(existente.getId())) {
            // Un evento real tomó el slug: no se le agregan modelos ni se archiva. Se avisa y no se siembra.
            LOG.warn("No se siembra el playbook {}: el slug {} lo usa un evento real", tipo, SLUG);
            return;
        }
        Evento evento = existente != null ? existente : gestionEventos.crear(SLUG,
                new GestionEventos.Datos(NOMBRE, null, false, null, GestionEventos.mensajeriaPorDefecto(), List.of(),
                        false), List.of(), null);
        UUID campanaId = gestionCampanas.crear(evento.getId(), tipo.nombre(), null, null).getId();
        Campana campana = gestionCampanas.campana(campanaId);
        campana.marcarComoPlaybook(tipo);
        recorridos.crearDesdePlantilla(campanaId, plantilla, "playbook:" + tipo.name());
        gestionEventos.archivar(evento.getId());
        LOG.info("Playbook de fábrica sembrado: {}", tipo);
    }

    /** El evento es de playbooks si todas sus campañas son modelos (o todavía no tiene ninguna). */
    private boolean esDePlaybooks(UUID eventoId) {
        return jdbc.sql("select count(*) from crm.campana where evento_id = ? and playbook is null").param(eventoId)
                .query(Long.class).single() == 0;
    }
}
