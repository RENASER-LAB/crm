package com.renaser.crm.renaser_crm.cupos;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.ports.ListaDeEspera;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos;
import com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos.Politica;

/**
 * Los cupos de cada campaña, con reserva temporal al estilo de las ticketeras (specs/023).
 *
 * <p><b>Concurrencia.</b> Toda decisión que depende de «cuántos hay» (reservar, ocupar, confirmar un pago) empieza
 * bloqueando la fila de la campaña con {@code SELECT ... FOR UPDATE}, cuenta y escribe en esa misma transacción. Dos
 * personas que piden el último cupo a la vez se ponen en fila en la base de datos: la segunda, al entrar, ya cuenta la
 * reserva de la primera. No hace falta un broker: es un monolito con una sola base y ella es el árbitro.
 *
 * <p><b>Reservas vencidas.</b> Una reserva cuyo {@code vence_en} ya pasó no cuenta aunque su fila siga en
 * {@code RESERVADO}: el cupo queda libre en el instante del vencimiento, sin esperar a la tarea. La tarea
 * ({@link TareaDeCupos}) solo cierra la fila y avisa (vence la orden, ofrece el cupo a quien espera).
 *
 * <p>Todos los métodos se unen a la transacción de quien los llama (la de crear la orden, la del aviso de pago).
 */
@Service
public class Cupos implements ListaDeEspera {

    private static final Logger log = LoggerFactory.getLogger(Cupos.class);

    /** Cómo paga la persona: de eso depende cuánto dura su reserva. */
    public enum Medio { LINK, CIP }

    public enum Estado {
        /** La campaña no tiene límite: no se reserva nada. */
        SIN_LIMITE,
        RESERVADO,
        OCUPADO,
        SIN_CUPO
    }

    /** @param venceEn hasta cuándo vale la reserva (solo con {@link Estado#RESERVADO}) */
    public record Resultado(Estado estado, Instant venceEn) {
        public boolean hayCupo() {
            return estado != Estado.SIN_CUPO;
        }
    }

    /** @param libres {@code null} si la campaña no tiene límite */
    public record Resumen(Integer cupos, long ocupados, long reservados, Long libres, long enEspera) {
    }

    private record Fila(UUID id, String estado, Instant venceEn) {
    }

    private final JdbcClient jdbc;
    private final PoliticaDeCupos politicas;
    private final CuposProperties propiedades;
    private final ApplicationEventPublisher publicador;
    private final Clock reloj;

    public Cupos(JdbcClient jdbc, PoliticaDeCupos politicas, CuposProperties propiedades,
                 ApplicationEventPublisher publicador, Clock reloj) {
        this.reloj = reloj;
        this.jdbc = jdbc;
        this.politicas = politicas;
        this.propiedades = propiedades;
        this.publicador = publicador;
    }

    // ------------------------------------------------------------------ tomar un cupo

