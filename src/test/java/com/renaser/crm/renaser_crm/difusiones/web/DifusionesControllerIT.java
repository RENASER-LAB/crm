package com.renaser.crm.renaser_crm.difusiones.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.DifusionConversacion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion.PlantillasFalsas;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.EnviarDifusiones;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** La API de difusiones (spec 046, C-06): el contrato que la consola usa, de punta a punta con H2 y el bot falso. */
@Import(PruebasDeDifusion.class)
@TestPropertySource(properties = {"renaser.difusiones.habilitado=true", "renaser.difusiones.intervalo-ms=3600000"})
class DifusionesControllerIT extends PruebaDeIntegracion {

    static final String PARAISO = "0192a000-0000-7000-8000-000000000001";
    static final String NUMERO = "0199f000-0000-7000-8000-00000000c0a4";
    static final String BASE = "/api/admin/difusiones";

    @Autowired PlantillasFalsas plantillas;
    @Autowired DifusionConversacion.Falsa bot;
    @Autowired EnviarDifusiones enviar;

    @BeforeEach
    void preparar() {
        bot.limpiar();
        plantillas.aprobadas.clear();
        plantillas.aprobadas.add(new Aprobada("taller_abierto", "es", "MARKETING", "Hola {{1}} 👋 Te invitamos a {{2}}.", 2, List.of("Quiero info")));
    }

