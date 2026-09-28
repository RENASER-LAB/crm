package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.ports.PausaDelBot;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * El interruptor de {@code /bot}: se pausa y se reanuda, dice quién lo hizo y queda en la
 * auditoría. Que en pausa el mensaje se guarde y no se conteste lo prueba, con el webhook de
 * verdad, {@code integracion.PausaDelBotWebhookIT}.
 */
class PausaDelBotIT extends PruebaDeIntegracion {

    @Autowired
    private PausaDelBot pausa;

    @Test
    void sinTocarloElBotEstaActivo() throws Exception {
        mvc.perform(get("/api/admin/bot/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.cambiadoPor").doesNotExist());
        assertThat(pausa.enPausa()).isFalse();
    }

    @Test
    void sePausaYSeReanudaConAuditoria() throws Exception {
        cambiar(false);
        assertThat(pausa.enPausa()).isTrue();

        cambiar(true);
        assertThat(pausa.enPausa()).isFalse();

        assertThat(jdbc.sql("select accion from crm.auditoria where entidad = 'BOT' order by ocurrido_en")
                .query(String.class).list()).containsExactly("BOT_PAUSADO", "BOT_REANUDADO");
        assertThat(jdbc.sql("select distinct actor from crm.auditoria where entidad = 'BOT'")
                .query(String.class).single()).isEqualTo("consola:Andy");
    }

    @Test
    void sinQuienLoPideNoCambia() throws Exception {
        mvc.perform(put("/api/admin/bot/estado").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activo\":false,\"staffUsuario\":\" \"}"))
                .andExpect(status().isBadRequest());

        assertThat(pausa.enPausa()).isFalse();
    }

    private void cambiar(boolean activo) throws Exception {
        mvc.perform(put("/api/admin/bot/estado").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activo\":%s,\"staffUsuario\":\"Andy\"}".formatted(activo)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(activo))
                .andExpect(jsonPath("$.cambiadoPor").value("Andy"));
    }
}
