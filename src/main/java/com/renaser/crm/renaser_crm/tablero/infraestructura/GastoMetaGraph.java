package com.renaser.crm.renaser_crm.tablero.infraestructura;

import com.renaser.crm.renaser_crm.tablero.aplicacion.LecturaDeGastoMeta;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * La Marketing API de Meta, <b>solo con GET</b> y con el token en la cabecera {@code Authorization} (nunca en la URL): {@code /{act_id}/insights} por
 * anuncio y por día. Usa el permiso {@code ads_read} que la 029 ya pide y está <b>apagada</b> hasta que Ricardo la encienda. Nunca lanza; los errores
 * salen sin el token y con un motivo cerrado. Referencia: https://developers.facebook.com/docs/marketing-api/insights . Lee hasta 500 filas por cuenta.
 */
public class GastoMetaGraph implements LecturaDeGastoMeta {

    private static final Logger log = LoggerFactory.getLogger(GastoMetaGraph.class);
    private static final Set<Integer> LIMITE_DE_USO = Set.of(4, 17, 32, 613, 80000, 80001, 80002, 80003, 80004, 80005, 80006, 80008, 80009, 80014);
    private static final Set<Integer> PERMISO = Set.of(3, 10, 200, 299);

    private final RestClient cliente;
    private final String base;
    private final String token;
    private final ObjectMapper json;

    public GastoMetaGraph(RestClient cliente, String base, String token, ObjectMapper json) {
        this.cliente = cliente;
        this.base = base.replaceAll("/+$", "");
        this.token = token == null ? "" : token;
        this.json = json;
    }

    @Override
    public Resultado leer(String idExternoCuenta, LocalDate desde, LocalDate hasta) {
        if (token.isEmpty()) return Resultado.noDisponible("sin_token");
        String cuenta = idExternoCuenta.startsWith("act_") ? idExternoCuenta : "act_" + idExternoCuenta;
        try {
            String cuerpo = cliente.get().uri(base + "/" + cuenta + "/insights?level=ad&fields=ad_name,spend,account_currency&time_increment=1&limit=500"
                    + "&time_range=" + java.net.URLEncoder.encode("{\"since\":\"" + desde + "\",\"until\":\"" + hasta + "\"}", java.nio.charset.StandardCharsets.UTF_8))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().body(String.class);
            JsonNode raiz = json.readTree(cuerpo);
            if (!raiz.path("data").isArray()) return Resultado.noDisponible("salida_invalida");
            List<Fila> filas = new ArrayList<>();
            for (JsonNode f : raiz.path("data")) {
                filas.add(new Fila(f.path("ad_name").asString(""), LocalDate.parse(f.path("date_start").asString()), new BigDecimal(f.path("spend").asString("0")),
                        f.path("account_currency").asString("")));
            }
            return new Resultado(true, null, filas);
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            return Resultado.noDisponible(motivo(e));
        } catch (RestClientException e) {
            log.warn("tablero.gasto_meta.error tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        } catch (RuntimeException e) {
            log.warn("tablero.gasto_meta.salida_invalida tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("salida_invalida");
        }
    }

    private String motivo(org.springframework.web.client.HttpStatusCodeException e) {
        try {
            int codigo = json.readTree(e.getResponseBodyAsString()).path("error").path("code").asInt(0);
            if (LIMITE_DE_USO.contains(codigo)) return "limite_de_uso";
            if (PERMISO.contains(codigo)) return "permiso";
        } catch (RuntimeException ignorado) {
            // un cuerpo que no es JSON no cambia el motivo
        }
        return "error";
    }
}
