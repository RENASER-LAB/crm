package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasDeCuenta;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * ¿Está aprobada en Meta la plantilla {@code seguimiento_interes} en la cuenta de ese número? (spec 031, D-05). Sin una
 * plantilla aprobada no se propone escribir fuera de las 24 h. El número principal usa la cuenta del CRM; cualquier otro,
 * la de su propia cuenta de WhatsApp (a través del bot). Si no se puede saber, la respuesta es «no».
 */
@Component
public class PlantillaDeSeguimiento {

    private static final Logger log = LoggerFactory.getLogger(PlantillaDeSeguimiento.class);

    private final CatalogoPlantillas catalogo;
    private final PlantillasDeCuenta cuentas;
    private final NumerosWhatsApp numeros;

    public PlantillaDeSeguimiento(CatalogoPlantillas catalogo, PlantillasDeCuenta cuentas, NumerosWhatsApp numeros) {
        this.catalogo = catalogo;
        this.cuentas = cuentas;
        this.numeros = numeros;
    }

    /** @param cuentaId el número del bot; nulo = el principal */
    public boolean aprobada(UUID cuentaId) {
        try {
            if (cuentaId == null || numeros.esPrincipal(cuentaId)) {
                return catalogo.buscar(ValidadorDeSeguimiento.PLANTILLA).map(CatalogoPlantillas.Plantilla::aprobada).orElse(false);
            }
            return cuentas.listar(cuentaId).stream().anyMatch(r -> ValidadorDeSeguimiento.PLANTILLA.equals(r.nombre())
                    && "APPROVED".equalsIgnoreCase(r.estado()));
        } catch (RuntimeException e) {
            log.warn("seguimiento.plantilla_no_consultable tipo={}", e.getClass().getSimpleName());
            return false;
        }
    }
}
