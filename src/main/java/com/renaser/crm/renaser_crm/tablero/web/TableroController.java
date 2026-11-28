package com.renaser.crm.renaser_crm.tablero.web;

import com.renaser.crm.renaser_crm.tablero.aplicacion.CargarGasto;
import com.renaser.crm.renaser_crm.tablero.aplicacion.ConsultarTablero;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * El tablero por campaña y por anuncio y la carga manual del gasto (spec 043, FR-28 a FR-33). El tablero solo lee; cargar gasto es de quien administra
 * la marca. Sin rango, los últimos 30 días hasta hoy (hora de Lima). El CRM manda el costo por venta ya calculado para que la consola no lo recalcule.
 */
@RestController
@RequestMapping("/api/admin/tablero")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class TableroController {

    private final ConsultarTablero tablero;
    private final CargarGasto gasto;
    private final Clock reloj;
    private final ZoneId zona;

    public TableroController(ConsultarTablero tablero, CargarGasto gasto, Clock reloj, ZoneId zona) {
        this.tablero = tablero;
        this.gasto = gasto;
        this.reloj = reloj;
        this.zona = zona;
    }

    public record FilaJson(UUID id, String nombre, String codigo, int leads, int respuesta, double respuestaPct, int calientes, int vip, int confirmados,
                           int asistentes, int citas, int ventas, BigDecimal ingresos, BigDecimal gasto, BigDecimal costoPorVenta, String costoMotivo,
                           List<FilaJson> anuncios) {
        static FilaJson de(ConsultarTablero.Fila f) {
            var c = f.cifras();
            return new FilaJson(f.id(), f.nombre(), f.codigo(), c.leads(), c.respuesta(), c.respuestaPct(), c.calientes(), c.vip(), c.confirmados(),
                    c.asistentes(), c.citas(), c.ventas(), c.ingresos(), f.gasto(), f.costo().valor(), f.costo().motivo(),
                    f.anuncios().stream().map(FilaJson::de).toList());
        }
    }

    public record TableroJson(LocalDate desde, LocalDate hasta, List<FilaJson> campanas) {
    }

    public record GastoRequest(UUID campanaId, UUID varianteId, LocalDate dia, BigDecimal monto) {
    }

    public record GastoJson(UUID varianteId, LocalDate dia, BigDecimal monto, String origen) {
    }

    public record GastoListaJson(List<GastoJson> items) {
    }

    @GetMapping
    public TableroJson ver(@RequestParam UUID marcaId, @RequestParam(required = false) LocalDate desde, @RequestParam(required = false) LocalDate hasta) {
        LocalDate fin = hasta != null ? hasta : reloj.instant().atZone(zona).toLocalDate();
        LocalDate inicio = desde != null ? desde : fin.minusDays(29);
        var t = tablero.consultar(marcaId, inicio, fin);
        return new TableroJson(t.desde(), t.hasta(), t.campanas().stream().map(FilaJson::de).toList());
    }

    @GetMapping("/gasto")
    public GastoListaJson listarGasto(@RequestParam UUID campanaId, @RequestParam LocalDate desde, @RequestParam LocalDate hasta) {
        return new GastoListaJson(gasto.listar(campanaId, desde, hasta).stream().map(g -> new GastoJson(g.varianteId(), g.dia(), g.monto(), g.origen())).toList());
    }

    @PutMapping("/gasto")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void cargarGasto(@RequestBody GastoRequest c, HttpServletRequest r) {
        String usuario = r.getHeader("X-Usuario");
        gasto.cargar(c.campanaId(), c.varianteId(), c.dia(), c.monto(), usuario == null || usuario.isBlank() ? "CONSOLA" : usuario.strip());
    }
}
