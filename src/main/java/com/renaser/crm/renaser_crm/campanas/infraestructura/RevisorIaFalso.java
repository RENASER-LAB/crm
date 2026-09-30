package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.LandingLeida;
import com.renaser.crm.renaser_crm.campanas.revision.RevisorIa;
import java.util.List;

/**
 * Sin agente ({@code renaser.agente.modo=fake}): la revisión queda con lo determinista y marcada
 * «no disponible», que es justo lo que pasa en producción si el agente se cae. Así el camino de
 * confirmación manual se prueba en local todos los días.
 */
public class RevisorIaFalso implements RevisorIa {

    @Override
    public Resultado revisar(LandingLeida landing, DatosEvento evento, List<String> yaDetectados) {
        return Resultado.noDisponible("agente en modo fake");
    }
}
