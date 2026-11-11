package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.PruebasDeLanding;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Implementaciones nulas de los puertos que {@code intake} y {@code agentclient} consumen. Las
 * reales ({@code AtribucionCampanas}, {@code OrigenDelContactoDb}) las sustituyen en cuanto existen
 * como bean, sin que quien consume se entere.
 */
@Configuration
class PuertosCampanasConfig {

    @Bean
    @ConditionalOnMissingBean
    AtribucionSink atribucionNinguna() {
        return AtribucionSink.NINGUNA;
    }

    @Bean
    @ConditionalOnMissingBean
    OrigenDelContacto origenNinguno() {
        return OrigenDelContacto.NINGUNO;
    }

    @Bean
    @ConditionalOnMissingBean
    PruebasDeLanding pruebasNinguna() {
        return PruebasDeLanding.NINGUNA;
    }
}
