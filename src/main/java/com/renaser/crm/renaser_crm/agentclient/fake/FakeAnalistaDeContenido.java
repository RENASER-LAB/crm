package com.renaser.crm.renaser_crm.agentclient.fake;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido;

/**
 * El analista de contenido de {@code dev} y de las pruebas (spec 050): arma un texto corto sin IA y sin red, y <b>sin ningún
 * número</b> para que el Validador no tenga nada que objetar. Dice que es de prueba, apoya cada punto en publicaciones que
 * existen y cuenta como «vistas» solo las imágenes que llegaron.
 */
public class FakeAnalistaDeContenido implements AnalistaDeContenido {

    private static final Logger log = LoggerFactory.getLogger(FakeAnalistaDeContenido.class);

    @Override
    public Resultado analizar(Peticion p) {
        log.info("[FAKE ANALISTA DE CONTENIDO] explicacion={}", p.explicacionId());
        List<String> mejores = p.publicaciones().stream().filter(x -> "MEJOR".equals(x.grupo())).map(PublicacionParaIA::ref).toList();
        List<String> peores = p.publicaciones().stream().filter(x -> "PEOR".equals(x.grupo())).map(PublicacionParaIA::ref).toList();
        int imagenes = (int) p.publicaciones().stream().filter(x -> x.imagen() != null).count();
        return new Resultado(true, null,
                mejores.isEmpty() ? List.of() : List.of(new Punto("Análisis de prueba (IA apagada): las que mejor funcionaron " +
                        "comparten el mismo tema y piden una acción clara.", mejores)),
                peores.isEmpty() ? List.of() : List.of(new Punto("Análisis de prueba (IA apagada): las más flojas no dicen qué hacer.", peores)),
                List.of(new Punto("Repetir el estilo de las mejores y pedir una sola acción.", mejores)),
                List.of("Esto es un texto de prueba: solo la IA real mira el contenido."), imagenes, "FALSO", "fake", null, 0, 0);
    }
}
