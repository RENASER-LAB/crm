package com.renaser.crm.renaser_crm.agentclient.fake;

import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * El redactor del informe de {@code dev} y las pruebas: propone cambios con las mismas cifras que recibe, sin IA y sin red, y nunca inventa un
 * número. Hasta tres: las instrucciones (si la marca ya tiene), un documento nuevo y la ganadora de un A/B (si hay); si faltan, otro documento.
 */
public class FakeRedactorDelInforme implements RedactorDelInforme {

    @Override
    public Resultado redactar(Peticion p) {
        Map<String, BigDecimal> ordenadas = new TreeMap<>(p.cifras());
        if (ordenadas.isEmpty()) return new Resultado(true, "Informe de prueba (IA apagada): sin cifras para proponer cambios.", List.of(), "FALSO", "fake", 0, 0, BigDecimal.ZERO, null);
        String cifra = ordenadas.keySet().iterator().next();
        BigDecimal valor = ordenadas.get(cifra);
        List<CambioIA> cambios = new ArrayList<>();
        if (p.instruccionesVersion() != null && !p.instrucciones().isBlank()) {
            cambios.add(new CambioIA("INSTRUCCIONES_DEL_AGENTE", null, "Respuestas más breves", p.instrucciones(),
                    p.instrucciones() + "\nSé breve y haz una sola pregunta por mensaje.", cifra, valor, "Más personas avanzan de etapa."));
        }
        cambios.add(new CambioIA("DOCUMENTO_DEL_CEREBRO", null, "Cómo responder la objeción más frecuente", null,
                "Reconoce la duda, cuenta el beneficio principal y propone el siguiente paso.", cifra, valor, "Menos pases a una persona."));
        p.experimentos().stream().filter(e -> "GANADORA_A".equals(e.veredicto()) || "GANADORA_B".equals(e.veredicto())).findFirst()
                .ifPresent(e -> cambios.add(new CambioIA("VARIANTE_GANADORA", e.id().toString(), "Adoptar la redacción ganadora", null, "ganadora", cifra, valor,
                        "Todos reciben la redacción que más gente hace avanzar.")));
        if (cambios.size() < p.maxCambios()) {
            cambios.add(new CambioIA("DOCUMENTO_DEL_CEREBRO", null, "Cómo cerrar una conversación", null,
                    "Resume lo acordado y confirma el siguiente paso con la persona.", cifra, valor, "Conversaciones mejor cerradas."));
        }
        return new Resultado(true, "Informe de prueba (IA apagada) de " + p.marcaNombre() + ".", cambios.subList(0, Math.min(cambios.size(), p.maxCambios())),
                "FALSO", "fake", 0, 0, BigDecimal.ZERO, null);
    }
}
