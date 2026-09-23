package com.renaser.crm.renaser_crm.shared.dto;

/** De dónde vino el consentimiento. {@code IntakeRequest.consentimiento.canalOrigen}. */
public enum CanalOrigen {
    LANDING,
    CTWA,
    IMPORTACION,
    /** Aceptó escribiendo «SÍ, ACEPTO» en el chat del bot, con el enlace a la política. */
    WHATSAPP
}
