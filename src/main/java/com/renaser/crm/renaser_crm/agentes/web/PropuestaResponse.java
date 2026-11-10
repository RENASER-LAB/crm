package com.renaser.crm.renaser_crm.agentes.web;

import com.renaser.crm.renaser_crm.agentes.aplicacion.PropuestaDeMejoraVista;
import com.renaser.crm.renaser_crm.agentes.aplicacion.RepositorioDePropuestas;
import com.renaser.crm.renaser_crm.agentes.dominio.Regla;
import com.renaser.crm.renaser_crm.agentes.dominio.TipoDePropuesta;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Una propuesta de mejora para la consola (spec 032). Ver {@code contracts/openapi-crm.yaml}, {@code PropuestaDeMejora}. */
public record PropuestaResponse(UUID id, UUID reporteId, UUID marcaId, String marca, LocalDate semanaDesde,
                                LocalDate semanaHasta, String tipo, String tipoTexto, String cambio, Dato dato,
                                String cifraObjetivo, String resultadoEsperado, boolean pocaEvidencia,
                                Validacion validacion, String estado, String responsable, LocalDate fechaLimite,
                                String decididaPor, Instant decididaEn, Instant hechaEn, LineaBase lineaBase,
                                List<Resultado> resultados, Instant creadaEn) {

    public record Dato(String cifra, BigDecimal valor) {
    }

    public record Validacion(String resultado, String regla, String reglaTexto, String detalle) {
    }

    public record LineaBase(String cifra, BigDecimal valor, LocalDate desde, LocalDate hasta) {
    }

    public record Resultado(int plazoDias, LocalDate medidoEl, String veredicto, BigDecimal mejoraPct,
                            BigDecimal valorAntes, BigDecimal valorDespues) {
    }

    public record Acierto(String tipo, String tipoTexto, int medidas, int funcionaron, int noFuncionaron,
                          int sinEvidencia, BigDecimal aciertoPct) {

        static Acierto de(RepositorioDePropuestas.AciertoPorTipo a) {
            return new Acierto(a.tipo().name(), a.tipo().texto(), a.medidas(), a.funcionaron(), a.noFuncionaron(),
                    a.sinEvidencia(), a.aciertoPct());
        }
    }

    static PropuestaResponse de(PropuestaDeMejoraVista v) {
        String tipoTexto = TipoDePropuesta.de(v.tipo()).map(TipoDePropuesta::texto).orElse("Tipo no permitido");
        Dato dato = v.datoCifra() == null ? null : new Dato(v.datoCifra(), v.datoValor());
        Regla regla = Regla.valueOf(v.regla());
        LineaBase base = v.lineaBaseDesde() == null ? null
                : new LineaBase(v.cifraObjetivo(), v.lineaBaseValor(), v.lineaBaseDesde(), v.lineaBaseHasta());
        return new PropuestaResponse(v.id(), v.tareaId(), v.marcaId(), v.marca(), v.semanaDesde(), v.semanaHasta(),
                v.tipo(), tipoTexto, v.cambio(), dato, v.cifraObjetivo(), v.resultadoEsperado(), v.pocaEvidencia(),
                new Validacion(v.validacion().name(), regla.name(), regla.descripcion(), v.detalle()), v.estado().name(),
                v.responsable(), v.fechaLimite(), v.decididaPor(), v.decididaEn(), v.hechaEn(), base,
                v.resultados().stream().map(r -> new Resultado(r.plazoDias(), r.medidoEl(), r.veredicto().name(),
                        r.mejoraPct(), r.valorAntes(), r.valorDespues())).toList(),
                v.creadaEn());
    }
}
