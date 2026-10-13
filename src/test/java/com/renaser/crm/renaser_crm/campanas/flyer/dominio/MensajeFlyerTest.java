package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Los mensajes del chat del flyer (T055), sin base de datos (specs/003, ampliación del 07/10). */
class MensajeFlyerTest {

    private static final Instant AHORA = Instant.parse("2026-10-07T15:00:00Z");
    private final UUID campana = UUID.randomUUID();
    private final UUID base = UUID.randomUUID();

    private MensajeFlyer pregunta(String texto) {
        return MensajeFlyer.dePersona(UUID.randomUUID(), campana, texto, base, UUID.randomUUID(), "Ana Torres", AHORA);
    }

    @Test
    @DisplayName("la persona: de 1 a 500 caracteres, limpio, con su petición y su firma")
    void dePersona() {
        MensajeFlyer m = pregunta("  Haz el titular más corto  ");
        assertThat(m.getAutor()).isEqualTo(MensajeFlyer.Autor.PERSONA);
        assertThat(m.getTexto()).isEqualTo("Haz el titular más corto");
        assertThat(m.getTipo()).isNull();
        assertThat(m.getVersionBaseId()).isEqualTo(base);
        assertThat(m.getActor()).isEqualTo("Ana Torres");
        assertThat(m.getEnRespuestaA()).isNull();

        // 500 emojis son 500 caracteres, como los cuenta la base, aunque en Java ocupen 1000 unidades.
        assertThat(pregunta("🙂".repeat(500)).getTexto()).hasSize(1000);
        assertThatThrownBy(() -> pregunta("x".repeat(501))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> pregunta("   ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MensajeFlyer.dePersona(UUID.randomUUID(), campana, "Hola", base, UUID.randomUUID(),
                " ", AHORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MensajeFlyer.dePersona(UUID.randomUUID(), campana, "Hola", base, null,
                "consola", AHORA)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("el agente responde a un mensaje de la persona, con su tipo; solo un cambio lleva versión")
    void delAgente() {
        MensajeFlyer p = pregunta("Haz el titular más corto");
        UUID nueva = UUID.randomUUID();
        MensajeFlyer r = MensajeFlyer.delAgente(UUID.randomUUID(), p, MensajeFlyer.Tipo.CAMBIO,
                "Listo: el titular ahora tiene cinco palabras.", nueva, AHORA);
        assertThat(r.getAutor()).isEqualTo(MensajeFlyer.Autor.AGENTE);
        assertThat(r.getCampanaId()).isEqualTo(campana);
        assertThat(r.getVersionBaseId()).isEqualTo(base);
        assertThat(r.getVersionCreadaId()).isEqualTo(nueva);
        assertThat(r.getEnRespuestaA()).isEqualTo(p.getId());
        assertThat(r.getIdPeticion()).isNull();
        assertThat(r.getActor()).isNull();

        assertThat(MensajeFlyer.delAgente(UUID.randomUUID(), p, MensajeFlyer.Tipo.NO_PERMITIDO,
                "Las fechas las pone la campaña.", null, AHORA).getVersionCreadaId()).isNull();
        assertThatThrownBy(() -> MensajeFlyer.delAgente(UUID.randomUUID(), p, MensajeFlyer.Tipo.RESPUESTA,
                "Me parece bien.", nueva, AHORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MensajeFlyer.delAgente(UUID.randomUUID(), r, MensajeFlyer.Tipo.RESPUESTA,
                "Hola", null, AHORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MensajeFlyer.delAgente(UUID.randomUUID(), p, MensajeFlyer.Tipo.RESPUESTA,
                "x".repeat(1001), null, AHORA)).isInstanceOf(IllegalArgumentException.class);
    }
}
