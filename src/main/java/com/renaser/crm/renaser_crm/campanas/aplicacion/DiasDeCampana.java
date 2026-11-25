package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.GestionEventos;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las fechas de una campaña (V18, {@code campana_dia}). Los días siguen siendo del evento
 * ({@code dia_evento}) y se crean, mueven y quitan con las reglas de siempre de
 * {@link GestionEventos}: un día con inscritos no cambia de fecha ni se borra, y al moverle la hora
 * se reprograma lo pendiente. Aquí solo se decide cuáles son de esta campaña.
 *
 * <p>Las escrituras en {@code campana_dia} van por SQL: antes se vacía la sesión de JPA para que la
 * campaña y los días recién creados ya estén en la base cuando la FK los busque.
 */
@Component
public class DiasDeCampana {

    /**
     * Un día de la campaña tal como lo manda la consola.
     *
     * @param id {@code null}: día nuevo; si viene, uno que ya es de la campaña
     */
    public record DiaPedido(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede,
                            String direccion, String mapsUrl, String enlaceVirtual) {

        /** Sin enlace de la sesión: la forma de antes de la spec 039. */
        public DiaPedido(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede, String direccion,
                         String mapsUrl) {
            this(id, fecha, inicio, fin, sede, direccion, mapsUrl, null);
        }
    }

    private final GestionEventos gestionEventos;
    private final DiaEventoRepository dias;
    private final JdbcClient jdbc;

    public DiasDeCampana(GestionEventos gestionEventos, DiaEventoRepository dias, JdbcClient jdbc) {
        this.gestionEventos = gestionEventos;
        this.dias = dias;
        this.jdbc = jdbc;
    }

    /** Los días de la campaña, por fecha y hora. */
    @Transactional(readOnly = true)
    public List<DiaEvento> de(UUID campanaId) {
        List<UUID> ids = ids(campanaId);
        return ids.isEmpty() ? List.of() : dias.findByIdIn(ids).stream().sorted(POR_FECHA).toList();
    }

    public List<UUID> ids(UUID campanaId) {
        return jdbc.sql("select dia_evento_id from crm.campana_dia where campana_id = :c")
                .param("c", campanaId).query(UUID.class).list();
    }

    /**
     * Deja la campaña con exactamente estos días: actualiza los que traen {@code id}, crea los
     * nuevos y quita los que ya no vienen. Devuelve el primero (por fecha y hora) o {@code null}.
     *
     * <p>Un día que deja la campaña se borra del evento solo si ninguna otra campaña lo usa; con
     * inscritos no se puede quitar (409).
     */
    @Transactional
    public UUID reemplazar(UUID eventoId, UUID campanaId, List<DiaPedido> pedidos) {
        dias.flush();
        Set<UUID> actuales = new LinkedHashSet<>(ids(campanaId));
        Set<UUID> quedan = new HashSet<>();
        for (DiaPedido p : pedidos) {
            if (p == null) {
                throw new IllegalArgumentException("Cada día necesita fecha, hora de inicio y hora de fin");
            }
            if (p.id() != null) {
                if (!actuales.contains(p.id())) {
                    // Una campaña de antes de V18 o un día del evento que la consola ofrece: si es de
                    // este evento, pasa a ser de la campaña.
                    if (dias.findById(p.id()).filter(d -> d.getEventoId().equals(eventoId)).isEmpty()) {
                        throw new DatoInvalidoException("El día " + p.id() + " no es de este evento");
                    }
                    enlazar(campanaId, p.id());
                }
                if (!quedan.add(p.id())) {
                    throw new IllegalArgumentException("El día " + p.id() + " viene dos veces");
                }
            }
        }
        // Primero se quitan: así un día nuevo puede ocupar la fecha de uno que se fue.
        for (UUID id : actuales) {
            if (!quedan.contains(id)) {
                quitar(eventoId, campanaId, id);
            }
        }
        for (DiaPedido p : pedidos) {
            if (p.id() != null) {
                gestionEventos.modificarDia(eventoId, p.id(), dia(p));
                gestionEventos.cambiarEnlaceVirtual(eventoId, p.id(), p.enlaceVirtual()); // vacío lo borra
            }
        }
        for (DiaPedido p : pedidos) {
            if (p.id() == null) {
                enlazar(campanaId, crearOReusar(eventoId, campanaId, p).getId());
            }
        }
        return primero(campanaId);
    }

    /**
     * Para la consola de antes, que solo conoce {@code diaEventoId}: una campaña de un solo día (o
     * ninguno) pasa a tener ese; una de varios días gana ese si no lo tenía y no pierde los otros.
     */
    @Transactional
    public void alinearConDiaPrincipal(UUID campanaId, UUID diaEventoId) {
        dias.flush();
        List<UUID> actuales = ids(campanaId);
        if (actuales.size() <= 1) {
            actuales.stream().filter(id -> !id.equals(diaEventoId)).forEach(id -> desenlazar(campanaId, id));
        }
        if (diaEventoId != null && !actuales.contains(diaEventoId)) {
            enlazar(campanaId, diaEventoId);
        }
    }

    /** El enlace de la sesión de cada día de la campaña (solo los que lo tienen), para saber si una edición lo cambió. */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, String> enlaces(UUID campanaId) {
        java.util.Map<UUID, String> enlaces = new java.util.HashMap<>();
        for (DiaEvento d : de(campanaId)) {
            if (EnlaceDeSesion.limpio(d.getEnlaceVirtual()) != null) {
                enlaces.put(d.getId(), d.getEnlaceVirtual());
            }
        }
        return enlaces;
    }

