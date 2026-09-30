package com.renaser.crm.renaser_crm.agentclient.config;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.agentclient.application.RutasDeCampana;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;

/**
 * Conecta {@link RutasDeCampana} con quien guarda las respuestas ({@code attendee.RespuestasDelBot}).
 *
 * <p>Es el único sitio de {@code agentclient} que nombra una clase de {@code attendee}, y solo lee
 * (nada de JPA). Si mañana {@code RespuestasBotSource} gana {@code deCampana}/{@code entradasDeCampana},
 * esta clase se borra y {@code MenuDelBot} lee del puerto. Si {@code attendee} no ofrece el bean,
 * ninguna campaña tiene ruta propia y todo sigue la del evento.
 */
@Configuration
public class RutasDeCampanaConfig {

    @Bean
    RutasDeCampana rutasDeCampana(ObjectProvider<RespuestasDelBot> respuestas) {
        return new RutasDeCampana() {
            @Override
            public List<RespuestaBot> deCampana(UUID campanaId) {
                RespuestasDelBot r = respuestas.getIfAvailable();
                return r == null ? List.of() : r.deCampana(campanaId);
            }

            @Override
            public List<RespuestaBot> entradasDeCampana(UUID campanaId) {
                RespuestasDelBot r = respuestas.getIfAvailable();
                return r == null ? List.of() : r.entradasDeCampana(campanaId);
            }
        };
    }
}
