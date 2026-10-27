package com.renaser.crm.renaser_crm.pagos.proveedores;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración de la pasarela Niubiz (specs/022), bajo {@code renaser.pagos.niubiz}. Aquí no hay secretos: usuario,
 * clave y código de comercio se leen del entorno con el nombre que guarda la cuenta de cobro.
 *
 * @param habilitado       apagada por defecto: sin esto ni existe el adaptador y una cuenta NIUBIZ no se puede activar
 * @param ambiente         {@code SANDBOX} (pruebas) o {@code PRODUCCION}; con el perfil prod no arranca en SANDBOX
 * @param urlSeguridad     base de la API de Seguridad; vacío = la del ambiente (la doc usa un host distinto al de órdenes)
 * @param urlOrdenes       base de la API de órdenes (Pago Link); vacío = la del ambiente
 * @param reintentos       veces que se repite una llamada que falló por red o por un 5xx (además de la primera)
 * @param esperaReintento  pausa entre intentos; se duplica en cada uno
 * @param vigenciaToken    cuánto se reutiliza un token (la doc no la dice; su ejemplo dura 1 h)
 * @param exigirFirma      si es verdadero, un aviso sin {@code NBZ-Signature} válida se rechaza (la doc no detalla
 *                         cómo se firma, así que además todo aviso se confirma consultando la orden en Niubiz)
 */
@ConfigurationProperties(prefix = "renaser.pagos.niubiz")
public record NiubizProperties(@DefaultValue("false") boolean habilitado,
                               @DefaultValue("SANDBOX") Ambiente ambiente,
                               @DefaultValue("") String urlSeguridad,
                               @DefaultValue("") String urlOrdenes,
                               @DefaultValue("3s") Duration timeoutConexion,
                               @DefaultValue("10s") Duration timeoutLectura,
                               @DefaultValue("2") int reintentos,
                               @DefaultValue("300ms") Duration esperaReintento,
                               @DefaultValue("45m") Duration vigenciaToken,
                               @DefaultValue("true") boolean exigirFirma) {

    public enum Ambiente {
        SANDBOX("https://apisandbox.vnforappstest.com", "https://apitestenv.vnforapps.com"),
        PRODUCCION("https://apiprod.vnforapps.com", "https://apiprod.vnforapps.com");

        final String seguridad;
        final String ordenes;

        Ambiente(String seguridad, String ordenes) {
            this.seguridad = seguridad;
            this.ordenes = ordenes;
        }
    }

    public String baseSeguridad() {
        return quitarBarra(urlSeguridad.isBlank() ? ambiente.seguridad : urlSeguridad);
    }

    public String baseOrdenes() {
        return quitarBarra(urlOrdenes.isBlank() ? ambiente.ordenes : urlOrdenes);
    }

    private static String quitarBarra(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
