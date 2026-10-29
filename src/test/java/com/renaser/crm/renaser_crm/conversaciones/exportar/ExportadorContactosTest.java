package com.renaser.crm.renaser_crm.conversaciones.exportar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** T015: cruce con el evento, prioridad de nombre, páginas, dedupe y auditoría sin datos personales. */
class ExportadorContactosTest {
    final ObjectMapper json = new ObjectMapper();
    final BandejaConversacion bot = mock(BandejaConversacion.class);
    final ContactosDelEvento relacion = mock(ContactosDelEvento.class);
    final AuditoriaService auditoria = mock(AuditoriaService.class);
    final ExportadorContactos exportador = new ExportadorContactos(bot, relacion, auditoria);
    final UUID evento = UUID.randomUUID();

    Respuesta pagina(String cursorSiguiente, String... items) throws Exception {
        return new Respuesta(200, json.readTree("{\"items\":[" + String.join(",", items) + "],\"next_cursor\":"
                + (cursorSiguiente == null ? "null" : "\"" + cursorSiguiente + "\"") + "}"));
    }

    static String c(String tel, String chat, String perfil) {
        return "{\"telefono\":\"%s\",\"nombre_chat\":%s,\"nombre_perfil\":%s,\"ultima_vez\":\"2026-10-29T10:00:00Z\"}"
                .formatted(tel, chat == null ? "null" : "\"" + chat + "\"", perfil == null ? "null" : "\"" + perfil + "\"");
    }

    @Test
    void prioridadDeNombre() {
        assertThat(ExportadorContactos.elegirNombre("Inscrita", "Chat", "Perfil")).isEqualTo("Inscrita");
        assertThat(ExportadorContactos.elegirNombre(null, "Chat", "Perfil")).isEqualTo("Chat");
        assertThat(ExportadorContactos.elegirNombre(" ", null, " Perfil ")).isEqualTo("Perfil");
        assertThat(ExportadorContactos.elegirNombre(null, null, null)).isEmpty();
    }

    @Test
    void globalRecorreTodasLasPaginasConservaElOrdenYDeduplica() throws Exception {
        when(relacion.nombresRecientes()).thenReturn(Map.of("+51911111111", "Inscrito Reciente"));
        when(bot.contactos(isNull())).thenReturn(pagina("p2", c("+51911111111", "Chat", "Perfil"), c("+51922222222", null, "Solo Perfil")));
        when(bot.contactos("p2")).thenReturn(pagina(null, c("+51922222222", "Repetido", null), c("+51933333333", null, null)));
        var filas = exportador.filas(null);
        assertThat(filas).containsExactly(new ExcelContactos.Fila("+51911111111", "Inscrito Reciente"),
                new ExcelContactos.Fila("+51922222222", "Solo Perfil"), new ExcelContactos.Fila("+51933333333", ""));
    }

    @Test
    void porEventoSoloQuedanLosRelacionadosYElNombreEsDeEseEvento() throws Exception {
        when(relacion.deEvento(evento)).thenReturn(new ContactosDelEvento.Relacion(
                Set.of("+51911111111", "+51944444444"), Map.of("+51911111111", "Del Evento")));
        when(bot.contactos(isNull())).thenReturn(pagina(null, c("+51911111111", "Chat", null), c("+51922222222", "Ajeno", null),
                c("+51944444444", "Dio en chat", "Perfil")));
        var filas = exportador.filas(evento);
        assertThat(filas).containsExactly(new ExcelContactos.Fila("+51911111111", "Del Evento"),
                new ExcelContactos.Fila("+51944444444", "Dio en chat"));
    }

    @Test
    void botQueNoContestaBienEsNoDisponible() {
        when(bot.contactos(any())).thenReturn(new Respuesta(422, json.createObjectNode().put("code", "cursor_invalido")));
        assertThatThrownBy(() -> exportador.filas(null)).isInstanceOf(NoDisponible.class);
    }

    @Test
    void auditaAlcanceYFilasSinDatosPersonales() {
        exportador.auditar(null, 7);
        verify(auditoria).registrarSiempre(eq("CONSOLA"), eq("EXPORTAR_CONTACTOS_BOT"), isNull(), isNull(), isNull(),
                eq("{\"alcance\":\"todos\",\"filas\":7}"));
        exportador.auditar(evento, 2);
        verify(auditoria).registrarSiempre(eq("CONSOLA"), eq("EXPORTAR_CONTACTOS_BOT"), eq("evento"), eq(evento), isNull(),
                eq("{\"alcance\":\"evento\",\"filas\":2}"));
    }
}
