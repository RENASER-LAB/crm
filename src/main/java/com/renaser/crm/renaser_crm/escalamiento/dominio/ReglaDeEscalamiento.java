package com.renaser.crm.renaser_crm.escalamiento.dominio;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cuándo y a quién avisa una marca cuando un pase a humano queda sin atender (FR-08, FR-09): la alerta 1 va al primero de la lista, la 2 al
 * siguiente a los {@code minutosSiguiente} y la 3 al jefe a los {@code minutosJefe}. Cada lista (la de la marca y la de cada número) se valida
 * por separado: el orden y el teléfono no se repiten dentro de una, y tiene a lo más un jefe. Nace apagada.
 */
public record ReglaDeEscalamiento(boolean activo, int minutosSiguiente, int minutosJefe, List<Responsable> responsables) {

    public static final int MINUTOS_MAXIMO = 60;
    public static final int MINUTOS_JEFE_MAXIMO = 120;
    public static final int PERSONAS_POR_LISTA = 20;

    public ReglaDeEscalamiento {
        if (minutosSiguiente < 1 || minutosSiguiente > MINUTOS_MAXIMO) {
            throw new IllegalArgumentException("Los minutos para avisar al siguiente van de 1 a " + MINUTOS_MAXIMO + ".");
        }
        if (minutosJefe <= minutosSiguiente || minutosJefe > MINUTOS_JEFE_MAXIMO) {
            throw new IllegalArgumentException("El jefe se avisa después del siguiente y hasta los " + MINUTOS_JEFE_MAXIMO + " minutos.");
        }
        Objects.requireNonNull(responsables, "responsables");
        responsables = responsables.stream().sorted(Comparator.comparing((Responsable r) -> String.valueOf(r.cuentaId()))
                .thenComparingInt(Responsable::orden)).toList();
        porLista(responsables).values().forEach(ReglaDeEscalamiento::validarLista);
    }

    private static Map<UUID, List<Responsable>> porLista(List<Responsable> todos) {
        return todos.stream().collect(Collectors.groupingBy(r -> r.cuentaId() == null ? new UUID(0, 0) : r.cuentaId()));
    }

    private static void validarLista(List<Responsable> lista) {
        if (lista.size() > PERSONAS_POR_LISTA) {
            throw new IllegalArgumentException("Una lista tiene hasta " + PERSONAS_POR_LISTA + " personas.");
        }
        Set<Integer> ordenes = new HashSet<>();
        Set<String> telefonos = new HashSet<>();
        long jefes = 0;
        for (Responsable r : lista) {
            if (!ordenes.add(r.orden())) {
                throw new IllegalArgumentException("El orden " + r.orden() + " se repite en la lista.");
            }
            if (!telefonos.add(r.telefono())) {
                throw new IllegalArgumentException("El teléfono de " + r.nombre() + " se repite en la lista.");
            }
            jefes += r.rol() == Responsable.Rol.JEFE ? 1 : 0;
        }
        if (jefes > 1) {
            throw new IllegalArgumentException("Cada lista tiene a lo más un jefe.");
        }
    }
}
