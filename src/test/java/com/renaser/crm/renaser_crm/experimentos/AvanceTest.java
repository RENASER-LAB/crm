package com.renaser.crm.renaser_crm.experimentos;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.api.EtapaOportunidad;
import com.renaser.crm.renaser_crm.experimentos.dominio.Avance;
import com.renaser.crm.renaser_crm.shared.ports.EtapaDeLaPersona;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Spec 043, C-01 (FR-13): «avanzó de etapa» es estar en una etapa posterior a las 48 horas; «Perdido» nunca es avanzar. */
class AvanceTest {

    @ParameterizedTest(name = "{0} → {1} = {2}")
    @CsvSource({"NUEVO,INTERESADO,true", "INTERESADO,INSCRITO,true", "INSCRITO,CONFIRMADO,true", "CONFIRMADO,ASISTIO,true",
            "ASISTIO,CITA,true", "CITA,CLIENTE,true", "NUEVO,CLIENTE,true", "INSCRITO,INSCRITO,false", "CONFIRMADO,INSCRITO,false",
            "CLIENTE,CLIENTE,false", "INSCRITO,PERDIDO,false", "NUEVO,PERDIDO,false", "PERDIDO,INSCRITO,false", "PERDIDO,PERDIDO,false"})
    @DisplayName("avanza solo si la etapa de 48 h es posterior en el orden; Perdido nunca avanza ni sirve de punto de partida")
    void avanza(String alEnviar, String a48h, boolean esperado) {
        assertThat(Avance.avanzo(alEnviar, a48h)).isEqualTo(esperado);
    }

    @Test
    @DisplayName("una etapa desconocida no cuenta como avance (no se inventa)")
    void desconocida() {
        assertThat(Avance.avanzo("NUEVO", "RARA")).isFalse();
        assertThat(Avance.avanzo(null, "INSCRITO")).isFalse();
    }

    @Test
    @DisplayName("el orden es el del enum de etapas de la 037, sin Perdido (si alguien lo reordena, esta prueba cae)")
    void ordenIgualAlEnum() {
        List<String> delEnum = Arrays.stream(EtapaOportunidad.values()).map(Enum::name).filter(n -> !n.equals("PERDIDO")).toList();
        assertThat(EtapaDeLaPersona.ORDEN).containsExactlyElementsOf(delEnum);
    }
}
