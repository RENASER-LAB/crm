package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.renaser.crm.renaser_crm.redes.TiktokProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;

/**
 * Fake ⇄ real de TikTok: configuración ({@code renaser.redes.tiktok.modo}), no código (specs/007, T019,
 * research R5), igual que {@link RedesConfig} con Instagram.
 *
 * <ul>
 *   <li>{@code fake} → {@link TiktokFalso}, la cuenta ficticia;</li>
 *   <li>{@code tiktok} con la app completa → {@code TiktokApi} sobre {@link ClienteTiktok}. <b>Pendiente de
 *       T017</b>, que espera al sondeo real (T009): mientras tanto, {@link TiktokSinApp} y el registro lo
 *       dice;</li>
 *   <li>{@code tiktok} sin la app completa, o {@code apagado} → {@link TiktokSinApp}: el CRM arranca igual
 *       y TikTok sale «No disponible todavía» (FR-013).</li>
 * </ul>
 *
 * <p>El registro de arranque dice el modo y, si falta algo, qué variable y qué regla (la dirección de
 * vuelta se valida aquí, research R2): nunca un valor (FR-003).
 */
@Configuration
public class TiktokConfig {

    private static final Logger log = LoggerFactory.getLogger(TiktokConfig.class);

    @Bean
    ImplementacionTiktok tiktok(TiktokProperties propiedades, Clock reloj) {
        if (propiedades.esFalso()) {
            log.warn("redes.tiktok.modo=fake - cuenta de TikTok ficticia, sin llamar a TikTok");
            return new TiktokFalso(reloj, propiedades.rutaDeVuelta());
        }
        if (propiedades.esApagado()) {
            log.info("redes.tiktok.modo=apagado - TikTok no aparece en Redes sociales");
            return new TiktokSinApp();
        }
        if (!propiedades.appLista()) {
            log.warn("redes.tiktok.modo=tiktok sin la app completa - TikTok saldrá «No disponible todavía». Falta: {}",
                    String.join("; ", propiedades.queFalta()));
            return new TiktokSinApp();
        }
        log.info("redes.tiktok.modo=tiktok (connect={} ms, read={} ms, videos={})", propiedades.connectTimeoutMs(),
                propiedades.readTimeoutMs(), propiedades.videosMaximos());
        // T017 (después del sondeo, T009): return new TiktokApi(ClienteTiktok.paraTiktok(propiedades, json), ...);
        log.warn("redes.tiktok: todavía falta el traductor de las respuestas de TikTok (T017) - TikTok saldrá "
                + "«No disponible todavía»");
        return new TiktokSinApp();
    }

    /**
     * El cifrado de los permisos de la cuenta (research R4). Sin una clave válida, una temporal en memoria:
     * en {@code fake} basta (lo cifrado no sobrevive a un reinicio y la conexión ficticia pide reconectar);
     * en {@code tiktok} no se llega a usar, porque sin la clave la app no está completa.
     */
    @Bean
    CifradoDeTokens cifradoDeTokens(TiktokProperties propiedades) {
        if (propiedades.claveCifradoValida()) return new CifradoDeTokens(propiedades.claveCifrado());
        if (propiedades.esFalso()) {
            log.warn("redes.tiktok: sin RENASER_REDES_TIKTOK_CLAVE_CIFRADO - clave temporal en memoria; al reiniciar, "
                    + "la conexión ficticia pedirá reconectar");
        }
        return CifradoDeTokens.temporal();
    }
}
