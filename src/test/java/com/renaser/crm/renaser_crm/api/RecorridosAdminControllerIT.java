package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * La conversación del bot de una campaña desde la consola (spec 012, T012 y T023): plantilla, borrador con bloqueo
 * optimista, validación, publicación idempotente, versiones inmutables, volver a una anterior y quitarla.
 */
class RecorridosAdminControllerIT extends PruebaDeIntegracion {
    @Autowired ObjectMapper json;
    @Autowired CodigosCampana codigos;

    Evento evento;
    UUID campana;
    LocalDate fecha;

    @BeforeEach
    void campanaConFecha() {
        evento = crearEvento("rec-admin", 0, 3);
        fecha = LocalDate.now(zona).plusDays(10);
        crearDia(evento, fecha, LocalTime.of(9, 0), LocalTime.of(18, 0));
        campana = campana(evento, "GRATIS");
    }

    @AfterEach
    void limpiar() {
        LimpiaRecorridos.todo(jdbc);
    }

    UUID campana(Evento e, String acceso) {
        UUID id = Uuid7.nuevo();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, ?, ?, 'ACTIVA', 'test', ?, ?)").params(id, e.getId(), "Campaña " + id, codigos.nuevo(), t, t).update();
        if ("PAGO".equals(acceso)) {
            jdbc.sql("update crm.campana set acceso = 'PAGO', precio = 150, moneda = 'PEN', enlace_pago = 'https://pago.ficticio.pe/x' where id = ?")
                    .param(id).update();
        }
        return id;
    }

    String base() {
        return "/api/admin/campanas/" + campana + "/recorrido";
    }

    JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    ResultActions crear(String tipo, UUID clave) throws Exception {
        return mvc.perform(post(base() + "/plantilla").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"tipo\":\"" + tipo + "\"}"));
    }

    ResultActions guardar(JsonNode definicion, long revision, UUID clave) throws Exception {
        ObjectNode cuerpo = json.createObjectNode();
        cuerpo.set("definicion", definicion);
        cuerpo.put("borradorRevision", revision);
        return mvc.perform(put(base() + "/borrador").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(cuerpo)));
    }

    ResultActions publicar(String motivo, UUID clave) throws Exception {
        return mvc.perform(post(base() + "/publicaciones").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(motivo == null ? "{}" : "{\"motivo\":\"" + motivo + "\"}"));
    }

    JsonNode flujo() throws Exception {
        return leer(mvc.perform(get(base() + "/flujo")).andExpect(status().isOk()));
    }

    JsonNode conTexto(JsonNode definicion, String texto) {
        ObjectNode copia = (ObjectNode) definicion.deepCopy();
        ((ObjectNode) copia.get("pasos").get(0).get("mensaje")).put("texto", texto);
        return copia;
    }

    @Test
    @DisplayName("sin conversación propia: vista vacía con el tipo sugerido y la lista no se bloquea")
    void sinConversacion() throws Exception {
        JsonNode vacio = flujo();
        assertThat(vacio.path("tipo").isMissingNode() || vacio.path("tipo").isNull()).isTrue();
        assertThat(vacio.path("tipoSugerido").asString()).isEqualTo("GRATUITO");
        assertThat(vacio.path("versiones")).isEmpty();
        JsonNode v = leer(mvc.perform(get(base() + "/validacion")).andExpect(status().isOk()));
        assertThat(v.path("lista").asBoolean()).isTrue();
        assertThat(v.path("conConversacionPropia").asBoolean()).isFalse();
        assertThat(v.path("faltas")).isEmpty();
        // De pago sugiere la plantilla de pago.
        UUID deP = campana(evento, "PAGO");
        assertThat(json.readTree(mvc.perform(get("/api/admin/campanas/" + deP + "/recorrido/flujo")).andReturn().getResponse()
                .getContentAsString()).path("tipoSugerido").asString()).isEqualTo("PAGADO");
        mvc.perform(get("/api/admin/campanas/" + UUID.randomUUID() + "/recorrido/flujo")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("crear desde la plantilla es idempotente por clave; con otra clave, 409 ya_existe")
    void crearDesdePlantilla() throws Exception {
        UUID clave = Uuid7.nuevo();
        JsonNode creada = leer(crear("GRATUITO", clave).andExpect(status().isCreated()));
        assertThat(creada.path("tipo").asString()).isEqualTo("GRATUITO");
        assertThat(creada.path("borradorRevision").asLong()).isEqualTo(1);
        assertThat(creada.path("borrador").path("pasos").size()).isGreaterThan(4);
        assertThat(creada.path("avisos")).isEmpty();
        assertThat(creada.path("versionVigente").isMissingNode() || creada.path("versionVigente").isNull()).isTrue();
        assertThat(leer(crear("GRATUITO", clave).andExpect(status().isCreated()))).isEqualTo(creada);

        crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isConflict());
        crear("PAGADO", Uuid7.nuevo()).andExpect(status().isConflict());
        assertThat(jdbc.sql("select count(*) from crm.recorrido_flujo where campana_id = ?").param(campana).query(Long.class).single())
                .isEqualTo(1);
        mvc.perform(post(base() + "/plantilla").contentType(MediaType.APPLICATION_JSON).content("{\"tipo\":\"GRATUITO\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el borrador se guarda con bloqueo optimista, sin duplicar un reintento y rechazando una forma inválida")
    void guardarBorrador() throws Exception {
        JsonNode creada = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated()));
        JsonNode def = creada.path("borrador");
        JsonNode editada = conTexto(def, "¡Hola! Bienvenido a {{evento}}. Te esperamos el {{fecha}}.");
        UUID clave = Uuid7.nuevo();
        JsonNode guardada = leer(guardar(editada, 1, clave).andExpect(status().isOk()));
        assertThat(guardada.path("borradorRevision").asLong()).isEqualTo(2);
        assertThat(guardada.path("borrador").path("pasos").get(0).path("mensaje").path("texto").asString()).startsWith("¡Hola! Bienvenido");
        // El reintento con la misma clave no cambia nada; el mismo contenido con otra clave y la revisión vieja se reconoce.
        assertThat(leer(guardar(editada, 1, clave).andExpect(status().isOk())).path("borradorRevision").asLong()).isEqualTo(2);
        assertThat(leer(guardar(editada, 1, Uuid7.nuevo()).andExpect(status().isOk())).path("borradorRevision").asLong()).isEqualTo(2);
        // Otra persona cambió algo distinto: 409 con lo vigente.
        JsonNode otra = conTexto(def, "Otro texto distinto para {{evento}}");
        JsonNode conflicto = leer(guardar(otra, 1, Uuid7.nuevo()).andExpect(status().isConflict()));
        assertThat(conflicto.path("code").asString()).isEqualTo("revision_obsoleta");
        assertThat(conflicto.path("actual").path("borradorRevision").asLong()).isEqualTo(2);
        // Forma inválida: no se guarda y dice dónde.
        ObjectNode sinInicio = (ObjectNode) editada.deepCopy();
        sinInicio.remove("inicio");
        JsonNode invalida = leer(guardar(sinInicio, 2, Uuid7.nuevo()).andExpect(status().isUnprocessableContent()));
        assertThat(invalida.path("faltas").get(0).path("campo").asString()).isEqualTo("inicio");
        assertThat(flujo().path("borradorRevision").asLong()).isEqualTo(2);
        // Cambiar el tipo no se puede.
        ObjectNode pagado = (ObjectNode) editada.deepCopy();
        pagado.put("tipo", "PAGADO");
        guardar(pagado, 2, Uuid7.nuevo()).andExpect(status().isUnprocessableContent());
        // Sin conversación: 404.
        mvc.perform(put("/api/admin/campanas/" + campana(evento, "GRATIS") + "/recorrido/borrador")
                .header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"definicion\":" + json.writeValueAsString(def) + ",\"borradorRevision\":1}")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("spec 039: los flujos viajan en la versión publicada, con otra huella, y vuelven al volver a la versión")
    void flujosEnLaVersionPublicada() throws Exception {
        JsonNode def = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated())).path("borrador");
        JsonNode v1 = leer(publicar("Sin flujos", Uuid7.nuevo()).andExpect(status().isCreated()));
        ObjectNode conFlujos = (ObjectNode) def.deepCopy();
        conFlujos.set("flujos", json.readTree("""
                [{"id":"gracias","nombre":"Gracias","activo":false,"disparador":{"tipo":"INSCRIPCION_CONFIRMADA"},
                  "pasos":[{"tipo":"ESPERAR","minutos":15},
                           {"tipo":"CONDICION","condicion":"RESPONDIO",
                            "si":[{"tipo":"ENVIAR_TEXTO","variantes":["Gracias {nombre}"]}],
                            "no":[{"tipo":"MARCAR_ETAPA","etapa":"INTERES"}]}]}]"""));
        guardar(conFlujos, 1, Uuid7.nuevo()).andExpect(status().isOk());
        JsonNode v2 = leer(publicar("Con flujos", Uuid7.nuevo()).andExpect(status().isCreated()));

        assertThat(v2.path("definicion").path("flujos").get(0).path("id").asString()).isEqualTo("gracias");
        assertThat(v2.path("huella").asString()).isNotEqualTo(v1.path("huella").asString());
        // Volver a la 1: la vigente es la que no tiene flujos, y la 2 los conserva.
        mvc.perform(put(base() + "/vigente").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"motivo\":\"prueba\"}"))
                .andExpect(status().isOk());
        JsonNode vista = flujo();
        assertThat(vista.path("versionVigente").asInt()).isEqualTo(1);
        for (JsonNode ver : vista.path("versiones")) {
            assertThat(ver.path("definicion").has("flujos")).isEqualTo(ver.path("numero").asInt() == 2);
        }
    }

    @Test
    @DisplayName("lo escrito a mano que no es de la campaña se avisa al guardar y bloquea publicar, con lo que falta")
    void validacionBloqueaPublicar() throws Exception {
        JsonNode def = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated())).path("borrador");
        JsonNode mal = conTexto(def, "Nos vemos el 1 de enero de 2020 a las 3:15 por S/ 99.");
        JsonNode guardada = leer(guardar(mal, 1, Uuid7.nuevo()).andExpect(status().isOk()));
        assertThat(guardada.path("avisos").size()).isGreaterThanOrEqualTo(3);
        JsonNode v = leer(mvc.perform(get(base() + "/validacion")).andExpect(status().isOk()));
        assertThat(v.path("lista").asBoolean()).isFalse();
        assertThat(v.path("conConversacionPropia").asBoolean()).isTrue();
        assertThat(v.path("faltas").get(0).path("paso").asString()).isEqualTo("bienvenida");

        JsonNode rechazo = leer(publicar(null, Uuid7.nuevo()).andExpect(status().isUnprocessableContent()));
        assertThat(rechazo.path("lista").asBoolean()).isFalse();
        assertThat(rechazo.path("faltas").size()).isEqualTo(guardada.path("avisos").size());
        assertThat(jdbc.sql("select count(*) from crm.recorrido_version").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("seguimiento (spec 036): la plantilla lo trae apagado, se guarda y se publica; sin el bloque todo sigue igual; uno mal formado no se guarda")
    void seguimientoGuardarYPublicar() throws Exception {
        JsonNode creada = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated()));
        JsonNode def = creada.path("borrador");
        assertThat(def.path("seguimiento").path("activo").asBoolean(true)).isFalse();
        assertThat(def.path("seguimiento").path("pasos").size()).isEqualTo(5);

        // Publicar con el seguimiento apagado: la versión lo lleva tal cual al bot.
        JsonNode v1 = leer(publicar("Con seguimiento apagado", Uuid7.nuevo()).andExpect(status().isCreated()));
        assertThat(v1.path("definicion").path("seguimiento").path("pasos").size()).isEqualTo(5);
        assertThat(flujo().path("versiones").get(0).path("definicion").path("seguimiento").path("activo").asBoolean(true)).isFalse();

        // Encenderlo con una plantilla sin aprobar impide publicar y dice cuál.
        ObjectNode encendido = (ObjectNode) def.deepCopy();
        ((ObjectNode) encendido.get("seguimiento")).put("activo", true);
        leer(guardar(encendido, 1, Uuid7.nuevo()).andExpect(status().isOk()));
        JsonNode rechazo = leer(publicar(null, Uuid7.nuevo()).andExpect(status().isUnprocessableContent()));
        assertThat(rechazo.path("faltas").toString()).contains("seguimiento").contains("invitacion_evento");

        // Un seguimiento mal formado no se guarda.
        ObjectNode mal = (ObjectNode) def.deepCopy();
        ((ObjectNode) mal.get("seguimiento").get("pasos").get(1)).put("tras_minutos", 10);
        JsonNode invalida = leer(guardar(mal, 2, Uuid7.nuevo()).andExpect(status().isUnprocessableContent()));
        assertThat(invalida.path("faltas").get(0).path("campo").asString()).isEqualTo("seguimiento");

        // Compatibilidad: un recorrido sin el bloque se guarda y se publica como antes, sin inventarle uno.
        ObjectNode viejo = (ObjectNode) def.deepCopy();
        viejo.remove("seguimiento");
        ((ObjectNode) viejo.get("pasos").get(0).get("mensaje")).put("texto", "Hola, soy el bot de {{evento}}.");
        guardar(viejo, 2, Uuid7.nuevo()).andExpect(status().isOk());
        JsonNode v2 = leer(publicar(null, Uuid7.nuevo()).andExpect(status().isCreated()));
        assertThat(v2.path("definicion").has("seguimiento")).isFalse();
    }

    @Test
    @DisplayName("publicar crea una versión inmutable, es idempotente por clave, no repite lo mismo y deja auditoría")
    void publicarVersiones() throws Exception {
        JsonNode def = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated())).path("borrador");
        UUID clave = Uuid7.nuevo();
        JsonNode v1 = leer(publicar("Primera versión", clave).andExpect(status().isCreated()));
        assertThat(v1.path("numero").asInt()).isEqualTo(1);
        assertThat(v1.path("vigente").asBoolean()).isTrue();
        assertThat(v1.path("aprobadaPor").asString()).isEqualTo("consola");
        assertThat(v1.path("huella").asString()).hasSize(64);
        assertThat(v1.path("motivo").asString()).isEqualTo("Primera versión");
        // Mismo reintento: la misma versión, sin otra fila.
        assertThat(leer(publicar("Primera versión", clave).andExpect(status().isCreated())).path("numero").asInt()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.recorrido_version").query(Long.class).single()).isEqualTo(1);
        // Lo mismo con otra clave: nada que publicar.
        JsonNode igual = leer(publicar(null, Uuid7.nuevo()).andExpect(status().isConflict()));
        assertThat(igual.path("code").asString()).isEqualTo("sin_cambios");
        // Un cambio: versión 2; la 1 no se toca.
        guardar(conTexto(def, "Hola, soy el bot de {{evento}}."), 1, Uuid7.nuevo()).andExpect(status().isOk());
        JsonNode v2 = leer(publicar(null, Uuid7.nuevo()).andExpect(status().isCreated()));
        assertThat(v2.path("numero").asInt()).isEqualTo(2);
        JsonNode vista = flujo();
        assertThat(vista.path("versionVigente").asInt()).isEqualTo(2);
        assertThat(vista.path("versiones")).hasSize(2);
        assertThat(vista.path("versiones").get(0).path("numero").asInt()).isEqualTo(2);
        assertThat(vista.path("versiones").get(1).path("vigente").asBoolean()).isFalse();
        assertThat(vista.path("versiones").get(1).path("definicion").path("pasos").get(0).path("mensaje").path("texto").asString())
                .doesNotContain("soy el bot");
        assertThat(jdbc.sql("select accion from crm.recorrido_auditoria order by en, id").query(String.class).list())
                .containsExactlyInAnyOrder("BORRADOR_CREADO", "PUBLICADA", "BORRADOR_GUARDADO", "PUBLICADA");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'RECORRIDO_PUBLICADO'").query(Long.class).single()).isEqualTo(2);
        // Motivo largo: 422.
        publicar("x".repeat(301), Uuid7.nuevo()).andExpect(status().isUnprocessableContent());
        // Sin conversación: 404.
        mvc.perform(post("/api/admin/campanas/" + campana(evento, "GRATIS") + "/recorrido/publicaciones")
                .header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("volver a una versión anterior solo mueve el puntero, con motivo obligatorio; quitar deja a la campaña sin conversación")
    void volverYQuitar() throws Exception {
        JsonNode def = leer(crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated())).path("borrador");
        publicar("Una", Uuid7.nuevo()).andExpect(status().isCreated());
        guardar(conTexto(def, "Segunda versión de {{evento}}"), 1, Uuid7.nuevo()).andExpect(status().isOk());
        publicar("Dos", Uuid7.nuevo()).andExpect(status().isCreated());
        long antes = jdbc.sql("select count(*) from crm.recorrido_version").query(Long.class).single();

        UUID clave = Uuid7.nuevo();
        String cuerpo = "{\"version\":1,\"motivo\":\"La segunda confundía\"}";
        JsonNode vuelta = leer(mvc.perform(put(base() + "/vigente").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk()));
        assertThat(vuelta.path("versionVigente").asInt()).isEqualTo(1);
        assertThat(vuelta.path("versiones")).hasSize(2);
        // Solo se movió el puntero: ninguna versión nueva ni cambiada.
        assertThat(jdbc.sql("select count(*) from crm.recorrido_version").query(Long.class).single()).isEqualTo(antes);
        // Reintento con la misma clave: igual, sin otra auditoría.
        mvc.perform(put(base() + "/vigente").header("Idempotency-Key", clave.toString()).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo)).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from crm.recorrido_auditoria where accion = 'VUELTA_ATRAS'").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select motivo from crm.recorrido_auditoria where accion = 'VUELTA_ATRAS'").query(String.class).single())
                .isEqualTo("La segunda confundía");
        // Sin motivo o con una versión que no existe.
        mvc.perform(put(base() + "/vigente").header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":2,\"motivo\":\" \"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(put(base() + "/vigente").header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":9,\"motivo\":\"x\"}")).andExpect(status().isNotFound());
        // Después de volver, publicar lo editado crea la 3 (la numeración no retrocede).
        guardar(conTexto(def, "Tercera versión de {{evento}}"), 2, Uuid7.nuevo()).andExpect(status().isOk());
        assertThat(leer(publicar(null, Uuid7.nuevo()).andExpect(status().isCreated())).path("numero").asInt()).isEqualTo(3);

        // Quitar: motivo obligatorio; el bot vuelve a responder como siempre.
        mvc.perform(delete(base() + "/vigente").header("Idempotency-Key", Uuid7.nuevo().toString())).andExpect(status().isBadRequest());
        UUID claveQuitar = Uuid7.nuevo();
        mvc.perform(delete(base() + "/vigente").param("motivo", "   ").header("Idempotency-Key", Uuid7.nuevo().toString()))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(delete(base() + "/vigente").param("motivo", "Ya no aplica").header("Idempotency-Key", claveQuitar.toString()))
                .andExpect(status().isNoContent());
        mvc.perform(delete(base() + "/vigente").param("motivo", "Ya no aplica").header("Idempotency-Key", claveQuitar.toString()))
                .andExpect(status().isNoContent());
        JsonNode sin = flujo();
        assertThat(sin.path("versionVigente").isMissingNode() || sin.path("versionVigente").isNull()).isTrue();
        assertThat(sin.path("versiones")).hasSize(3);
        assertThat(jdbc.sql("select count(*) from crm.recorrido_auditoria where accion = 'RETIRADA'").query(Long.class).single()).isEqualTo(1);
        // Ya no hay nada que quitar con otra clave.
        mvc.perform(delete(base() + "/vigente").param("motivo", "Otra vez").header("Idempotency-Key", Uuid7.nuevo().toString()))
                .andExpect(status().isNotFound());
        // Y se puede volver a una versión: el bot retoma esa.
        mvc.perform(put(base() + "/vigente").header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":2,\"motivo\":\"Se retoma\"}")).andExpect(status().isOk());
        assertThat(flujo().path("versionVigente").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("el conteo por estado viene de la proyección del bot")
    void conteoPorEstado() throws Exception {
        crear("GRATUITO", Uuid7.nuevo()).andExpect(status().isCreated());
        String sql = "insert into crm.recorrido_persona (recorrido_id, campana_id, conversacion_id, version, paso, estado_canonico,"
                + " abierto, actualizado_en, ultimo_evento_id) values (?, ?, ?, 1, 'bienvenida', ?, ?, ?, ?)";
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql(sql).params(Uuid7.nuevo(), campana, Uuid7.nuevo(), "INTERES", true, t, Uuid7.nuevo()).update();
        jdbc.sql(sql).params(Uuid7.nuevo(), campana, Uuid7.nuevo(), "INTERES", false, t, Uuid7.nuevo()).update();
        jdbc.sql(sql).params(Uuid7.nuevo(), campana, Uuid7.nuevo(), "CHECKIN", true, t, Uuid7.nuevo()).update();
        JsonNode conteo = flujo().path("conteoPorEstado");
        assertThat(conteo).hasSize(2);
        for (JsonNode c : conteo) {
            if (c.path("estado").asString().equals("INTERES")) {
                assertThat(c.path("abiertos").asInt()).isEqualTo(1);
                assertThat(c.path("total").asInt()).isEqualTo(2);
            } else {
                assertThat(c.path("abiertos").asInt()).isEqualTo(1);
                assertThat(c.path("total").asInt()).isEqualTo(1);
            }
        }
    }
}
