package com.renaser.crm.renaser_crm.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.api.dto.PanelCanales;
import com.renaser.crm.renaser_crm.api.dto.PanelIndicadores;
import com.renaser.crm.renaser_crm.api.dto.PanelPeriodo;

/**
 * Lo que necesita el panel rediseñado (specs/004-rediseno-panel-crm): solo lectura.
 *
 * <p>Bajo {@code /api/admin} porque ya va en el {@code basic_auth} de Caddy, y se enciende con
 * {@code RENASER_GESTION_EVENTOS}, como {@link KpisController}. El estado del canal se lee de la
 * configuración, sin importar nada del paquete {@code whatsapp}, que tiene su propio dueño.
 */
@RestController
@RequestMapping("/api/admin/panel")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class PanelAdminController {

    private final PanelCanales canales;
    private final PanelService panel;

    public PanelAdminController(@Value("${renaser.canal.proveedor:fake}") String proveedor,
                                @Value("${renaser.meta.phone-number-id:}") String phoneNumberId,
                                PanelService panel) {
        // La configuración no cambia con la aplicación en marcha: se calcula una vez.
        this.canales = PanelCanales.de(proveedor, phoneNumberId);
        this.panel = panel;
    }

    @GetMapping("/canales")
    public PanelCanales canales() {
        return canales;
    }

    /** Las 4 tarjetas de Inicio: los últimos 7 (o 30) días frente a los anteriores. */
    @GetMapping("/indicadores")
    public PanelIndicadores indicadores(@RequestParam(defaultValue = "SEMANA") PanelPeriodo periodo) {
        return panel.indicadores(periodo);
    }
}
