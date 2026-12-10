package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A quién le llega una difusión (FR-007 a FR-009): la unión de las fuentes, sin repetidos por teléfono, solo quienes
 * aceptaron y sin las bajas, los postulantes ni (si se invita a un evento) los ya inscritos en él. Reglas puras. Cada teléfono sale una sola vez: gana su primera aparición,
 * así que quien está en una lista y también inscrito en un evento sale con la evidencia de la lista (la primera fuente).
 * Un «no» en una fuente no veta a la persona si otra fuente sí tiene su permiso.
 */
public final class PublicoDeDifusion {

    /** Una persona de alguna fuente. {@code acepto} es el «sí» de la lista; un inscrito con consentimiento vigente es sí. */
    public record Candidato(String telefono, String nombre, boolean acepto, Permiso permiso) {
    }

    /** Cuántas personas quedaron fuera y por qué: cada una cuenta una vez, por el primer motivo que le toca. */
    public record Fuera(int baja, int postulante, int noAcepto, int repetidos, int inscritos) {
    }

    public record Resultado(List<Candidato> personas, Fuera fuera) {
    }

    private PublicoDeDifusion() {
    }

    public static Resultado armar(List<Candidato> candidatos, Set<String> bajas, Set<String> postulantes) {
        return armar(candidatos, bajas, postulantes, Set.of());
    }

    /**
     * @param candidatos en el orden de las fuentes; la primera aparición de cada teléfono manda
     * @param inscritos  los ya inscritos en el evento al que se invita: no se les invita de nuevo (vacío si no hay evento)
     */
    public static Resultado armar(List<Candidato> candidatos, Set<String> bajas, Set<String> postulantes, Set<String> inscritos) {
        List<Candidato> personas = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        int baja = 0, postulante = 0, noAcepto = 0, repetidos = 0, inscrito = 0;
        for (Candidato c : candidatos) {
            String tel = c.telefono();
            if (tel == null || tel.isBlank()) {
                continue;
            }
            if (!c.acepto()) {
                noAcepto++;
            } else if (!vistos.add(tel)) {
                repetidos++;
            } else if (bajas.contains(tel)) {
                baja++;
            } else if (postulantes.contains(tel)) {
                postulante++;
            } else if (inscritos.contains(tel)) {
                inscrito++;
            } else {
                personas.add(c);
            }
        }
        return new Resultado(List.copyOf(personas), new Fuera(baja, postulante, noAcepto, repetidos, inscrito));
    }
}
