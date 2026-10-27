package com.renaser.crm.renaser_crm.pagos.dominio;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Lo que hace falta para emitir el comprobante, si la persona lo pide: boleta con DNI (o carné de extranjería)
 * o factura con RUC y razón social. Opcional en la orden: sin esto, la boleta sale sin documento.
 */
public record DatosFiscales(TipoDocumento tipo, String numero, String razonSocial) {

    public enum TipoDocumento {
        DNI(Pattern.compile("\\d{8}")),
        CE(Pattern.compile("[A-Z0-9]{9,12}")),
        RUC(Pattern.compile("(10|15|17|20)\\d{9}"));

        private final Pattern forma;

        TipoDocumento(Pattern forma) {
            this.forma = forma;
        }
    }

    public DatosFiscales {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(numero, "numero");
        numero = numero.strip();
        if (!tipo.forma.matcher(numero).matches()) {
            throw new IllegalArgumentException("Número de " + tipo + " inválido: " + numero);
        }
        if (tipo == TipoDocumento.RUC && (razonSocial == null || razonSocial.isBlank())) {
            throw new IllegalArgumentException("Una factura con RUC necesita la razón social");
        }
    }

    /** Factura (RUC) o boleta (DNI o carné). */
    public boolean esFactura() {
        return tipo == TipoDocumento.RUC;
    }
}
