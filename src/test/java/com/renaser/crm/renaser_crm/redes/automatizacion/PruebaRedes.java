package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Base de las pruebas de las automatizaciones de redes (specs/014). Meta y el portero son los falsos de
 * {@code renaser.redes.automatizacion.modo=fake}. Las tablas {@code red_*} y {@code contacto_red} apuntan a
 * {@code campana}: se vacían aquí, después de cada prueba, para no estorbar a las demás.
 */
public abstract class PruebaRedes extends PruebaDeIntegracion {

    protected static final String BASE = "/api/admin/redes/automatizaciones";
    protected static final String SERVICIO = "token-de-servicio-del-portero-de-prueba";

    @DynamicPropertySource
    static void servicio(DynamicPropertyRegistry registro) {
        registro.add("renaser.redes.automatizacion.servicio-token", () -> SERVICIO);
    }

    @Autowired
    protected ObjectMapper json;

    @AfterEach
    void vaciarRedes() {
        for (String tabla : new String[] {"red_embudo_dia", "red_interaccion_resumen", "contacto_red", "red_regla_variacion",
                "red_regla", "red_cuenta"}) {
            jdbc.sql("delete from crm." + tabla).update();
        }
    }

    protected JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    /** Conecta una cuenta de Instagram con una clave buena y devuelve su vista. */
    protected JsonNode conectar(String red, String idExterno, String usuario, String credencial) throws Exception {
        return leer(mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"red\":\"" + red + "\",\"idExterno\":\"" + idExterno
                        + "\",\"usuario\":\"" + usuario + "\",\"credencial\":\"" + credencial + "\"}"))
                .andExpect(status().isCreated()));
    }

    protected JsonNode conectarInstagram() throws Exception {
        return conectar("INSTAGRAM", "17841400000000001", "renaser.consulting", "IGAAclave-larga-de-prueba-0001");
    }

    protected UUID campana(Evento e) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña de redes', ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(id, e.getId(), "r" + id.toString().substring(24, 31), ahora, ahora).update();
        return id;
    }

    protected ResultActions catalogo(long desde) throws Exception {
        return mvc.perform(get("/api/integraciones/redes/v1/catalogo").param("desde", String.valueOf(desde))
                .header("Authorization", "Bearer " + SERVICIO));
    }
}