    /**
     * Los nombres de las otras campañas que usan algún día de esta (FR-02): el enlace es del día, así que cambiarlo
     * desde una campaña lo cambia en todas. Vacío si el día es solo suyo.
     */
    @Transactional(readOnly = true)
    public List<String> otrasCampanasDeSusDias(UUID campanaId) {
        List<UUID> propios = ids(campanaId);
        if (propios.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select distinct c.nombre from crm.campana c
                        where c.id <> :c and (c.dia_evento_id in (:d)
                            or exists (select 1 from crm.campana_dia cd where cd.campana_id = c.id
                                       and cd.dia_evento_id in (:d)))
                        order by c.nombre""")
                .param("c", campanaId).param("d", propios).query(String.class).list();
    }

    public UUID primero(UUID campanaId) {
        return de(campanaId).stream().findFirst().map(DiaEvento::getId).orElse(null);
    }

    // ------------------------------------------------------------------ interno

    private static final Comparator<DiaEvento> POR_FECHA =
            Comparator.comparing(DiaEvento::getFecha).thenComparing(DiaEvento::getInicio);

    /**
     * Un evento no puede tener dos días en la misma fecha (V1, {@code uq_dia_evento_fecha}). Si otra
     * campaña ya tiene ese día con el mismo horario y sin otra sede, se comparte; si no, 409.
     */
    private DiaEvento crearOReusar(UUID eventoId, UUID campanaId, DiaPedido p) {
        if (p.fecha() == null || p.inicio() == null || p.fin() == null) {
            throw new IllegalArgumentException("Cada día necesita fecha, hora de inicio y hora de fin");
        }
        Optional<DiaEvento> mismaFecha = dias.findByEventoIdAndFecha(eventoId, p.fecha());
        if (mismaFecha.isEmpty()) {
            DiaEvento nuevo = gestionEventos.crearDia(eventoId, dia(p));
            nuevo.cambiarEnlaceVirtual(EnlaceDeSesion.limpio(p.enlaceVirtual()));
            return nuevo;
        }
        DiaEvento existente = mismaFecha.get();
        boolean mismoHorario = existente.getInicio().equals(p.inicio()) && existente.getFin().equals(p.fin());
        boolean sinOtraSede = (vacio(p.sede()) && vacio(p.direccion()))
                || (Objects.equals(limpio(p.sede()), limpio(existente.getSede()))
                        && Objects.equals(limpio(p.direccion()), limpio(existente.getDireccion())));
        if (ids(campanaId).contains(existente.getId())) {
            throw new IllegalArgumentException("La campaña ya tiene un día el " + p.fecha());
        }
        if (!mismoHorario || !sinOtraSede) {
            throw new OperacionNoPermitidaException("El evento ya tiene un día el " + p.fecha()
                    + " con otro horario o en otra sede. Un evento no puede tener dos días en la misma fecha:"
                    + " usa el mismo horario y sede o crea la campaña en otro evento.");
        }
        if (EnlaceDeSesion.limpio(p.enlaceVirtual()) != null) {
            // Un día compartido conserva su enlace si esta campaña no trae uno; si trae, el día cambia para todas.
            existente.cambiarEnlaceVirtual(EnlaceDeSesion.limpio(p.enlaceVirtual()));
        }
        return existente;
    }

    private void quitar(UUID eventoId, UUID campanaId, UUID diaId) {
        desenlazar(campanaId, diaId);
        boolean loUsaOtra = jdbc.sql("select count(*) from crm.campana_dia where dia_evento_id = :d")
                        .param("d", diaId).query(Long.class).single() > 0
                || jdbc.sql("select count(*) from crm.campana where dia_evento_id = :d and id <> :c")
                        .param("d", diaId).param("c", campanaId).query(Long.class).single() > 0;
        if (loUsaOtra) {
            return; // el día sigue siendo de otra campaña: solo deja de ser de esta
        }
        long inscritos = gestionEventos.inscritos(diaId);
        if (inscritos > 0) {
            throw new OperacionNoPermitidaException("No se puede quitar de la campaña el día "
                    + gestionEventos.dia(eventoId, diaId).getFecha() + ": tiene " + inscritos
                    + " inscrito(s) y sus recordatorios y entradas ya dependen de esa fecha.");
        }
        // La propia campaña lo tiene aún como día principal: se suelta antes de borrar el día (la
        // campaña recibe su nuevo día principal al terminar de editarse).
        jdbc.sql("update crm.campana set dia_evento_id = null where id = :c and dia_evento_id = :d")
                .param("c", campanaId).param("d", diaId).update();
        gestionEventos.quitarDia(eventoId, diaId);
    }

    private void enlazar(UUID campanaId, UUID diaId) {
        dias.flush();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (:c, :d)")
                .param("c", campanaId).param("d", diaId).update();
    }

    private void desenlazar(UUID campanaId, UUID diaId) {
        jdbc.sql("delete from crm.campana_dia where campana_id = :c and dia_evento_id = :d")
                .param("c", campanaId).param("d", diaId).update();
    }

    private static GestionEventos.Dia dia(DiaPedido p) {
        return new GestionEventos.Dia(p.fecha(), p.inicio(), p.fin(), p.sede(), p.direccion(), p.mapsUrl(),
                null, null);
    }

    private static boolean vacio(String texto) {
        return texto == null || texto.isBlank();
    }

    private static String limpio(String texto) {
        return vacio(texto) ? null : texto.strip();
    }
}
