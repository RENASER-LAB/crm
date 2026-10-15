package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens;

/**
 * Las dos llaves de las credenciales de las cuentas (specs/014):
 * <ul>
 *   <li><b>reposo</b>: con ella el CRM guarda la credencial en {@code red_cuenta.credencial_cifrada}; el dato
 *       adicional es {@code red:id_externo}, para que un valor no se pueda pegar en otra fila;</li>
 *   <li><b>tránsito</b> ({@code REDES_CLAVE_TRANSITO}): con ella viaja al portero en el catálogo; el dato
 *       adicional es el {@code source_id} de la cuenta.</li>
 * </ul>
 * Una credencial nunca sale en claro del CRM.
 */
public class CifradoRedes {

    private final CifradoDeTokens reposo;
    private final CifradoDeTokens transito;

    CifradoRedes(CifradoDeTokens reposo, CifradoDeTokens transito) {
        this.reposo = reposo;
        this.transito = transito;
    }

    /** Sin clave y en {@code fake}: llaves temporales. Sin clave fuera de {@code fake}: la configuración está mal. */
    public static CifradoRedes desde(String claveReposo, String claveTransito, boolean temporalesSiFalta) {
        return new CifradoRedes(llave(claveReposo, temporalesSiFalta), llave(claveTransito, temporalesSiFalta));
    }

    private static CifradoDeTokens llave(String clave, boolean temporalSiFalta) {
        if (clave != null && !clave.isBlank()) return new CifradoDeTokens(clave);
        return temporalSiFalta ? CifradoDeTokens.temporal() : null;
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
    public String paraElPortero(String credencial, String sourceId) {
        exigir();
        return transito.cifrar(credencial, sourceId);
    }

    /** Solo para pruebas del contrato: lo que haría el portero. */
    public String delTransito(String cifrada, String sourceId) {
        exigir();
        return transito.descifrar(cifrada, sourceId);
    }
}
