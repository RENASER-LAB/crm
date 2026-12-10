package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.GestionPlantillas.Vista;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-07 (spec 046): solo las APROBADAS se pueden elegir; en revisión, rechazadas, pausadas o desactivadas, no. */
class PlantillasAprobadasDeGestionTest {

    static Vista vista(String nombre, String estado) {
        return new Vista(nombre, "es", "MARKETING", estado, null, "Hola {{1}}", 1, List.of("Quiero info"), Instant.EPOCH, "META", null);
    }

    @Test
    void soloDejaLasAprobadas() {
        var gestion = mock(GestionPlantillas.class);
        UUID cuenta = UUID.randomUUID();
        when(gestion.listar(cuenta)).thenReturn(List.of(vista("a", "APROBADA"), vista("b", "EN_REVISION"), vista("c", "RECHAZADA"),
                vista("d", "PAUSADA"), vista("e", "DESACTIVADA"), vista("f", "APROBADA")));

        var aprobadas = new PlantillasAprobadasDeGestion(gestion).de(cuenta);

        assertThat(aprobadas).extracting(a -> a.nombre()).containsExactly("a", "f");
        assertThat(aprobadas.getFirst().variables()).isEqualTo(1);
        assertThat(aprobadas.getFirst().botones()).containsExactly("Quiero info");
        assertThat(aprobadas.getFirst().cuerpo()).isEqualTo("Hola {{1}}");
    }
}
