package com.renaser.crm.renaser_crm.coach.dominio;

import java.util.Optional;

/** Los tipos cerrados de cambio que puede proponer el informe (spec 043, FR-19, A-07). Un tipo fuera de la lista queda BLOQUEADO. */
public enum TipoDeCambio {
    INSTRUCCIONES_DEL_AGENTE(12000),
    DOCUMENTO_DEL_CEREBRO(4000),
    VARIANTE_GANADORA(4000);

    private final int largoMaximo;

    TipoDeCambio(int largoMaximo) {
        this.largoMaximo = largoMaximo;
    }

    public int largoMaximo() {
        return largoMaximo;
    }

    public static Optional<TipoDeCambio> de(String valor) {
        if (valor == null) return Optional.empty();
        try {
            return Optional.of(valueOf(valor.strip()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
