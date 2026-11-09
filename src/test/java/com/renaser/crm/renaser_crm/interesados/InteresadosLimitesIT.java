package com.renaser.crm.renaser_crm.interesados;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.ConsentimientoLanding;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

/**
 * AC-15: muchas peticiones desde una IP, o para un mismo celular, en poco tiempo devuelven 429. Usa los límites por
 * defecto y el contexto común: un contexto propio (otra configuración) compartía la base H2 en memoria con uno ya
 * cerrado en la suite completa y fallaba al validar las restricciones.
 */
class InteresadosLimitesIT extends PruebaDeIntegracion {

    @Autowired ObjectMapper json;
    @Autowired com.renaser.crm.renaser_crm.interesados.aplicacion.InteresadosProperties propiedades;

    private org.springframework.test.web.servlet.ResultActions pedir(String ip, String telefono) throws Exception {
        Map<String, Object> cuerpo = Map.of("eventoSlug", "taller-l", "nombre", "Ana Pérez", "telefono", telefono,
                "etapa", "DATOS", "consentimiento", Map.of("aceptado", true, "textoVersion", ConsentimientoLanding.VERSION,
                        "textoAceptado", ConsentimientoLanding.TEXTO));
        return mvc.perform(put("/api/interesados").contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", ip).content(json.writeValueAsString(cuerpo)));
    }

    @Test
    void elMismoCelularSePasaDelLimiteYOtroCelularDeLaMismaIpSigueEntrando() throws Exception {
        var e = crearEvento("taller-l", 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        for (int i = 0; i < propiedades.limiteCelular(); i++) pedir("198.51.100.1", "+51999000444").andExpect(status().isAccepted());
        pedir("198.51.100.1", "+51999000444").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("demasiadas_peticiones"));
        pedir("198.51.100.1", "+51999000555").andExpect(status().isAccepted());
    }

    @Test
    void laMismaIpSePasaDelLimiteAunqueCambieDeCelular() throws Exception {
        var e = crearEvento("taller-l", 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        for (int i = 0; i < propiedades.limiteIp(); i++) pedir("198.51.100.2", String.format("+519990%05d", i)).andExpect(status().isAccepted());
        pedir("198.51.100.2", "+51999099999").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("demasiadas_peticiones"));
        pedir("198.51.100.3", "+51999099999").andExpect(status().isAccepted());
    }
}
