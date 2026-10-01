package com.renaser.crm.renaser_crm.whatsapp.fake;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

/**
 * Meta de mentira para las plantillas: desarrollo y pruebas, <b>nunca sale a la red</b>.
 *
 * <ul>
 *   <li>Lo que se crea queda {@code PENDING} y pasa a {@code APPROVED} en la primera lectura
 *       ({@code listar}, o sea, la siguiente sincronización) después de {@code espera}.</li>
 *   <li>Un cuerpo que contiene {@code RECHAZAR} sale {@code REJECTED} con motivo
 *       {@code INVALID_FORMAT}: así se prueba el camino del rechazo.</li>
 *   <li>Arranca con las plantillas que ya están aprobadas en la cuenta real
 *       ({@code meta/plantillas/*.json}), para que la consola de desarrollo tenga algo que elegir.</li>
 * </ul>
 */
public class FakePlantillasMeta implements PlantillasMeta {

    private static final Logger log = LoggerFactory.getLogger(FakePlantillasMeta.class);

    private final Duration espera;
    private final Clock reloj;
    private final Map<String, Guardada> plantillas = new ConcurrentHashMap<>();

    private record Guardada(Remota remota, Instant creadaEn) {
    }

    public FakePlantillasMeta(Duration espera, Clock reloj) {
        this.espera = espera;
        this.reloj = reloj;
        sembrar("confirmacion_registro", "Hola {{1}}, registramos tu inscripción a {{2}} del {{3}}.\n"
                + "¿Confirmas tu asistencia?", List.of("Confirmo", "No podré"), null);
        sembrar("confirmacion_inscripcion", "¡Hola {{1}}! Tu inscripción a *{{2}}* quedó registrada.\n\n"
                + "{{3}}\n\nTu entrada te llegará por este chat antes del evento. ¿Nos confirmas que vienes?",
                List.of("Confirmo", "No podré"), null);
        sembrar("recordatorio_evento", "Hola {{1}}, te recordamos que {{2}} comienza en {{3}}.\n"
                + "La cita es en {{4}}. Te esperamos.", List.of(), null);
        sembrar("ubicacion_evento", "Hola {{1}}, te compartimos la ubicación de {{2}}.\n"
                + "Enseguida recibes el punto exacto en el mapa.", List.of(), null);
        sembrar("entrada_evento", "Hola {{1}}, aquí tienes tu entrada para {{2}}.\n"
                + "Muéstrala en la puerta el día del evento.", List.of(), "IMAGE");
        sembrar("encuesta_post_evento", "Hola {{1}}, gracias por acompañarnos en {{2}}.\n"
                + "Cuéntanos qué te pareció: nos toma menos de un minuto.", List.of("Dar mi opinión"), null);
    }

    private void sembrar(String nombre, String cuerpo, List<String> botones, String cabecera) {
        plantillas.put(clave(nombre, "es"), new Guardada(new Remota("fake-" + nombre, nombre, "es", "UTILITY",
                "APPROVED", null, cuerpo, botones, cabecera), Instant.EPOCH));
    }

    @Override
    public Creada crear(Solicitud s) {
        String clave = clave(s.nombre(), s.idioma());
        if (plantillas.containsKey(clave)) {
            throw new PlantillaRechazadaPorMetaException("Ya existe contenido en " + s.idioma()
                    + " para esta plantilla (" + s.nombre() + ")");
        }
        boolean rechazar = s.cuerpo() != null && s.cuerpo().contains("RECHAZAR");
        String id = "fake-" + UUID.randomUUID();
        plantillas.put(clave, new Guardada(new Remota(id, s.nombre(), s.idioma(), s.categoria(),
                rechazar ? "REJECTED" : "PENDING", rechazar ? "INVALID_FORMAT" : null, s.cuerpo(),
                s.botones() == null ? List.of() : List.copyOf(s.botones()), null), reloj.instant()));
        log.info("plantillas.fake.creada nombre={} - no se llamo a Meta", s.nombre());
        return new Creada(id, "PENDING");
    }

    @Override
    public List<Remota> listar() {
        Instant ahora = reloj.instant();
        List<Remota> todas = new ArrayList<>();
        plantillas.replaceAll((clave, g) -> {
            Remota r = g.remota();
            boolean madura = !ahora.isBefore(g.creadaEn().plus(espera));
            if ("PENDING".equals(r.estado()) && madura) {
                r = new Remota(r.metaId(), r.nombre(), r.idioma(), r.categoria(), "APPROVED", null, r.cuerpo(),
                        r.botones(), r.cabecera());
                return new Guardada(r, g.creadaEn());
            }
            return g;
        });
        plantillas.values().forEach(g -> todas.add(g.remota()));
        return todas;
    }

    @Override
    public boolean lecturaLocal() {
        return true;
    }

    private static String clave(String nombre, String idioma) {
        return nombre + "|" + idioma;
    }
}
