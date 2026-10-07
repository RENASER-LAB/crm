package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Los ids como JSON de flyer.dias_anunciados (T008), sin base de datos (specs/003). */
class IdsJsonTest {

    private final IdsJson conversor = new IdsJson();

    @Test
    @DisplayName("ida y vuelta, y null sigue siendo null (todos los días)")
    void idaYVuelta() {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        String json = conversor.convertToDatabaseColumn(ids);
        assertThat(json).startsWith("[\"").endsWith("\"]");
        assertThat(conversor.convertToEntityAttribute(json)).containsExactlyElementsOf(ids);
        assertThat(conversor.convertToDatabaseColumn(null)).isNull();
        assertThat(conversor.convertToEntityAttribute(null)).isNull();
        assertThat(conversor.convertToEntityAttribute("[]")).isEmpty();
    }
}
