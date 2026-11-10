package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;

/** Qué cuenta de WhatsApp usa una plantilla según el número pedido (spec 032, FR-013). Sin Spring ni base. */
class CuentaDePlantillaTest {

    private static final UUID RENASER = UUID.fromString("0199aabc-0000-7000-8000-0000000032b1");
    private static final UUID KELIN = UUID.fromString("0199aabc-0000-7000-8000-0000000032b2");

    private static NumerosWhatsApp bot() {
        return new NumerosWhatsApp() {
            @Override
            public List<Numero> disponibles() {
                return List.of(new Numero(RENASER, "Renaser", "51928439930"), new Numero(KELIN, "Kelin Merma", "51969485100"));
            }

            @Override
            public boolean esPrincipal(UUID cuentaId) {
                return RENASER.equals(cuentaId);
            }
        };
    }

    @Test
    @DisplayName("sin cuentaId es la cuenta por defecto y ni siquiera se le pregunta al bot")
    void sinCuentaId() {
        NumerosWhatsApp muerto = () -> {
            throw new NumerosWhatsApp.NoDisponible("no debía llamarse");
        };
        assertThat(new CuentaDePlantilla(muerto).resolver(null)).isNull();
    }

    @Test
    @DisplayName("el principal es la cuenta por defecto; otro número es su propia cuenta")
    void principalYOtroNumero() {
        CuentaDePlantilla cuentas = new CuentaDePlantilla(bot());
        assertThat(cuentas.resolver(RENASER)).isNull();
        assertThat(cuentas.resolver(KELIN)).isEqualTo(KELIN);
    }

    @Test
    @DisplayName("un número que el bot no conoce es 422 numero_desconocido; el bot caído, 503 bot_no_disponible")
    void rechazos() {
        assertThatThrownBy(() -> new CuentaDePlantilla(bot()).resolver(UUID.randomUUID()))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(422);
                    assertThat(e.getCodigo()).isEqualTo("numero_desconocido");
                });
        NumerosWhatsApp caido = () -> {
            throw new NumerosWhatsApp.NoDisponible("sin respuesta");
        };
        assertThatThrownBy(() -> new CuentaDePlantilla(caido).resolver(KELIN))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> {
                    assertThat(e.getEstado()).isEqualTo(503);
                    assertThat(e.getCodigo()).isEqualTo("bot_no_disponible");
                });
    }
}
