package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * V25 (specs/005, T043, FR-130): la imagen que usa el flyer. Solo aditiva: una columna nula con su
 * {@code CHECK}, y las columnas de antes en su sitio. Corre sobre H2 en modo PostgreSQL, como todas.
 */
class MigracionImagenFlyerIT extends PruebaDeIntegracion {

    private UUID campana;
    private OffsetDateTime ahora;

    @BeforeEach
    void preparar() {
        ahora = OffsetDateTime.now(reloj);
        Evento evento = crearEvento("v25-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), ahora, ahora).update();
    }

    @Test
    @DisplayName("un flyer como los de antes nace sin elección (nula), y acepta FOTO y FONDO")
    void nulaFotoYFondo() {
        jdbc.sql("insert into crm.flyer (campana_id, creado_en, actualizado_en) values (?, ?, ?)")
                .params(campana, ahora, ahora).update();
        assertThat(imagen()).isNull();

        jdbc.sql("update crm.flyer set imagen = 'FOTO' where campana_id = ?").param(campana).update();
        assertThat(imagen()).isEqualTo("FOTO");
        jdbc.sql("update crm.flyer set imagen = 'FONDO' where campana_id = ?").param(campana).update();
        assertThat(imagen()).isEqualTo("FONDO");
        jdbc.sql("update crm.flyer set imagen = null where campana_id = ?").param(campana).update();
        assertThat(imagen()).isNull();
    }

    @Test
    @DisplayName("otro valor no entra")
    void otroValor() {
        jdbc.sql("insert into crm.flyer (campana_id, creado_en, actualizado_en) values (?, ?, ?)")
                .params(campana, ahora, ahora).update();
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer set imagen = 'VIDEO' where campana_id = ?").param(campana).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer set imagen = 'foto' where campana_id = ?").param(campana).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("flyer conserva sus columnas de antes y suma imagen al final")
    void columnas() {
        assertThat(jdbc.sql("""
                select column_name from information_schema.columns
                where table_schema = 'crm' and table_name = 'flyer' order by ordinal_position
                """).query(String.class).list())
                .endsWith("imagen")
                .contains("foto_clave", "foto_tipo", "foto_bytes", "foto_foco", "fondo_clave", "fondo_escena");
    }

    private String imagen() {
        return (String) jdbc.sql("select imagen from crm.flyer where campana_id = ?").param(campana).query().singleRow().get("imagen");
    }
}
