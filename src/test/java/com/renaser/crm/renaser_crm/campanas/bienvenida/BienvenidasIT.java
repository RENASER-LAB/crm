package com.renaser.crm.renaser_crm.campanas.bienvenida;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;

/**
 * Armar la bienvenida en la consola (specs/019): subir el archivo con los límites de WhatsApp, guardarla por campaña o
 * por evento, el enlace firmado que descarga Meta y qué bienvenida le toca a cada persona.
 */
class BienvenidasIT extends PruebaDeIntegracion {

    private static final byte[] VIDEO = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};

    @Autowired private CampanaRepository campanas;
    @Autowired private BienvenidaDe bienvenidaDe;
    @Autowired private EnlacesFirmados enlaces;
    @Autowired private AtribucionSink atribuciones;

    @Test
    void seArmaUnaBienvenidaConVideoYTextoYQuedaGuardada() throws Exception {
        Campana campana = campana();
        String archivo = subir("VIDEO", "bienvenida.mp4", "video/mp4", VIDEO);

        mvc.perform(put("/api/admin/bienvenidas/campana/" + campana.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orden":"DESPUES_DE_LA_ENTRADA","pasos":[
                                  {"posicion":1,"tipo":"VIDEO","texto":"Mira este video","archivo":%s,"plantillaRespaldo":"bienvenida_video"},
                                  {"posicion":2,"tipo":"TEXTO","texto":"¡Te esperamos!"}]}""".formatted(archivo)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/admin/bienvenidas/campana/" + campana.getId()))
                .andExpect(jsonPath("$.orden").value("DESPUES_DE_LA_ENTRADA"))
                .andExpect(jsonPath("$.pasos.length()").value(2))
                .andExpect(jsonPath("$.pasos[0].tipo").value("VIDEO"))
                .andExpect(jsonPath("$.pasos[0].archivo.mime").value("video/mp4"))
                .andExpect(jsonPath("$.pasos[1].texto").value("¡Te esperamos!"));
        mvc.perform(get("/api/admin/bienvenidas/evento/" + campana.getEventoId())).andExpect(status().isNotFound());
    }

    @Test
    void losArchivosQueWhatsAppNoAceptaSeRechazanAntesDeGuardar() throws Exception {
        mvc.perform(multipart("/api/admin/bienvenidas/archivos").file(new MockMultipartFile("archivo", "a.gif", "image/gif",
                        new byte[10])).param("tipo", "IMAGEN"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/admin/bienvenidas/archivos").file(new MockMultipartFile("archivo", "grande.mp4",
                        "video/mp4", new byte[17 * 1024 * 1024])).param("tipo", "VIDEO"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/bienvenidas/evento/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pasos\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void elEnlaceFirmadoDescargaElArchivoYAlteradoOVencidoNo() throws Exception {
        String clave = JsonPath.read(subir("VIDEO", "v.mp4", "video/mp4", VIDEO), "$.clave");

        String enlace = enlaces.enlace(clave, "video/mp4", Duration.ofHours(1));
        String ruta = enlace.substring(enlace.indexOf("/archivos/"));
        mvc.perform(get(URI.create(ruta))).andExpect(status().isOk()).andExpect(content().contentType("video/mp4"))
                .andExpect(content().bytes(VIDEO));

        mvc.perform(get(URI.create(ruta.replace("video%2Fmp4", "image%2Fpng")))).andExpect(status().isNotFound());
        String vencido = enlaces.enlace(clave, "video/mp4", Duration.ofHours(-1));
        mvc.perform(get(URI.create(vencido.substring(vencido.indexOf("/archivos/"))))).andExpect(status().isNotFound());
        mvc.perform(get("/archivos/bienvenida?clave=" + clave + "&mime=video/mp4&exp=9999999999&firma=00"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aCadaPersonaLeTocaLaDeSuCampanaOLaDelEvento() throws Exception {
        Campana conLaSuya = campana();
        Campana sinLaSuya = campanas.save(new Campana(UUID.randomUUID(), conLaSuya.getEventoId(), null, "Otra", CodigoPublico.nuevo(c -> false), null, "prueba", reloj.instant()));
        guardarTexto("campana/" + conLaSuya.getId(), "Hola de la campaña");
        guardarTexto("evento/" + conLaSuya.getEventoId(), "Hola del evento");

        UUID ana = UUID.randomUUID();
        UUID luis = UUID.randomUUID();
        UUID pia = UUID.randomUUID();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en,"
                        + " version_conversacion, requiere_pago) values (?, ?, 'A', '+51900000001', 'REGISTRADO', now(), now(), 1, false),"
                        + " (?, ?, 'L', '+51900000002', 'REGISTRADO', now(), now(), 1, false),"
                        + " (?, ?, 'P', '+51900000003', 'REGISTRADO', now(), now(), 1, false)")
                .params(ana, conLaSuya.getEventoId(), luis, conLaSuya.getEventoId(), pia, conLaSuya.getEventoId()).update();
        atribuciones.atribuir(ana, conLaSuya.getEventoId(), conLaSuya.getCodigo(), null, AtribucionSink.Canal.LANDING,
                java.util.Map.of());
        atribuciones.atribuir(luis, conLaSuya.getEventoId(), sinLaSuya.getCodigo(), null, AtribucionSink.Canal.LANDING,
                java.util.Map.of());

        assertThat(texto(ana, conLaSuya.getEventoId())).isEqualTo("Hola de la campaña");
        assertThat(texto(luis, conLaSuya.getEventoId())).isEqualTo("Hola del evento");
        assertThat(texto(pia, conLaSuya.getEventoId())).isEqualTo("Hola del evento");
        assertThat(bienvenidaDe.para(pia, UUID.randomUUID())).isEmpty();
    }

    private String texto(UUID asistente, UUID evento) {
        return bienvenidaDe.para(asistente, evento).orElseThrow().pasos().getFirst().texto();
    }

    private void guardarTexto(String ruta, String texto) throws Exception {
        mvc.perform(put("/api/admin/bienvenidas/" + ruta).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pasos\":[{\"posicion\":1,\"tipo\":\"TEXTO\",\"texto\":\"" + texto + "\"}]}"))
                .andExpect(status().isOk());
    }

    private String subir(String tipo, String nombre, String mime, byte[] bytes) throws Exception {
        return mvc.perform(multipart("/api/admin/bienvenidas/archivos").file(new MockMultipartFile("archivo", nombre, mime,
                        bytes)).param("tipo", tipo))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private Campana campana() {
        Evento evento = crearEvento("con-bienvenida-" + UUID.randomUUID().toString().substring(0, 6), 15, 4);
        return campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Con bienvenida", CodigoPublico.nuevo(c -> false), null, "prueba", reloj.instant()));
    }

}
