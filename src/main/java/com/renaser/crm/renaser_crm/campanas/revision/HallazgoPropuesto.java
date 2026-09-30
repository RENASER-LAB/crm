package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;

/** Lo que devuelve un detector antes de guardarse. {@code fragmento} es literal del texto visible. */
public record HallazgoPropuesto(Hallazgo.Tipo tipo, Hallazgo.Severidad severidad, Hallazgo.Origen origen,
                                String fragmento, String esperado, String sugerencia) {
}
