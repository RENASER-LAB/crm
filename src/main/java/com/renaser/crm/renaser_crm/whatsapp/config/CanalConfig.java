package com.renaser.crm.renaser_crm.whatsapp.config;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.ConversacionService;
import com.renaser.crm.renaser_crm.whatsapp.application.PersistentChannelPolicy;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeChannelPolicy;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakePlantillasMeta;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.CloudApiWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.GraphPlantillasMeta;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.PlantillasRefresco;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.SincronizadorPlantillas;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.NumeroWhatsAppRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;
import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

import tools.jackson.databind.ObjectMapper;

/**
 * Cableado del canal. <b>Fake ⇄ real es una línea de configuración</b>
 * ({@code renaser.canal.proveedor}), nunca un cambio de código.
 */
@Configuration
public class CanalConfig {

    private static final Logger log = LoggerFactory.getLogger(CanalConfig.class);

    // --------------------------------------------------------------- gateway

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "fake", matchIfMissing = true)
    WhatsAppGateway fakeWhatsAppGateway(Environment entorno) {
        avisarSiElPerfilMetaNoManda(entorno);
        log.warn("canal.proveedor=fake - no sale ningun WhatsApp real");
        return new FakeWhatsAppGateway();
    }

    /**
     * Una contradicción que, sin este aviso, sólo se nota porque no sale ningún mensaje.
     *
     * <p>Arrancar con el perfil {@code meta} declara la intención de usar el canal real, pero
     * {@code application-meta.yaml} es un archivo de configuración y <b>las variables de entorno
     * le ganan a cualquier archivo</b>, perfiles incluidos. Como el arranque documentado carga el
     * {@code .env} al entorno, un {@code RENASER_CANAL_PROVEEDOR=fake} ahí deja el perfil sin
     * efecto: la aplicación levanta tan campante, con el canal simulado, y el único síntoma es un
     * silencio.
     */
    private static void avisarSiElPerfilMetaNoManda(Environment entorno) {
        if (List.of(entorno.getActiveProfiles()).contains("meta")) {
            log.warn("""
                    CONTRADICCION: el perfil `meta` esta activo pero renaser.canal.proveedor=fake, \
                    asi que NO saldra ningun WhatsApp real. Las variables de entorno mandan sobre \
                    application-meta.yaml: revisa RENASER_CANAL_PROVEEDOR en tu .env, que el \
                    arranque lo carga al entorno. Ponlo a `meta` ahi, o antepon \
                    RENASER_CANAL_PROVEEDOR=meta al comando.""");
        }
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "meta")
    WhatsAppGateway cloudApiWhatsAppGateway(MetaProperties propiedades) {
        if (!propiedades.credencialesCompletas()) {
            throw new IllegalStateException("""
                    renaser.canal.proveedor=meta pero faltan credenciales. \
                    Requeridas: WHATSAPP_TOKEN, WHATSAPP_PHONE_NUMBER_ID, META_APP_SECRET. \
                    Ver docs/P1-implementacion.md.""");
        }
        log.info("canal.proveedor=meta graphVersion={} phoneNumberId=***{}",
                propiedades.graphVersion(), ultimos4(propiedades.phoneNumberId()));
        return new CloudApiWhatsAppGateway(restClientMeta(propiedades), propiedades);
    }

    /**
     * Cliente dedicado a Graph API con timeouts explícitos. El token viaja en una cabecera
     * puesta por interceptor: así no aparece en ninguna URL, ningún log ni ninguna traza.
     */
    private RestClient restClientMeta(MetaProperties propiedades) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(propiedades.readTimeoutMs()));

        return RestClient.builder()
                .requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(propiedades.token());
                    request.getHeaders().set(HttpHeaders.ACCEPT, "application/json");
                    return execution.execute(request, body);
                })
                .build();
    }

    // --------------------------------------------------------------- channel policy

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "fake", matchIfMissing = true)
    ChannelPolicy fakeChannelPolicy() {
        return new FakeChannelPolicy();
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "meta")
    ChannelPolicy persistentChannelPolicy(ConversacionService conversaciones,
                                          PlantillaRepository plantillas,
                                          NumeroWhatsAppRepository numeros,
                                          WhatsAppOutboxRepository outbox,
                                          CanalProperties canal,
                                          MetaProperties meta) {
        return new PersistentChannelPolicy(conversaciones, plantillas, numeros, outbox, canal, meta);
    }

    // --------------------------------------------------------------- plantillas

    /**
     * Quien llena la tabla {@code plantilla}, que es de donde
     * {@link PersistentChannelPolicy#estadoDe(String)} saca el estado.
     *
     * <p>Sin esto la tabla está vacía, toda plantilla es {@code DESCONOCIDA} y el paso 5 de
     * {@code PolicyGate} suprime <b>todos</b> los envíos. Sólo existe con el canal real: en
     * {@code fake} manda {@code FakeChannelPolicy} y no hay nada que consultar.
     */
    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "meta")
    SincronizadorPlantillas sincronizadorPlantillas(MetaProperties propiedades,
                                                    PlantillaRepository plantillas) {
        return new SincronizadorPlantillas(restClientMeta(propiedades), propiedades, plantillas);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "meta")
    PlantillasRefresco plantillasRefresco(SincronizadorPlantillas sincronizador) {
        return new PlantillasRefresco(sincronizador);
    }

    /**
     * Crear y leer plantillas en Meta desde la consola. En {@code fake} no sale a la red: aprueba lo
     * creado en la siguiente sincronización pasada la {@code espera}, y rechaza un cuerpo con
     * {@code RECHAZAR}.
     */
    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "fake", matchIfMissing = true)
    PlantillasMeta fakePlantillasMeta(@Value("${renaser.plantillas.fake-espera-ms:5000}") long esperaMs, Clock reloj) {
        return new FakePlantillasMeta(Duration.ofMillis(esperaMs), reloj);
    }

    @Bean
    @ConditionalOnProperty(name = "renaser.canal.proveedor", havingValue = "meta")
    PlantillasMeta graphPlantillasMeta(MetaProperties propiedades, ObjectMapper json) {
        return new GraphPlantillasMeta(restClientMeta(propiedades), propiedades, json);
    }

    private static String ultimos4(String valor) {
        if (valor == null || valor.length() <= 4) {
            return "";
        }
        return valor.substring(valor.length() - 4);
    }
}
