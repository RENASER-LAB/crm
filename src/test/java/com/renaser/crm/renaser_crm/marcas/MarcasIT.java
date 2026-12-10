package com.renaser.crm.renaser_crm.marcas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Marcas y cuentas de Meta, de punta a punta en H2 con el portafolio falso (spec 029, fase 1: AC-02, AC-03, AC-04, AC-07 y
 * AC-09 en lo que toca a cuentas). La parte HTTP de Meta (límite, permisos, compartidas) la prueba
 * {@link SincronizacionConMetaSimuladaIT}.
 */
class MarcasIT extends PruebaDeIntegracion {

    private static final String MARCAS = "/api/admin/marcas";
    private static final String CUENTAS = "/api/admin/cuentas-meta";
    private static final UUID NUMERO = UUID.fromString("0192b000-0000-7000-8000-000000000001");

    @MockitoBean
    com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion numeros;
    @Autowired
    ObjectMapper json;

    @BeforeEach
    void bot() {
        // Estas pruebas parten de cero marcas (la base de pruebas siembra las cuatro de V58).
        jdbc.sql("delete from crm.marca").update();
        when(numeros.disponibles()).thenReturn(List.of(new NumerosWhatsApp.Numero(NUMERO, "Kelin", "51969485100")));
    }

    @Test
    @DisplayName("crear, editar, archivar y restaurar una marca; el nombre repetido y el vacío se rechazan")
    void crudDeMarcas() throws Exception {
        JsonNode m = crear("Paraíso Renaser", 201);
        assertThat(m.get("slug").asText()).isEqualTo("paraiso-renaser");
        assertThat(m.get("iniciales").asText()).isEqualTo("PR");
        assertThat(m.get("color").asText()).matches("#[0-9a-f]{6}");
        assertThat(m.get("archivada").asBoolean()).isFalse();

        assertThat(crear("  paraiso   RENASER ", 409).get("code").asText()).isEqualTo("marca_repetida");
        assertThat(crear("  ", 422).get("code").asText()).isEqualTo("marca_invalida");

        String id = m.get("id").asText();
        JsonNode editada = json.readTree(mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Paraíso Renaser Perú\",\"iniciales\":\"pp\",\"color\":\"#112233\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(editada.get("nombre").asText()).isEqualTo("Paraíso Renaser Perú");
        assertThat(editada.get("iniciales").asText()).isEqualTo("PP");
        assertThat(editada.get("slug").asText()).isEqualTo("paraiso-renaser");
        mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"X\",\"color\":\"rojo\"}"))
                .andExpect(status().isUnprocessableContent());

        accion(id, "archivar");
        assertThat(lista("archivadas=false")).isEmpty();
        assertThat(lista("archivadas=true")).hasSize(1);
        assertThat(detalle(id).get("archivada").asBoolean()).isTrue();
        accion(id, "restaurar");
        assertThat(detalle(id).get("archivada").asBoolean()).isFalse();

