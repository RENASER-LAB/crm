package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.util.List;

/**
 * Lo que dice una cuenta de un formato en el periodo.
 *
 * @param todas          de la más reciente a la más antigua
 * @param comparables    las que tienen 3 días o más y 100 personas o más
 * @param sePuedeExplicar con menos de {@value CalculoDeCuenta#MINIMO_PARA_EXPLICAR} comparables, o sin ninguna con interés, no se
 *                       pide la IA (FR-037)
 */
public record FormatoCalculado(Formato formato, int publicaciones, Medida interes, Medida alcance, Medida vistas,
                               List<PublicacionCalculada> mejores, List<PublicacionCalculada> peores,
                               List<PublicacionCalculada> todas, int comparables, boolean sePuedeExplicar) {
}
