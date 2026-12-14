package com.renaser.crm.renaser_crm.redes.analisis;

import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_CON_7_FLYERS;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_GRANDE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAnalistaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.DescargadorDeImagenes;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.DescargadorDeImagenes.ImagenDescargada;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ProcesarExplicaciones;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Peticion;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Punto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Resultado;

/**
 * «Explicar por qué» sobre H2 con el lector falso (spec 050, T5; FR-031 a FR-037; AC-14, AC-15 y AC-16). El descargador y la IA
 * son dobles: ninguna prueba sale a la red.
 */
class ExplicacionIT extends PruebaDeIntegracion {

    private static final String BASE = "/api/admin/redes/analisis";
    private static final String CUERPO_FLYER = "{\"formato\":\"FLYER\",\"dias\":365}";

    @MockitoBean
    private DescargadorDeImagenes descargador;
    @MockitoBean
    private AnalistaDeContenido analista;
    @Autowired
    private ProcesarExplicaciones procesar;

    @BeforeEach
    void preparar() throws Exception {
        when(descargador.descargar(anyString())).thenReturn(Optional.of(new ImagenDescargada("image/jpeg", "QUJD")));
        FakeAnalistaDeContenido falso = new FakeAnalistaDeContenido();
        when(analista.analizar(any())).thenAnswer(i -> falso.analizar(i.getArgument(0)));
        mvc.perform(post(BASE + "/lecturas")).andExpect(status().isAccepted());
    }

    private ResultActions pedir(String red, String cuenta, String cuerpo) throws Exception {
        return mvc.perform(post(BASE + "/cuentas/" + red + "/" + cuenta + "/explicaciones").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions ultima(String cuenta, String formato) throws Exception {
        return mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + cuenta + "/explicaciones?formato=" + formato));
    }

    private String idDe(ResultActions r) throws Exception {
        String cuerpo = r.andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(cuerpo, "$.id");
    }

    private static Resultado respuesta(String mejor, String peor, String accion) {
        return new Resultado(true, null, List.of(new Punto(mejor, List.of("P1"))), List.of(new Punto(peor, List.of("P6"))),
                List.of(new Punto(accion, List.of())), List.of("Suposición"), 6, "SUSCRIPCION", "m", "alto", 1, 1);
    }

