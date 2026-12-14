package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.util.List;
import java.util.Objects;

/**
 * Una mediana con cuántas publicaciones se calculó (FR-013). Con menos de {@value #MUESTRA_CHICA_HASTA} la cifra lleva
 * la marca «muestra chica» (S-04). Sin ninguna publicación con la cifra, el valor es nulo, no cero.
 */
public record Medida(Double valor, int muestra, boolean muestraChica) {

    static final int MUESTRA_CHICA_HASTA = 5;

    /** La mediana de lo que Meta dio: los nulos no entran ni cuentan en la muestra (FR-012). */
    public static Medida mediana(List<Double> valores) {
        List<Double> dados = valores.stream().filter(Objects::nonNull).sorted().toList();
        int n = dados.size();
        if (n == 0) return new Medida(null, 0, true);
        double mediana = n % 2 == 1 ? dados.get(n / 2) : (dados.get(n / 2 - 1) + dados.get(n / 2)) / 2;
        return new Medida(Redondeo.dos(mediana), n, n < MUESTRA_CHICA_HASTA);
    }

    public static Medida deNumeros(List<Long> valores) {
        return mediana(valores.stream().map(v -> v == null ? null : v.doubleValue()).toList());
    }
}
