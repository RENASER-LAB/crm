package com.renaser.crm.renaser_crm.tablero.aplicacion;

import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.TableroDeLaMarca;
import com.renaser.crm.renaser_crm.tablero.dominio.Cifras;
import com.renaser.crm.renaser_crm.tablero.dominio.CostoPorVenta;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El tablero por campaña y por anuncio (spec 043, FR-28 a FR-30 y FR-33): una fila por campaña y, dentro, una por anuncio (variante de campaña).
 * <b>Solo lee</b>. Las cifras las cuenta {@link Cifras} sobre personas; el costo por venta, {@link CostoPorVenta}. El rango filtra cuándo llegó el
 * lead (hora de Lima); lo que hizo después (pagar, asistir) cuenta aunque sea fuera del rango, porque es de la misma persona. El gasto es el del rango.
 */
@Service
public class ConsultarTablero implements TableroDeLaMarca {

    public record Fila(UUID id, String nombre, String codigo, Cifras cifras, BigDecimal gasto, CostoPorVenta costo, List<Fila> anuncios) {
    }

    public record Tablero(LocalDate desde, LocalDate hasta, List<Fila> campanas) {
    }

    private final RepositorioDelTablero repositorio;
    private final ConsultaDeMarcas marcas;
    private final ZoneId zona;

    ConsultarTablero(RepositorioDelTablero repositorio, ConsultaDeMarcas marcas, ZoneId zona) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.zona = zona;
    }

    @Transactional(readOnly = true)
    public Tablero consultar(UUID marcaId, LocalDate desde, LocalDate hasta) {
        marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        if (hasta.isBefore(desde)) throw new IllegalArgumentException("El rango termina antes de empezar.");
        List<Fila> filas = new ArrayList<>();
        for (var campana : repositorio.campanas(marcaId)) filas.add(fila(campana, desde, hasta));
        return new Tablero(desde, hasta, filas);
    }

    private Fila fila(RepositorioDelTablero.Campana campana, LocalDate desde, LocalDate hasta) {
        var contexto = repositorio.contexto(campana.id()).orElseThrow();
        var leads = repositorio.leads(campana.id(), desde.atStartOfDay(zona).toInstant(), hasta.plusDays(1).atStartOfDay(zona).toInstant());
        var hechos = repositorio.hechos(contexto, desde.atStartOfDay(zona).toInstant(), hasta.plusDays(1).atStartOfDay(zona).toInstant());
        var gastos = repositorio.gasto(campana.id(), desde, hasta);
        Cifras total = Cifras.de(leads.stream().map(RepositorioDelTablero.Lead::telefono).toList(), hechos);
        BigDecimal gastoTotal = suma(gastos, null);
        List<Fila> anuncios = new ArrayList<>();
        for (var anuncio : repositorio.anuncios(campana.id())) {
            Cifras c = Cifras.de(leads.stream().filter(l -> anuncio.id().equals(l.varianteId())).map(RepositorioDelTablero.Lead::telefono).toList(), hechos);
            BigDecimal gasto = suma(gastos, anuncio.id());
            anuncios.add(new Fila(anuncio.id(), anuncio.nombre(), anuncio.codigo(), c, gasto, CostoPorVenta.de(gasto, c.ventas()), List.of()));
        }
        return new Fila(campana.id(), campana.nombre(), campana.codigo(), total, gastoTotal, CostoPorVenta.de(gastoTotal, total.ventas()), anuncios);
    }

    /** Lo gastado: de un anuncio, o (con {@code null}) de toda la campaña sumando sus anuncios y lo cargado sin anuncio. Nulo si no hay nada cargado. */
    private static BigDecimal suma(List<RepositorioDelTablero.Gasto> gastos, UUID varianteId) {
        var filas = gastos.stream().filter(g -> varianteId == null || varianteId.equals(g.varianteId())).toList();
        return filas.isEmpty() ? null : filas.stream().map(RepositorioDelTablero.Gasto::monto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Los totales de todas las campañas de la marca, para citarlos en el informe del coach. */
    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> totales(UUID marcaId, LocalDate desde, LocalDate hasta) {
        Map<String, BigDecimal> t = new LinkedHashMap<>();
        int leads = 0, respuesta = 0, calientes = 0, vip = 0, confirmados = 0, asistentes = 0, citas = 0, ventas = 0;
        BigDecimal ingresos = BigDecimal.ZERO;
        BigDecimal gasto = null;
        for (var f : consultar(marcaId, desde, hasta).campanas()) {
            var c = f.cifras();
            leads += c.leads(); respuesta += c.respuesta(); calientes += c.calientes(); vip += c.vip(); confirmados += c.confirmados();
            asistentes += c.asistentes(); citas += c.citas(); ventas += c.ventas();
            ingresos = ingresos.add(c.ingresos());
            if (f.gasto() != null) gasto = gasto == null ? f.gasto() : gasto.add(f.gasto());
        }
        t.put("tablero_leads", BigDecimal.valueOf(leads));
        t.put("tablero_respuesta", BigDecimal.valueOf(respuesta));
        t.put("tablero_calientes", BigDecimal.valueOf(calientes));
        t.put("tablero_vip", BigDecimal.valueOf(vip));
        t.put("tablero_confirmados", BigDecimal.valueOf(confirmados));
        t.put("tablero_asistentes", BigDecimal.valueOf(asistentes));
        t.put("tablero_citas", BigDecimal.valueOf(citas));
        t.put("tablero_ventas", BigDecimal.valueOf(ventas));
        t.put("tablero_ingresos", ingresos);
        if (gasto != null) {
            t.put("tablero_gasto", gasto);
            var costo = CostoPorVenta.de(gasto, ventas);
            if (costo.valor() != null) t.put("tablero_costoPorVenta", costo.valor());
        }
        return t;
    }
}