    @Test
    @DisplayName("AC-15: con 7 flyers no se puede pedir (422 pocas_publicaciones) y la IA no se llama; con 8 o más, sí")
    void minimoDeOcho() throws Exception {
        pedir("INSTAGRAM", IG_CON_7_FLYERS, CUERPO_FLYER).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("pocas_publicaciones"));
        pedir("INSTAGRAM", IG_CON_7_FLYERS, "{\"formato\":\"VIDEO\",\"dias\":365}").andExpect(status().isUnprocessableContent());
        verify(analista, never()).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("PENDIENTE")).andExpect(jsonPath("$.publicaciones").value(6))
                .andExpect(jsonPath("$.formato").value("FLYER")).andExpect(jsonPath("$.dias").value(365))
                .andExpect(jsonPath("$.mejores", hasSize(0)));
    }

    @Test
    @DisplayName("la explicación sale lista con sus puntos apoyados en publicaciones reales, y la IA ve las imágenes")
    void sale() throws Exception {
        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        assertThat(procesar.procesarSiguiente()).isTrue();

        ultima(IG_GRANDE, "FLYER").andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LISTA"))
                .andExpect(jsonPath("$.generadaEn").exists()).andExpect(jsonPath("$.publicaciones").value(6))
                .andExpect(jsonPath("$.imagenesVistas").value(6)).andExpect(jsonPath("$.motivo").doesNotExist())
                .andExpect(jsonPath("$.mejores[0].texto").isNotEmpty())
                .andExpect(jsonPath("$.mejores[0].publicacionIds[0]").value(org.hamcrest.Matchers.startsWith(IG_GRANDE + "_g")))
                .andExpect(jsonPath("$.peores", hasSize(1))).andExpect(jsonPath("$.suposiciones", hasSize(1)));

        ArgumentCaptor<Peticion> pedido = ArgumentCaptor.forClass(Peticion.class);
        verify(analista).analizar(pedido.capture());
        Peticion p = pedido.getValue();
        assertThat(p.publicaciones()).hasSize(6).extracting(x -> x.ref()).containsExactly("P1", "P2", "P3", "P4", "P5", "P6");
        assertThat(p.publicaciones().subList(0, 3)).allMatch(x -> x.grupo().equals("MEJOR"));
        assertThat(p.publicaciones().subList(3, 6)).allMatch(x -> x.grupo().equals("PEOR"));
        assertThat(p.publicaciones()).allMatch(x -> x.imagen() != null && x.texto().length() <= 600
                && !x.cifras().containsKey("reacciones"));
        assertThat(p.medianas()).containsKeys("interes", "alcance");
        assertThat(p.cuenta()).isEqualTo("@analisis.grande");
        assertThat(p.red()).isEqualTo("INSTAGRAM");
    }

    @Test
    @DisplayName("AC-16: una portada que ya no se puede descargar: sale con texto y cifras y dice cuántas imágenes no vio")
    void sinImagen() throws Exception {
        when(descargador.descargar(anyString())).thenReturn(Optional.empty());
        doAnswer(i -> {
            Peticion p = i.getArgument(0);
            assertThat(p.publicaciones()).allMatch(x -> x.imagen() == null);
            return new FakeAnalistaDeContenido().analizar(p);
        }).when(analista).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("LISTA")).andExpect(jsonPath("$.publicaciones").value(6))
                .andExpect(jsonPath("$.imagenesVistas").value(0)).andExpect(jsonPath("$.mejores[0].texto").isNotEmpty());
    }

    @Test
    @DisplayName("AC-14: un número que el CRM no calculó bloquea el análisis, y la pantalla no ve el texto")
    void numeroInventado() throws Exception {
        doReturn(respuesta("El interés llegó a 99 en las mejores.", "Flojas", "Repetir")).when(analista).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        String cuerpo = ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("BLOQUEADA"))
                .andExpect(jsonPath("$.motivo").value(org.hamcrest.Matchers.containsString("no se muestra")))
                .andExpect(jsonPath("$.mejores", hasSize(0))).andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("llegó a 99");
        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion where resultado is not null").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("un teléfono, un correo, una publicación que no se mandó o demasiados puntos también bloquean")
    void otrasRazonesDeBloqueo() throws Exception {
        List<Resultado> malos = List.of(
                respuesta("Escríbeles al 987654321.", "Flojas", "Repetir"),
                respuesta("Escribe a alguien@correo.pe.", "Flojas", "Repetir"),
                new Resultado(true, null, List.of(new Punto("Bien", List.of("P9"))), List.of(), List.of(), List.of(), 0, "SUSCRIPCION", null, null, null, null),
                new Resultado(true, null, List.of(new Punto("Bien", List.of())), List.of(), List.of(), List.of(), 0, "SUSCRIPCION", null, null, null, null),
                new Resultado(true, null, List.of(new Punto("a", List.of("P1")), new Punto("b", List.of("P1")), new Punto("c", List.of("P1")),
                        new Punto("d", List.of("P1"))), List.of(), List.of(), List.of(), 0, "SUSCRIPCION", null, null, null, null),
                respuesta("x".repeat(281), "Flojas", "Repetir"));
        for (Resultado mala : malos) {
            doReturn(mala).when(analista).analizar(any());
            pedir("INSTAGRAM", IG_GRANDE, "{\"formato\":\"FLYER\",\"dias\":365,\"regenerar\":true}").andExpect(status().isAccepted());
            procesar.procesarSiguiente();
            ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("BLOQUEADA"));
        }
    }

    @Test
    @DisplayName("los números que sí calculó el CRM pasan, y «P1» no cuenta como número")
    void numerosDelCrmPasan() throws Exception {
        doAnswer(i -> {
            Peticion p = i.getArgument(0);
            var mejor = p.publicaciones().getFirst();
            String interes = mejor.cifras().get("interes").stripTrailingZeros().toPlainString();
            return respuesta("Como en P1, el interés de " + interes + " % sale de pedir una acción.", "Flojas", "Repetir en P1");
        }).when(analista).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("LISTA"));
    }

    @Test
    @DisplayName("si la IA falla, queda FALLIDA con su motivo para personas, sin texto, y el resto de la pantalla sigue igual")
    void fallaLaIa() throws Exception {
        doReturn(Resultado.noDisponible("sin_sesion")).when(analista).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("FALLIDA"))
                .andExpect(jsonPath("$.motivo").value(org.hamcrest.Matchers.containsString("suscripción")));
        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_GRANDE)).andExpect(status().isOk());
        mvc.perform(get(BASE)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("un resultado de la clave pagada nunca se usa")
    void nuncaClavePagada() throws Exception {
        Resultado pagada = new Resultado(true, null, List.of(new Punto("Bien", List.of("P1"))), List.of(), List.of(), List.of(), 0,
                "CLAVE_API", null, null, null, null);
        doReturn(pagada).when(analista).analizar(any());

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted());
        procesar.procesarSiguiente();

        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("FALLIDA")).andExpect(jsonPath("$.mejores", hasSize(0)));
    }

    @Test
    @DisplayName("FR-035: pedir otra vez con las mismas cifras devuelve la guardada (202); regenerar abre una nueva y el GET la ve PENDIENTE")
    void mismasCifras() throws Exception {
        String primera = idDe(pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted()));
        // En marcha: pedir otra vez, incluso regenerando, no abre otra.
        assertThat(idDe(pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted()))).isEqualTo(primera);
        assertThat(idDe(pedir("INSTAGRAM", IG_GRANDE, "{\"formato\":\"FLYER\",\"dias\":365,\"regenerar\":true}"))).isEqualTo(primera);
        procesar.procesarSiguiente();

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(primera))
                .andExpect(jsonPath("$.estado").value("LISTA"));
        String nueva = idDe(pedir("INSTAGRAM", IG_GRANDE, "{\"formato\":\"FLYER\",\"dias\":365,\"regenerar\":true}").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("PENDIENTE")));

        assertThat(nueva).isNotEqualTo(primera);
        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.id").value(nueva)).andExpect(jsonPath("$.estado").value("PENDIENTE"));
        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("una FALLIDA no se devuelve como «la guardada»: pedir otra vez la reintenta")
    void fallidaSeReintenta() throws Exception {
        doReturn(Resultado.noDisponible("timeout")).when(analista).analizar(any());
        String primera = idDe(pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER));
        procesar.procesarSiguiente();

        assertThat(idDe(pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER))).isNotEqualTo(primera);
    }

    @Test
    @DisplayName("una a la vez: cada vuelta atiende solo la más antigua")
    void unaPorVuelta() throws Exception {
        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER);
        pedir("INSTAGRAM", IG_GRANDE, "{\"formato\":\"VIDEO\",\"dias\":365}");

        assertThat(procesar.procesarSiguiente()).isTrue();
        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion where estado = 'PENDIENTE'").query(Long.class).single()).isEqualTo(1);
        assertThat(procesar.procesarSiguiente()).isTrue();
        assertThat(procesar.procesarSiguiente()).isFalse();
    }

    @Test
    @DisplayName("una explicación en curso de más de 30 minutos se da por interrumpida")
    void interrumpida() throws Exception {
        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER);
        jdbc.sql("update crm.analisis_explicacion set estado = 'EN_CURSO', iniciada_en = :t")
                .param("t", java.sql.Timestamp.from(java.time.Instant.now().minus(java.time.Duration.ofHours(1)))).update();

        procesar.procesarSiguiente();

        ultima(IG_GRANDE, "FLYER").andExpect(jsonPath("$.estado").value("FALLIDA"));
    }

    @Test
    @DisplayName("sin ninguna petición previa, el GET es 204; y una cuenta sin leer, 404")
    void sinNada() throws Exception {
        ultima(IG_GRANDE, "VIDEO").andExpect(status().isNoContent()).andExpect(content().string(""));
        pedir("INSTAGRAM", "no-existe", CUERPO_FLYER).andExpect(status().isNotFound());
        pedir("INSTAGRAM", IG_GRANDE, "{\"dias\":365}").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("la marca del falso: el flyer de la página de Facebook lleva [[falso:numero-inventado]] y tiene 10 publicaciones")
    void marcaParaProbarElBloqueo() throws Exception {
        pedir("FACEBOOK", LectorDeContenidoFalso.FB_UNO, CUERPO_FLYER).andExpect(status().isAccepted());
        ArgumentCaptor<Peticion> pedido = ArgumentCaptor.forClass(Peticion.class);
        procesar.procesarSiguiente();
        verify(analista).analizar(pedido.capture());

        assertThat(pedido.getValue().publicaciones()).anyMatch(x -> x.texto().contains(LectorDeContenidoFalso.MARCA_NUMERO_INVENTADO));
        assertThat(pedido.getValue().publicaciones()).allMatch(x -> !x.cifras().containsKey("guardados"));
    }

    @Test
    @DisplayName("FR-035: la URL firmada de la imagen cambia en cada lectura y no cambia la huella: sigue devolviendo la guardada")
    void laUrlDeLaImagenNoEntraEnLaHuella() throws Exception {
        String primera = idDe(pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted()));
        procesar.procesarSiguiente();

        jdbc.sql("update crm.analisis_publicacion set imagen_url = 'https://scontent.cdninstagram.com/otra-firma/' || publicacion_id")
                .update();

        pedir("INSTAGRAM", IG_GRANDE, CUERPO_FLYER).andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(primera))
                .andExpect(jsonPath("$.estado").value("LISTA"));
        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion").query(Long.class).single()).isEqualTo(1);
    }
}
