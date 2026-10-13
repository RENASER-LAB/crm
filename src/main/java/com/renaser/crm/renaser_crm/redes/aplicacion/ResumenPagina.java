package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;

/**
 * El Resumen de una página de Facebook en un periodo (specs/008, historia 4; FR-027 a FR-034; data-model
 * «ResumenPagina» y el esquema del mismo nombre en {@code contracts/redes-fichas-api.yaml}).
 *
 * <p>La regla es la de la ficha (FR-005): <b>lo que Meta no dio no es un 0</b>. Cada indicador es un par de
 * {@link Cifra} (el periodo y el anterior), con su valor o su motivo; sin el anterior, la consola no enseña
 * variación (FR-027). Va y vuelve por Jackson tal cual: es lo que guarda la copia
 * {@code resumen:fb:<paginaId>:<días>} de {@code redes_copia_detalle} (research R8).
 *
 * @param copia       {@code true} si es la última copia guardada porque Meta falló (FR-034)
 * @param copiaMotivo lo que dijo Meta, sin ninguna clave
 * @param periodo     los días elegidos y el periodo {@code (desde, hasta]}, como en la 006
 * @param reacciones  a las publicaciones del periodo, por tipo, con las claves de Meta ({@code like},
 *                    {@code love}…); sin partes ni motivo, ninguna reacción en el periodo
 * @param avisos      {@code SIN_PERMISO_ESTADISTICAS} si la página no tiene la tarea ANALYZE
 */
public record ResumenPagina(
        Instant generadoEn,
        boolean copia,
        String copiaMotivo,
        Pagina pagina,
        ResumenCuenta.Periodo periodo,
        Indicadores indicadores,
        List<PuntoDia> serieVisualizaciones,
        List<PuntoSeguidores> serieSeguidores,
        Desglose reacciones,
        Publico publico,
        Desglose seguidoresPorPais,
        List<AvisoFicha> avisos) {

    public ResumenPagina {
        Objects.requireNonNull(pagina, "pagina");
        Objects.requireNonNull(periodo, "periodo");
        Objects.requireNonNull(indicadores, "indicadores");
        Objects.requireNonNull(reacciones, "reacciones");
        Objects.requireNonNull(publico, "publico");
        Objects.requireNonNull(seguidoresPorPais, "seguidoresPorPais");
        serieVisualizaciones = serieVisualizaciones == null ? List.of() : List.copyOf(serieVisualizaciones);
        serieSeguidores = serieSeguidores == null ? List.of() : List.copyOf(serieSeguidores);
        avisos = avisos == null ? List.of() : List.copyOf(avisos);
    }

    /**
     * La cabecera.
     *
     * @param foto       URL firmada del CDN de Meta: caduca. Nula si Meta no la da
     * @param seguidores {@code followers_count}, el total de hoy, sin variación; nulo si Meta no lo dio
     */
    public record Pagina(String paginaId, String nombre, String foto, Long seguidores) {

        public Pagina {
            Objects.requireNonNull(paginaId, "paginaId");
        }
    }

    /** Un indicador: el periodo y el anterior de la misma duración (FR-027). */
    public record ParIndicador(Cifra actual, Cifra anterior) {

        public ParIndicador {
            Objects.requireNonNull(actual, "actual");
            Objects.requireNonNull(anterior, "anterior");
        }
    }

    /**
     * Los indicadores de FR-028. {@code espectadores} solo tiene valor con 7 días (FR-029); {@code tiempoVideo}
     * va en milisegundos; {@code seguidoresNeto} solo tiene valor si están los ganados y los perdidos.
     */
    public record Indicadores(
            ParIndicador visualizaciones,
            ParIndicador espectadores,
            ParIndicador interacciones,
            ParIndicador visitas,
            ParIndicador reproducciones3s,
            ParIndicador tiempoVideo,
            ParIndicador clicsAcciones,
            ParIndicador seguidoresGanados,
            ParIndicador seguidoresPerdidos,
            ParIndicador seguidoresNeto) {
    }

    /** Un día de la serie de visualizaciones, con la fecha que da Meta («días de Meta», research R12). */
    public record PuntoDia(LocalDate fecha, long valor) {
    }

    /** Un día de la serie de seguidores: nulo el que Meta no dio ese día (nunca un 0 inventado). */
    public record PuntoSeguidores(LocalDate fecha, Long ganados, Long perdidos) {
    }

    /**
     * Si algún indicador (del periodo o del anterior) o desglose quedó con {@link Motivo#FALLO_META} porque un grupo
     * de Meta falló. Un resumen así no pisa una copia completa, como la ficha (research R8; decisión del dueño del
     * 13/10): solo se guarda si no había ninguna. No es un campo del JSON.
     */
    public boolean tieneFalloMeta() {
        List<Cifra> cifras = new ArrayList<>();
        for (ParIndicador par : List.of(indicadores.visualizaciones(), indicadores.espectadores(),
                indicadores.interacciones(), indicadores.visitas(), indicadores.reproducciones3s(),
                indicadores.tiempoVideo(), indicadores.clicsAcciones(), indicadores.seguidoresGanados(),
                indicadores.seguidoresPerdidos(), indicadores.seguidoresNeto())) {
            if (par == null) continue;
            cifras.add(par.actual());
            cifras.add(par.anterior());
        }
        if (cifras.stream().anyMatch(c -> c.motivo() == Motivo.FALLO_META)) return true;
        List<Desglose> desgloses = new ArrayList<>();
        desgloses.add(reacciones);
        desgloses.add(seguidoresPorPais);
        desgloses.add(publico.seguidoresFrenteAOtros());
        desgloses.add(publico.organicoFrenteAAnuncios());
        return desgloses.stream().anyMatch(d -> d != null && d.motivo() == Motivo.FALLO_META);
    }

    /** El mismo, marcado como copia guardada: la enseña la caché cuando Meta falla (FR-034). */
    public ResumenPagina comoCopia(String motivo) {
        return new ResumenPagina(generadoEn, true, motivo, pagina, periodo, indicadores, serieVisualizaciones,
                serieSeguidores, reacciones, publico, seguidoresPorPais, avisos);
    }
}
