package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.api.IndiceContactos;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.conversationclient.ObservacionesConversacion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** T031: observaciones con evidencia, versiones frente a correcciones del CRM y atomicidad. */
class ObservacionesConversacionIT extends BaseConversacionUS4 {
    @Autowired ObservacionesConversacion observaciones;

    @BeforeEach
    void prepararEvento() {
        eventos.save(new Evento(EVENTO, "us4-observaciones", "Evento ficticio", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
    }

    ObjectNode observacion(String telefono, String campo, String valor, String evidencia, double confianza, Instant cuando) {
        UUID id = Uuid7.nuevo();
        ObjectNode d = json.createObjectNode();
        d.set("subject_ref", sujeto(telefono, cuando));
        d.put("observacion_id", id.toString());
        d.put("sujeto", "interlocutor");
        d.put("campo", campo);
        d.put("valor", valor);
        d.put("evidencia", evidencia);
        d.put("confianza", confianza);
        d.putNull("version_base_crm");
        return sobre("observacion.captada", "observacion", id, 1, d);
    }

    JsonNode registrar(ObjectNode n) throws Exception {
        return json.readTree(enviar("/observaciones", n, TOKEN).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    JsonNode recuperar(ObjectNode n) throws Exception {
        return json.readTree(mvc.perform(get(BASE + "/observaciones/" + n.path("event_id").asString())
                        .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    String valor(String telefono, String campo) {
        return observaciones.vigente(AMBITO, telefono, campo).map(ObservacionesConversacion.Dato::valor).orElse(null);
    }

    @Test
    void elHashDelPayloadCoincideConElDelServicioPython() {
        // Vector calculado con renaser_conversacion.dominio.modelos.digest (json.dumps ordenado,
        // compacto, ensure_ascii=False, conservando nulos).
        String payload = """
                {"subject_ref":{"account_id":"0199aabc-0000-7000-8000-000000000001","interlocutor":"51999999041",
                "conversation_id":"0199aabc-0000-7000-8000-000000000003","message_id":"0199aabc-0000-7000-8000-0000000000aa",
                "provider_message_id":"wamid.ficticio.1","occurred_at":"2026-10-02T15:00:00Z","evidence_hash":"%s"},
                "observacion_id":"0199aabc-0000-7000-8000-0000000000bb","sujeto":"interlocutor","campo":"nombre",
                "valor":"Rosa Ñañez","evidencia":"Me llamo Rosa Ñañez","confianza":0.95,"version_base_crm":null}
                """.formatted("a".repeat(64));
        assertThat(contrato.hashExacto(json.readTree(payload)))
                .isEqualTo("064513f309a527f1a27e06b5058f44cadc68a0541a25a4b915081d1aeaf594a3");
    }

    @Test
    void aplicaUnaVezYCadaReintentoDevuelveElMismoResultado() throws Exception {
        ObjectNode n = observacion("51999999041", "nombre", "Rosa Ñañez", "Me llamo Rosa Ñañez", 0.95, Instant.now());
        JsonNode original = registrar(n);
        assertThat(original.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(original.path("revision").asLong()).isEqualTo(1);
        assertThat(original.path("event_id").asString()).isEqualTo(n.path("event_id").asString());
        assertThat(original.propertyNames()).containsOnly("event_id", "estado", "revision");
        for (int i = 0; i < 30; i++) {
            assertThat(registrar(n)).isEqualTo(original);
            assertThat(recuperar(n)).isEqualTo(original);
        }
        assertThat(valor("+51999999041", "nombre")).isEqualTo("Rosa Ñañez");
        assertThat(jdbc.sql("select count(*) from crm.conversacion_observacion").query(Long.class).single()).isEqualTo(1);
        // Un nombre de alguien sin ficha la crea (interesado CONSULTA, como el menú con un desconocido),
        // así que la observación ya queda vinculada a ese contacto.
        assertThat(jdbc.sql("select nombre || '|' || origen from crm.interesado where telefono_normalizado = '+51999999041'")
                .query(String.class).list()).containsExactly("Rosa Ñañez|CONSULTA");
        assertThat(jdbc.sql("select crm_contact_id from crm.conversacion_observacion").query(UUID.class).single())
                .isEqualTo(JsonContrato.contactoPublico("+51999999041"));
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CONVERSACION_OBSERVACION'")
                .query(Long.class).single()).isEqualTo(1);

        ((ObjectNode) n.path("payload")).put("valor", "Otra Persona");
        ((ObjectNode) n.path("payload")).put("evidencia", "Me llamo Otra Persona");
        enviar("/observaciones", rehash(n), TOKEN).andExpect(status().isConflict());
        assertThat(valor("+51999999041", "nombre")).isEqualTo("Rosa Ñañez");
    }

    @Test
    void conFichaEnElCrmGuardaElIdPublicoOpacoDelContacto() throws Exception {
        jdbc.sql("""
                insert into crm.interesado (id, telefono_normalizado, evento_id, evento_clave, origen, temperatura, primer_contacto, ultimo_contacto)
                values (?, '+51999999042', ?, ?, 'MENU', 'FRIO', ?, ?)
                """).params(UUID.randomUUID(), EVENTO, EVENTO, java.sql.Timestamp.from(Instant.now()), java.sql.Timestamp.from(Instant.now())).update();
        registrar(observacion("51999999042", "ciudad", "Arequipa", "Vivo en Arequipa", 0.9, Instant.now()));
        UUID contacto = jdbc.sql("select crm_contact_id from crm.conversacion_observacion").query(UUID.class).single();
        assertThat(contacto).isEqualTo(IndiceContactos.idDe("+51999999042")).isEqualTo(JsonContrato.contactoPublico("+51999999042"));
        assertThat(contacto.version()).isEqualTo(3);
        // La ciudad va como etiqueta: el interesado que ya existía no cambia ni se duplica.
        assertThat(jdbc.sql("select count(*) from crm.interesado where nombre is null").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select temperatura from crm.interesado").query(String.class).single()).isEqualTo("FRIO");
    }

    @Test
    void datoDeTerceroAmbiguoOSinRespaldoNoSeAplica() throws Exception {
        JsonNode tercero = registrar(observacion("51999999043", "ciudad", "Cusco", "Mi hermana vive en Cusco", 0.99, Instant.now()));
        assertThat(tercero.path("estado").asString()).isEqualTo("INTERVENCION");
        assertThat(tercero.path("reason").asString()).isEqualTo("dato_ambiguo");
        JsonNode sinRespaldo = registrar(observacion("51999999043", "ciudad", "Lima", "Vivo en Arequipa", 0.99, Instant.now()));
        assertThat(sinRespaldo.path("estado").asString()).isEqualTo("RECHAZADO");
        JsonNode dudoso = registrar(observacion("51999999043", "nombre", "Rosa", "Me llamo Rosa", 0.3, Instant.now()));
        assertThat(dudoso.path("reason").asString()).isEqualTo("confianza_insuficiente");
        JsonNode dos = registrar(observacion("51999999043", "nombre", "Rosa y Juan", "Me llamo Rosa y Juan", 0.9, Instant.now()));
        assertThat(dos.path("estado").asString()).isEqualTo("INTERVENCION");
        assertThat(jdbc.sql("select count(*) from crm.conversacion_dato_contacto").query(Long.class).single()).isZero();
        // Se conservan las propuestas y su evidencia, sin aplicarlas.
        assertThat(jdbc.sql("select count(*) from crm.conversacion_observacion").query(Long.class).single()).isEqualTo(4);
    }

    @Test
    void unaCorreccionDelCrmMasRecienteGanaYSoloLaReemplazaQuienLaVio() throws Exception {
        Instant antes = Instant.now().minus(10, ChronoUnit.MINUTES);
        assertThat(registrar(observacion("51999999044", "ciudad", "Cusco", "Vivo en Cusco", 0.9, antes))
                .path("estado").asString()).isEqualTo("APLICADO");
        var corregido = observaciones.corregir(AMBITO, "+51999999044", "ciudad", "Arequipa", "consola:ana");
        assertThat(corregido.revision()).isEqualTo(2);
        // Captada antes de la corrección y entregada después (reconexión): no pisa.
        JsonNode viejo = registrar(observacion("51999999044", "ciudad", "Puno", "Vivo en Puno", 0.9, antes.plusSeconds(300)));
        assertThat(viejo.path("estado").asString()).isEqualTo("CONFLICTO");
        assertThat(viejo.path("reason").asString()).isEqualTo("correccion_crm_mas_reciente");
        assertThat(viejo.path("revision").asLong()).isEqualTo(2);
        // Posterior pero sin haber visto la corrección: tampoco.
        JsonNode ciego = registrar(observacion("51999999044", "ciudad", "Tacna", "Vivo en Tacna", 0.9, Instant.now().plusSeconds(5)));
        assertThat(ciego.path("reason").asString()).isEqualTo("correccion_crm_sin_version_base");
        ObjectNode base = observacion("51999999044", "ciudad", "Tacna", "Vivo en Tacna", 0.9, Instant.now().plusSeconds(10));
        ((ObjectNode) base.path("payload")).put("version_base_crm", 1);
        assertThat(registrar(rehash(base)).path("reason").asString()).isEqualTo("version_crm_cambio");
        assertThat(valor("+51999999044", "ciudad")).isEqualTo("Arequipa");
        ObjectNode vista = observacion("51999999044", "ciudad", "Tacna", "Vivo en Tacna", 0.9, Instant.now().plusSeconds(15));
        ((ObjectNode) vista.path("payload")).put("version_base_crm", 2);
        JsonNode aplicado = registrar(rehash(vista));
        assertThat(aplicado.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(aplicado.path("revision").asLong()).isEqualTo(3);
        assertThat(valor("+51999999044", "ciudad")).isEqualTo("Tacna");
    }

    @Test
    void eventosViejosSeRechazanSinCambiarElDato() throws Exception {
        Instant ahora = Instant.now();
        registrar(observacion("51999999045", "interes", "el congreso de octubre", "Me interesa el congreso de octubre", 0.9, ahora));
        JsonNode antiguo = registrar(observacion("51999999045", "interes", "becas", "Me interesa becas", 0.9, ahora.minusSeconds(600)));
        assertThat(antiguo.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(antiguo.path("reason").asString()).isEqualTo("observacion_antigua");
        // Misma observación reenviada con una versión de entidad anterior (otro event_id).
        ObjectNode v2 = observacion("51999999045", "interes", "talleres", "Me interesa talleres", 0.9, ahora.plusSeconds(1));
        v2.put("entity_version", 2);
        assertThat(registrar(v2).path("estado").asString()).isEqualTo("APLICADO");
        ObjectNode v1 = v2.deepCopy();
        v1.put("event_id", Uuid7.nuevo().toString());
        v1.put("entity_version", 1);
        JsonNode viejo = registrar(v1);
        assertThat(viejo.path("reason").asString()).isEqualTo("version_entidad_antigua");
        assertThat(valor("+51999999045", "interes")).isEqualTo("talleres");
    }

    @Test
    void falloAlGuardarElResultadoRevierteElCambioDelDato() throws Exception {
        ObjectNode n = observacion("51999999046", "nombre", "Rosa", "Me llamo Rosa", 0.9, Instant.now());
        jdbc.sql("alter table crm.conversacion_observacion add constraint fallo_observacion check (event_id <> '"
                + n.path("event_id").asString() + "')").update();
        try {
            enviar("/observaciones", n, TOKEN).andExpect(status().isServiceUnavailable());
            assertThat(jdbc.sql("select count(*) from crm.conversacion_dato_contacto").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CONVERSACION_OBSERVACION'")
                    .query(Long.class).single()).isZero();
        } finally {
            jdbc.sql("alter table crm.conversacion_observacion drop constraint fallo_observacion").update();
        }
        mvc.perform(get(BASE + "/observaciones/" + n.path("event_id").asString())
                .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
        assertThat(registrar(n).path("estado").asString()).isEqualTo("APLICADO");
    }

    @Test
    void credencialAmbitoCuentaHashYOrigenSeExigen() throws Exception {
        ObjectNode n = observacion("51999999047", "nombre", "Rosa", "Me llamo Rosa", 0.9, Instant.now());
        enviar("/observaciones", n, null).andExpect(status().isUnauthorized());
        enviar("/observaciones", n, TOKEN_LECTURA).andExpect(status().isForbidden());
        ObjectNode otroAmbito = n.deepCopy().put("ambito", "otro-ambito");
        enviar("/observaciones", otroAmbito, TOKEN).andExpect(status().isForbidden());
        ObjectNode otraCuenta = n.deepCopy();
        ((ObjectNode) otraCuenta.path("payload").path("subject_ref")).put("account_id", Uuid7.nuevo().toString());
        enviar("/observaciones", rehash(otraCuenta), TOKEN).andExpect(status().isForbidden());
        ObjectNode alterado = n.deepCopy();
        ((ObjectNode) alterado.path("payload")).put("valor", "Otra");
        enviar("/observaciones", alterado, TOKEN).andExpect(status().isUnprocessableEntity());
        ObjectNode eco = n.deepCopy().put("origin", "crm");
        enviar("/observaciones", eco, TOKEN).andExpect(status().isUnprocessableEntity());
        ObjectNode tercero = n.deepCopy();
        ((ObjectNode) tercero.path("payload")).put("sujeto", "hermana");
        enviar("/observaciones", rehash(tercero), TOKEN).andExpect(status().isUnprocessableEntity());
        ObjectNode clave = n.deepCopy();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE + "/observaciones")
                        .header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", Uuid7.nuevo().toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(json.writeValueAsString(clave)))
                .andExpect(status().isConflict());
        assertThat(jdbc.sql("select count(*) from crm.conversacion_observacion").query(Long.class).single()).isZero();
        // Lectura con la credencial de solo lectura: 404 mientras no exista.
        mvc.perform(get(BASE + "/observaciones/" + n.path("event_id").asString())
                .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN_LECTURA))
                .andExpect(status().isNotFound());
    }

    @Test
    void unSujetoSuprimidoNoGuardaDatosNuevos() throws Exception {
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, '+51999999048', 'BAJA', 'PRUEBA', ?)")
                .params(UUID.randomUUID(), java.sql.Timestamp.from(Instant.now())).update();
        JsonNode r = registrar(observacion("51999999048", "nombre", "Rosa", "Me llamo Rosa", 0.9, Instant.now()));
        assertThat(r.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(r.path("reason").asString()).isEqualTo("sujeto_suprimido");
        assertThat(jdbc.sql("select count(*) from crm.conversacion_dato_contacto").query(Long.class).single()).isZero();
    }

    @Test
    void laCaptacionDesdeRedesLlegaALaFichaComoConElBotDeSpring() throws Exception {
        Instant ahora = Instant.now();
        assertThat(registrar(observacion("51999999051", "interes", "insta", "hola, vengo de insta", 1.0, ahora))
                .path("estado").asString()).isEqualTo("APLICADO");
        assertThat(registrar(observacion("51999999051", "nombre", "Ana Torres", "Ana Torres", 1.0, ahora.plusSeconds(5)))
                .path("estado").asString()).isEqualTo("APLICADO");
        assertThat(registrar(observacion("51999999051", "ciudad", "Arequipa", "Arequipa", 1.0, ahora.plusSeconds(10)))
                .path("estado").asString()).isEqualTo("APLICADO");

        assertThat(jdbc.sql("select nombre, origen from crm.interesado where telefono_normalizado = '+51999999051'")
                .query((rs, i) -> rs.getString(1) + "|" + rs.getString(2)).list()).containsExactly("Ana Torres|REDES");
        assertThat(jdbc.sql("select etiqueta from crm.contacto_etiqueta where telefono_normalizado = '+51999999051'")
                .query(String.class).list()).containsExactlyInAnyOrder("instagram", "arequipa");

        // Repetir la ciudad (otra observación, mismo valor) no duplica la nota.
        registrar(observacion("51999999051", "ciudad", "Arequipa", "Arequipa", 1.0, ahora.plusSeconds(20)));
        assertThat(jdbc.sql("select count(*) from crm.contacto_nota where telefono_normalizado = '+51999999051'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void aUnAsistenteNoSeLeCreaInteresado() throws Exception {
        jdbc.sql("""
                insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)
                values (?, ?, 'Inscrita', '+51999999052', 'REGISTRADO', now(), now())
                """).params(Uuid7.nuevo(), EVENTO).update();
        registrar(observacion("51999999052", "interes", "Instagram", "vengo de Instagram", 1.0, Instant.now()));
        assertThat(jdbc.sql("select count(*) from crm.interesado where telefono_normalizado = '+51999999052'")
                .query(Long.class).single()).isZero();
    }
}
