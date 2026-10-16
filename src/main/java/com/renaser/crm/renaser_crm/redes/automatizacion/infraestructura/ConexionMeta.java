package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.time.Instant;
import java.util.List;

/**
 * Lo que el CRM pide a Meta para conectar y vigilar cuentas (specs/014, research R4). El real es
 * {@link ClienteOAuthMeta}; el de dev y las pruebas, {@link FalsoOAuthMeta}. Ningún mensaje de error lleva una
 * credencial.
 */
public interface OAuthMeta {

    /** Una cuenta que la persona autorizó, con su credencial de larga duración. */
    record CuentaAutorizada(String red, String idExterno, String usuario, String credencial, Instant venceEn) {
        /** Nunca la credencial. */
        @Override
        public String toString() {
            return "CuentaAutorizada[" + red + ":" + idExterno + "]";
        }
    }

    /** Lo que Meta dice de una credencial ({@code debug_token}). */
    record EstadoToken(boolean valido, Instant venceEn, List<String> permisos, String motivo) {
    }

    /** La dirección de Meta a la que llevar a la persona. */
    String urlAutorizacion(String red, String estado);

    /** Canjea el código de vuelta por las cuentas autorizadas con credencial larga. */
    List<CuentaAutorizada> canjear(String red, String codigo);

    /** Alarga la credencial (a 10 días o menos de vencer). */
    CuentaAutorizada ampliar(String red, String idExterno, String usuario, String credencial);

    /** {@code debug_token} más {@code /me}: ¿sigue sirviendo y hasta cuándo? */
    EstadoToken depurar(String red, String credencial);

    /** Suscribe los webhooks de la cuenta (comentarios, mensajes, menciones). */
    boolean suscribirWebhooks(String red, String idExterno, String credencial);

    /** Meta no respondió o rechazó la llamada; el mensaje es llano y sin credenciales. */
    final class FalloOAuth extends RuntimeException {
        public FalloOAuth(String mensaje) {
            super(mensaje);
        }
    }
}
