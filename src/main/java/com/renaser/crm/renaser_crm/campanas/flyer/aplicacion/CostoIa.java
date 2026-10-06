package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Precio;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties.Tarifa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Registra cada uso de IA del flyer y lo que costó (specs/003, FR-031, T026). El costo se calcula al
 * registrar, con la tarifa del modelo ({@code renaser.campanas.flyers.precios}) y el precio de hora
 * pico o de valle que regía en ese instante.
 *
 * <p>La entrada servida de la caché se cobra a su precio y el resto como entrada. Sin
 * {@code tokensEntradaCache}, toda la entrada se cobra sin caché: el costo queda como techo, nunca
 * por debajo.
 *
 * <p><b>Un costo desconocido es {@code null}, nunca 0</b>: sin tarifa del modelo, o si falta la
 * entrada o la salida (entrevista de T026: un costo parcial parecería el real y quedaría por debajo).
 */
@Component
public class CostoIa {

    private static final Logger log = LoggerFactory.getLogger(CostoIa.class);

    /** El modelo de un uso que el proveedor no informó. La columna no admite nulos. */
    static final String MODELO_DESCONOCIDO = "desconocido";

    private static final BigDecimal MILLON = BigDecimal.valueOf(1_000_000);

    private final UsoIaRepository usos;
    private final CampanasProperties propiedades;
    private final Clock reloj;

    public CostoIa(UsoIaRepository usos, CampanasProperties propiedades, Clock reloj) {
        this.usos = usos;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /**
     * Registra el uso de un texto del flyer. Siempre queda una fila, aunque no se sepa nada del uso:
     * FR-031 pide registrar cada uso.
     *
     * @param uso lo que informó el redactor; {@code null} si no informó nada
     */
    public UsoIa registrarTexto(UUID campanaId, UUID versionId, RedactorFlyer.Uso uso) {
        Instant ahora = reloj.instant();
        String modelo = uso == null || uso.modelo() == null || uso.modelo().isBlank() ? MODELO_DESCONOCIDO : uso.modelo().strip();
        Integer entrada = noNegativo(uso == null ? null : uso.tokensEntrada());
        Integer cache = noNegativo(uso == null ? null : uso.tokensEntradaCache());
        Integer salida = noNegativo(uso == null ? null : uso.tokensSalida());
        if (cache != null && entrada != null && cache > entrada) {
            // Un informe imposible: la caché no puede superar a toda la entrada. Se ignora la caché y
            // el costo queda como techo, en vez de romper la generación.
            log.warn("uso de IA con más entrada en caché ({}) que entrada ({}): se ignora la caché", cache, entrada);
            cache = null;
        }
        BigDecimal costo = calcular(propiedades.flyers().tarifa(modelo), entrada, cache, salida, ahora);
        return usos.save(new UsoIa(Uuid7.nuevo(reloj), campanaId, versionId, UsoIa.Tipo.TEXTO_FLYER, modelo,
                entrada, cache, salida, costo, ahora));
    }

    /**
     * Registra el uso de un fondo (T043). Como el texto, siempre deja una fila: sin uso informado, el
     * costo queda desconocido.
     */
    public UsoIa registrarFondo(UUID campanaId, GeneradorFondos.Uso uso) {
        Instant ahora = reloj.instant();
        String modelo = uso == null || uso.modelo() == null || uso.modelo().isBlank() ? MODELO_DESCONOCIDO : uso.modelo().strip();
        Integer entrada = noNegativo(uso == null ? null : uso.tokensEntrada());
        Integer cache = noNegativo(uso == null ? null : uso.tokensEntradaCache());
        Integer salida = noNegativo(uso == null ? null : uso.tokensSalida());
        if (cache != null && entrada != null && cache > entrada) {
            cache = null;
        }
        BigDecimal costo = calcular(propiedades.flyers().tarifa(modelo), entrada, cache, salida, ahora);
        return usos.save(new UsoIa(Uuid7.nuevo(reloj), campanaId, null, UsoIa.Tipo.FONDO_FLYER, modelo,
                entrada, cache, salida, costo, ahora));
    }

    /** El cálculo, sin base de datos. En USD, con 6 decimales como la columna. */
    static BigDecimal calcular(Optional<Tarifa> tarifa, Integer entrada, Integer cache, Integer salida, Instant cuando) {
        if (tarifa.isEmpty() || entrada == null || salida == null) {
            return null;
        }
        Precio precio = tarifa.get().vigente(cuando);
        long enCache = cache == null ? 0 : cache;
        BigDecimal precioCache = precio.entradaCache() == null ? precio.entrada() : precio.entradaCache();
        BigDecimal total = precio.entrada().multiply(BigDecimal.valueOf(entrada - enCache))
                .add(precioCache.multiply(BigDecimal.valueOf(enCache)))
                .add(precio.salida().multiply(BigDecimal.valueOf(salida)));
        return total.divide(MILLON, 6, RoundingMode.HALF_UP);
    }

    private static Integer noNegativo(Integer valor) {
        return valor == null || valor < 0 ? null : valor;
    }
}
