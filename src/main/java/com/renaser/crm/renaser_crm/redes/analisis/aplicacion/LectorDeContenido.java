package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.List;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;

/**
 * Lo que el análisis lee de Meta (spec 050, plan «Lectura»): las cuentas de Instagram y las páginas de Facebook que ve la
 * clave y <b>todas</b> las publicaciones de una cuenta desde una fecha, no solo las últimas 25. Real
 * ({@code LectorDeContenidoMeta}) o falso ({@code LectorDeContenidoFalso}) según {@code renaser.redes.modo}.
 *
 * <p>Solo lectura. Las cifras son nulas si Meta no las dio: nunca cero (FR-012). Los fallos son {@code FalloMeta}, sin la
 * clave en el mensaje. {@link #publicaciones} devuelve la cuenta entera o falla: nunca una lectura a medias, porque una
 * cuenta solo se guarda si se leyó completa.
 */
public interface LectorDeContenido {

    /** @throws com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta si la clave no sirve o Meta no respondió */
    List<CuentaDeContenido> cuentas();

    /**
     * Las publicaciones de la cuenta publicadas desde {@code desde}, del tipo video o flyer (los textos y los enlaces
     * sueltos no se analizan).
     */
    List<PublicacionLeida> publicaciones(CuentaDeContenido cuenta, Instant desde);

    /**
     * @param id               el id de la cuenta de Instagram o de la página de Facebook
     * @param nombre           {@code @usuario} en Instagram; el nombre de la página en Facebook
     * @param seguidores       nulo si Meta no lo dio
     * @param conEstadisticas  falso si la página no tiene la tarea ANALYZE: no se piden sus cifras de Meta Insights
     */
    record CuentaDeContenido(Red red, String id, String nombre, Long seguidores, boolean conEstadisticas) {
    }

    record PublicacionLeida(String id, TipoDePublicacion tipo, Instant publicadaEn, String texto, String enlace,
                            String imagen, Cifras cifras) {
    }
}
