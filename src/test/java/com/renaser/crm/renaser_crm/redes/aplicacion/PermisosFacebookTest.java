package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;

/** Los permisos de Facebook que se comprueban y cuáles faltan (specs/008, T027; research R5). */
class PermisosFacebookTest {

    @Test
    @DisplayName("la lista es la que cerró T008, en su orden")
    void lista() {
        assertThat(PermisosFacebook.NECESARIOS).containsExactly("pages_show_list", "pages_read_engagement",
                "read_insights", "pages_read_user_content");
    }

    @Test
    @DisplayName("con la clave de producción de hoy faltan exactamente read_insights y pages_read_user_content (sondeo V1)")
    void claveDeProduccion() {
        assertThat(PermisosFacebook.faltan(LectorInstagramFalso.PERMISOS_CLAVE_DE_PRODUCCION))
                .containsExactly("read_insights", "pages_read_user_content");
    }

    @Test
    @DisplayName("con la clave nueva no falta ninguno, aunque traiga permisos de más")
    void claveNueva() {
        assertThat(PermisosFacebook.faltan(LectorInstagramFalso.PERMISOS_CLAVE_NUEVA)).isEmpty();
    }

    @Test
    @DisplayName("sin ningún permiso faltan los cuatro; si no se saben (nulo), ninguno: ya avisa el estado de la clave")
    void vaciaYNula() {
        assertThat(PermisosFacebook.faltan(List.of())).containsExactlyElementsOf(PermisosFacebook.NECESARIOS);
        assertThat(PermisosFacebook.faltan(List.of("pages_read_engagement", "instagram_basic")))
                .containsExactly("pages_show_list", "read_insights", "pages_read_user_content");
        assertThat(PermisosFacebook.faltan(null)).isEmpty();
    }
}
