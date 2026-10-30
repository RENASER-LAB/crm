package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Spec 025, fase 6 (R12): cada mensaje sale por el número de WhatsApp de la persona. El principal está en {@code NUEVO}
 * con su cuenta en la lista; el número de Kelin no está en la lista y sale como {@code NUEVO} por su cuenta. Nunca se
 * toca Meta: el gateway grabador queda vacío.
 */
@Import(BaseIntegracion.ConfiguracionDePrueba.class)
class EnviosPorNumeroIT extends PruebaDeIntegracion {
    static final String NUMERO_META = "1000000000025";
    static final UUID RENASER = UUID.fromString("0199aabc-0000-7000-8000-000000002501");
    static final UUID KELIN = UUID.fromString("0199aabc-0000-7000-8000-000000002502");
    static final UUID OTRA = UUID.fromString("0199aabc-0000-7000-8000-000000002503");
    static final String TOKEN = "credencial-ficticia-envios-numeros-2026";

    @DynamicPropertySource
    static void envios(DynamicPropertyRegistry r) {
        // Lo que el registro en memoria no conoce se lee del dominio: las personas de esta prueba están en la base.
        r.add("renaser.devsupport.contexto-del-dominio", () -> "true");
        r.add("renaser.meta.phone-number-id", () -> NUMERO_META);
        r.add("renaser.conversacion.envios.habilitado", () -> "true");
        r.add("renaser.conversacion.envios.base-url", ServicioConversacionFalso::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
        r.add("renaser.conversacion.envios.permitir-http-local", () -> "true");
        r.add("renaser.conversacion.envios.numeros", () -> """
                [{"phone_number_id":"%s","account_id":"%s","fase":"NUEVO"}]""".formatted(NUMERO_META, RENASER));
    }

    @Autowired MensajeriaSaliente mensajeria;
    @Autowired WhatsAppGateway gateway;
    @Autowired RutaDeSalida ruta;

    @BeforeEach
    void limpiarEnvios() {
        ServicioConversacionFalso.limpiar();
        ((GatewayGrabador) gateway).limpiar();
    }

    private UUID asistente(String slug, String telefono, UUID cuentaPropia, UUID primerNumeroDelEvento) {
        Evento e = crearEvento(slug, 15, 4);
        crearDiaFuturo(e);
        if (primerNumeroDelEvento != null) {
            jdbc.sql("insert into crm.evento_numero (evento_id, cuenta_id, numero_visible, nombre, orden) values (?, ?, '51969485100', 'Kelin Merma', 0)")
                    .params(e.getId(), primerNumeroDelEvento).update();
        }
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en, cuenta_whatsapp_id)"
                        + " values (?, ?, 'Persona', ?, 'REGISTRADO', ?, ?, ?)")
                .params(id, e.getId(), telefono, ahora, ahora, cuentaPropia).update();
        jdbc.sql("insert into crm.consentimiento (id, asistente_id, aceptado, texto_version, texto_aceptado, canal_origen, otorgado_en)"
                        + " values (?, ?, true, 'v1', 'Acepto', 'WHATSAPP', ?)")
                .params(UUID.randomUUID(), id, ahora).update();
        return id;
    }

    /** Un recordatorio de la agenda: plantilla, que es lo que sale con la ventana de 24 h cerrada. */
    private static PeticionEnvio recordatorio(UUID asistente, String telefono) {
        return PeticionEnvio.plantilla(asistente, telefono, "recordatorio_evento", List.of("Persona", "Evento"), OrigenEnvio.AGENDA);
    }

    private String cuentaDelUltimoEnvio() {
        var recibida = ServicioConversacionFalso.RECIBIDAS.getLast();
        return recibida.cuerpo().replaceAll(".*\"account_id\":\"([0-9a-f-]+)\".*", "$1");
    }

    @Test
    @DisplayName("la fase se elige por la cuenta: el principal con la suya, uno desconocido como NUEVO y sin cuenta el principal")
    void faseDeLaCuenta() {
        assertThat(ruta.fase()).isEqualTo(RutaDeSalida.Fase.NUEVO);
        assertThat(ruta.fase(null)).isEqualTo(RutaDeSalida.Fase.NUEVO);
        assertThat(ruta.fase(RENASER)).isEqualTo(RutaDeSalida.Fase.NUEVO);
        assertThat(ruta.fase(KELIN)).isEqualTo(RutaDeSalida.Fase.NUEVO);
    }

    @Test
    @DisplayName("lo de quien se inscribió por el número de Kelin sale por su cuenta; lo del principal, por la principal")
    void cadaPersonaPorSuNumero() {
        UUID deKelin = asistente("evento-kelin", "+51999925001", KELIN, null);
        UUID deRenaser = asistente("evento-renaser", "+51999925002", RENASER, null);

        ResultadoEnvio a = mensajeria.enviar(recordatorio(deKelin, "+51999925001")
                .conClave("agenda:kelin:1", Instant.parse("2026-10-05T14:00:00Z")));
        assertThat(a.estado()).as(a.motivo()).isEqualTo(ResultadoEnvio.Estado.ENVIADO);
        assertThat(cuentaDelUltimoEnvio()).isEqualTo(KELIN.toString());

        ResultadoEnvio b = mensajeria.enviar(recordatorio(deRenaser, "+51999925002")
                .conClave("agenda:renaser:1", Instant.parse("2026-10-05T14:00:00Z")));
        assertThat(b.estado()).as(b.motivo()).isEqualTo(ResultadoEnvio.Estado.ENVIADO);
        assertThat(cuentaDelUltimoEnvio()).isEqualTo(RENASER.toString());
        assertThat(((GatewayGrabador) gateway).envios()).isEmpty();
    }

    @Test
    @DisplayName("quien se inscribió por la landing sale por el primer número de su evento; sin números, por el principal")
    void sinCuentaPropiaSaleElPrimerNumeroDelEvento() {
        UUID porLanding = asistente("evento-landing", "+51999925003", null, KELIN);
        UUID delPrincipal = asistente("evento-del-principal", "+51999925004", null, null);

        mensajeria.enviar(recordatorio(porLanding, "+51999925003")
                .conClave("agenda:landing:1", Instant.parse("2026-10-05T14:00:00Z")));
        assertThat(cuentaDelUltimoEnvio()).isEqualTo(KELIN.toString());

        mensajeria.enviar(recordatorio(delPrincipal, "+51999925004")
                .conClave("agenda:principal:1", Instant.parse("2026-10-05T14:00:00Z")));
        assertThat(cuentaDelUltimoEnvio()).isEqualTo(RENASER.toString());
    }

    @Test
    @DisplayName("una petición que ya trae su cuenta la respeta, aunque el contexto diga otra")
    void laCuentaDeLaPeticionManda() {
        UUID id = asistente("evento-explicita", "+51999925005", KELIN, null);
        mensajeria.enviar(recordatorio(id, "+51999925005").conCuenta(OTRA)
                .conClave("agenda:explicita:1", Instant.parse("2026-10-05T14:00:00Z")));
        assertThat(cuentaDelUltimoEnvio()).isEqualTo(OTRA.toString());
    }
}
