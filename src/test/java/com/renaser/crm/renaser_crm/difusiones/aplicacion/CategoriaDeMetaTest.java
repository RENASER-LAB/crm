package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** La categoría que la consola guarda se manda al bot con el nombre de Meta (spec 046). */
class CategoriaDeMetaTest {

    @Test
    @DisplayName("UTILIDAD es UTILITY, MARKETING sigue igual, AUTENTICACION es AUTHENTICATION y lo demás no se manda")
    void traduceLaCategoria() {
        assertThat(EnviarDifusiones.categoriaDeMeta("UTILIDAD")).isEqualTo("UTILITY");
        assertThat(EnviarDifusiones.categoriaDeMeta("marketing")).isEqualTo("MARKETING");
        assertThat(EnviarDifusiones.categoriaDeMeta("AUTENTICACION")).isEqualTo("AUTHENTICATION");
        assertThat(EnviarDifusiones.categoriaDeMeta("OTRA")).isNull();
        assertThat(EnviarDifusiones.categoriaDeMeta(null)).isNull();
    }
}