    /** Separa un cupo para quien va a pagar. Idempotente: pedirlo con la reserva vigente devuelve la misma. */
    @Transactional
    public Resultado reservar(UUID campanaId, UUID asistenteId, Medio medio, Instant ahora) {
        Politica p = politicas.de(campanaId).orElse(null);
        if (p == null || p.cupos() == null) {
            return new Resultado(Estado.SIN_LIMITE, null);
        }
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isPresent() && "OCUPADO".equals(propia.get().estado())) {
            return new Resultado(Estado.OCUPADO, null);
        }
        if (propia.isPresent() && "RESERVADO".equals(propia.get().estado()) && ahora.isBefore(propia.get().venceEn())) {
            return new Resultado(Estado.RESERVADO, propia.get().venceEn());
        }
        if (contarOtros(campanaId, asistenteId, ahora) >= p.cupos()) {
            return new Resultado(Estado.SIN_CUPO, null);
        }
        Instant vence = ahora.plus(duracion(p, medio));
        guardar(campanaId, asistenteId, propia, "RESERVADO", medio.name(), vence, ahora);
        atendida(campanaId, asistenteId, ahora);
        retirarDeLasDemas(p, asistenteId, ahora);
        log.info("cupos.reservado campana={} asistente={} medio={} vence={}", campanaId, asistenteId, medio, vence);
        return new Resultado(Estado.RESERVADO, vence);
    }

    /**
     * Hasta cuándo valdría la reserva vigente de esa persona con ese medio, sin tocar nada; vacío si no hay una vigente (o la
     * campaña no tiene límite). Es lo que se le pide a la pasarela antes de ampliar de verdad.
     */
    @Transactional(readOnly = true)
    public Optional<Instant> venceAmpliado(UUID campanaId, UUID asistenteId, Medio medio, Instant ahora) {
        Politica p = politicas.de(campanaId).orElse(null);
        if (p == null || p.cupos() == null) {
            return Optional.empty();
        }
        return fila(campanaId, asistenteId)
                .filter(f -> "RESERVADO".equals(f.estado()) && ahora.isBefore(f.venceEn()))
                .map(f -> ahora.plus(duracion(p, medio)).isAfter(f.venceEn()) ? ahora.plus(duracion(p, medio)) : f.venceEn());
    }

    /**
     * La persona cambió de método y el nuevo vale más tiempo (CIP: 60 min): la reserva vigente se amplía sin perder el
     * cupo. Nunca acorta ni resucita una vencida: si ya venció, {@link Estado#SIN_CUPO} (el cupo pudo tomarlo otra persona
     * y quien llama vuelve a pedir una reserva nueva).
     */
    @Transactional
    public Resultado ampliar(UUID campanaId, UUID asistenteId, Medio medio, Instant ahora) {
        Politica p = politicas.de(campanaId).orElse(null);
        if (p == null || p.cupos() == null) {
            return new Resultado(Estado.SIN_LIMITE, null);
        }
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isPresent() && "OCUPADO".equals(propia.get().estado())) {
            return new Resultado(Estado.OCUPADO, null);
        }
        if (propia.isEmpty() || !"RESERVADO".equals(propia.get().estado()) || !ahora.isBefore(propia.get().venceEn())) {
            return new Resultado(Estado.SIN_CUPO, null);
        }
        Instant nuevo = ahora.plus(duracion(p, medio));
        Instant vence = nuevo.isAfter(propia.get().venceEn()) ? nuevo : propia.get().venceEn();
        guardar(campanaId, asistenteId, propia, "RESERVADO", medio.name(), vence, ahora);
        log.info("cupos.ampliado campana={} asistente={} medio={} vence={}", campanaId, asistenteId, medio, vence);
        return new Resultado(Estado.RESERVADO, vence);
    }

    /** Evento gratuito: el cupo se ocupa al instante, sin reserva. */
    @Transactional
    public Resultado ocupar(UUID campanaId, UUID asistenteId, Instant ahora) {
        Politica p = politicas.de(campanaId).orElse(null);
        if (p == null || p.cupos() == null) {
            return new Resultado(Estado.SIN_LIMITE, null);
        }
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isPresent() && "OCUPADO".equals(propia.get().estado())) {
            return new Resultado(Estado.OCUPADO, null);
        }
        if (contarOtros(campanaId, asistenteId, ahora) >= p.cupos()) {
            return new Resultado(Estado.SIN_CUPO, null);
        }
        guardar(campanaId, asistenteId, propia, "OCUPADO", null, null, ahora);
        atendida(campanaId, asistenteId, ahora);
        retirarDeLasDemas(p, asistenteId, ahora);
        log.info("cupos.ocupado campana={} asistente={}", campanaId, asistenteId);
        return new Resultado(Estado.OCUPADO, null);
    }

    /**
     * Llegó un pago confirmado: el cupo reservado pasa a ocupado. Si la reserva ya se soltó, se vuelve a tomar solo si
     * sigue libre; si no, {@link Estado#SIN_CUPO} y el pago hay que devolverlo.
     */
    @Transactional
    public Resultado confirmarPago(UUID campanaId, UUID asistenteId, Instant ahora) {
        Politica p = politicas.de(campanaId).orElse(null);
        if (p == null || p.cupos() == null) {
            return new Resultado(Estado.SIN_LIMITE, null);
        }
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isPresent() && "OCUPADO".equals(propia.get().estado())) {
            return new Resultado(Estado.OCUPADO, null);
        }
        if (contarOtros(campanaId, asistenteId, ahora) >= p.cupos()) {
            log.warn("cupos.pago_sin_cupo campana={} asistente={}", campanaId, asistenteId);
            return new Resultado(Estado.SIN_CUPO, null);
        }
        guardar(campanaId, asistenteId, propia, "OCUPADO", null, null, ahora);
        atendida(campanaId, asistenteId, ahora);
        retirarDeLasDemas(p, asistenteId, ahora);
        return new Resultado(Estado.OCUPADO, null);
    }

    // ------------------------------------------------------------------ soltar

    /** Suelta el cupo (reservado u ocupado) de esa persona en esa campaña y avisa que quedó libre. */
    @Transactional
    public boolean soltar(UUID campanaId, UUID asistenteId, Instant ahora) {
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isEmpty() || "LIBERADO".equals(propia.get().estado())) {
            return false;
        }
        jdbc.sql("update crm.cupo set estado = 'LIBERADO', vence_en = null, actualizado_en = ? where id = ?")
                .params(ts(ahora), propia.get().id()).update();
        publicador.publishEvent(new CupoLiberado(campanaId));
        return true;
    }

    /** Cancelación o baja: libera todos sus cupos y la saca de las listas de espera. */
    @Transactional
    public void soltarDePersona(UUID asistenteId, Instant ahora) {
        List<UUID> campanas = jdbc.sql("select campana_id from crm.cupo where asistente_id = ? and estado <> 'LIBERADO'")
                .param(asistenteId).query(UUID.class).list();
        campanas.forEach(c -> soltar(c, asistenteId, ahora));
        jdbc.sql("update crm.lista_espera set estado = 'RETIRADA', actualizada_en = ? where asistente_id = ? "
                + "and estado = 'ESPERANDO'").params(ts(ahora), asistenteId).update();
    }

    /** Reservas cuyo plazo ya pasó y que la tarea todavía no cerró. */
    @Transactional(readOnly = true)
    public List<UUID[]> reservasVencidas(Instant ahora, int limite) {
        return jdbc.sql("select campana_id, asistente_id from crm.cupo where estado = 'RESERVADO' and vence_en <= ? "
                        + "order by vence_en limit ?")
                .params(ts(ahora), limite)
                .query((rs, n) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}).list();
    }

    /**
     * Cierra una reserva vencida: queda {@code LIBERADO}, se avisa a {@code pagos} (vence la orden) y a quien espera.
     * Idempotente: si ya no está reservada o aún no vence, no hace nada.
     */
    @Transactional
    public boolean liberarVencida(UUID campanaId, UUID asistenteId, Instant ahora) {
        bloquear(campanaId);
        Optional<Fila> propia = fila(campanaId, asistenteId);
        if (propia.isEmpty() || !"RESERVADO".equals(propia.get().estado()) || ahora.isBefore(propia.get().venceEn())) {
            return false;
        }
        String medio = jdbc.sql("select medio from crm.cupo where id = ?").param(propia.get().id())
                .query(String.class).optional().orElse("LINK");
        jdbc.sql("update crm.cupo set estado = 'LIBERADO', vence_en = null, actualizado_en = ? where id = ?")
                .params(ts(ahora), propia.get().id()).update();
        int minutos = politicas.de(campanaId).map(p -> (int) duracion(p, Medio.valueOf(medio)).toMinutes()).orElse(0);
        publicador.publishEvent(new ReservaVencida(campanaId, asistenteId, minutos));
        publicador.publishEvent(new CupoLiberado(campanaId));
        log.info("cupos.reserva_vencida campana={} asistente={}", campanaId, asistenteId);
        return true;
    }

    // ------------------------------------------------------------------ lista de espera

    /**
     * Deja a la persona en la lista de espera de la campaña. Si ya estaba, conserva su lugar. Pasa delante de los demás
     * quien ya había reservado o pagado antes (tuvo un cupo y lo perdió por el tiempo o por una devolución).
     */
    @Transactional
    public void esperar(UUID campanaId, UUID asistenteId, boolean prioritaria, Instant ahora) {
        bloquear(campanaId);
        boolean tuvoCupo = fila(campanaId, asistenteId).isPresent();
        int prioridad = prioritaria || tuvoCupo ? 1 : 0;
        Optional<String> actual = jdbc.sql("select estado from crm.lista_espera where campana_id = ? and asistente_id = ?")
                .params(campanaId, asistenteId).query(String.class).optional();
        if (actual.isEmpty()) {
            jdbc.sql("insert into crm.lista_espera (id, campana_id, asistente_id, estado, prioridad, desde, actualizada_en) "
                            + "values (?, ?, ?, 'ESPERANDO', ?, ?, ?)")
                    .params(UUID.randomUUID(), campanaId, asistenteId, prioridad, ts(ahora), ts(ahora)).update();
        } else if (!"ESPERANDO".equals(actual.get())) {
            jdbc.sql("update crm.lista_espera set estado = 'ESPERANDO', prioridad = ?, desde = ?, actualizada_en = ? "
                            + "where campana_id = ? and asistente_id = ?")
                    .params(prioridad, ts(ahora), ts(ahora), campanaId, asistenteId).update();
        } else if (prioridad == 1) {
            // Ya esperaba: conserva su lugar en la fila, pero si ahora le corresponde pasar delante, pasa.
            jdbc.sql("update crm.lista_espera set prioridad = 1, actualizada_en = ? where campana_id = ? and asistente_id = ? "
                    + "and prioridad = 0").params(ts(ahora), campanaId, asistenteId).update();
        }
    }

    /** El primero de la fila (los que pasan delante, y después por orden de llegada). */
    @Transactional(readOnly = true)
    public Optional<UUID> primeroEnEspera(UUID campanaId) {
        return jdbc.sql("select asistente_id from crm.lista_espera where campana_id = ? and estado = 'ESPERANDO' "
                        + "order by prioridad desc, desde, id limit 1")
                .param(campanaId).query(UUID.class).optional();
    }

    @Transactional(readOnly = true)
    public List<UUID> filaDeEspera(UUID campanaId) {
        return jdbc.sql("select asistente_id from crm.lista_espera where campana_id = ? and estado = 'ESPERANDO' "
                        + "order by prioridad desc, desde, id")
                .param(campanaId).query(UUID.class).list();
    }

    /** ¿Espera pasando delante de los demás porque ya había reservado o pagado antes? */
    @Transactional(readOnly = true)
    public boolean conPrioridad(UUID campanaId, UUID asistenteId) {
        return jdbc.sql("select count(*) from crm.lista_espera where campana_id = ? and asistente_id = ? "
                + "and estado = 'ESPERANDO' and prioridad = 1").params(campanaId, asistenteId)
                .query(Long.class).single() > 0;
    }

    /**
     * Espera un cupo y no tiene ninguno: quien ya ocupa o tiene reservado un cupo vigente en otra campaña del evento
     * (por ejemplo, esperaba en la A y pagó en la B) no está bloqueado.
     */
    @Override
    @Transactional(readOnly = true)
    public boolean enEspera(UUID asistenteId) {
        boolean espera = jdbc.sql("select count(*) from crm.lista_espera where asistente_id = ? and estado = 'ESPERANDO'")
                .param(asistenteId).query(Long.class).single() > 0;
        return espera && jdbc.sql("select count(*) from crm.cupo where asistente_id = ? and (estado = 'OCUPADO' "
                        + "or (estado = 'RESERVADO' and vence_en > ?))")
                .params(asistenteId, ts(reloj.instant())).query(Long.class).single() == 0;
    }

    /** Al tomar un cupo en una campaña, deja de esperar en las demás campañas del mismo evento. */
    private void retirarDeLasDemas(Politica p, UUID asistenteId, Instant ahora) {
        jdbc.sql("update crm.lista_espera set estado = 'RETIRADA', actualizada_en = ? where asistente_id = ? "
                        + "and estado = 'ESPERANDO' and campana_id <> ? "
                        + "and campana_id in (select id from crm.campana where evento_id = ?)")
                .params(ts(ahora), asistenteId, p.campanaId(), p.eventoId()).update();
    }

    private void atendida(UUID campanaId, UUID asistenteId, Instant ahora) {
        jdbc.sql("update crm.lista_espera set estado = 'ATENDIDA', actualizada_en = ? where campana_id = ? "
                + "and asistente_id = ? and estado = 'ESPERANDO'").params(ts(ahora), campanaId, asistenteId).update();
    }

    // ------------------------------------------------------------------ lectura

    @Transactional(readOnly = true)
    public Resumen resumen(UUID campanaId, Instant ahora) {
        Integer cupos = politicas.de(campanaId).map(Politica::cupos).orElse(null);
        long ocupados = jdbc.sql("select count(*) from crm.cupo where campana_id = ? and estado = 'OCUPADO'")
                .param(campanaId).query(Long.class).single();
        long reservados = jdbc.sql("select count(*) from crm.cupo where campana_id = ? and estado = 'RESERVADO' "
                + "and vence_en > ?").params(campanaId, ts(ahora)).query(Long.class).single();
        long espera = jdbc.sql("select count(*) from crm.lista_espera where campana_id = ? and estado = 'ESPERANDO'")
                .param(campanaId).query(Long.class).single();
        return new Resumen(cupos, ocupados, reservados, cupos == null ? null : Math.max(0, cupos - ocupados - reservados),
                espera);
    }

    /** ¿Hay un cupo libre ahora? Sin límite, siempre. Es una lectura: no reserva nada. */
    @Transactional(readOnly = true)
    public boolean hayLibre(UUID campanaId, Instant ahora) {
        Resumen r = resumen(campanaId, ahora);
        return r.libres() == null || r.libres() > 0;
    }

    /** Cambia los minutos de reserva de la campaña; {@code null} = el valor por defecto. */
    @Transactional
    public void configurarReserva(UUID campanaId, Integer minutosLink, Integer minutosCip) {
        jdbc.sql("update crm.campana set reserva_link_min = ?, reserva_cip_min = ? where id = ?")
                .params(minutosLink, minutosCip, campanaId).update();
    }

    // ------------------------------------------------------------------ interno

    private Duration duracion(Politica p, Medio medio) {
        if (medio == Medio.CIP) {
            return p.minutosCip() != null ? Duration.ofMinutes(p.minutosCip()) : propiedades.reservaCip();
        }
        return p.minutosLink() != null ? Duration.ofMinutes(p.minutosLink()) : propiedades.reservaLink();
    }

    /**
     * El candado: la fila de la campaña. Quien llegue después espera aquí hasta que esta transacción termine.
     * Orden de bloqueos en todo el sistema: primero la campaña, después la orden (así dos transacciones no se esperan
     * en círculo).
     */
    public void bloquear(UUID campanaId) {
        jdbc.sql("select id from crm.campana where id = ? for update").param(campanaId).query(UUID.class).optional();
    }

    private long contarOtros(UUID campanaId, UUID asistenteId, Instant ahora) {
        return jdbc.sql("select count(*) from crm.cupo where campana_id = ? and asistente_id <> ? and "
                        + "(estado = 'OCUPADO' or (estado = 'RESERVADO' and vence_en > ?))")
                .params(campanaId, asistenteId, ts(ahora)).query(Long.class).single();
    }

    private Optional<Fila> fila(UUID campanaId, UUID asistenteId) {
        return jdbc.sql("select id, estado, vence_en from crm.cupo where campana_id = ? and asistente_id = ?")
                .params(campanaId, asistenteId)
                .query((rs, n) -> new Fila(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant()))
                .optional();
    }

    private void guardar(UUID campanaId, UUID asistenteId, Optional<Fila> propia, String estado, String medio,
                         Instant vence, Instant ahora) {
        if (propia.isPresent()) {
            jdbc.sql("update crm.cupo set estado = ?, medio = coalesce(?, medio), vence_en = ?, actualizado_en = ? "
                            + "where id = ?")
                    .params(estado, medio, ts(vence), ts(ahora), propia.get().id()).update();
        } else {
            jdbc.sql("insert into crm.cupo (id, campana_id, asistente_id, estado, medio, creado_en, vence_en, actualizado_en) "
                            + "values (?, ?, ?, ?, ?, ?, ?, ?)")
                    .params(UUID.randomUUID(), campanaId, asistenteId, estado, medio, ts(ahora), ts(vence), ts(ahora))
                    .update();
        }
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
