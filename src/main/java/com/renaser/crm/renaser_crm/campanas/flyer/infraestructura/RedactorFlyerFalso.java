package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sin agente ({@code renaser.agente.modo=fake}, lo de siempre en local): un texto fijo y válido por
 * ángulo, y el uso en {@code null}, así que el costo sale «desconocido» (entrevista de T024). Sirve
 * para recorrer todo el camino de generar sin gastar. Para probar «la IA no responde» se usa el
 * cliente real con el agente apagado ({@code RENASER_AGENTE_MODO=http}), que falla igual que en
 * producción.
 *
 * <p>Los textos siguen la voz de FR-036: sin exclamaciones, sin mencionar la IA, sin fechas, horas,
 * sedes ni contactos, y sin testimonios. Por eso «El caso» sale siempre con {@code sinCaso}: el
 * falso no lee la información del evento y no puede afirmar ningún caso.
 *
 * <p>«El espejo» se pide dos veces en cada generación, para el editorial y para el retrato (R20): el
 * falso alterna dos textos, para que no salgan con el mismo titular y el aviso de FR-009 no salte en
 * cada prueba.
 */
public class RedactorFlyerFalso implements RedactorFlyer {

    private static final String FOTO = "Retrato de medio cuerpo de quien da la sesión, mirando a cámara, "
            + "en un espacio con luz natural; expresión serena y cercana.";

    static final Map<VersionFlyer.Angulo, Borrador> TEXTOS = Map.of(
            VersionFlyer.Angulo.ESPEJO, new Borrador(
                    "SESIÓN PRIVADA",
                    "Resuelves lo de todos",
                    "y lo tuyo sigue esperando",
                    "Una tarde para mirar tus prioridades con calma, pensada para quien siempre va primero.",
                    "¿Cuándo fue la última vez que pensaste en ti?",
                    List.of("MENTE", "EMOCIÓN", "RUMBO"),
                    List.of("Tus tres prioridades, claras y por escrito", "Un primer paso que puedes dar mañana"),
                    "RESERVA TU LUGAR",
                    "Cupos limitados",
                    "Lo que nadie te pregunta"),
            VersionFlyer.Angulo.RECUPERA, new Borrador(
                    "TALLER PRESENCIAL",
                    "Vuelve a decidir",
                    "con la cabeza tranquila",
                    "Herramientas simples para recuperar el control de tu tiempo y de tus decisiones.",
                    null,
                    List.of("CALMA", "FOCO"),
                    List.of("Un método para decidir sin culpa"),
                    "QUIERO IR",
                    null,
                    null),
            VersionFlyer.Angulo.CASO, new Borrador(
                    "SESIÓN ABIERTA",
                    "Cambiar sí es posible",
                    "y empieza por una decisión",
                    "Una sesión para conocer el método paso a paso y resolver tus dudas en persona.",
                    null,
                    null,
                    List.of("El método completo, explicado paso a paso"),
                    "RESERVA TU LUGAR",
                    null,
                    null));

    /** El otro texto de «El espejo», para la segunda llamada de cada generación. */
    static final Borrador OTRO_ESPEJO = new Borrador(
            "SESIÓN PRIVADA",
            "Cuidas de todos",
            "y nadie cuida de ti",
            "Una tarde para soltar lo que cargas y elegir con calma qué sigue para ti.",
            "¿Quién te pregunta a ti cómo estás?",
            List.of("PAUSA", "CLARIDAD", "RUMBO"),
            List.of("Lo que cargas, ordenado y por escrito", "Una decisión pendiente, por fin tomada"),
            "RESERVA TU LUGAR",
            "Cupos limitados",
            "Lo que callas");

    private final AtomicInteger espejos = new AtomicInteger();

    @Override
    public Resultado redactar(Peticion peticion) {
        Borrador texto = peticion.angulo() == VersionFlyer.Angulo.ESPEJO && espejos.getAndIncrement() % 2 == 1
                ? OTRO_ESPEJO
                : TEXTOS.get(peticion.angulo());
        return new Resultado(true, null, texto, FOTO, peticion.angulo() == VersionFlyer.Angulo.CASO, null, null,
                true);
    }
}
