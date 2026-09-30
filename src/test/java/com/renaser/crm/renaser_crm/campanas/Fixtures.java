package com.renaser.crm.renaser_crm.campanas;

import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Datos compartidos por los tests del módulo: RENASER WEEK, 16–19/09/2026 (mié–sáb). */
public final class Fixtures {

    private Fixtures() {
    }

    public static DatosEvento semana(String... fechas) {
        List<DatosEvento.Dia> dias = Arrays.stream(fechas)
                .map(f -> new DatosEvento.Dia(UUID.nameUUIDFromBytes(f.getBytes()), LocalDate.parse(f),
                        LocalTime.of(19, 0), LocalTime.of(21, 0)))
                .toList();
        return new DatosEvento(UUID.randomUUID(), "renaser-week", "RENASER WEEK", "Arequipa", null,
                ZoneId.of("America/Lima"), dias);
    }

    public static DatosEvento renaserWeek() {
        return semana("2026-09-16", "2026-09-17", "2026-09-18", "2026-09-19");
    }

    public static String landing(String nombre) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/landings/" + nombre)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
