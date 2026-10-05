package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.AtribucionesConversacion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * PAR-06 en el recorrido nuevo: el servicio de conversación informa el enlace {@code (c:…)} y el
 * CRM hace lo mismo que {@code EntradaPorCampana} del bot heredado (interesado tibio con campaña y
 * variante, paso CAMPANA_ENTRADA), sin contestar. La inscripción posterior recupera el código.
 */
class AtribucionesConversacionIT extends BaseConversacionUS4 {
    static final String CODIGO_CAMPANA = "7k2m9qxa";
    static final String CODIGO_VARIANTE = "8m3n4p5q";
    static final String CODIGO_AJENO = "9r6s7t8v";
    @Autowired AtribucionesConversacion atribuciones;
    UUID campana;
    UUID variante;

    @BeforeEach
    void prepararCampana() {
        Evento evento = eventos.save(new Evento(EVENTO, "us4-atribuciones", "Evento ficticio", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
        campana = campana(evento, crearDiaFuturo(evento), CODIGO_CAMPANA);
        variante = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Variante ficticia', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(variante, campana, CODIGO_VARIANTE, ahora, ahora).update();
        // Campaña de un evento que la credencial del servicio no cubre.
        Evento ajeno = crearEvento("us4-atribuciones-ajeno", 15, 4);
        campana(ajeno, crearDiaFuturo(ajeno), CODIGO_AJENO);
    }

    UUID campana(Evento e, DiaEvento d, String codigo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, 'Campaña ficticia', ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(id, e.getId(), d.getId(), codigo, ahora, ahora).update();
        return id;
    }

    ObjectNode atribucion(String telefono, String codigo) {
        UUID id = Uuid7.nuevo();
        ObjectNode d = json.createObjectNode();
        d.set("subject_ref", sujeto(telefono, Instant.now()));
        d.put("atribucion_id", id.toString());
        d.put("codigo", codigo);
        d.put("canal", "WHATSAPP");
        return sobre("atribucion.campana", "atribucion", id, 1, d);
    }

    JsonNode registrar(ObjectNode n) throws Exception {
        return json.readTree(enviar("/atribuciones", n, TOKEN).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    long contar(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    @Test
    void elEnlaceDeUnaVarianteAnotaAlInteresadoUnaSolaVez() throws Exception {
        ObjectNode n = atribucion("51999999061", CODIGO_VARIANTE);
        JsonNode original = registrar(n);
        assertThat(original.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(original.propertyNames()).containsOnly("event_id", "estado", "revision");
        for (int i = 0; i < 5; i++) {
            assertThat(registrar(n)).isEqualTo(original);
        }
        assertThat(json.readTree(mvc.perform(get(BASE + "/atribuciones/" + n.path("event_id").asString())
                        .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEqualTo(original);

        assertThat(jdbc.sql("select temperatura from crm.interesado where telefono_normalizado = ?")
                .param("+51999999061").query(String.class).single()).isEqualTo("TIBIO");
        assertThat(contar("select count(*) from crm.interesado where campana_id = ? and variante_id = ?", campana, variante))
                .isEqualTo(1);
        assertThat(contar("select count(*) from crm.bot_recorrido where paso = 'CAMPANA_ENTRADA' and campana_id = ?", campana))
                .isEqualTo(1);
        assertThat(contar("select count(*) from crm.conversacion_atribucion where variante_id = ?", variante)).isEqualTo(1);
        assertThat(contar("select count(*) from crm.auditoria where accion = 'CONVERSACION_ATRIBUCION'")).isEqualTo(1);

        // Mismo event_id con otro contenido: conflicto, nada cambia.
        ((ObjectNode) n.path("payload")).put("codigo", CODIGO_CAMPANA);
        enviar("/atribuciones", rehash(n), TOKEN).andExpect(status().isConflict());
        assertThat(contar("select count(*) from crm.conversacion_atribucion")).isEqualTo(1);
    }

    @Test
    void laInscripcionPosteriorRecuperaElCodigoDeLaCampana() throws Exception {
        registrar(atribucion("51999999062", CODIGO_VARIANTE));
        assertThat(atribuciones.codigoPara("+51999999062", EVENTO)).contains(CODIGO_VARIANTE);
        registrar(atribucion("51999999063", CODIGO_CAMPANA));
        assertThat(atribuciones.codigoPara("+51999999063", EVENTO)).contains(CODIGO_CAMPANA);
        // Sin enlace, o para otro evento, no se inventa una campaña.
        assertThat(atribuciones.codigoPara("+51999999064", EVENTO)).isEmpty();
        assertThat(atribuciones.codigoPara("+51999999062", UUID.randomUUID())).isEmpty();
    }

    @Test
    void codigoDesconocidoAjenoOSuprimidoNoAnotaNada() throws Exception {
        JsonNode desconocido = registrar(atribucion("51999999065", "zzzzzzzz"));
        assertThat(desconocido.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(desconocido.path("reason").asString()).isEqualTo("codigo_desconocido");

        JsonNode ajeno = registrar(atribucion("51999999066", CODIGO_AJENO));
        assertThat(ajeno.path("reason").asString()).isEqualTo("evento_no_autorizado");

        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'BAJA', 'WHATSAPP', ?)")
                .params(UUID.randomUUID(), "+51999999067", Timestamp.from(Instant.now())).update();
        JsonNode suprimido = registrar(atribucion("51999999067", CODIGO_CAMPANA));
        assertThat(suprimido.path("reason").asString()).isEqualTo("sujeto_suprimido");

        assertThat(contar("select count(*) from crm.interesado")).isZero();
        assertThat(contar("select count(*) from crm.bot_recorrido")).isZero();
        assertThat(contar("select count(*) from crm.conversacion_atribucion where estado = 'RECHAZADO'")).isEqualTo(3);
    }

    @Test
    void sinCredencialDeCapturaNoSeRegistra() throws Exception {
        enviar("/atribuciones", atribucion("51999999068", CODIGO_CAMPANA), TOKEN_LECTURA).andExpect(status().isForbidden());
        ObjectNode mal = atribucion("51999999068", CODIGO_CAMPANA);
        ((ObjectNode) mal.path("payload")).put("codigo", "no-valido");
        enviar("/atribuciones", rehash(mal), TOKEN).andExpect(status().isUnprocessableEntity());
        assertThat(contar("select count(*) from crm.conversacion_atribucion")).isZero();
    }
}
