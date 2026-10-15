package com.renaser.crm.renaser_crm.grupos;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sembrado del perfil {@code dev} (como {@code SembradorDev}): los tres grupos reales del dueño, para probar la
 * elección del bot sin teclear enlaces. <b>No va en ninguna migración</b>: en producción se crean desde Ajustes
 * (specs/013, quickstart). Idempotente: se busca por enlace.
 */
@Component
@ConditionalOnProperty(prefix = "renaser.seed", name = "enabled", havingValue = "true")
public class SembradorGruposDev implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SembradorGruposDev.class);

    private record Ejemplo(String nombre, String enlace, List<String> ciudades, boolean fuera) {
    }

    private static final List<Ejemplo> GRUPOS = List.of(
            new Ejemplo("Arequipa", "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX", List.of("Arequipa"), false),
            new Ejemplo("Cusco", "https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7", List.of("Cusco", "Cuzco"), false),
            new Ejemplo("Fuera del Perú", "https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj", List.of(), true));

    private final GruposRepository repositorio;
    private final Clock reloj;

    public SembradorGruposDev(GruposRepository repositorio, Clock reloj) {
        this.repositorio = repositorio;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<String> existentes = repositorio.todos().stream().map(GrupoWhatsapp::enlace).toList();
        var ahora = reloj.instant().truncatedTo(ChronoUnit.MICROS);
        for (Ejemplo e : GRUPOS) {
            if (existentes.contains(e.enlace())) continue;
            var ciudades = Ciudades.unicas(e.ciudades());
            repositorio.insertar(new GrupoWhatsapp(Uuid7.nuevo(reloj), e.nombre(), e.enlace(),
                    List.copyOf(ciudades.keySet()), List.copyOf(ciudades.values()), e.fuera(), true, 1, "sembrado-dev",
                    ahora, ahora));
            log.info("Grupo de WhatsApp de ejemplo sembrado: {}", e.nombre());
        }
    }
}
