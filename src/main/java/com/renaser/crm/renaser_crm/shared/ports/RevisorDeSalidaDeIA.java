package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * La revisión de lo que escribe una IA, la del Validador de los agentes (spec 028): un número que el CRM no calculó, un
 * teléfono o un correo. La usa el análisis de contenido (spec 050, FR-034) sin importar las tripas de {@code agentes}.
 */
public interface RevisorDeSalidaDeIA {

    /**
     * Los números del texto que no están entre los permitidos. Tolera «12 %», «12%», «1,200» y «1.200», y deja pasar el año del
     * periodo y las fechas que caen dentro de él.
     */
    List<String> numerosSobrantes(String texto, LocalDate desde, LocalDate hasta, Collection<BigDecimal> permitidos);

    /** Si el texto trae un teléfono (9 dígitos o más seguidos) o un correo. */
    boolean tieneDatoPersonal(String texto);
}
