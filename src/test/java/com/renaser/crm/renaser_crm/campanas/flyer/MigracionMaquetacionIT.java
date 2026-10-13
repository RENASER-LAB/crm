package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * V24 (specs/005, T014, data-model.md): la maquetación de cada versión y formato. Solo aditiva: las
 * reglas que la base garantiza sola, y {@code flyer_version} sin cambios. Corre sobre H2 en modo
 * PostgreSQL, como todas.
 */
class MigracionMaquetacionIT extends PruebaDeIntegracion {

    private UUID campana;
    private UUID otraCampana;
    private UUID version;
    private OffsetDateTime ahora;

    @BeforeEach
    void preparar() {
        ahora = OffsetDateTime.now(reloj);
        Evento evento = crearEvento("v24-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = crearCampana(evento, "Sábado 26");
        otraCampana = crearCampana(evento, "Domingo 27");
        version = crearVersion(campana, 1);
    }

    @Test
    @DisplayName("una fila nueva: bloques '{}', revisión 0 y sin descarga; la fila se actualiza")
    void caminoFeliz() {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_maquetacion (id, campana_id, version_id, formato, huella, actualizado_en, actualizado_por, creado_en)
                values (?, ?, ?, 'HISTORIA', 'h', ?, 'consola', ?)
                """).params(id, campana, version, ahora, ahora).update();

        Map<String, Object> fila = jdbc.sql("""
                select bloques, fondo, revision, descargada_en, descargada_revision from crm.flyer_maquetacion where id = ?
                """).param(id).query().singleRow();
        assertThat(fila.get("bloques")).isEqualTo("{}");
        assertThat(fila.get("fondo")).isNull();
        assertThat(fila.get("revision")).isEqualTo(0);
        assertThat(fila.get("descargada_en")).isNull();
        assertThat(fila.get("descargada_revision")).isNull();

        jdbc.sql("update crm.flyer_maquetacion set bloques = ?, fondo = '#14110d', revision = 1, descargada_revision = 1 where id = ?")
                .params("{\"titular\":{\"x\":96}}", id).update();
        assertThat(jdbc.sql("select revision from crm.flyer_maquetacion where id = ?").param(id).query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("el formato es uno de los tres, y hay una sola fila por versión y formato")
    void formatoYUnica() {
        assertThatThrownBy(() -> fila(campana, version, "PANORAMICO", 0, null, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);

        fila(campana, version, "VERTICAL", 0, null, "consola");
        fila(campana, version, "CUADRADO", 0, null, "consola");
        fila(campana, version, "HISTORIA", 0, null, "consola");
        assertThatThrownBy(() -> fila(campana, version, "HISTORIA", 3, null, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Otra versión sí tiene su propia fila del mismo formato.
        fila(campana, crearVersion(campana, 2), "HISTORIA", 0, null, "consola");
    }

    @Test
    @DisplayName("la revisión no es negativa y la descargada no pasa de la actual")
    void revisiones() {
        assertThatThrownBy(() -> fila(campana, version, "VERTICAL", -1, null, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> fila(campana, version, "VERTICAL", 2, 3, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);
        fila(campana, version, "VERTICAL", 2, 2, "consola");
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer_maquetacion set revision = 1 where version_id = ?")
                .param(version).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("quien la guardó tiene hasta 60 caracteres y nunca falta")
    void actor() {
        assertThatThrownBy(() -> fila(campana, version, "VERTICAL", 0, null, "x".repeat(61)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> fila(campana, version, "VERTICAL", 0, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        fila(campana, version, "VERTICAL", 0, null, "x".repeat(60));
    }

    @Test
    @DisplayName("una versión nunca recibe la maquetación de otra campaña, ni de una versión que no existe")
    void otraCampana() {
        assertThatThrownBy(() -> fila(otraCampana, version, "VERTICAL", 0, null, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> fila(campana, UUID.randomUUID(), "VERTICAL", 0, null, "consola"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("flyer_version no cambia: las mismas columnas, y su contenido sigue sin maquetación")
    void flyerVersionIgual() {
        assertThat(jdbc.sql("""
                select column_name from information_schema.columns
                where table_schema = 'crm' and table_name = 'flyer_version' order by ordinal_position
                """).query(String.class).list())
                .containsExactly("id", "campana_id", "numero", "angulo", "contenido", "foto_ideal", "origen",
                        "version_base_id", "sin_caso", "titular_sobra", "veredicto", "motivo_valoracion",
                        "valorado_en", "id_peticion", "creado_en", "diseno", "desde_chat");
        // Sus reglas de V21 y V23 siguen: el diseño es uno de los cuatro.
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer_version set diseno = 'NEON' where id = ?").param(version).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void fila(UUID campanaId, UUID versionId, String formato, int revision, Integer descargada, String actor) {
        jdbc.sql("""
                insert into crm.flyer_maquetacion (id, campana_id, version_id, formato, bloques, huella, revision,
                    actualizado_en, actualizado_por, descargada_revision, creado_en)
                values (?, ?, ?, ?, '{}', 'h', ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), campanaId, versionId, formato, revision, ahora, actor, descargada, ahora)
                .update();
    }

    private UUID crearCampana(Evento evento, String nombre) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(id, evento.getId(), nombre, "c" + id.toString().substring(0, 8), ahora, ahora).update();
        return id;
    }

    private UUID crearVersion(UUID campanaId, int numero) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, id_peticion, creado_en)
                values (?, ?, ?, 'ESPEJO', '{}', 'IA', ?, ?)
                """).params(id, campanaId, numero, UUID.randomUUID(), ahora).update();
        return id;
    }
}
