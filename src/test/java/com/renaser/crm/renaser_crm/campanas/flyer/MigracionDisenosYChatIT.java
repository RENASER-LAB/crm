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
 * V21 (specs/003, ampliación del 07/10, T055): el diseño de cada versión, si salió del chat, los
 * datos del diseño dorado y la conversación. Solo aditiva: las reglas de V20 siguen igual. Corre
 * sobre H2 en modo PostgreSQL, como todas.
 */
class MigracionDisenosYChatIT extends PruebaDeIntegracion {

    private UUID campana;
    private OffsetDateTime ahora;

    @BeforeEach
    void preparar() {
        ahora = OffsetDateTime.now(reloj);
        Evento evento = crearEvento("v21-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado 26', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), ahora, ahora).update();
    }

    @Test
    @DisplayName("una versión sin diseño es editorial y no viene del chat; el diseño es uno de los cuatro (V22)")
    void disenoDeLasVersiones() {
        UUID version = version(1, "IA", null);
        Map<String, Object> fila = jdbc.sql("select diseno, desde_chat from crm.flyer_version where id = ?")
                .param(version).query().singleRow();
        assertThat(fila.get("diseno")).isEqualTo("EDITORIAL");
        assertThat(fila.get("desde_chat")).isEqualTo(false);

        jdbc.sql("update crm.flyer_version set diseno = 'DORADO' where id = ?").param(version).update();
        jdbc.sql("update crm.flyer_version set diseno = 'RETRATO' where id = ?").param(version).update();
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer_version set diseno = 'NEON' where id = ?").param(version).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("V20 no cambia: una versión de la IA, también del chat, sigue sin poder llevar versión base")
    void restriccionDeV20() {
        UUID base = version(1, "IA", null);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, version_base_id, desde_chat, id_peticion, creado_en)
                values (?, ?, 2, 'ESPEJO', '{}', 'IA', ?, true, ?, ?)
                """).params(UUID.randomUUID(), campana, base, UUID.randomUUID(), ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        // Sin base, como guarda el chat las suyas (R17).
        jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, desde_chat, id_peticion, creado_en)
                values (?, ?, 2, 'ESPEJO', '{}', 'IA', true, ?, ?)
                """).params(UUID.randomUUID(), campana, UUID.randomUUID(), ahora).update();
    }

    @Test
    @DisplayName("los datos del dorado: rol de hasta 60 caracteres, cupos desde 1 y modalidad presencial o virtual; todos opcionales")
    void datosDelDorado() {
        jdbc.sql("insert into crm.flyer (campana_id, creado_en, actualizado_en) values (?, ?, ?)")
                .params(campana, ahora, ahora).update();
        Map<String, Object> vacio = jdbc.sql("select rol_ponente, cupos, modalidad from crm.flyer where campana_id = ?")
                .param(campana).query().singleRow();
        assertThat(vacio.values()).containsOnlyNulls();

        jdbc.sql("update crm.flyer set rol_ponente = ?, cupos = 30, modalidad = 'PRESENCIAL' where campana_id = ?")
                .params("Arquitecta de empresarios y creadores", campana).update();
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer set rol_ponente = ? where campana_id = ?")
                .params("x".repeat(61), campana).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer set cupos = 0 where campana_id = ?").param(campana).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("update crm.flyer set modalidad = 'HIBRIDA' where campana_id = ?").param(campana).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("el chat: la persona firma con su petición; el agente responde una vez, con su tipo, y solo un cambio crea versión")
    void mensajes() {
        UUID base = version(1, "IA", null);
        UUID creada = version(2, "IA", null);
        UUID pregunta = mensajePersona(base, UUID.randomUUID(), "Haz el titular más corto");
        mensajeAgente(pregunta, base, "CAMBIO", creada);

        // Una sola respuesta por mensaje.
        assertThatThrownBy(() -> mensajeAgente(pregunta, base, "RESPUESTA", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Solo un cambio crea versión.
        UUID otra = mensajePersona(base, UUID.randomUUID(), "¿Qué te parece?");
        assertThatThrownBy(() -> mensajeAgente(otra, base, "RESPUESTA", creada))
                .isInstanceOf(DataIntegrityViolationException.class);
        // El agente siempre responde a alguien y siempre dice qué hizo.
        assertThatThrownBy(() -> mensajeAgente(null, base, "RESPUESTA", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> mensajeAgente(otra, base, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("el chat: la misma petición no se guarda dos veces, y la persona escribe hasta 500 caracteres")
    void peticionYLargo() {
        UUID base = version(1, "IA", null);
        UUID peticion = UUID.randomUUID();
        mensajePersona(base, peticion, "Haz el titular más corto");
        assertThatThrownBy(() -> mensajePersona(base, peticion, "Otra vez"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> mensajePersona(base, UUID.randomUUID(), "x".repeat(501)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.flyer_mensaje (id, campana_id, autor, texto, version_base_id, creado_en)
                values (?, ?, 'PERSONA', 'Sin petición ni firma', ?, ?)
                """).params(UUID.randomUUID(), campana, base, ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID version(int numero, String origen, UUID base) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_version (id, campana_id, numero, angulo, contenido, origen, version_base_id, id_peticion, creado_en)
                values (?, ?, ?, 'ESPEJO', '{}', ?, ?, ?, ?)
                """).params(id, campana, numero, origen, base, UUID.randomUUID(), ahora).update();
        return id;
    }

    private UUID mensajePersona(UUID base, UUID peticion, String texto) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.flyer_mensaje (id, campana_id, autor, texto, version_base_id, id_peticion, actor, creado_en)
                values (?, ?, 'PERSONA', ?, ?, ?, 'consola', ?)
                """).params(id, campana, texto, base, peticion, ahora).update();
        return id;
    }

    private void mensajeAgente(UUID enRespuestaA, UUID base, String tipo, UUID creada) {
        jdbc.sql("""
                insert into crm.flyer_mensaje (id, campana_id, autor, texto, tipo, version_base_id, version_creada_id, en_respuesta_a, creado_en)
                values (?, ?, 'AGENTE', 'Listo.', ?, ?, ?, ?, ?)
                """).params(UUID.randomUUID(), campana, tipo, base, creada, enRespuestaA, ahora).update();
    }
}
