package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** El reintento por revisión vieja de los archivos del asistente (spec 038, C3). */
class ArchivosDelAsistenteTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private final UUID cuenta = UUID.randomUUID();
    private final Map<String, byte[]> guardado = new HashMap<>();
    private final AlmacenDeArchivos almacen = new AlmacenDeArchivos() {
        @Override
        public void guardar(String clave, byte[] contenido, String tipo) {
            guardado.put(clave, contenido);
        }

        @Override
        public byte[] leer(String clave) {
            return guardado.get(clave);
        }

        @Override
        public void borrar(String clave) {
            guardado.remove(clave);
        }
    };

    private JsonNode lista(long revision) {
        return JSON.readTree("{\"items\":[{\"id\":\"" + cuenta + "\",\"revision\":" + revision + ",\"asistente_notas_voz\":[]}]}");
    }

    @Test
    @DisplayName("un 409 de revisión del bot se reintenta una vez con la revisión nueva")
    void reintentaUnaVez() {
        var numeros = mock(NumerosConversacion.class);
        when(numeros.listar()).thenReturn(new Respuesta(200, lista(3)), new Respuesta(200, lista(3)), new Respuesta(200, lista(4)));
        when(numeros.cambiar(eq(cuenta), eq(3L), any())).thenReturn(new Respuesta(409,
                JSON.readTree("{\"code\":\"revision_desactualizada\"}")));
        when(numeros.cambiar(eq(cuenta), eq(4L), any())).thenReturn(new Respuesta(200, lista(5).path("items").get(0)));

        var r = new ArchivosDelAsistente(numeros, almacen, JSON).subirFoto(cuenta, "f.png", "image/png", PNG);

        assertThat(r.ok()).isTrue();
        verify(numeros, times(1)).cambiar(eq(cuenta), eq(3L), any());
        verify(numeros, times(1)).cambiar(eq(cuenta), eq(4L), any());
    }

    @Test
    @DisplayName("si el segundo intento también choca, se devuelve el 409 sin insistir más")
    void noInsisteMasDeUnaVez() {
        var numeros = mock(NumerosConversacion.class);
        when(numeros.listar()).thenReturn(new Respuesta(200, lista(3)));
        when(numeros.cambiar(eq(cuenta), anyLong(), any())).thenReturn(new Respuesta(409,
                JSON.readTree("{\"code\":\"revision_desactualizada\"}")));

        var r = new ArchivosDelAsistente(numeros, almacen, JSON).subirFoto(cuenta, "f.png", "image/png", PNG);

        assertThat(r.status()).isEqualTo(409);
        verify(numeros, times(2)).cambiar(eq(cuenta), anyLong(), any());
    }
}
