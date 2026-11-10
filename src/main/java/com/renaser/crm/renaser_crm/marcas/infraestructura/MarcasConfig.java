package com.renaser.crm.renaser_crm.marcas.infraestructura;

import com.renaser.crm.renaser_crm.marcas.aplicacion.MarcasProperties;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

/** Real o falso por configuración ({@code renaser.marcas.meta.modo}), nunca por código. */
@Configuration
class MarcasConfig {

    @Bean
    PortafolioMeta portafolioMeta(MarcasProperties propiedades, ObjectMapper json) {
        return propiedades.meta().conMeta() ? PortafolioMetaGraph.paraMeta(propiedades.meta(), json)
                : new PortafolioMetaFalso(propiedades.meta());
    }
}
