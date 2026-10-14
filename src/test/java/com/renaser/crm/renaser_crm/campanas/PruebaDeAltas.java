package com.renaser.crm.renaser_crm.campanas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * Base de las pruebas de la spec 011 (alta, lista para publicar, publicar, borradores y otra landing): atajos
 * para dar de alta una campaña como lo hace la consola y para dejarla lista.
 */
abstract class PruebaDeAltas extends PruebaDeCampanas {

    /** La consola no manda los nulos: ausente o null es lo mismo. */
    static boolean sinValor(JsonNode nodo, String campo) {
        return nodo.get(campo) == null || nodo.get(campo).isNull();
    }

    protected LocalDate enDias(int n) {
        return LocalDate.now(zona).plusDays(n);
    }

    protected ResultActions alta(UUID clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/altas").header("Idempotency-Key", clave.toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    /** Evento nuevo con una campaña de un día en Arequipa; {@code extra} va dentro de {@code campana}. */
    protected JsonNode altaSimple(String nombre, LocalDate fecha, String extra, boolean conIa) throws Exception {
        String cuerpo = """
                {"evento":{"nombre":"%s","quienDirige":"Ana Torres"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"%s},
                 "prepararConIA":%s}""".formatted(nombre, fecha, extra, conIa);
        return json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isCreated()));
    }

    protected JsonNode preparacion(Object campanaId) throws Exception {
        return json(mvc.perform(get("/api/admin/campanas/" + campanaId + "/preparacion")).andExpect(status().isOk()));
    }

    protected JsonNode pieza(JsonNode preparacion, String clave) {
        for (JsonNode p : preparacion.get("piezas")) {
            if (p.get("clave").asString().equals(clave)) {
                return p;
            }
        }
        throw new AssertionError("No hay pieza " + clave + " en " + preparacion);
    }

    protected ResultActions publicar(Object campanaId, UUID clave, boolean ahora) throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campanaId + "/publicar")
                .header("Idempotency-Key", clave.toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"publicarAhora\":" + ahora + "}"));
    }

    /** Una landing de un solo día, sin selector, con la fecha y la sede de la campaña: se revisa y se aprueba. */
    protected void aprobarLanding(Object varianteId, LocalDate fecha) throws Exception {
        String html = "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width\"></head><body>"
                + "<h1>Despierta tu riqueza</h1><p>" + FormatoParaPersonas.fecha(fecha) + " · 6:00 p. m. · Hotel Libertador</p>"
                + "<section id=\"registro\"><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\">"
                + "<button>Enviar</button></form></section></body></html>";
        subir(UUID.fromString(varianteId.toString()), "landing.html", html).andExpect(status().is2xxSuccessful());
        postJson("/api/admin/variantes/" + varianteId + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk());
    }

    /** Genera el flyer con el redactor de prueba y pone en uso su primera versión. */
    protected void flyerEnUso(Object campanaId) throws Exception {
        JsonNode g = json(postJson("/api/admin/campanas/" + campanaId + "/flyer/generaciones",
                "{\"idPeticion\":\"" + UUID.randomUUID() + "\"}").andExpect(status().is2xxSuccessful()));
        String version = g.get("versiones").get(0).get("id").asString();
        mvc.perform(put("/api/admin/campanas/" + campanaId + "/flyer/en-uso").contentType(MediaType.APPLICATION_JSON)
                .content("{\"versionId\":\"" + version + "\"}")).andExpect(status().isOk());
    }

    /** Lo que deja una campaña lista para publicar: su landing aprobada y su flyer en uso. */
    protected void dejarLista(JsonNode alta, LocalDate fecha) throws Exception {
        aprobarLanding(alta.get("varianteId").asString(), fecha);
        flyerEnUso(alta.get("campanaId").asString());
    }
}
