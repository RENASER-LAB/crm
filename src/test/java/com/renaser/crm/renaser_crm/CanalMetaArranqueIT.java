package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.PersistentChannelPolicy;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.CloudApiWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.PlantillasRefresco;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.SincronizadorPlantillas;

/**
 * Que el canal real <b>levante</b>. Nada más, y no es poco.
 *
 * <p><b>Por qué existe.</b> Cuatro beans —el gateway de Graph, la política persistente, el
 * sincronizador de plantillas y su reloj— se registran <b>sólo</b> con
 * {@code renaser.canal.proveedor=meta}. Ninguna otra prueba usa ese valor, así que cualquier
 * error de cableado en ellos era invisible hasta que alguien arrancaba contra Meta de verdad,
 * con credenciales en la mano. Dos ya se colaron así: entidades apuntando a columnas que no
 * existen, y un {@code @Scheduled} con la ruta de la propiedad mal escrita
 * ({@code renaser.canal.meta.*} en vez de {@code renaser.meta.*}, que es donde vive
 * {@code MetaProperties}).
 *
 * <p>Las credenciales son de mentira: sólo tienen que no estar vacías para que
 * {@code CanalConfig} deje pasar. Y {@code base-url} apunta a un puerto muerto a propósito —el
 * sincronizador dispara nada más arrancar— para que el primer refresco falle rápido y quede
 * registrado, en vez de salir a internet desde una prueba.
 */
@TestPropertySource(properties = {
        "renaser.canal.proveedor=meta",
        "renaser.meta.token=token-de-prueba",
        "renaser.meta.phone-number-id=000000000000000",
        "renaser.meta.app-secret=secreto-de-prueba",
        "renaser.meta.business-account-id=111111111111111",
        "renaser.meta.verify-token=verify-de-prueba",
        // Puerto cerrado: la sincronizacion falla al instante y no sale trafico de la suite.
        "renaser.meta.base-url=http://localhost:1",
        "renaser.meta.plantillas-refresco-ms=3600000"
})
class CanalMetaArranqueIT extends PruebaDeIntegracion {

    @Autowired
    private WhatsAppGateway gateway;

    @Autowired
    private ChannelPolicy politica;

    @Autowired
    private SincronizadorPlantillas sincronizador;

    @Autowired
    private PlantillasRefresco refresco;

    @Test
    @DisplayName("con proveedor=meta se cablea el canal real, no el fake")
    void seCableaElCanalReal() {
        assertThat(gateway).isInstanceOf(CloudApiWhatsAppGateway.class);
        assertThat(politica).isInstanceOf(PersistentChannelPolicy.class);
        assertThat(refresco).isNotNull();
    }

    @Test
    @DisplayName("el @Scheduled del refresco resuelve su propiedad: si no, el contexto no habria arrancado")
    void elRefrescoResuelveSuPropiedad() {
        // Que este metodo llegue a ejecutarse ya lo demuestra: un placeholder sin resolver
        // revienta el arranque con "Encountered invalid @Scheduled method 'refrescar'".
        assertThat(refresco).isNotNull();
    }

    @Test
    @DisplayName("si Graph API no responde no se escribe nada y ninguna plantilla queda aprobada")
    void sinRespuestaDeGraphNoSeApruebaNada() {
        SincronizadorPlantillas.Resumen resumen = sincronizador.sincronizar();

        assertThat(resumen.vistas()).isZero();
        assertThat(resumen.aprobadas()).isZero();
        assertThat(politica.estadoDe("confirmacion_registro")).isEqualTo(EstadoPlantilla.DESCONOCIDA);
    }
}
