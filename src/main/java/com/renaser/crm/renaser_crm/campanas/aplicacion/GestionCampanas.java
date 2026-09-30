package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crear, editar y archivar campañas (FR-001). Una campaña es de un solo evento y, si se ata a un
 * día, ese día tiene que ser de ese evento: la revisión y el HTML final dependen de ello.
 *
 * <p>Archivar no borra nada: las variantes se archivan con ella y su HTML ya desplegado sigue
 * registrando (US4 esc. 4). Solo deja de poder editarse y aprobarse.
 */
@Service
public class GestionCampanas {

    static final String ACTOR = "consola";
    static final int NOMBRE_MAX = 120;
    static final int SALUDO_MAX = 200;

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final CodigosCampana codigos;
    private final EventosDeCampanas eventos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionCampanas(CampanaRepository campanas, VarianteRepository variantes, CodigosCampana codigos,
                           EventosDeCampanas eventos, AuditoriaService auditoria, Clock reloj) {
        this.campanas = campanas;
        this.variantes = variantes;
        this.codigos = codigos;
        this.eventos = eventos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Campana crear(UUID eventoId, String nombre, UUID diaEventoId, String saludoWa) {
        eventos.evento(eventoId);
        String limpio = nombre(nombre, NOMBRE_MAX);
        exigirDiaDelEvento(eventoId, diaEventoId);
        if (campanas.existsByEventoIdAndNombreIgnoreCase(eventoId, limpio)) {
            throw new OperacionNoPermitidaException("Ya hay una campaña llamada «" + limpio + "» en este evento");
        }
        Campana campana = campanas.save(new Campana(Uuid7.nuevo(reloj), eventoId, diaEventoId, limpio,
                codigos.nuevo(), saludo(saludoWa), ACTOR, reloj.instant()));
        auditoria.registrar(ACTOR, Acciones.CAMPANA_CREADA, "CAMPANA", campana.getId(), null,
                "{\"evento\":\"" + eventoId + "\",\"dia\":" + comillas(diaEventoId) + "}");
        return campana;
    }

    @Transactional
    public Campana editar(UUID campanaId, String nombre, UUID diaEventoId, String saludoWa) {
        Campana campana = campana(campanaId);
        String limpio = nombre(nombre, NOMBRE_MAX);
        exigirDiaDelEvento(campana.getEventoId(), diaEventoId);
        boolean repetido = campanas.findByEventoIdOrderByCreadoEnAsc(campana.getEventoId()).stream()
                .anyMatch(c -> !c.getId().equals(campanaId) && c.getNombre().equalsIgnoreCase(limpio));
        if (repetido) {
            throw new OperacionNoPermitidaException("Ya hay una campaña llamada «" + limpio + "» en este evento");
        }
        campana.editar(limpio, diaEventoId, saludo(saludoWa), reloj.instant());
        auditoria.registrar(ACTOR, Acciones.CAMPANA_EDITADA, "CAMPANA", campanaId, null,
                "{\"dia\":" + comillas(diaEventoId) + "}");
        return campana;
    }

    /** En cascada: sus variantes también. Idempotente: archivar dos veces no deja dos filas de auditoría. */
    @Transactional
    public Campana archivar(UUID campanaId) {
        Campana campana = campana(campanaId);
        if (campana.archivada()) {
            return campana;
        }
        Instant ahora = reloj.instant();
        campana.archivar(ahora);
        int archivadas = 0;
        for (Variante v : variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId)) {
            if (!v.archivada()) {
                v.archivar(ahora);
                archivadas++;
            }
        }
        auditoria.registrar(ACTOR, Acciones.CAMPANA_ARCHIVADA, "CAMPANA", campanaId, null,
                "{\"variantes\":" + archivadas + "}");
        return campana;
    }

    @Transactional(readOnly = true)
    public Campana campana(UUID campanaId) {
        return campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
    }

    /** 422: un día de otro evento haría que el HTML final inscribiera en un evento que no promociona. */
    private void exigirDiaDelEvento(UUID eventoId, UUID diaEventoId) {
        if (diaEventoId != null && eventos.datos(eventoId).dia(diaEventoId).isEmpty()) {
            throw new DatoInvalidoException("El día " + diaEventoId + " no es de este evento");
        }
    }

    static String nombre(String nombre, int maximo) {
        String limpio = nombre == null ? "" : nombre.strip().replaceAll("\\s+", " ");
        if (limpio.isEmpty() || limpio.length() > maximo) {
            throw new IllegalArgumentException("El nombre tiene que tener entre 1 y " + maximo + " caracteres");
        }
        return limpio;
    }

    static String saludo(String saludo) {
        if (saludo == null || saludo.isBlank()) {
            return null;
        }
        String limpio = saludo.strip();
        if (limpio.length() > SALUDO_MAX) {
            throw new IllegalArgumentException("El saludo de WhatsApp admite hasta " + SALUDO_MAX + " caracteres");
        }
        return limpio;
    }

    static String comillas(UUID id) {
        return id == null ? "null" : "\"" + id + "\"";
    }
}
