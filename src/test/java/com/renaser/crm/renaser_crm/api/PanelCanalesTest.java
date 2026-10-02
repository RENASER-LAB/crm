package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.api.dto.PanelCanales;
import com.renaser.crm.renaser_crm.api.dto.PanelCanales.Canal;
import com.renaser.crm.renaser_crm.api.dto.PanelCanales.Estado;

/** El estado de cada canal sale de la configuración; ninguno finge estar conectado. */
class PanelCanalesTest {

    private static Estado whatsapp(PanelCanales p) {
        return p.canales().stream().filter(c -> c.canal() == Canal.WHATSAPP).findFirst().orElseThrow().estado();
    }

    @Test
    @DisplayName("WhatsApp: conectado con Meta y su número, sin conectar sin número, en prueba con el fake")
    void estadoDeWhatsapp() {
        assertThat(whatsapp(PanelCanales.de("meta", "123456789012345"))).isEqualTo(Estado.CONECTADO);
        assertThat(whatsapp(PanelCanales.de(" META ", "123456789012345"))).isEqualTo(Estado.CONECTADO);
        assertThat(whatsapp(PanelCanales.de("meta", " "))).isEqualTo(Estado.SIN_CONECTAR);
        assertThat(whatsapp(PanelCanales.de("meta", null))).isEqualTo(Estado.SIN_CONECTAR);
        assertThat(whatsapp(PanelCanales.de("fake", ""))).isEqualTo(Estado.PRUEBA);
        assertThat(whatsapp(PanelCanales.de(null, null))).isEqualTo(Estado.PRUEBA);
    }

    @Test
    @DisplayName("los demás canales salen siempre como «Próximamente», con WhatsApp primero")
    void restoProximamente() {
        PanelCanales p = PanelCanales.de("meta", "123456789012345");
        assertThat(p.canales()).extracting(PanelCanales.EstadoDeCanal::canal)
                .containsExactly(Canal.WHATSAPP, Canal.FACEBOOK, Canal.INSTAGRAM, Canal.TIKTOK, Canal.LLAMADAS);
        assertThat(p.canales().subList(1, 5)).allMatch(c -> c.estado() == Estado.PROXIMAMENTE);
    }
}
