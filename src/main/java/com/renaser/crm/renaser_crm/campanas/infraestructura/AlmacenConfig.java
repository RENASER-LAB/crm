package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** Disco ⇄ S3 por {@code renaser.campanas.almacen}. Sin valor, disco: nunca AWS por accidente. */
@Configuration
class AlmacenConfig {

    private static final Logger log = LoggerFactory.getLogger(AlmacenConfig.class);

    @Bean
    @ConditionalOnProperty(name = "renaser.campanas.almacen", havingValue = "disco", matchIfMissing = true)
    AlmacenLandings almacenEnDisco(CampanasProperties propiedades) {
        log.warn("campanas.almacen=disco ({}): el HTML de las campañas no sale de esta máquina",
                propiedades.discoDir());
        return new AlmacenLandingsEnDisco(Path.of(propiedades.discoDir()));
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "renaser.campanas.almacen", havingValue = "s3")
    S3Client s3Campanas(CampanasProperties propiedades) {
        return S3Client.builder().region(Region.of(propiedades.s3Region())).build();
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.campanas.almacen", havingValue = "s3")
    AlmacenLandings almacenS3(S3Client s3, CampanasProperties propiedades) {
        if (propiedades.s3Bucket() == null || propiedades.s3Bucket().isBlank()) {
            throw new IllegalStateException("renaser.campanas.almacen=s3 sin RENASER_CAMPANAS_S3_BUCKET");
        }
        log.info("campanas.almacen=s3 bucket={} region={}", propiedades.s3Bucket(), propiedades.s3Region());
        return new AlmacenLandingsS3(s3, propiedades.s3Bucket());
    }
}
