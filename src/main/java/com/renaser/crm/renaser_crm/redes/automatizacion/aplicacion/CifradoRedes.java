package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.security.SecureRandom;
import java.util.Base64;

import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;

/**
 * Las dos llaves de las credenciales de las cuentas (specs/014):
 * <ul>
 *   <li><b>reposo</b>: con ella el CRM guarda la credencial en {@code red_cuenta.credencial_cifrada}; el dato
 *       adicional es {@code red:id_externo}, para que un valor no se pueda pegar en otra fila;</li>
 *   <li><b>tránsito</b> ({@code REDES_CLAVE_TRANSITO}): con ella viaja al portero en el catálogo, en el formato
 *       que el portero lee ({@link CifradoTransito}: AES-GCM, nonce de 12 bytes, base64, sin AAD).</li>
 * </ul>
 * Una credencial nunca sale en claro del CRM.
 */
public class CifradoRedes {

    private final CifradoDeTokens reposo;
    private final CifradoTransito transito;

    CifradoRedes(CifradoDeTokens reposo, CifradoTransito transito) {
        this.reposo = reposo;
        this.transito = transito;
    }

    /** Sin clave y en {@code fake}: llaves temporales. Sin clave fuera de {@code fake}: la configuración está mal. */
    public static CifradoRedes desde(String claveReposo, String claveTransito, boolean temporalesSiFalta) {
        return new CifradoRedes(reposo(claveReposo, temporalesSiFalta), transito(claveTransito, temporalesSiFalta));
    }

    private static CifradoDeTokens reposo(String clave, boolean temporalSiFalta) {
        if (clave != null && !clave.isBlank()) return new CifradoDeTokens(clave);
        return temporalSiFalta ? CifradoDeTokens.temporal() : null;
    }

    private static CifradoTransito transito(String clave, boolean temporalSiFalta) {
        if (clave != null && !clave.isBlank()) return new CifradoTransito(clave);
        if (!temporalSiFalta) return null;
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return new CifradoTransito(Base64.getEncoder().encodeToString(bytes));
    }

    public boolean listo() {
        return reposo != null && transito != null;
    }

    private void exigir() {
        if (!listo()) throw new IllegalStateException("Faltan las claves de cifrado de las cuentas de redes.");
    }

    public String guardar(String credencial, String red, String idExterno) {
        exigir();
        return reposo.cifrar(credencial, red + ":" + idExterno);
    }

    public String leer(String cifrada, String red, String idExterno) {
        exigir();
        return reposo.descifrar(cifrada, red + ":" + idExterno);
    }

    /** Re-cifra para el portero. */
    public String paraElPortero(String credencial) {
        exigir();
        return transito.cifrar(credencial);
    }

    /** Solo para pruebas del contrato: lo que haría el portero. */
    public String delTransito(String cifrada) {
        exigir();
        return transito.descifrar(cifrada);
    }
}
