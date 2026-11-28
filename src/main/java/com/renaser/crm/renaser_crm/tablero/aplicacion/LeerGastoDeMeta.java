package com.renaser.crm.renaser_crm.tablero.aplicacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trae el gasto de Meta a la tabla (spec 043, FR-31): para cada cuenta de anuncios de una marca lee los días pedidos, ubica cada anuncio por el
 * código {@code (c:…)} de su nombre y guarda el gasto con origen META. <b>No pisa lo cargado a mano</b>: si ese día y anuncio ya tienen un valor
 * manual, el de Meta se ignora. Tolerante: un fallo de Meta deja un motivo y no una excepción.
 */
@Service
public class LeerGastoDeMeta {

    private static final Logger log = LoggerFactory.getLogger(LeerGastoDeMeta.class);
    private static final Pattern CODIGO = Pattern.compile("\\(c:([0-9a-hjkmnp-tv-z]{8})\\)");

    private final LecturaDeGastoMeta meta;
    private final RepositorioDeGasto gasto;
    private final Clock reloj;
    private final ZoneId zona;

    LeerGastoDeMeta(LecturaDeGastoMeta meta, RepositorioDeGasto gasto, Clock reloj, ZoneId zona) {
        this.meta = meta;
        this.gasto = gasto;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** @return cuántas filas de gasto guardó */
    @Transactional
    public int leer(LocalDate desde, LocalDate hasta) {
        int guardadas = 0;
        for (var cuenta : gasto.cuentasDeAnuncios()) {
            var r = meta.leer(cuenta.idExterno(), desde, hasta);
            if (!r.disponible()) {
                log.warn("tablero.gasto_meta cuenta={} no disponible motivo={}", cuenta.id(), r.motivo());
                continue;
            }
            record Clave(UUID campana, UUID variante, LocalDate dia) {
            }
            Map<Clave, BigDecimal> sumas = new LinkedHashMap<>();
            Map<Clave, RepositorioDeGasto.Destino> destinos = new LinkedHashMap<>();
            for (var fila : r.filas()) {
                Matcher m = CODIGO.matcher(fila.nombreAnuncio() == null ? "" : fila.nombreAnuncio());
                if (!m.find()) continue;
                var destino = gasto.destinoDelCodigo(m.group(1));
                if (destino.isEmpty() || !"PEN".equalsIgnoreCase(fila.moneda())) continue;
                var clave = new Clave(destino.get().campanaId(), destino.get().varianteId(), fila.dia());
                sumas.merge(clave, fila.monto(), BigDecimal::add);
                destinos.put(clave, destino.get());
            }
            for (var e : sumas.entrySet()) {
                var c = e.getKey();
                if (gasto.hayManual(c.campana(), c.variante(), c.dia())) continue;
                gasto.guardar(destinos.get(c).marcaId(), c.campana(), c.variante(), cuenta.id(), c.dia(), e.getValue(), "PEN", "META", "META", reloj.instant());
                guardadas++;
            }
        }
        return guardadas;
    }

    /** Los últimos 7 días hasta ayer (hora de Lima): lo que lee la tarea programada. */
    public int leerUltimaSemana() {
        LocalDate hoy = reloj.instant().atZone(zona).toLocalDate();
        return leer(hoy.minusDays(7), hoy.minusDays(1));
    }
}