    ResultActions subir(String csv, String nombreArchivo, boolean simular, String nombre) throws Exception {
        var archivo = new MockMultipartFile("archivo", nombreArchivo, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        var peticion = multipart(BASE + "/listas").file(archivo).param("marcaId", PARAISO).param("simular", String.valueOf(simular));
        if (nombre != null) {
            peticion.param("nombre", nombre);
        }
        return mvc.perform(peticion);
    }

    static String cuerpo(String lista) {
        return """
                {"marcaId":"%s","cuentaId":"%s","plantilla":"taller_abierto","idioma":"es",
                 "variables":{"1":"{nombre}","2":"nuestro taller"},"respaldoNombre":"hola",
                 "fuentes":{"listas":["%s"],"inscritosAnteriores":false}}""".formatted(PARAISO, NUMERO, lista);
    }

    String guardarLista() throws Exception {
        var r = subir("nombre,telefono,acepto\nAna Pérez,987654321,sí\nBeto,912345678,sí\nCarla,955555555,no\n", "clientes.csv", false, "Clientes")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(r, "$.listaId");
    }

    @Test
    @DisplayName("POST /listas simulando: el informe del contrato, listaId nulo, sin teléfonos y sin escribir nada")
    void simularInforma() throws Exception {
        subir("telefono,acepto\n987654321,sí\n12345,sí\n912345678,no\n", "lista.csv", true, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulacion").value(true))
                .andExpect(jsonPath("$.listaId").value((Object) null))
                .andExpect(jsonPath("$.filas").value(3))
                .andExpect(jsonPath("$.aceptaron").value(1))
                .andExpect(jsonPath("$.noAceptaron").value(1))
                .andExpect(jsonPath("$.duplicados").value(0))
                .andExpect(jsonPath("$.invalidos").value(1))
                .andExpect(jsonPath("$.conBaja").value(0))
                .andExpect(jsonPath("$.detalle[0].fila").value(2))
                .andExpect(jsonPath("$.detalle[0].resultado").value("ACEPTO"))
                .andExpect(jsonPath("$.detalle[1].resultado").value("INVALIDO"))
                .andExpect(jsonPath("$.detalle[1].motivo").value("telefono_invalido"))
                .andExpect(jsonPath("$.detalle[2].resultado").value("NO_ACEPTO"))
                .andExpect(jsonPath("$.detalle[2].motivo").value((Object) null));
        assertThat(jdbc.sql("select count(*) from crm.lista_importada").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("POST /listas guardando y GET /listas: la lista queda con su nombre y su archivo")
    void guardarYListar() throws Exception {
        String id = guardarLista();

        mvc.perform(get(BASE + "/listas").param("marcaId", PARAISO)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].nombre").value("Clientes"))
                .andExpect(jsonPath("$[0].archivo").value("clientes.csv")).andExpect(jsonPath("$[0].aceptaron").value(2))
                .andExpect(jsonPath("$[0].creadoEn").exists());
    }

    @Test
    @DisplayName("un .xls se rechaza con 415")
    void xls() throws Exception {
        subir("x", "lista.xls", true, null).andExpect(status().isUnsupportedMediaType());
    }

    @Test
    @DisplayName("GET /plantillas: solo las APROBADAS del número, con el contrato de la consola (AC-07)")
    void plantillasAprobadas() throws Exception {
        mvc.perform(get(BASE + "/plantillas").param("cuentaId", NUMERO)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nombre").value("taller_abierto")).andExpect(jsonPath("$[0].idioma").value("es"))
                .andExpect(jsonPath("$[0].categoria").value("MARKETING")).andExpect(jsonPath("$[0].variables").value(2))
                .andExpect(jsonPath("$[0].cuerpo").value("Hola {{1}} 👋 Te invitamos a {{2}}."))
                .andExpect(jsonPath("$[0].botones[0]").value("Quiero info"));
        assertThat(plantillas.ultimaCuenta).isEqualTo(UUID.fromString(NUMERO));
        plantillas.aprobadas.clear();
        mvc.perform(get(BASE + "/plantillas").param("cuentaId", NUMERO)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("POST /vista-previa: cifra, fuera y ejemplo con el nombre de la primera persona")
    void vistaPrevia() throws Exception {
        String lista = guardarLista();

        mvc.perform(post(BASE + "/vista-previa").contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publico").value(2))
                .andExpect(jsonPath("$.fuera.baja").value(0)).andExpect(jsonPath("$.fuera.postulante").value(0))
                .andExpect(jsonPath("$.fuera.inscritos").value(0)).andExpect(jsonPath("$.fuera.noAcepto").value(1)).andExpect(jsonPath("$.fuera.repetidos").value(0))
                .andExpect(jsonPath("$.ejemplo").value("Hola Ana 👋 Te invitamos a nuestro taller."));
    }

    @Test
    @DisplayName("POST / crea y encola; repetir la misma Idempotency-Key no duplica (AC-06); GET lista y detalle con cifras y motivos")
    void crearConsultarYRepetir() throws Exception {
        String lista = guardarLista();

        String id = com.jayway.jsonpath.JsonPath.read(mvc.perform(post(BASE).header("Idempotency-Key", "k-1")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.publico").value(2)).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(post(BASE).header("Idempotency-Key", "k-1").contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista)))
                .andExpect(jsonPath("$.id").value(id)).andExpect(jsonPath("$.publico").value(2));
        assertThat(jdbc.sql("select count(*) from crm.difusion").query(Long.class).single()).isEqualTo(1);

        mvc.perform(get(BASE).param("marcaId", PARAISO)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].plantilla").value("taller_abierto"))
                .andExpect(jsonPath("$[0].estado").value("EN_CURSO")).andExpect(jsonPath("$[0].publico").value(2))
                .andExpect(jsonPath("$[0].enEspera").value(2)).andExpect(jsonPath("$[0].enviados").value(0))
                .andExpect(jsonPath("$[0].motivos").doesNotExist());

        enviar.enviar(Instant.now());
        enviar.enviar(Instant.now());

        mvc.perform(get(BASE + "/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("TERMINADA")).andExpect(jsonPath("$.enviados").value(2))
                .andExpect(jsonPath("$.noEnviados").value(0)).andExpect(jsonPath("$.enEspera").value(0))
                .andExpect(jsonPath("$.respondieron").value((Object) null)).andExpect(jsonPath("$.motivos").isMap());
        assertThat(bot.llamadas()).hasSize(2);
    }

    @Test
    @DisplayName("los motivos cuentan por qué no salió cada uno")
    void motivos() throws Exception {
        String lista = guardarLista();
        String id = com.jayway.jsonpath.JsonPath.read(mvc.perform(post(BASE).header("Idempotency-Key", "k-2")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista))).andReturn().getResponse().getContentAsString(), "$.id");
        plantillas.aprobadas.clear();
        enviar.enviar(Instant.now());

        mvc.perform(get(BASE + "/" + id)).andExpect(jsonPath("$.noEnviados").value(2))
                .andExpect(jsonPath("$.motivos.plantilla_no_aprobada").value(2));
    }

    @Test
    @DisplayName("una plantilla que no está aprobada da 422; sin Idempotency-Key, 400; una difusión que no existe, 404")
    void errores() throws Exception {
        String lista = guardarLista();
        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista))).andExpect(status().isBadRequest());
        plantillas.aprobadas.clear();
        mvc.perform(post(BASE + "/vista-previa").contentType(MediaType.APPLICATION_JSON).content(cuerpo(lista)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("plantilla_no_aprobada"));
        mvc.perform(get(BASE + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }
}
