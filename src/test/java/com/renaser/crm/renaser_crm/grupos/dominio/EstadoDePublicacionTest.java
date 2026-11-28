package com.renaser.crm.renaser_crm.grupos.dominio;

import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.CANCELADA;
import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.ENTREGADA;
import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.FALLIDA;
import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.PROGRAMADA;
import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.PUBLICADA;
import static com.renaser.crm.renaser_crm.grupos.dominio.EstadoDePublicacion.SIN_ADMIN;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, G1, C-02: la máquina de estados de una publicación, probada por tabla. */
class EstadoDePublicacionTest {

    private static final Map<EstadoDePublicacion, Set<EstadoDePublicacion>> VALIDAS = Map.of(
            PROGRAMADA, EnumSet.of(ENTREGADA, CANCELADA, SIN_ADMIN, FALLIDA),
            SIN_ADMIN, EnumSet.of(PROGRAMADA, CANCELADA),
            ENTREGADA, EnumSet.of(PUBLICADA, FALLIDA),
            PUBLICADA, EnumSet.noneOf(EstadoDePublicacion.class),
            CANCELADA, EnumSet.noneOf(EstadoDePublicacion.class),
            FALLIDA, EnumSet.noneOf(EstadoDePublicacion.class));

    @Test
    @DisplayName("solo pasan las transiciones de la tabla: todas las demás se rechazan")
    void tablaDeTransiciones() {
        for (EstadoDePublicacion desde : EstadoDePublicacion.values()) {
            for (EstadoDePublicacion hacia : EstadoDePublicacion.values()) {
                assertThat(desde.puedePasarA(hacia)).as("%s -> %s", desde, hacia).isEqualTo(VALIDAS.get(desde).contains(hacia));
            }
        }
    }

    @Test
    @DisplayName("solo se edita o se cancela lo que todavía no salió")
    void editables() {
        assertThat(EnumSet.allOf(EstadoDePublicacion.class).stream().filter(EstadoDePublicacion::editable))
                .containsExactlyInAnyOrder(PROGRAMADA, SIN_ADMIN);
    }

    @Test
    @DisplayName("el publicador solo entrega lo programado y lo ya entregado (para recordar y avisar)")
    void pendientesDelPublicador() {
        assertThat(EnumSet.allOf(EstadoDePublicacion.class).stream().filter(EstadoDePublicacion::loAtiendeElPublicador))
                .containsExactlyInAnyOrder(PROGRAMADA, ENTREGADA);
    }
}
