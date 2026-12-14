package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.EstadoLectura;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Origen;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.RegistroDeLecturas;
import com.renaser.crm.renaser_crm.shared.Uuid7;

/**
 * {@code analisis_lectura}. «Una sola a la vez» lo garantiza la base: {@code en_curso} vale true mientras corre y NULL al
 * terminar, con UNIQUE, así que el segundo {@code insert} falla (V79).
 */
@Repository
class LecturasJdbc implements RegistroDeLecturas {

    private final JdbcClient jdbc;

    LecturasJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UUID> iniciar(Origen origen, Instant ahora) {
        // Una en curso de más de 60 minutos se da por interrumpida: si no, un corte la dejaría para siempre.
        jdbc.sql("update crm.analisis_lectura set estado = 'FALLIDA', en_curso = null, fin = :ahora"
                + " where estado = 'EN_CURSO' and inicio < :limite")
                .param("ahora", Timestamp.from(ahora)).param("limite", Timestamp.from(ahora.minus(INTERRUMPIDA_A_LOS))).update();
        UUID id = Uuid7.nuevo();
        try {
            jdbc.sql("insert into crm.analisis_lectura (id, inicio, estado, origen, en_curso)"
                    + " values (:id, :inicio, 'EN_CURSO', :origen, true)")
                    .param("id", id).param("inicio", Timestamp.from(ahora)).param("origen", origen.name()).update();
            return Optional.of(id);
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();
        }
    }

    @Override
    public void terminar(UUID id, EstadoLectura estado, Instant fin) {
        jdbc.sql("update crm.analisis_lectura set estado = :estado, en_curso = null, fin = :fin where id = :id")
                .param("estado", estado.name()).param("fin", Timestamp.from(fin)).param("id", id).update();
    }

    @Override
    public boolean hayCompletaDesde(Instant desde) {
        return jdbc.sql("select count(*) from crm.analisis_lectura where estado = 'COMPLETA' and inicio >= :desde")
                .param("desde", Timestamp.from(desde)).query(Long.class).single() > 0;
    }

    @Override
    public boolean hayEnCurso(Instant ahora) {
        return jdbc.sql("select count(*) from crm.analisis_lectura where estado = 'EN_CURSO' and inicio >= :limite")
                .param("limite", Timestamp.from(ahora.minus(INTERRUMPIDA_A_LOS))).query(Long.class).single() > 0;
    }

    @Override
    public Optional<Instant> ultimaCompleta() {
        return jdbc.sql("select max(fin) from crm.analisis_lectura where estado = 'COMPLETA'")
                .query((rs, n) -> Optional.ofNullable(rs.getTimestamp(1)).map(Timestamp::toInstant)).single();
    }
}
