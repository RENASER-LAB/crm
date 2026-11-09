package com.renaser.crm.renaser_crm.campanas.medicion;

/**
 * Meta no dio los datos. Solo lleva el motivo resumido: nunca el token ni la respuesta cruda (specs/025, AC-16).
 */
public class FalloMeta extends RuntimeException {

    /**
     * <ul>
     *   <li>{@code SIN_TOKEN}: no hay token o Meta lo rechaza (190) → «Falta conectar la cuenta de Meta»;</li>
     *   <li>{@code SIN_ACCESO}: la cuenta no puede leer ese Pixel (10) → «La cuenta de Meta del CRM no tiene acceso a
     *       este Pixel»;</li>
     *   <li>{@code NO_RESPONDE}: no contestó, contestó con error o con límite → «Meta no respondió; se reintenta en la
     *       próxima lectura».</li>
     * </ul>
     */
    public enum Motivo { SIN_TOKEN, SIN_ACCESO, NO_RESPONDE }

    private final Motivo motivo;

    public FalloMeta(Motivo motivo) {
        super("Meta: " + motivo.name(), null, false, false);
        this.motivo = motivo;
    }

    public Motivo motivo() {
        return motivo;
    }
}
