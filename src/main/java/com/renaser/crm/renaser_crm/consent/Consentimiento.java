package com.renaser.crm.renaser_crm.consent;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Permiso que dio la persona, con el texto exacto que aceptó.
 *
 * <p>Se escribe en la <b>misma transacción</b> que el asistente: si esto no se guarda, no hay
 * asistente. Es append-only; revocar escribe {@code revocado_en}, no borra.
 */
@Entity
@Table(name = "consentimiento")
public class Consentimiento extends EntidadBase {

    @Column(name = "asistente_id", nullable = false)
    private UUID asistenteId;

    @Column(nullable = false)
    private boolean aceptado;

    @Column(name = "texto_version", nullable = false)
    private String textoVersion;

    @Column(name = "texto_aceptado", nullable = false)
    private String textoAceptado;

    private String ip;

    @Enumerated(EnumType.STRING)
    @Column(name = "canal_origen", nullable = false)
    private CanalOrigen canalOrigen;

    @Column(name = "otorgado_en", nullable = false)
    private Instant otorgadoEn;

    @Column(name = "revocado_en")
    private Instant revocadoEn;

    protected Consentimiento() {
    }

    public Consentimiento(UUID asistenteId, boolean aceptado, String textoVersion,
                          String textoAceptado, String ip, CanalOrigen canalOrigen,
                          Instant otorgadoEn) {
        super(UUID.randomUUID());
        this.asistenteId = asistenteId;
        this.aceptado = aceptado;
        this.textoVersion = textoVersion;
        this.textoAceptado = textoAceptado;
        this.ip = ip;
        this.canalOrigen = canalOrigen;
        this.otorgadoEn = otorgadoEn;
    }

    public void revocar(Instant cuando) {
        this.revocadoEn = cuando;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public boolean isAceptado() {
        return aceptado;
    }

    public String getTextoVersion() {
        return textoVersion;
    }

    public String getTextoAceptado() {
        return textoAceptado;
    }

    public String getIp() {
        return ip;
    }

    public CanalOrigen getCanalOrigen() {
        return canalOrigen;
    }

    public Instant getOtorgadoEn() {
        return otorgadoEn;
    }

    public Instant getRevocadoEn() {
        return revocadoEn;
    }

    public boolean vigente() {
        return aceptado && revocadoEn == null;
    }
}
