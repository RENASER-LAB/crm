package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;

/**
 * V21 (specs/003-flyers-de-campana): las cuatro tablas del flyer y las reglas de data-model.md que
 * la base garantiza sola, aunque falle el código. Corre sobre H2 en modo PostgreSQL, como todas.
 */
class MigracionFlyersIT extends PruebaDeIntegracion {

    private UUID campana;
    private UUID otraCampana;
    private OffsetDateTime ahora;

    @BeforeEach
    void preparar() {
        ahora = OffsetDateTime.now(reloj);
        Evento evento = crearEvento("flyers-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = crearCampana(evento, "Sábado 26");
        otraCampana = crearCampana(evento, "Domingo 27");
    }

    @Test
    @DisplayName("guarda una versión, su flyer, un hallazgo y el uso de la IA, con sus valores por defecto")
    void caminoFeliz() {
        UUID version = crearVersion(campana, 1, "IA", null);
        jdbc.sql("insert into crm.flyer (campana_id, version_en_uso_id, creado_en, actualizado_en) values (?, ?, ?, ?)")
                .params(campana, version, ahora, ahora).update();
        jdbc.sql("""
                insert into crm.flyer_hallazgo (id, version_id, tipo, severidad, origen, campo, fragmento, esperado, estado)
                values (?, ?, 'FECHA_FUERA_DEL_EVENTO', 'BLOQUEANTE', 'DETERMINISTA', 'pie', 'domingo 27', 'sábado 26 de setiembre', 'ABIERTO')
                """).params(UUID.randomUUID(), version).update();
        jdbc.sql("""
                insert into crm.uso_ia (id, campana_id, version_id, tipo, modelo, tokens_entrada, tokens_entrada_cache, tokens_salida, creado_en)
                values (?, ?, ?, 'TEXTO_FLYER', 'deepseek-flash', 3000, 2500, 600, ?)
                """).params(UUID.randomUUID(), campana, version, ahora).update();

        Map<String, Object> flyer = jdbc.sql("select foto_foco, dias_anunciados from crm.flyer where campana_id = ?")
                .param(campana).query().singleRow();
        assertThat(flyer.get("foto_foco")).isEqualTo("CENTRO");
        assertThat(flyer.get("dias_anunciados")).isNull();
        Map<String, Object> uso = jdbc.sql("select costo, moneda from crm.uso_ia where campana_id = ?")
                .param(campana).query().singleRow();
        // Un costo desconocido es nulo, nunca 0 por defecto.
        assertThat(uso.get("costo")).isNull();
        assertThat(uso.get("moneda")).isEqualTo("USD");
        assertThat(jdbc.sql("select sin_caso from crm.flyer_version where id = ?").param(version).query(Boolean.class).single())
                .isFalse();
    }

    @Test
    @DisplayName("la foto va entera, del tipo permitido y de 7 MB como mucho")
    void foto() {
        assertThatThrownBy(() -> flyerConFoto(campana, "flyers/a.png", "image/png", 7_340_033))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> flyerConFoto(campana, "flyers/a.gif", "image/gif", 1000))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> flyerConFoto(campana, "flyers/a.png", null, 1000))
                .isInstanceOf(DataIntegrityViolationException.class);
        flyerConFoto(campana, "flyers/a.png", "image/png", 7_340_032);
    }

    @Test
    @DisplayName("el flyer solo puede poner en uso una versión de su propia campaña")
    void versionDeOtraCampana() {
        UUID ajena = crearVersion(otraCampana, 1, "IA", null);
        assertThatThrownBy(() -> jdbc.sql("insert into crm.flyer (campana_id, version_en_uso_id, creado_en, actualizado_en) values (?, ?, ?, ?)")
                .params(campana, ajena, ahora, ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("las versiones no repiten número ni petición, y solo las escritas a mano corrigen otra")
    void versiones() {
        UUID primera = crearVersion(campana, 1, "IA", null);
        assertThatThrownBy(() -> crearVersion(campana, 1, "IA", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> crearVersion(campana, 2, "IA", primera))
                .isInstanceOf(DataIntegrityViolationException.class);
        crearVersion(campana, 2, "PERSONA", primera);
        // La misma petición repetida no crea otra versión.
        UUID peticion = UUID.randomUUID();
        versionConPeticion(campana, 3, peticion);
        assertThatThrownBy(() -> versionConPeticion(campana, 4, peticion))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer_version set angulo = 'OTRO' where id = ?").param(primera).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("descartar un hallazgo exige motivo, quién y cuándo")
    void descarteConMotivo() {
        UUID version = crearVersion(campana, 1, "IA", null);
        UUID hallazgo = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_hallazgo (id, version_id, tipo, severidad, origen, campo, fragmento, estado)
                values (?, ?, 'CONTACTO_EN_IMAGEN', 'BLOQUEANTE', 'DETERMINISTA', 'pie', '987 654 321', 'ABIERTO')
                """).params(hallazgo, version).update();
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer_hallazgo set estado = 'DESCARTADO' where id = ?").param(hallazgo).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.sql("update crm.flyer_hallazgo set estado = 'DESCARTADO', motivo_descarte = ?, descartado_por = ?, descartado_en = ? where id = ?")
                .params("Es el número de la sede, va en la landing", "consola", ahora, hallazgo).update();
    }

    @Test
    @DisplayName("no puede haber más tokens en caché que de entrada")
    void cacheNoSuperaEntrada() {
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.uso_ia (id, campana_id, tipo, modelo, tokens_entrada, tokens_entrada_cache, creado_en)
                values (?, ?, 'TEXTO_FLYER', 'deepseek-flash', 100, 200, ?)
                """).params(UUID.randomUUID(), campana, ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID crearCampana(Evento evento, String nombre) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(id, evento.getId(), nombre, "c" + id.toString().substring(0, 8), ahora, ahora).update();
        return id;
    }

    private UUID crearVersion(UUID campanaId, int numero, String origen, UUID base) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, version_base_id, id_peticion, creado_en)
                values (?, ?, ?, 'ESPEJO', '{}', ?, ?, ?, ?)
                """).params(id, campanaId, numero, origen, base, UUID.randomUUID(), ahora).update();
        return id;
    }

    private void versionConPeticion(UUID campanaId, int numero, UUID peticion) {
        jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, id_peticion, creado_en)
                values (?, ?, ?, 'CASO', '{}', 'IA', ?, ?)
                """).params(UUID.randomUUID(), campanaId, numero, peticion, ahora).update();
    }

    private void flyerConFoto(UUID campanaId, String clave, String tipo, int bytes) {
        jdbc.sql("""
                insert into crm.flyer (campana_id, foto_clave, foto_tipo, foto_bytes, creado_en, actualizado_en)
                values (?, ?, ?, ?, ?, ?)
                """).params(campanaId, clave, tipo, bytes, ahora, ahora).update();
    }
}
