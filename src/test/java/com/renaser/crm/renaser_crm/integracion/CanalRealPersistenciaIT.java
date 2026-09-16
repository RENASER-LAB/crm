package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.whatsapp.application.ConversacionService;
import com.renaser.crm.renaser_crm.whatsapp.application.PersistentChannelPolicy;
import com.renaser.crm.renaser_crm.whatsapp.config.CanalProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.NumeroWhatsAppEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.NumeroWhatsAppRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;

/**
 * El camino del canal real contra la base de verdad.
 *
 * <p><b>Por qué existe.</b> {@code PersistentChannelPolicy} sólo se registra con
 * {@code renaser.canal.proveedor=meta}; todas las demás pruebas usan {@code FakeChannelPolicy}.
 * Eso dejaba sin ejercitar las dos tablas que sólo él consulta —{@code plantilla} y
 * {@code numero_whatsapp}— y sus entidades acabaron mapeando columnas que no existían en
 * {@code V1}. Con {@code ddl-auto: none} nadie se enteraba al arrancar, y el fallo sólo habría
 * aparecido con el primer envío real, en producción.
 *
 * <p>Aquí no se usa el perfil {@code meta} —exigiría credenciales de Meta para arrancar— sino
 * que se construye la política a mano sobre los repositorios reales. Lo que se protege es el
 * mapeo entidad ⇄ esquema, que es donde estaba el fallo.
 */
class CanalRealPersistenciaIT extends BaseIntegracion {

    private static final String PHONE_NUMBER_ID = "1305629919306672";

    @Autowired
    private PlantillaRepository plantillas;

    @Autowired
    private NumeroWhatsAppRepository numeros;

    @Autowired
    private WhatsAppOutboxRepository outbox;

    @Autowired
    private ConversacionService conversaciones;

    @Autowired
    private CanalProperties canal;

    // ------------------------------------------------------------------ plantilla

    @Test
    @DisplayName("una plantilla aprobada se guarda y se lee tal cual desde la tabla de V1")
    void plantillaAprobadaSeLee() {
        String nombre = "confirmacion_" + UUID.randomUUID();
        plantillas.save(new PlantillaEntity(nombre, "es", "UTILITY", EstadoPlantilla.APROBADA, 3));

        assertThat(politica(PHONE_NUMBER_ID).estadoDe(nombre)).isEqualTo(EstadoPlantilla.APROBADA);
    }

    @Test
    @DisplayName("una plantilla que no esta en la tabla es DESCONOCIDA, nunca APROBADA")
    void plantillaAusenteEsDesconocida() {
        assertThat(politica(PHONE_NUMBER_ID).estadoDe("no_existe_" + UUID.randomUUID()))
                .isEqualTo(EstadoPlantilla.DESCONOCIDA);
    }

    @Test
    @DisplayName("el idioma forma parte de la identidad: la misma plantilla en otro idioma no cuenta")
    void elIdiomaImporta() {
        String nombre = "recordatorio_" + UUID.randomUUID();
        plantillas.save(new PlantillaEntity(nombre, "en", "UTILITY", EstadoPlantilla.APROBADA, 4));

        // La aplicación está configurada en `es`; la fila está en `en`.
        assertThat(politica(PHONE_NUMBER_ID).estadoDe(nombre)).isEqualTo(EstadoPlantilla.DESCONOCIDA);
    }

    @Test
    @DisplayName("volver a sincronizar una plantilla cambia su estado sin duplicar la fila")
    void resincronizarNoDuplica() {
        String nombre = "encuesta_" + UUID.randomUUID();
        plantillas.save(new PlantillaEntity(nombre, "es", "UTILITY", EstadoPlantilla.PENDIENTE, 2));
        assertThat(politica(PHONE_NUMBER_ID).estadoDe(nombre)).isEqualTo(EstadoPlantilla.PENDIENTE);

        // Meta la aprueba: el sincronizador reescribe la misma fila.
        PlantillaEntity fila = plantillas.findByNombreAndIdioma(nombre, "es").orElseThrow();
        assertThat(fila.actualizar(EstadoPlantilla.APROBADA, "UTILITY", 2)).isTrue();
        plantillas.save(fila);

        assertThat(politica(PHONE_NUMBER_ID).estadoDe(nombre)).isEqualTo(EstadoPlantilla.APROBADA);
        assertThat(plantillas.findByNombreAndIdioma(nombre, "es")).isPresent();
    }

    // ------------------------------------------------------------------ numero

    @Test
    @DisplayName("el limite del numero sale de limite_diario, no de la etiqueta tier")
    void elLimiteSaleDeLimiteDiario() {
        String pnid = "pnid-" + UUID.randomUUID();
        // `tier` es la etiqueta de Meta y no es un número: si el código lo leyera como límite,
        // esto reventaría al convertirlo.
        numeros.save(new NumeroWhatsAppEntity(UUID.randomUUID(), pnid, "TIER_1K", 1000));

        PersistentChannelPolicy politica = politica(pnid);
        assertThat(politica.tierPermite(999)).isTrue();
        assertThat(politica.tierPermite(1000)).isFalse();
    }

    @Test
    @DisplayName("sin fila del numero manda el tier de configuracion, no «sin limite»")
    void sinFilaMandaLaConfiguracion() {
        PersistentChannelPolicy politica = politica("pnid-inexistente-" + UUID.randomUUID());

        assertThat(politica.tierPermite(canal.tierPorDefecto() - 1)).isTrue();
        assertThat(politica.tierPermite(canal.tierPorDefecto())).isFalse();
    }

    @Test
    @DisplayName("una fila sin limite_diario tampoco se inventa un limite")
    void filaSinLimiteCaeEnLaConfiguracion() {
        String pnid = "pnid-" + UUID.randomUUID();
        numeros.save(new NumeroWhatsAppEntity(UUID.randomUUID(), pnid, "TIER_250", null));

        assertThat(politica(pnid).tierPermite(canal.tierPorDefecto())).isFalse();
    }

    // ------------------------------------------------------------------ ventana

    @Test
    @DisplayName("un telefono sin conversacion registrada tiene la ventana cerrada")
    void sinConversacionLaVentanaEstaCerrada() {
        assertThat(politica(PHONE_NUMBER_ID).ventanaAbiertaPorTelefono("+51999000111")).isFalse();
    }

    // ------------------------------------------------------------------ apoyo

    private PersistentChannelPolicy politica(String phoneNumberId) {
        return new PersistentChannelPolicy(conversaciones, plantillas, numeros, outbox, canal,
                metaCon(phoneNumberId));
    }

    /** Las credenciales van vacías a propósito: aquí no se llama a Graph API. */
    private static MetaProperties metaCon(String phoneNumberId) {
        return new MetaProperties("app-id", "", "", phoneNumberId, "waba", "",
                "v23.0", "https://graph.facebook.com", 3000, 10000, 1048576, "es", 3, 900000);
    }
}
