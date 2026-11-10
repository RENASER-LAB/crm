package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.marcas.aplicacion.RepositorioDeMarcas.FilaDeAtribucion;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Instant;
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
 * Reporte simple de la spec 029 (reglas 16 y 17): cuántas personas se registraron en los eventos de una marca y qué cuenta
 * de Meta las trajo, incluidas las cuentas de otras marcas. Cada persona cuenta una vez, por su primera atribución. Sin
 * datos personales: solo conteos.
 */
@Service
public class AtribucionPorMarca {

    /** Una cuenta que anunció, con su marca (la de la cuenta, no la del evento). */
    public record PorCuenta(UUID cuentaId, String red, String usuario, UUID marcaId, String marca, boolean deOtraMarca,
                            long registros) {
    }

    /** Lo mismo, sumado por la marca de la cuenta que trajo a la gente; {@code marcaId} nulo = cuentas sin asignar. */
    public record PorMarcaQueTrajo(UUID marcaId, String marca, boolean esLaOrganizadora, long registros) {
    }

    /**
     * @param sinCuenta registros que no vinieron de una cuenta registrada (enlace general o registro directo)
     */
    public record Reporte(UUID marcaId, String marca, LocalDate desde, LocalDate hasta, long totalRegistros,
                          long sinCuenta, List<PorCuenta> porCuenta, List<PorMarcaQueTrajo> porMarca) {
    }

    private final RepositorioDeMarcas repositorio;
    private final ZoneId zona;

    public AtribucionPorMarca(RepositorioDeMarcas repositorio, ZoneId zona) {
        this.repositorio = repositorio;
        this.zona = zona;
    }

    /** @param desde incluida; @param hasta incluida (hasta el final de ese día); cualquiera puede ser {@code null} */
    @Transactional(readOnly = true)
    public Reporte de(UUID marcaId, LocalDate desde, LocalDate hasta) {
        var marca = repositorio.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
        Instant d = desde == null ? null : desde.atStartOfDay(zona).toInstant();
        Instant h = hasta == null ? null : hasta.plusDays(1).atStartOfDay(zona).toInstant();
        List<FilaDeAtribucion> filas = repositorio.atribucionDe(marcaId, d, h);

        long total = 0;
        long sinCuenta = 0;
        List<PorCuenta> porCuenta = new ArrayList<>();
        Map<UUID, PorMarcaQueTrajo> porMarca = new LinkedHashMap<>();
        for (FilaDeAtribucion f : filas) {
            total += f.registros();
            if (f.cuentaId() == null) {
                sinCuenta += f.registros();
                continue;
            }
            boolean otra = f.cuentaMarcaId() != null && !f.cuentaMarcaId().equals(marcaId);
            porCuenta.add(new PorCuenta(f.cuentaId(), f.red(), f.usuario(), f.cuentaMarcaId(), f.cuentaMarca(), otra,
                    f.registros()));
            porMarca.merge(f.cuentaMarcaId(), new PorMarcaQueTrajo(f.cuentaMarcaId(),
                    f.cuentaMarca() == null ? "Sin asignar" : f.cuentaMarca(), marcaId.equals(f.cuentaMarcaId()), f.registros()),
                    (a, b) -> new PorMarcaQueTrajo(a.marcaId(), a.marca(), a.esLaOrganizadora(), a.registros() + b.registros()));
        }
        return new Reporte(marcaId, marca.nombre(), desde, hasta, total, sinCuenta, porCuenta,
                porMarca.values().stream().sorted((a, b) -> Long.compare(b.registros(), a.registros())).toList());
    }
}
