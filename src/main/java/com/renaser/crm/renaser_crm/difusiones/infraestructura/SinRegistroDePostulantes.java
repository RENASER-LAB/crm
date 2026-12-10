package com.renaser.crm.renaser_crm.difusiones.infraestructura;

import com.renaser.crm.renaser_crm.difusiones.aplicacion.PostulantesConocidos;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Hoy el CRM no guarda quiénes son postulantes (viven en el bot), así que no hay nadie que excluir por aquí. Mientras el
 * bot no entregue esa lista, la exclusión la hace el bot al enviar. Para conectarlo se reemplaza esta clase por otra que
 * implemente {@link PostulantesConocidos}.
 */
@Component
class SinRegistroDePostulantes implements PostulantesConocidos {

    @Override
    public Set<String> telefonos() {
        return Set.of();
    }
}
