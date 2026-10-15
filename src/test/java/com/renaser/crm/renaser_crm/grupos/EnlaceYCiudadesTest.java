package com.renaser.crm.renaser_crm.grupos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Enlace de invitación y ciudades comparables (specs/013). La normalización es la misma que la del bot. */
class EnlaceYCiudadesTest {

    @Test
    void quitaLosParametrosDeSeguimientoYGuardaSiempreElMismoFormato() {
        assertThat(Enlace.normalizar("https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX?mode=ems_copy_t"))
                .contains("https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX");
        assertThat(Enlace.normalizar("  http://www.chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7#abc "))
                .contains("https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7");
        assertThat(Enlace.normalizar("chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj/"))
                .contains("https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj");
    }

    @Test
    void rechazaLoQueNoEsUnaInvitacionAUnGrupo() {
        for (String malo : new String[] {null, "", "hola", "https://wa.me/51999888777",
                "https://whatsapp.com/channel/0029VaAbCdEf", "https://chat.whatsapp.com/corto",
                "https://evil.com/chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX",
                "https://chat.whatsapp.com.evil.com/EIYQTth5LraCatOrZhSaEX"}) {
            assertThat(Enlace.normalizar(malo)).as(String.valueOf(malo)).isEmpty();
        }
    }

    @Test
    void ciudadesSinTildesNiMayusculasNiEspaciosDeMas() {
        assertThat(Ciudades.normalizar("  CUSCO ")).isEqualTo("cusco");
        assertThat(Ciudades.normalizar("Ayacucho")).isEqualTo("ayacucho");
        assertThat(Ciudades.normalizar("Junín")).isEqualTo("junin");
        assertThat(Ciudades.normalizar("San  Martín de Porres")).isEqualTo("san martin de porres");
        assertThat(Ciudades.normalizar("Perú.")).isEqualTo("peru");
        assertThat(Ciudades.normalizar("Nueva-York!")).isEqualTo("nueva york");
        assertThat(Ciudades.unicas(List.of("Cusco", " cusco ", "CUSCO", "Cuzco")).values())
                .containsExactly("Cusco", "Cuzco");
    }
}
