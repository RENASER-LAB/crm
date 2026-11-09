package com.renaser.crm.renaser_crm.campanas;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base de las pruebas de campañas contra la API: RENASER WEEK (16–19/09/2026, mié–sáb) y atajos
 * para crear campañas, variantes y subir HTML como lo hace la consola.
 */
abstract class PruebaDeCampanas extends PruebaDeIntegracion {

    protected static final JsonMapper JSON = JsonMapper.builder().build();

    protected Evento semana;
    protected final List<DiaEvento> diasSemana = new ArrayList<>();

    protected Evento crearSemana(String slug) {
        semana = crearEvento(slug, 0, 3);
        diasSemana.clear();
        for (int d = 16; d <= 19; d++) {
            diasSemana.add(crearDia(semana, LocalDate.of(2026, 9, d), LocalTime.of(19, 0), LocalTime.of(21, 0)));
        }
        return semana;
    }

    /** Día 16 = índice 0 … día 19 = índice 3. */
    protected DiaEvento dia(int numero) {
        return diasSemana.get(numero - 16);
    }

    protected JsonNode json(ResultActions r) throws Exception {
        return JSON.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected ResultActions postJson(String url, String cuerpo) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    protected ResultActions putJson(String url, String cuerpo) throws Exception {
        return mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    protected JsonNode leer(String url) throws Exception {
        return json(mvc.perform(get(url)).andExpect(status().isOk()));
    }

    protected UUID crearCampana(UUID eventoId, String nombre, UUID dia) throws Exception {
        String cuerpo = "{\"nombre\":\"" + nombre + "\",\"diaEventoId\":" + (dia == null ? "null" : "\"" + dia + "\"") + "}";
        return UUID.fromString(json(postJson("/api/admin/eventos/" + eventoId + "/campanas", cuerpo)
                .andExpect(status().isCreated())).get("id").asString());
    }

    /** Una landing con nombre y sin borrador de la IA (specs/011: la clave es obligatoria y la IA, por defecto). */
    protected UUID crearVariante(UUID campanaId, String nombre) throws Exception {
        return UUID.fromString(json(mvc.perform(post("/api/admin/campanas/" + campanaId + "/variantes")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + nombre + "\",\"prepararConIA\":false}")).andExpect(status().isCreated()))
                .get("id").asString());
    }

    /** La versión que tiene ahora la campaña: el PUT la pide para no pisar a otra persona (specs/011). */
    protected long versionDe(Object campanaId) throws Exception {
        return leer("/api/admin/campanas/" + campanaId).get("version").asLong();
    }

    /** Guarda la campaña como la consola: con la {@code expectedVersion} que tiene ahora. */
    protected ResultActions putCampana(Object campanaId, String cuerpo) throws Exception {
        tools.jackson.databind.node.ObjectNode json = (tools.jackson.databind.node.ObjectNode) JSON.readTree(cuerpo);
        json.put("expectedVersion", versionDe(campanaId));
        return putJson("/api/admin/campanas/" + campanaId, JSON.writeValueAsString(json));
    }

    protected ResultActions subir(UUID varianteId, String nombreArchivo, String html) throws Exception {
        return subir(varianteId, nombreArchivo, html.getBytes(StandardCharsets.UTF_8));
    }

    protected ResultActions subir(UUID varianteId, String nombreArchivo, byte[] contenido) throws Exception {
        return mvc.perform(multipart("/api/admin/variantes/" + varianteId + "/versiones")
                .file(new MockMultipartFile("archivo", nombreArchivo, MediaType.TEXT_HTML_VALUE, contenido)));
    }

    /** Un sitio del generador (specs/010), como lo sube su panel: el zip compilado para la versión {@code numero}. */
    protected ResultActions subirSitioZip(UUID variante, int numero, byte[] zip) throws Exception {
        return mvc.perform(multipart("/api/admin/variantes/" + variante + "/sitios")
                .file(new MockMultipartFile("archivo", "sitio.zip", "application/zip", zip))
                .param("numero", String.valueOf(numero)));
    }

    protected static byte[] zip(Map<String, String> archivos) throws Exception {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(salida)) {
            for (Map.Entry<String, String> a : new LinkedHashMap<>(archivos).entrySet()) {
                z.putNextEntry(new ZipEntry(a.getKey()));
                z.write(a.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return salida.toByteArray();
    }

    /** Una landing mínima que registra: formulario completo y el selector con las opciones dadas. */
    protected static String landing(String titular, String... opciones) {
        StringBuilder select = new StringBuilder("<select id=\"session\"><option>Selecciona una fecha</option>");
        for (String o : opciones) {
            select.append("<option>").append(o).append("</option>");
        }
        select.append("</select>");
        return "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width\"></head><body>"
                + "<h1>" + titular + "</h1><section id=\"registro\"><form><input id=\"fullname\"><input id=\"email\">"
                + "<input id=\"phone\">" + (opciones.length == 0 ? "" : select) + "<button>Enviar</button></form>"
                + "</section></body></html>";
    }
}
