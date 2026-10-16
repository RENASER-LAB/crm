package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.util.List;
import java.util.Optional;

/**
 * Lo que el CRM pide a Meta para conectar y vigilar cuentas (specs/014, research R4 revisada: Instagram y
 * Facebook con «Facebook Login»). Un solo token de System User, pegado en la consola, ve las Páginas y las cuentas
 * de Instagram vinculadas; de cada una se guarda el token de la <b>Página</b>. Sin OAuth y sin renovación: el token
 * de Página sacado de un System User no vence. El real es {@link ClienteConexionMeta}; el de dev y las pruebas,
 * {@link FalsoConexionMeta}. Ningún mensaje de error lleva una credencial.
 */
public interface ConexionMeta {

    /**
     * Una cuenta que el token ve. {@code idExterno} es el id de la Página (Facebook) o el del usuario de Instagram
     * (Instagram); {@code paginaId} y {@code tokenPagina} son siempre los de la Página.
     */
    record CuentaDelToken(String red, String idExterno, String usuario, String paginaId, String paginaNombre,
                          String tokenPagina) {
        /** Nunca el token. */
        @Override
        public String toString() {
            return "CuentaDelToken[" + red + ":" + idExterno + "]";
        }
    }

    /** ¿Sigue sirviendo el token de la cuenta? */
    record EstadoToken(boolean valido, String motivo) {
    }

    /** Las cuentas de esa red que ve el token de System User ({@code /me/accounts}). */
    List<CuentaDelToken> cuentas(String red, String tokenSistema);

    /** Permisos concedidos al token ({@code /me/permissions}); vacío si Meta no lo dice (no se puede afirmar nada). */
    Optional<List<String>> permisos(String tokenSistema);

    /** Verifica el token de Página: {@code /me} (Facebook) o {@code /{ig-user-id}?fields=username} (Instagram). */
    EstadoToken verificar(String red, String idExterno, String tokenPagina);

    /** {@code POST /{page-id}/subscribed_apps}: que lleguen los webhooks de la Página y de su Instagram. */
    boolean suscribirWebhooks(String paginaId, String tokenPagina);

    /** Meta no respondió o rechazó la llamada; el mensaje es llano y sin credenciales. */
    final class FalloMeta extends RuntimeException {
        public FalloMeta(String mensaje) {
            super(mensaje);
        }
    }
}
