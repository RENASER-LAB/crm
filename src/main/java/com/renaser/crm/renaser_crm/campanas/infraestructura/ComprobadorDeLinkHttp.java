package com.renaser.crm.renaser_crm.campanas.infraestructura;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ComprobadorDeLink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Pide el link con un GET y mira que responda 200 con la página de esa variante (lleva su código). */
class ComprobadorDeLinkHttp implements ComprobadorDeLink {

    private static final Logger log = LoggerFactory.getLogger(ComprobadorDeLinkHttp.class);

    private final RestClient http;

    ComprobadorDeLinkHttp(RestClient http) {
        this.http = http;
    }

    @Override
    public Resultado abrir(String url, String codigo) {
        try {
            String cuerpo = http.get().uri(url).retrieve().body(String.class);
            return cuerpo != null && cuerpo.contains(codigo) ? Resultado.ABRIO : Resultado.NO_ES_LA_PAGINA;
        } catch (RestClientException | IllegalArgumentException e) {
            log.info("campanas.link_no_responde url={} motivo={}", url, e.getClass().getSimpleName());
            return Resultado.NO_RESPONDE;
        }
    }
}
