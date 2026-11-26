package com.renaser.crm.renaser_crm.escalamiento;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** Spec 042, C-01 (FR-08, FR-39, FR-40): la lista se guarda, se ve enmascarada, se edita sin reescribir teléfonos y deja auditoría. */
class EscalamientoControllerIT extends PruebaDeIntegracion {

    private static final String MARCA = "0192a000-0000-7000-8000-000000000001";
    private static final String RUTA = "/api/admin/marcas/" + MARCA + "/escalamiento";

    private static String cuerpo(String telefonoUno, String minutos) {
        return """
                {"activo":true,%s"responsables":[
                  {"orden":1,"nombre":"Ana","telefono":"%s","rol":"RESPONSABLE","silencioDesde":"22:00","silencioHasta":"07:00","activo":true},
                  {"orden":2,"nombre":"Kelin","telefono":"999111222","rol":"JEFE","activo":true}]}""".formatted(minutos, telefonoUno);
    }

    @Test
    @DisplayName("sin regla se ve apagada y vacía; al guardar los teléfonos se normalizan y salen enmascarados")
    void guardarYVer() throws Exception {
        mvc.perform(get(RUTA)).andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.responsables.length()").value(0));
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo("999 888 777", "\"minutosSiguiente\":5,\"minutosJefe\":15,")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.responsables[0].telefonoEnmascarado").value("+51 9** *** 777"))
                .andExpect(jsonPath("$.responsables[0].silencioDesde").value("22:00:00"));
        mvc.perform(get(RUTA)).andExpect(jsonPath("$.activo").value(true)).andExpect(jsonPath("$.responsables[1].rol").value("JEFE"));
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("select telefono from crm.escalamiento_responsable where orden = 1")
                .query(String.class).single()).isEqualTo("+51999888777");
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'ESCALAMIENTO_GUARDADO'")
                .query(String.class).single()).doesNotContain("999").doesNotContain("Ana");
    }

    @Test
    @DisplayName("volver a guardar sin teléfono (por id) conserva el guardado; sin id ni teléfono es 422; el orden es la posición")
    void conservaPorId() throws Exception {
        String minutos = "\"minutosSiguiente\":5,\"minutosJefe\":15,";
        String vista = mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo("999888777", minutos)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(vista, "$.responsables[0].id");
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("""
                {"activo":true,"minutosSiguiente":5,"minutosJefe":15,"responsables":[
                 {"id":"%s","nombre":"Ana B","rol":"RESPONSABLE","activo":true}]}""".formatted(id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.responsables[0].id").value(id))
                .andExpect(jsonPath("$.responsables[0].orden").value(1));
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("select telefono from crm.escalamiento_responsable where nombre = 'Ana B'")
                .query(String.class).single()).isEqualTo("+51999888777");
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content("""
                {"activo":true,"minutosSiguiente":5,"minutosJefe":15,"responsables":[{"nombre":"Nueva","rol":"RESPONSABLE","activo":true}]}"""))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("escalamiento_invalido"));
    }

    @Test
    @DisplayName("lo inválido es 422 con su código: minutos, teléfono, repetidos; y una marca que no existe es 404")
    void invalidos() throws Exception {
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo("999888777", "\"minutosSiguiente\":15,\"minutosJefe\":5,")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("escalamiento_invalido"));
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo("123", "\"minutosSiguiente\":5,\"minutosJefe\":15,")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo("999111222", "\"minutosSiguiente\":5,\"minutosJefe\":15,")))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/admin/marcas/00000000-0000-7000-8000-00000000dead/escalamiento")).andExpect(status().isNotFound());
    }
}