        mvc.perform(get(MARCAS + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
        assertThat(contar("MARCA_CREADA")).isEqualTo(1);
        assertThat(contar("MARCA_ARCHIVADA")).isEqualTo(1);
        assertThat(contar("MARCA_RESTAURADA")).isEqualTo(1);
        // La auditoría lleva el nombre de la marca y nada más.
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'MARCA_CREADA'").query(String.class).single())
                .isEqualTo("nombre=Paraíso Renaser");
    }

    @Test
    @DisplayName("AC-02: sincronizar lista páginas, Instagram, anuncios y las compartidas «Sin asignar»; repetir no duplica")
    void sincronizarListaTodo() throws Exception {
        JsonNode r = sincronizar();
        // 3 páginas + 3 Instagram + 1 cuenta de anuncios propia; las compartidas de anuncios piden ads_read y el falso no lo tiene.
        assertThat(r.get("nuevas").asInt()).isEqualTo(7);
        assertThat(r.get("permisosFaltantes").get(0).asText()).isEqualTo("ads_read");
        assertThat(r.get("numerosSinConectar")).hasSize(1);
        assertThat(sincronizar().get("nuevas").asInt()).isZero();

        JsonNode v = cuentas();
        assertThat(v.get("whatsappDisponible").asBoolean()).isTrue();
        assertThat(v.get("sincronizacionHabilitada").asBoolean()).isTrue();
        assertThat(v.get("permisosFaltantes").get(0).asText()).isEqualTo("ads_read");
        // 3 páginas + 3 Instagram + 1 anuncios + 1 número del bot.
        assertThat(v.get("cuentas")).hasSize(8);
        v.get("cuentas").forEach(c -> assertThat(c.get("sinAsignar").asBoolean()).isTrue());
        JsonNode kelin = fila(v, "facebook", "Kelin Merma");
        assertThat(kelin.get("compartida").asBoolean()).isTrue();
        assertThat(kelin.get("dueno").asText()).isEqualTo("Kelin Merma");
        assertThat(fila(v, "facebook", "Paraíso Renaser").get("compartida").asBoolean()).isFalse();
        // Nacen apagadas y sin credencial: el equipo las conecta desde Redes.
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta where activa = true or credencial_cifrada is not null")
                .query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("AC-04: asignar una cuenta la muestra en su marca; una archivada no recibe cuentas; se puede soltar")
    void asignarCuentas() throws Exception {
        sincronizar();
        String marca = crear("Escuela Renaser", 201).get("id").asText();
        JsonNode v = cuentas();
        String pagina = fila(v, "facebook", "Escuela Renaser").get("id").asText();
        String ig = fila(v, "instagram", "escuelarenaser").get("id").asText();
        String anuncios = fila(v, "anuncios", "Renaser Lab - anuncios").get("id").asText();

        asignar("facebook", pagina, marca, 204);
        asignar("instagram", ig, marca, 204);
        asignar("anuncios", anuncios, marca, 204);
        asignar("whatsapp", NUMERO.toString(), marca, 204);
        JsonNode despues = cuentas();
        assertThat(fila(despues, "facebook", "Escuela Renaser").get("marcaNombre").asText()).isEqualTo("Escuela Renaser");
        assertThat(fila(despues, "whatsapp", "Kelin").get("marcaId").asText()).isEqualTo(marca);
        assertThat(detalle(marca).get("cuentas").asInt()).isEqualTo(4);
        assertThat(contar("CUENTA_META_ASIGNADA")).isEqualTo(4);

        asignar("facebook", UUID.randomUUID().toString(), marca, 404);
        asignar("whatsapp", UUID.randomUUID().toString(), marca, 404);
        asignar("tiktok", pagina, marca, 404);
        asignar("facebook", pagina, UUID.randomUUID().toString(), 404);

        accion(marca, "archivar");
        asignar("facebook", fila(despues, "facebook", "Paraíso Renaser").get("id").asText(), marca, 409);
        // Soltar una cuenta con «marcaId»: null la deja «Sin asignar».
        asignar("facebook", pagina, null, 204);
        assertThat(fila(cuentas(), "facebook", "Escuela Renaser").get("sinAsignar").asBoolean()).isTrue();
        assertThat(detalle(marca).get("cuentas").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("AC-09: una marca con cuentas no se elimina (no hay DELETE), solo se archiva y conserva sus cuentas")
    void marcaConCuentasNoSeElimina() throws Exception {
        sincronizar();
        String marca = crear("Kelin Merma", 201).get("id").asText();
        asignar("facebook", fila(cuentas(), "facebook", "Kelin Merma").get("id").asText(), marca, 204);

        mvc.perform(delete(MARCAS + "/" + marca)).andExpect(status().isMethodNotAllowed());
        assertThat(jdbc.sql("select count(*) from crm.marca").query(Long.class).single()).isEqualTo(1L);

        accion(marca, "archivar");
        assertThat(detalle(marca).get("archivada").asBoolean()).isTrue();
        assertThat(detalle(marca).get("cuentas").asInt()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta where marca_id is not null").query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    @DisplayName("AC-03: lo que Meta ya no muestra queda «Por reconectar» y no se borra; lo cargado a mano no se toca")
    void loPerdidoNoSeBorra() throws Exception {
        UUID huerfana = UUID.randomUUID();
        UUID manual = UUID.randomUUID();
        for (Object[] c : new Object[][] {{huerfana, "FB-VIEJA", "1528892082259280"}, {manual, "FB-MANUAL", null}}) {
            jdbc.sql("insert into crm.red_cuenta (id, red, id_externo, usuario, created_at, updated_at, id_portafolio)"
                    + " values (?, 'FACEBOOK', ?, 'Cuenta vieja', current_timestamp, current_timestamp, ?)")
                    .params(c[0], c[1], c[2]).update();
        }

        JsonNode r = sincronizar();
        assertThat(r.get("porReconectar").asInt()).isEqualTo(1);
        assertThat(estadoRed(huerfana)).isEqualTo("REQUIERE_RECONEXION");
        assertThat(estadoRed(manual)).isEqualTo("PAUSADA");
        assertThat(fila(cuentas(), "facebook", "Cuenta vieja")).isNotNull();
    }

    @Test
    @DisplayName("si el bot no contesta, la vista sale sin números y lo dice; asignar un número da 503")
    void sinBot() throws Exception {
        when(numeros.disponibles()).thenThrow(new NumerosWhatsApp.NoDisponible("sin bot"));
        sincronizar();
        assertThat(cuentas().get("whatsappDisponible").asBoolean()).isFalse();
        String marca = crear("Paraíso Renaser", 201).get("id").asText();
        asignar("whatsapp", NUMERO.toString(), marca, 503);
    }

    @Test
    @DisplayName("C1: la voz se crea y se edita; vacía es válida; 2001 caracteres se rechaza; la auditoría no lleva su texto")
    void vozDeLaMarca() throws Exception {
        String voz = "Cercana y directa. Habla de tú.";
        JsonNode m = json.readTree(mvc.perform(post(MARCAS).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("nombre", "Marca de prueba", "voz", voz))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String id = m.get("id").asText();
        assertThat(m.get("voz").asText()).isEqualTo(voz);
        assertThat(m.get("tieneLogo").asBoolean()).isFalse();
        assertThat(detalle(id).get("voz").asText()).isEqualTo(voz);

        String otra = "Formal, sin emojis.";
        JsonNode editada = json.readTree(mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("nombre", "Marca de prueba", "voz", otra))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(editada.get("voz").asText()).isEqualTo(otra);

        // El límite es 2000: justo en el tope pasa, uno más se rechaza sin recortar.
        mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("nombre", "Marca de prueba", "voz", "a".repeat(2000)))))
                .andExpect(status().isOk());
        String rechazo = mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("nombre", "Marca de prueba", "voz", "a".repeat(2001)))))
                .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(rechazo).get("code").asText()).isEqualTo("voz_invalida");
        assertThat(detalle(id).get("voz").asText()).hasSize(2000);

        // Vacía es válida: la marca queda sin voz.
        mvc.perform(put(MARCAS + "/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Marca de prueba\",\"voz\":\"   \"}")).andExpect(status().isOk());
        assertThat(detalle(id).has("voz")).isFalse();

        // La auditoría dice que la voz cambió, nunca lo que dice.
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion in ('MARCA_CREADA','MARCA_ACTUALIZADA')")
                .query(String.class).list()).isNotEmpty().allSatisfy(d -> assertThat(d)
                        .doesNotContain(voz).doesNotContain(otra).doesNotContain("aaaa"));
        assertThat(jdbc.sql("select count(*) from crm.auditoria where detalle like '%voz cambiada%'").query(Long.class).single())
                .isGreaterThanOrEqualTo(3L);
    }

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private org.springframework.test.web.servlet.ResultActions subirLogo(String id, String tipo, byte[] bytes) throws Exception {
        return mvc.perform(multipart(MARCAS + "/" + id + "/logo")
                .file(new org.springframework.mock.web.MockMultipartFile("archivo", "logo.png", tipo, bytes)));
    }

    @Test
    @DisplayName("C1: el logo se sube, se lee con su tipo, se reemplaza y se quita; tipo o tamaño malo da 400; archivada da 409")
    void logoDeLaMarca() throws Exception {
        String id = crear("Marca con logo", 201).get("id").asText();
        mvc.perform(get(MARCAS + "/" + id + "/logo")).andExpect(status().isNotFound());

        JsonNode subida = json.readTree(subirLogo(id, "image/png", PNG).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(subida.get("tieneLogo").asBoolean()).isTrue();
        var leido = mvc.perform(get(MARCAS + "/" + id + "/logo")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(leido.getContentType()).isEqualTo("image/png");
        assertThat(leido.getContentAsByteArray()).isEqualTo(PNG);

        // Reemplazar deja el nuevo; la clave cambia (el archivo anterior queda en el almacén).
        String claveVieja = jdbc.sql("select logo_clave from crm.marca where id = ?").param(UUID.fromString(id)).query(String.class).single();
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0};
        subirLogo(id, "image/jpeg", jpeg).andExpect(status().isOk());
        assertThat(jdbc.sql("select logo_clave from crm.marca where id = ?").param(UUID.fromString(id)).query(String.class).single())
                .isNotEqualTo(claveVieja);
        assertThat(mvc.perform(get(MARCAS + "/" + id + "/logo")).andReturn().getResponse().getContentType()).isEqualTo("image/jpeg");

        // Tipo no permitido, imagen que no lo es y archivo de más de 5 MB.
        assertThat(json.readTree(subirLogo(id, "text/html", "<script>1</script>".getBytes()).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString()).get("code").asText()).isEqualTo("archivo_invalido");
        subirLogo(id, "image/png", "<script>1</script>".getBytes()).andExpect(status().isBadRequest());
        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, grande, 0, PNG.length);
        subirLogo(id, "image/png", grande).andExpect(status().isBadRequest());
        assertThat(detalle(id).get("tieneLogo").asBoolean()).isTrue();

        mvc.perform(delete(MARCAS + "/" + id + "/logo")).andExpect(status().isNoContent());
        assertThat(detalle(id).get("tieneLogo").asBoolean()).isFalse();
        mvc.perform(get(MARCAS + "/" + id + "/logo")).andExpect(status().isNotFound());

        // Archivada: ni sube ni quita.
        accion(id, "archivar");
        assertThat(json.readTree(subirLogo(id, "image/png", PNG).andExpect(status().isConflict()).andReturn().getResponse()
                .getContentAsString()).get("code").asText()).isEqualTo("marca_archivada");
        mvc.perform(delete(MARCAS + "/" + id + "/logo")).andExpect(status().isConflict());
        subirLogo(UUID.randomUUID().toString(), "image/png", PNG).andExpect(status().isNotFound());
        assertThat(contar("MARCA_LOGO_ACTUALIZADO")).isEqualTo(3L);
    }

    // ------------------------------------------------------------------ ayudas

    private JsonNode crear(String nombre, int estado) throws Exception {
        return json.readTree(mvc.perform(post(MARCAS).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + nombre + "\"}")).andExpect(status().is(estado)).andReturn().getResponse()
                .getContentAsString());
    }

    private JsonNode detalle(String id) throws Exception {
        return json.readTree(mvc.perform(get(MARCAS + "/" + id)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private JsonNode lista(String consulta) throws Exception {
        return json.readTree(mvc.perform(get(MARCAS + "?" + consulta)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private void accion(String id, String accion) throws Exception {
        mvc.perform(post(MARCAS + "/" + id + "/" + accion)).andExpect(status().isOk());
    }

    private JsonNode sincronizar() throws Exception {
        return json.readTree(mvc.perform(post(CUENTAS + "/sincronizar")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private JsonNode cuentas() throws Exception {
        return json.readTree(mvc.perform(get(CUENTAS)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private void asignar(String tipo, String id, String marcaId, int estado) throws Exception {
        mvc.perform(put(CUENTAS + "/" + tipo + "/" + id + "/marca").contentType(MediaType.APPLICATION_JSON)
                .content(marcaId == null ? "{\"marcaId\":null}" : "{\"marcaId\":\"" + marcaId + "\"}"))
                .andExpect(status().is(estado));
    }

    private static JsonNode fila(JsonNode vista, String tipo, String nombre) {
        for (JsonNode c : vista.get("cuentas")) {
            if (c.get("tipo").asText().equals(tipo) && c.get("nombre").asText().equals(nombre)) return c;
        }
        return null;
    }

    private String estadoRed(UUID id) {
        return jdbc.sql("select estado from crm.red_cuenta where id = ?").param(id).query(String.class).single();
    }

    private long contar(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ?").param(accion).query(Long.class).single();
    }
}
