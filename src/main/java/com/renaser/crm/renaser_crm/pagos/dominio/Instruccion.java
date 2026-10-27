package com.renaser.crm.renaser_crm.pagos.dominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Cómo paga la persona esta orden, tal como se lo dice el bot: un código para pagar desde su banco, un QR de
 * billetera o, solo si la pasarela no tiene otra cosa, un enlace.
 *
 * @param valor            el código, el contenido del QR o el enlace
 * @param textoParaPersona lo que el bot le escribe, con monto y vencimiento
 */
public record Instruccion(Tipo tipo, String valor, String textoParaPersona, Instant venceEn) {

    public enum Tipo { CODIGO, QR, ENLACE }

    public Instruccion {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(valor, "valor");
        Objects.requireNonNull(textoParaPersona, "textoParaPersona");
        Objects.requireNonNull(venceEn, "venceEn");
    }
}
