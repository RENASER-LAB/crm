package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.List;

/**
 * Un detector determinista: sin red, sin modelo, el mismo resultado cada vez.
 *
 * <p>Para añadir otro (precios, sedes escritas a mano…) basta con implementarlo como bean:
 * {@code RevisorLanding} recorre todos los que haya.
 */
public interface DetectorIncongruencias {

    List<HallazgoPropuesto> detectar(LandingLeida landing, DatosEvento evento);
}
