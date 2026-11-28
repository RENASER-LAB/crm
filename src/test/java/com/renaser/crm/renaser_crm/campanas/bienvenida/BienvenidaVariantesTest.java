package com.renaser.crm.renaser_crm.campanas.bienvenida;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, G9, FR-37, C-14: un paso con 3 redacciones envía una por persona, estable y repartida; con una sola, igual que hoy. */
class BienvenidaVariantesTest {

    private static Bienvenida con(PasoBienvenida paso) {
        return new Bienvenida(UUID.randomUUID(), Bienvenida.Dueno.CAMPANA, UUID.randomUUID(), Bienvenida.Orden.ANTES_DE_LA_ENTRADA, List.of(paso));
    }

    private static String texto(Bienvenida b, UUID persona) {
        return BienvenidaDeCampanas.paraEnviar(b, persona).pasos().get(0).texto();
    }

    @Test
    @DisplayName("con una sola redacción sale el texto de siempre, sin tocar nada")
    void unaSolaRedaccion() {
        Bienvenida b = con(new PasoBienvenida(1, PasoBienvenida.Tipo.TEXTO, "Hola, bienvenida", null, null));
        for (int i = 0; i < 20; i++) {
            assertThat(texto(b, UUID.randomUUID())).isEqualTo("Hola, bienvenida");
        }
    }

    @Test
    @DisplayName("con 3 redacciones cada persona recibe siempre la misma y se reparten parejo")
    void tresRedacciones() {
        Bienvenida b = con(new PasoBienvenida(1, PasoBienvenida.Tipo.TEXTO, "Uno", null, null, List.of("Dos", "Tres")));
        UUID ana = UUID.randomUUID();
        assertThat(texto(b, ana)).isEqualTo(texto(b, ana));
        Map<String, Integer> cuenta = new HashMap<>();
        for (int i = 0; i < 3000; i++) {
            cuenta.merge(texto(b, UUID.randomUUID()), 1, Integer::sum);
        }
        assertThat(cuenta).containsOnlyKeys("Uno", "Dos", "Tres");
        assertThat(cuenta.values()).allSatisfy(c -> assertThat(c).isBetween(900, 1110));
    }

    @Test
    @DisplayName("el archivo y la plantilla de respaldo del paso no cambian con las redacciones")
    void loDemasIgual() {
        var archivo = new PasoBienvenida.Archivo("k", "a.png", "image/png", 10);
        Bienvenida b = con(new PasoBienvenida(1, PasoBienvenida.Tipo.IMAGEN, "Pie", archivo, "respaldo", List.of("Pie 2")));
        BienvenidaDe.Paso paso = BienvenidaDeCampanas.paraEnviar(b, UUID.randomUUID()).pasos().get(0);
        assertThat(paso.archivoClave()).isEqualTo("k");
        assertThat(paso.plantillaRespaldo()).isEqualTo("respaldo");
        assertThat(paso.texto()).isIn("Pie", "Pie 2");
    }

    @Test
    @DisplayName("hasta 3 redacciones, ninguna en blanco, y las extra necesitan la primera")
    void validacion() {
        assertThatThrownBy(() -> new PasoBienvenida(1, PasoBienvenida.Tipo.TEXTO, "a", null, null, List.of("b", "c", "d"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PasoBienvenida(1, PasoBienvenida.Tipo.TEXTO, "a", null, null, List.of(" "))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PasoBienvenida(1, PasoBienvenida.Tipo.IMAGEN, null, new PasoBienvenida.Archivo("k", "a", "image/png", 1), null, List.of("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new PasoBienvenida(1, PasoBienvenida.Tipo.TEXTO, "a", null, null, List.of("b", "c")).redacciones()).containsExactly("a", "b", "c");
    }
}
