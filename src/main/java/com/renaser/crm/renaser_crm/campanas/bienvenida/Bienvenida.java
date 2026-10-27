package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Lo que recibe una persona apenas queda confirmada (specs/019): de 1 a 5 mensajes en orden. Cada campaña puede tener
 * la suya; el evento tiene una de respaldo para las campañas que no la arman (y para quien llegó sin campaña).
 *
 * @param orden si va antes o después de la entrada con QR: lo elige el equipo
 */
public record Bienvenida(UUID id, Dueno dueno, UUID duenoId, Orden orden, List<PasoBienvenida> pasos) {

    public static final int PASOS_MAX = 5;

    public enum Dueno { CAMPANA, EVENTO }

    public enum Orden { ANTES_DE_LA_ENTRADA, DESPUES_DE_LA_ENTRADA }

    public Bienvenida {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(dueno, "dueno");
        Objects.requireNonNull(duenoId, "duenoId");
        orden = orden == null ? Orden.ANTES_DE_LA_ENTRADA : orden;
        pasos = pasos == null ? List.of() : pasos.stream().sorted(Comparator.comparingInt(PasoBienvenida::posicion)).toList();
        if (pasos.isEmpty() || pasos.size() > PASOS_MAX) {
            throw new IllegalArgumentException("Una bienvenida tiene de 1 a " + PASOS_MAX + " mensajes");
        }
        for (int i = 0; i < pasos.size(); i++) {
            if (pasos.get(i).posicion() != i + 1) {
                throw new IllegalArgumentException("Los mensajes van numerados del 1 al " + pasos.size() + ", sin huecos");
            }
        }
    }
}
