package com.renaser.crm.renaser_crm.interesados.aplicacion;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de los interesados de la landing, bajo {@code renaser.interesados}.
 *
 * @param plazo          cuánto se espera desde la última actividad de la persona antes de escribirle (10 min a 24 h)
 * @param reintento      hasta cuándo, desde la hora prevista, se reintenta si el bot no contesta; después vence
 * @param tope           un mensaje de interés por persona y por número cada tanto (24 h)
 * @param limiteIp       peticiones de la misma IP que se aceptan por ventana
 * @param limiteCelular  peticiones para el mismo celular que se aceptan por ventana
 * @param ventanaLimites la ventana de los dos límites
 * @param lote           celulares y mensajes que atiende cada vuelta del programador
 */
@ConfigurationProperties(prefix = "renaser.interesados")
public record InteresadosProperties(@DefaultValue("30m") Duration plazo, @DefaultValue("2h") Duration reintento,
                                    @DefaultValue("24h") Duration tope, @DefaultValue("60") int limiteIp,
                                    @DefaultValue("12") int limiteCelular, @DefaultValue("1m") Duration ventanaLimites,
                                    @DefaultValue("50") int lote) {

    public InteresadosProperties {
        if (plazo.compareTo(Duration.ofMinutes(10)) < 0 || plazo.compareTo(Duration.ofMinutes(1440)) > 0) {
            throw new IllegalArgumentException("renaser.interesados.plazo debe estar entre 10 minutos y 24 horas");
        }
        if (limiteIp < 1 || limiteCelular < 1 || lote < 1) {
            throw new IllegalArgumentException("renaser.interesados: los límites y el lote deben ser mayores que cero");
        }
    }
}
