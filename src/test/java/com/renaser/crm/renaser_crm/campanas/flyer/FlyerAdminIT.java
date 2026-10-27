package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.infraestructura.RedactorFlyerFalso;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Las rutas del flyer de una campaña (specs/003, T014, T028, T031–T033, T037, T040, T043 y T045). */
class FlyerAdminIT extends PruebaDeIntegracion {

    /** El falso de siempre; el 503 se simula en su prueba. */
    @MockitoBean
    private RedactorFlyer redactor;

    private static final String CONTENIDO = """
            {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
            "bajada":"Una tarde para ordenar tus prioridades.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""";

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    @Autowired
    private UsoIaRepository usos;

    private UUID campana;
    private DiaEvento dia;
    private Instant ahora;

    @BeforeEach
    void preparar() {
        RedactorFlyerFalso falso = new RedactorFlyerFalso();
        when(redactor.redactar(any())).thenAnswer(inv -> falso.redactar(inv.getArgument(0)));
        ahora = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        Evento evento = crearEvento("flyer-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(5), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio' where id = ?").param(dia.getId()).update();
        campana = crearCampana(evento, "ACTIVA");
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
    }

    private UUID crearCampana(Evento evento, String estado) {
        UUID id = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, ?, 'prueba', ?, ?)
                """).params(id, evento.getId(), "c" + id.toString().substring(0, 8), estado, cuando, cuando).update();
        return id;
    }

    private String url(UUID campanaId) {
        return "/api/admin/campanas/" + campanaId + "/flyer";
    }

    /** Un día que la campaña no tiene, en el mismo mes que el suyo (si cambia de mes, el hallazgo es MES_INCORRECTO). */
    private LocalDate otroDiaDelMismoMes() {
        LocalDate siguiente = dia.getFecha().plusDays(1);
        return siguiente.getMonth() == dia.getFecha().getMonth() ? siguiente : dia.getFecha().minusDays(1);
    }

    @Test
    @DisplayName("sin flyer todavía: las filas de la campaña, la marca RENASER y nada inventado")
    void sinFlyer() throws Exception {
        mvc.perform(get(url(campana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campanaId").value(campana.toString()))
                .andExpect(jsonPath("$.archivada").value(false))
                .andExpect(jsonPath("$.campanaPasada").value(false))
                .andExpect(jsonPath("$.marca.nombre").value("RENASER"))
                .andExpect(jsonPath("$.marca.firma").doesNotExist())
                .andExpect(jsonPath("$.datos.length()").value(3))
                .andExpect(jsonPath("$.datos[0].etiqueta").value("FECHA"))
                .andExpect(jsonPath("$.datos[0].valor").value(FormatoParaPersonas.fecha(dia.getFecha())))
                .andExpect(jsonPath("$.datos[1].valor").value("5:00 p. m."))
                .andExpect(jsonPath("$.datos[2].valor").value("Auditorio"))
                .andExpect(jsonPath("$.diasDeLaCampana[0].id").value(dia.getId().toString()))
                .andExpect(jsonPath("$.diasDeLaCampana[0].etiqueta")
                        .value(FormatoParaPersonas.fecha(dia.getFecha()) + " · Auditorio"))
                .andExpect(jsonPath("$.diasDeLaCampana[0].terminado").value(false))
                .andExpect(jsonPath("$.diasAnunciados").doesNotExist())
                .andExpect(jsonPath("$.diasNoCaben").value(false))
                .andExpect(jsonPath("$.faltan.length()").value(0))
                .andExpect(jsonPath("$.versionEnUso").doesNotExist())
                .andExpect(jsonPath("$.versiones.length()").value(0))
                .andExpect(jsonPath("$.foto").doesNotExist())
                .andExpect(jsonPath("$.fondosDisponibles").value(false))
                .andExpect(jsonPath("$.datosCambiados").value(false))
                .andExpect(jsonPath("$.costo.conocido").doesNotExist())
                .andExpect(jsonPath("$.costo.moneda").value("USD"))
                .andExpect(jsonPath("$.costo.usosSinCosto").value(0));
    }

    @Test
    @DisplayName("con flyer: la versión en uso con su hallazgo y su costo, el historial, la foto y el aviso de datos cambiados")
    void conFlyer() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, "Persona mirando a cámara", false, null, UUID.randomUUID(), ahora));
        VersionFlyer v2 = VersionFlyer.aMano(Uuid7.nuevo(reloj), campana, 2, VersionFlyer.Angulo.ESPEJO, CONTENIDO,
                v1.getId(), UUID.randomUUID(), ahora.plusSeconds(60));
        v2.valorar(VersionFlyer.Veredicto.NO_SIRVE, "Suena a anuncio", ahora.plusSeconds(90));
        versiones.save(v2);
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, "pie", "domingo 27", "sábado 26 de setiembre"));
        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, v1.getId(), UsoIa.Tipo.TEXTO_FLYER, "deepseek-flash",
                1200, 800, 300, new BigDecimal("0.004200"), ahora));
        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, null, UsoIa.Tipo.TEXTO_FLYER, "sin-tarifa",
                null, null, null, null, ahora));

        Flyer flyer = new Flyer(campana, ahora);
        flyer.ponerEnUso(v1.getId(), ahora);
        flyer.cambiarPonente("Ana Torres", ahora);
        flyer.ponerFoto("campanas/" + campana + "/flyer/foto-0123456789abcdef.jpg", "image/jpeg", 2_000_000, ahora);
        flyer.registrarDescarga("una-huella-vieja", ahora);
        flyers.save(flyer);

        mvc.perform(get(url(campana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombrePonente").value("Ana Torres"))
                .andExpect(jsonPath("$.versionEnUso.numero").value(1))
                .andExpect(jsonPath("$.versionEnUso.origen").value("IA"))
                .andExpect(jsonPath("$.versionEnUso.contenido.titular").value("Llevas años decidiendo"))
                .andExpect(jsonPath("$.versionEnUso.contenido.puntos[0]").value("Un plan para 90 días"))
                .andExpect(jsonPath("$.versionEnUso.fotoIdeal").value("Persona mirando a cámara"))
                .andExpect(jsonPath("$.versionEnUso.hallazgos[0].tipo").value("FECHA_FUERA_DEL_EVENTO"))
                .andExpect(jsonPath("$.versionEnUso.hallazgos[0].estado").value("ABIERTO"))
                .andExpect(jsonPath("$.versionEnUso.bloqueada").value(true))
                .andExpect(jsonPath("$.versionEnUso.costo").value(closeTo(0.0042, 1e-9)))
                .andExpect(jsonPath("$.versionEnUso.diseno").value("EDITORIAL"))
                .andExpect(jsonPath("$.versionEnUso.desdeChat").value(false))
                .andExpect(jsonPath("$.versiones.length()").value(2))
                .andExpect(jsonPath("$.versiones[0].numero").value(2))
                .andExpect(jsonPath("$.versiones[0].origen").value("PERSONA"))
                .andExpect(jsonPath("$.versiones[0].bloqueada").value(false))
                // T039: el historial dice cuál está en uso, cuándo nació, lo que costó y por qué no sirve.
                .andExpect(jsonPath("$.versiones[0].enUso").value(false))
                .andExpect(jsonPath("$.versiones[0].diseno").value("EDITORIAL"))
                .andExpect(jsonPath("$.versiones[0].desdeChat").value(false))
                .andExpect(jsonPath("$.versiones[0].veredicto").value("NO_SIRVE"))
                .andExpect(jsonPath("$.versiones[0].motivoValoracion").value("Suena a anuncio"))
                .andExpect(jsonPath("$.versiones[0].costo").doesNotExist())
                .andExpect(jsonPath("$.versiones[0].creadoEn").value(ahora.plusSeconds(60).toString()))
                // El texto entero, para la miniatura de la tira (specs/005, FR-103).
                .andExpect(jsonPath("$.versiones[1].contenido.titular").value("Llevas años decidiendo"))
                .andExpect(jsonPath("$.versiones[1].contenido.puntos[0]").value("Un plan para 90 días"))
                .andExpect(jsonPath("$.versiones[1].hallazgos").doesNotExist())
                .andExpect(jsonPath("$.versiones[1].titularAcento").value("por todos menos por ti"))
                .andExpect(jsonPath("$.versiones[1].bloqueada").value(true))
                .andExpect(jsonPath("$.versiones[1].enUso").value(true))
                .andExpect(jsonPath("$.versiones[1].veredicto").doesNotExist())
                .andExpect(jsonPath("$.versiones[1].costo").value(closeTo(0.0042, 1e-9)))
                .andExpect(jsonPath("$.foto.tipo").value("image/jpeg"))
                .andExpect(jsonPath("$.foto.foco").value("CENTRO"))
                .andExpect(jsonPath("$.datosCambiados").value(true))
                .andExpect(jsonPath("$.costo.conocido").value(closeTo(0.0042, 1e-9)))
                .andExpect(jsonPath("$.costo.usosSinCosto").value(1));
    }

    @Test
    @DisplayName("una campaña archivada se puede abrir y lo dice")
    void archivada() throws Exception {
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        mvc.perform(get(url(campana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivada").value(true));
    }

    @Test
    @DisplayName("una campaña que no existe es un 404")
    void noExiste() throws Exception {
        mvc.perform(get(url(UUID.randomUUID()))).andExpect(status().isNotFound());
    }

    // ---- T028: generar, ver una versión y descartar hallazgos

    /** Las cuatro a la vez, cada una con su ángulo y su diseño (T056, T069). */
    private org.springframework.test.web.servlet.ResultActions generar(UUID campanaId, UUID peticion) throws Exception {
        return mvc.perform(post(url(campanaId) + "/generaciones").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idPeticion\":\"" + peticion + "\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions descartar(UUID hallazgoId, String cuerpo) throws Exception {
        return mvc.perform(post(url(campana) + "/hallazgos/" + hallazgoId + "/descarte")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("generar: 201 las cuatro, cada una en su diseño (la primera en uso, sin costo con el falso); la misma petición, 200 y las mismas")
    void generar() throws Exception {
        UUID peticion = UUID.randomUUID();
        String respuesta = generar(campana, peticion)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.versiones.length()").value(4))
                .andExpect(jsonPath("$.versiones[0].numero").value(1))
                .andExpect(jsonPath("$.versiones[0].angulo").value("ESPEJO"))
                .andExpect(jsonPath("$.versiones[0].diseno").value("EDITORIAL"))
                .andExpect(jsonPath("$.versiones[1].diseno").value("DORADO"))
                .andExpect(jsonPath("$.versiones[2].angulo").value("CASO"))
                .andExpect(jsonPath("$.versiones[2].diseno").value("CLARO"))
                .andExpect(jsonPath("$.versiones[3].numero").value(4))
                .andExpect(jsonPath("$.versiones[3].angulo").value("ESPEJO"))
                .andExpect(jsonPath("$.versiones[3].diseno").value("RETRATO"))
                .andExpect(jsonPath("$.versiones[0].origen").value("IA"))
                .andExpect(jsonPath("$.versiones[0].desdeChat").value(false))
                // Las dos de «El espejo» van a la vez: cualquiera puede llevarse cualquiera de los dos textos del falso.
                .andExpect(jsonPath("$.versiones[0].contenido.titular")
                        .value(org.hamcrest.Matchers.oneOf("Resuelves lo de todos", "Cuidas de todos")))
                .andExpect(jsonPath("$.versiones[0].bloqueada").value(false))
                .andExpect(jsonPath("$.versiones[0].costo").doesNotExist())
                .andExpect(jsonPath("$.fallidas.length()").value(0))
                .andExpect(jsonPath("$.titularRepetido").value(false))
                .andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(respuesta, "$.versiones[0].id");

        generar(campana, peticion).andExpect(status().isOk())
                .andExpect(jsonPath("$.versiones.length()").value(4))
                .andExpect(jsonPath("$.versiones[0].id").value(id));
        mvc.perform(get(url(campana)))
                .andExpect(jsonPath("$.versionEnUso.id").value(id))
                .andExpect(jsonPath("$.versiones.length()").value(4))
                .andExpect(jsonPath("$.versiones[0].diseno").value("RETRATO"))
                .andExpect(jsonPath("$.costo.usosSinCosto").value(4));
        mvc.perform(get(url(campana) + "/versiones/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.fotoIdeal").exists());
        // La ruta de un solo ángulo ya no existe (R15).
        mvc.perform(post(url(campana) + "/versiones").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"angulo\":\"ESPEJO\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("generar: 409 archivada, 422 con lo que falta y 503 con el motivo")
    void generarErrores() throws Exception {
        Evento sinDias = crearEvento("vacio-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        generar(crearCampana(sinDias, "ACTIVA"), UUID.randomUUID())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.faltan[0]").value("FECHA"))
                .andExpect(jsonPath("$.faltan[2]").value("SEDE"));

        doReturn(RedactorFlyer.Resultado.noDisponible("tiempo_agotado")).when(redactor).redactar(any());
        generar(campana, UUID.randomUUID())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.motivo").value("tiempo_agotado"));

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        generar(campana, UUID.randomUUID()).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("una versión de otra campaña es un 404")
    void versionAjena() throws Exception {
        VersionFlyer v = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        mvc.perform(get(url(UUID.randomUUID()) + "/versiones/" + v.getId())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("descartar: 422 sin motivo o muy corto; 200 firmado con el nombre de Ajustes; la v1 entra en uso; 409 otra vez")
    void descartar() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        HallazgoFlyer h = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(),
                Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO, Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA,
                "pie", "domingo 27", "sábado 26 de setiembre"));

        descartar(h.getId(), "{}").andExpect(status().isUnprocessableContent());
        descartar(h.getId(), "{\"motivo\":\"ok\"}").andExpect(status().isUnprocessableContent());
        descartar(h.getId(), "{\"motivo\":\"Es la fecha límite de inscripción\",\"actor\":\"Ana Torres\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(v1.getId().toString()))
                .andExpect(jsonPath("$.bloqueada").value(false))
                .andExpect(jsonPath("$.hallazgos[0].estado").value("DESCARTADO"))
                .andExpect(jsonPath("$.hallazgos[0].descartadoPor").value("Ana Torres"))
                .andExpect(jsonPath("$.hallazgos[0].motivoDescarte").value("Es la fecha límite de inscripción"));

        mvc.perform(get(url(campana))).andExpect(jsonPath("$.versionEnUso.id").value(v1.getId().toString()));
        descartar(h.getId(), "{\"motivo\":\"Otra vez lo mismo\"}").andExpect(status().isConflict());
        org.assertj.core.api.Assertions.assertThat(jdbc.sql(
                "select actor from crm.auditoria where accion = 'FLYER_HALLAZGO_DESCARTADO' and entidad_id = ?")
                .param(h.getId()).query(String.class).single()).isEqualTo("Ana Torres");
    }

    @Test
    @DisplayName("descartar sin nombre firma «consola»; en una campaña archivada es un 409")
    void descartarSinNombreYArchivada() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        HallazgoFlyer uno = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.HORA_DISTINTA,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, "pie", "7 pm", null));
        HallazgoFlyer otro = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.CONTACTO_EN_IMAGEN,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, "pie", "2026", null));

        descartar(uno.getId(), "{\"motivo\":\"Es la hora de apertura de puertas\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bloqueada").value(true));
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.versionEnUso").doesNotExist());
        org.assertj.core.api.Assertions.assertThat(hallazgos.findById(uno.getId()).orElseThrow().getDescartadoPor())
                .isEqualTo("consola");

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        descartar(otro.getId(), "{\"motivo\":\"Es el año, no un teléfono\"}").andExpect(status().isConflict());
    }

    // ---- T031: la foto

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    private org.springframework.test.web.servlet.ResultActions subirFoto(UUID campanaId, String nombre, byte[] bytes)
            throws Exception {
        return mvc.perform(multipart(HttpMethod.PUT, url(campanaId) + "/foto")
                .file(new MockMultipartFile("archivo", nombre, "application/octet-stream", bytes)));
    }

    private org.springframework.test.web.servlet.ResultActions enfocar(String cuerpo) throws Exception {
        return mvc.perform(put(url(campana) + "/foto/foco").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("subir la foto devuelve el flyer con ella, y el GET la sirve privada, con su tipo y su ETag")
    void foto() throws Exception {
        subirFoto(campana, "retrato.png", PNG)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.foto.tipo").value("image/png"))
                .andExpect(jsonPath("$.foto.foco").value("CENTRO"))
                .andExpect(jsonPath("$.foto.bytes").value(PNG.length));

        String etag = mvc.perform(get(url(campana) + "/foto"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("private"), org.hamcrest.Matchers.containsString("no-cache"))))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getHeader("ETag");

        mvc.perform(get(url(campana) + "/foto").header("If-None-Match", etag)).andExpect(status().isNotModified());

        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'};
        subirFoto(campana, "otra.jpg", jpeg).andExpect(status().isOk());
        mvc.perform(get(url(campana) + "/foto").header("If-None-Match", etag))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(jpeg));
    }

    @Test
    @DisplayName("413 con más de 7 MB y 415 con un PDF renombrado; la foto anterior sigue intacta")
    void fotoRechazada() throws Exception {
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());

        byte[] grande = new byte[Flyer.FOTO_MAX_BYTES + 1];
        grande[0] = (byte) 0xFF;
        grande[1] = (byte) 0xD8;
        grande[2] = (byte) 0xFF;
        subirFoto(campana, "enorme.jpg", grande)
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("7 MB")));
        subirFoto(campana, "retrato.png", "%PDF-1.7\n1 0 obj".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Es un PDF")));

        mvc.perform(get(url(campana) + "/foto")).andExpect(status().isOk()).andExpect(content().bytes(PNG));
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.foto.tipo").value("image/png"));
    }

    @Test
    @DisplayName("sin foto: el GET es un 404 y encuadrar un 409")
    void sinFoto() throws Exception {
        mvc.perform(get(url(campana) + "/foto")).andExpect(status().isNotFound());
        enfocar("{\"foco\":\"DERECHA\"}").andExpect(status().isConflict());
        mvc.perform(get(url(UUID.randomUUID()) + "/foto")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el encuadre cambia sin volver a subir la foto; uno que no existe es un 400 y sin foco un 422")
    void encuadre() throws Exception {
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());

        enfocar("{\"foco\":\"IZQUIERDA\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.foto.foco").value("IZQUIERDA"))
                .andExpect(jsonPath("$.foto.tipo").value("image/png"));
        enfocar("{\"foco\":\"ARRIBA\"}").andExpect(status().isBadRequest());
        enfocar("{}").andExpect(status().is(422));
    }

    @Test
    @DisplayName("con la campaña archivada no se sube ni se encuadra (409), pero la foto se sigue viendo")
    void fotoArchivada() throws Exception {
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();

        subirFoto(campana, "retrato.png", PNG).andExpect(status().isConflict());
        enfocar("{\"foco\":\"DERECHA\"}").andExpect(status().isConflict());
        mvc.perform(get(url(campana) + "/foto")).andExpect(status().isOk());
    }

    // ---- T032: días anunciados y ponente

    @Test
    @DisplayName("PUT días: 200 con los anunciados; 422 con un día ajeno o una lista vacía; null vuelve a todos")
    void dias() throws Exception {
        mvc.perform(put(url(campana) + "/dias").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diaEventoIds\":[\"" + dia.getId() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diasAnunciados[0]").value(dia.getId().toString()));
        mvc.perform(put(url(campana) + "/dias").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diaEventoIds\":[\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().is(422));
        mvc.perform(put(url(campana) + "/dias").contentType(MediaType.APPLICATION_JSON).content("{\"diaEventoIds\":[]}"))
                .andExpect(status().is(422));
        mvc.perform(put(url(campana) + "/dias").contentType(MediaType.APPLICATION_JSON).content("{\"diaEventoIds\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diasAnunciados").doesNotExist());
    }

    @Test
    @DisplayName("PUT ponente: 200 con el nombre; 422 si lleva un teléfono; 409 con la campaña archivada")
    void ponente() throws Exception {
        mvc.perform(put(url(campana) + "/ponente").contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Ana Torres\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombrePonente").value("Ana Torres"));
        mvc.perform(put(url(campana) + "/ponente").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Ana 987 654 321\"}"))
                .andExpect(status().is(422));

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        mvc.perform(put(url(campana) + "/ponente").contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":null}"))
                .andExpect(status().isConflict());
    }

    // ---- T033: descargas

    private org.springframework.test.web.servlet.ResultActions descargar(String cuerpo) throws Exception {
        return mvc.perform(post(url(campana) + "/descargas").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("POST descargas: 204 si se puede; 409 con hallazgos abiertos; 400 sin formato; 404 con una versión ajena")
    void descargas() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        descargar("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + v1.getId() + "\",\"formato\":\"VERTICAL\"}").andExpect(status().isNoContent());
        descargar("{\"versionId\":\"" + v1.getId() + "\"}").andExpect(status().isBadRequest());
        descargar("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + UUID.randomUUID() + "\",\"formato\":\"VERTICAL\"}").andExpect(status().isNotFound());

        // De la IA: la revisión al descargar no lo cierra aunque el texto no lo produzca.
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.HORA_DISTINTA,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "7 pm", null));
        descargar("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + v1.getId() + "\",\"formato\":\"HISTORIA\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("hallazgos abiertos")));
    }

    // ---- T037: en uso y valoración

    @Test
    @DisplayName("PUT valoración y PUT en uso: 200; «no sirve» saca de uso y luego no deja volver (409)")
    void valoracionYEnUso() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        mvc.perform(put(url(campana) + "/en-uso").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"versionId\":\"" + v1.getId() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionEnUso.id").value(v1.getId().toString()));

        mvc.perform(put(url(campana) + "/versiones/" + v1.getId() + "/valoracion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"veredicto\":\"NO_SIRVE\",\"motivo\":\"Suena a anuncio\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.veredicto").value("NO_SIRVE"))
                .andExpect(jsonPath("$.motivoValoracion").value("Suena a anuncio"));
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.versionEnUso").doesNotExist());

        mvc.perform(put(url(campana) + "/en-uso").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"versionId\":\"" + v1.getId() + "\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put(url(campana) + "/versiones/" + v1.getId() + "/valoracion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"veredicto\":\"QUIZAS\"}"))
                .andExpect(status().isBadRequest());
    }

    // ---- T040: a mano

    private org.springframework.test.web.servlet.ResultActions aMano(String cuerpo) throws Exception {
        return mvc.perform(post(url(campana) + "/versiones/manual").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("POST a mano: 201; una fecha que la campaña no tiene da un hallazgo y 409 al ponerla en uso o descargarla")
    void manual() throws Exception {
        String otroDia = FormatoParaPersonas.fecha(otroDiaDelMismoMes());
        String id = com.jayway.jsonpath.JsonPath.read(aMano("""
                {"idPeticion":"%s","angulo":"ESPEJO","contenido":{"antetitulo":"SESIÓN PRIVADA",\
                "titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
                "bajada":"Una tarde para ti.","puntos":["Un plan"],"accion":"RESERVA TU LUGAR",\
                "pie":"Te esperamos el %s"}}""".formatted(UUID.randomUUID(), otroDia))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.origen").value("PERSONA"))
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.hallazgos[0].tipo").value("FECHA_FUERA_DEL_EVENTO"))
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(put(url(campana) + "/en-uso").contentType(MediaType.APPLICATION_JSON)
                .content("{\"versionId\":\"" + id + "\"}")).andExpect(status().isConflict());
        mvc.perform(post(url(campana) + "/descargas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + id + "\",\"formato\":\"VERTICAL\"}")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST a mano con un campo de más: 422 con la lista de fallas")
    void manualInvalido() throws Exception {
        aMano("""
                {"idPeticion":"%s","angulo":"ESPEJO","contenido":{"antetitulo":"SESIÓN PRIVADA",\
                "titular":"%s","titularAcento":"por ti","bajada":"Bajada.","puntos":["Un plan"],"accion":"RESERVA"}}"""
                .formatted(UUID.randomUUID(), "x".repeat(46)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.fallas[0].campo").value("titular"));
    }

    // ---- specs/005, T043: elegir entre la foto y la imagen con IA (FR-130)

    private org.springframework.test.web.servlet.ResultActions elegirImagen(String cuerpo) throws Exception {
        return mvc.perform(put(url(campana) + "/imagen").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    /** Un fondo ya generado, sin pasar por el generador (aquí está apagado). */
    private void conFondo() {
        Flyer flyer = flyers.findById(campana).orElseGet(() -> new Flyer(campana, ahora));
        flyer.ponerFondo("campanas/" + campana + "/flyer/fondo-x.png", "Un auditorio en penumbra", ahora);
        flyers.save(flyer);
    }

    @Test
    @DisplayName("PUT imagen: 200 con la elegida en la vista; las dos se conservan; auditada con «Foto subida» / «Imagen con IA»")
    void imagen() throws Exception {
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.imagen").doesNotExist());
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk()).andExpect(jsonPath("$.imagen").value("FOTO"));
        conFondo();
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.imagen").value("FONDO"));

        elegirImagen("{\"imagen\":\"FOTO\",\"actor\":\"Andy\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imagen").value("FOTO"))
                .andExpect(jsonPath("$.foto.tipo").value("image/png"))
                .andExpect(jsonPath("$.fondo.escena").value("Un auditorio en penumbra"));
        // La misma otra vez no deja otro rastro.
        elegirImagen("{\"imagen\":\"FOTO\",\"actor\":\"Andy\"}").andExpect(status().isOk());
        elegirImagen("{\"imagen\":\"FONDO\"}").andExpect(status().isOk()).andExpect(jsonPath("$.imagen").value("FONDO"));

        assertThat(jdbc.sql("select actor || ' · ' || detalle from crm.auditoria where accion = 'FLYER_IMAGEN' and entidad_id = ?")
                .param(campana).query(String.class).list())
                .containsExactlyInAnyOrder("Andy · Foto subida", "consola · Imagen con IA");
        assertThat(flyers.findById(campana).orElseThrow().getImagen()).isEqualTo(Flyer.Imagen.FONDO);
    }

    @Test
    @DisplayName("PUT imagen: 422 sin imagen o con una que no existe; 400 con una desconocida; 404 sin campaña")
    void imagenQueNoExiste() throws Exception {
        elegirImagen("{\"imagen\":\"FOTO\"}").andExpect(status().is(422));
        elegirImagen("{\"imagen\":\"FONDO\"}").andExpect(status().is(422));
        elegirImagen("{}").andExpect(status().is(422));
        elegirImagen("{\"imagen\":\"VIDEO\"}").andExpect(status().isBadRequest());
        mvc.perform(put(url(UUID.randomUUID()) + "/imagen").contentType(MediaType.APPLICATION_JSON)
                .content("{\"imagen\":\"FOTO\"}")).andExpect(status().isNotFound());

        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());
        elegirImagen("{\"imagen\":\"FONDO\"}").andExpect(status().is(422));
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_IMAGEN' and entidad_id = ?")
                .param(campana).query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("sin elección guardada (un flyer de antes de V25), la vista sigue la regla de antes: la foto si la hay")
    void imagenSinEleccion() throws Exception {
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());
        conFondo();
        jdbc.sql("update crm.flyer set imagen = null where campana_id = ?").param(campana).update();

        mvc.perform(get(url(campana))).andExpect(jsonPath("$.imagen").value("FOTO"));
    }

    // ---- T043: el fondo, con el generador apagado (lo de siempre)

    @Test
    @DisplayName("fondo apagado: POST 503 con motivo; GET 404; DELETE 204; fondosDisponibles falso")
    void fondoApagado() throws Exception {
        mvc.perform(post(url(campana) + "/fondo").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"escena\":\"Un pasillo con luz cálida\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.motivo").exists());
        mvc.perform(get(url(campana) + "/fondo")).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url(campana) + "/fondo"))
                .andExpect(status().isNoContent());
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.fondosDisponibles").value(false));
    }

    // ---- T045: campaña archivada (FR-035)

    @Test
    @DisplayName("archivada: las 16 rutas de escritura dan 409; leer, ver la foto y registrar una descarga siguen funcionando")
    void archivadaEnTodasLasRutas() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        mvc.perform(put(url(campana) + "/en-uso").contentType(MediaType.APPLICATION_JSON)
                .content("{\"versionId\":\"" + v1.getId() + "\"}")).andExpect(status().isOk());
        VersionFlyer v2 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 2, VersionFlyer.Angulo.CASO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        HallazgoFlyer h = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v2.getId(), Hallazgo.Tipo.HORA_DISTINTA,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "7 pm", null));
        subirFoto(campana, "retrato.png", PNG).andExpect(status().isOk());

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();

        String json = MediaType.APPLICATION_JSON_VALUE;
        String contenido = "{\"antetitulo\":\"SESIÓN PRIVADA\",\"titular\":\"Otro titular\",\"titularAcento\":\"por ti\","
                + "\"bajada\":\"Bajada.\",\"puntos\":[\"Un plan\"],\"accion\":\"RESERVA\"}";
        var escrituras = java.util.List.of(
                post(url(campana) + "/generaciones").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\"}"),
                post(url(campana) + "/versiones/manual").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"angulo\":\"ESPEJO\",\"contenido\":" + contenido + "}"),
                put(url(campana) + "/versiones/" + v1.getId() + "/valoracion").contentType(json).content("{\"veredicto\":\"SIRVE\"}"),
                put(url(campana) + "/en-uso").contentType(json).content("{\"versionId\":\"" + v1.getId() + "\"}"),
                post(url(campana) + "/hallazgos/" + h.getId() + "/descarte").contentType(json)
                        .content("{\"motivo\":\"Es la hora de apertura\"}"),
                put(url(campana) + "/dias").contentType(json).content("{\"diaEventoIds\":null}"),
                put(url(campana) + "/ponente").contentType(json).content("{\"nombre\":\"Ana Torres\"}"),
                put(url(campana) + "/detalles").contentType(json).content("{\"cupos\":30}"),
                multipart(HttpMethod.PUT, url(campana) + "/foto")
                        .file(new MockMultipartFile("archivo", "otra.png", "image/png", PNG)),
                put(url(campana) + "/foto/foco").contentType(json).content("{\"foco\":\"DERECHA\"}"),
                put(url(campana) + "/imagen").contentType(json).content("{\"imagen\":\"FOTO\"}"),
                post(url(campana) + "/fondo").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"escena\":\"Un pasillo con luz cálida\"}"),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(url(campana) + "/fondo"),
                post(url(campana) + "/chat").contentType(json).content("{\"idPeticion\":\"" + UUID.randomUUID()
                        + "\",\"versionId\":\"" + v1.getId() + "\",\"mensaje\":\"Más corto\"}"),
                post(url(campana) + "/versiones/" + v1.getId() + "/diseno").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"diseno\":\"CLARO\"}"),
                put(url(campana) + "/versiones/" + v1.getId() + "/maquetaciones/HISTORIA").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"revision\":0,\"bloques\":{\"titular\":{\"x\":1}}}"));
        org.assertj.core.api.Assertions.assertThat(escrituras).hasSize(16);
        for (var escritura : escrituras) {
            var r = mvc.perform(escritura).andReturn();
            org.assertj.core.api.Assertions.assertThat(r.getResponse().getStatus())
                    .as(r.getRequest().getMethod() + " " + r.getRequest().getRequestURI())
                    .isEqualTo(409);
        }

        mvc.perform(get(url(campana))).andExpect(status().isOk()).andExpect(jsonPath("$.archivada").value(true))
                .andExpect(jsonPath("$.versionEnUso.id").value(v1.getId().toString()));
        mvc.perform(get(url(campana) + "/versiones/" + v2.getId())).andExpect(status().isOk());
        mvc.perform(get(url(campana) + "/foto")).andExpect(status().isOk()).andExpect(content().bytes(PNG));
        mvc.perform(post(url(campana) + "/descargas").contentType(json)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + v1.getId() + "\",\"formato\":\"HISTORIA\"}"))
                .andExpect(status().isNoContent());
    }

    // ---- T065: el chat con el agente

    private org.springframework.test.web.servlet.ResultActions chatear(UUID peticion, UUID versionId, String mensaje)
            throws Exception {
        return mvc.perform(post(url(campana) + "/chat").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idPeticion\":\"" + peticion + "\",\"versionId\":\"" + versionId + "\",\"mensaje\":\""
                        + mensaje + "\",\"actor\":\"Andy\"}"));
    }

    @Test
    @DisplayName("chat: 201 con la pareja y la versión nueva (con el falso); repetir, 200; la conversación en orden")
    void chat() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.CASO,
                VersionFlyer.Diseno.CLARO, CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        UUID peticion = UUID.randomUUID();

        chatear(peticion, v1.getId(), "Hazlo más directo").andExpect(status().isCreated())
                .andExpect(jsonPath("$.mensajes.length()").value(2))
                .andExpect(jsonPath("$.mensajes[0].autor").value("PERSONA"))
                .andExpect(jsonPath("$.mensajes[0].texto").value("Hazlo más directo"))
                .andExpect(jsonPath("$.mensajes[0].actor").value("Andy"))
                .andExpect(jsonPath("$.mensajes[0].versionBaseNumero").value(1))
                .andExpect(jsonPath("$.mensajes[1].autor").value("AGENTE"))
                .andExpect(jsonPath("$.mensajes[1].tipo").value("CAMBIO"))
                .andExpect(jsonPath("$.mensajes[1].versionCreadaNumero").value(2))
                .andExpect(jsonPath("$.version.numero").value(2))
                .andExpect(jsonPath("$.version.desdeChat").value(true))
                .andExpect(jsonPath("$.version.diseno").value("CLARO"))
                .andExpect(jsonPath("$.version.angulo").value("CASO"))
                .andExpect(jsonPath("$.version.contenido.titular").value("Tu tiempo también cuenta"))
                .andExpect(jsonPath("$.enUso").value(false));

        chatear(peticion, v1.getId(), "Hazlo más directo").andExpect(status().isOk())
                .andExpect(jsonPath("$.version.numero").value(2));

        chatear(UUID.randomUUID(), v1.getId(), "Pon la fecha").andExpect(status().isCreated())
                .andExpect(jsonPath("$.mensajes[1].tipo").value("NO_PERMITIDO"))
                .andExpect(jsonPath("$.version").doesNotExist());

        mvc.perform(get(url(campana) + "/chat")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].texto").value("Hazlo más directo"))
                .andExpect(jsonPath("$[1].tipo").value("CAMBIO"))
                .andExpect(jsonPath("$[2].texto").value("Pon la fecha"))
                .andExpect(jsonPath("$[3].tipo").value("NO_PERMITIDO"));
        assertThat(auditadas("FLYER_CHAT")).isEqualTo(2);
    }

    @Test
    @DisplayName("chat: 422 con un mensaje vacío, 404 con una versión ajena o una campaña que no existe")
    void chatErrores() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        chatear(UUID.randomUUID(), v1.getId(), " ").andExpect(status().isUnprocessableContent());
        chatear(UUID.randomUUID(), UUID.randomUUID(), "Más corto").andExpect(status().isNotFound());
        mvc.perform(get(url(UUID.randomUUID()) + "/chat")).andExpect(status().isNotFound());
        mvc.perform(get(url(campana) + "/chat")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    // ---- T057: los datos del dorado, el programa y el aviso de datos cambiados

    private org.springframework.test.web.servlet.ResultActions detalles(String cuerpo) throws Exception {
        return mvc.perform(put(url(campana) + "/detalles").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private long auditadas(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ?").param(accion).query(Long.class).single();
    }

    @Test
    @DisplayName("PUT detalles: rol, cupos y modalidad se guardan y se quitan; 422 con contacto en el rol, rol largo o cupos 0; la vista trae el programa")
    void detallesDelDorado() throws Exception {
        String datos = "{\"rolPonente\":\"  Arquitecta de empresarios y creadores \",\"cupos\":30,\"modalidad\":\"PRESENCIAL\"}";
        detalles(datos)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rolPonente").value("Arquitecta de empresarios y creadores"))
                .andExpect(jsonPath("$.cupos").value(30))
                .andExpect(jsonPath("$.modalidad").value("PRESENCIAL"))
                .andExpect(jsonPath("$.programa").value(org.hamcrest.Matchers.startsWith("Evento flyer-")));
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_DETALLES'").query(String.class).single())
                .isEqualTo("Arquitecta de empresarios y creadores · 30 cupos · PRESENCIAL");
        // Lo mismo otra vez no deja otro rastro.
        detalles(datos).andExpect(status().isOk());
        assertThat(auditadas("FLYER_DETALLES")).isEqualTo(1);

        detalles("{\"rolPonente\":\"Escríbeme al 987 654 321\"}").andExpect(status().is(422));
        detalles("{\"rolPonente\":\"" + "x".repeat(61) + "\"}").andExpect(status().is(422));
        detalles("{\"cupos\":0}").andExpect(status().is(422));

        detalles("{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rolPonente").doesNotExist())
                .andExpect(jsonPath("$.cupos").doesNotExist())
                .andExpect(jsonPath("$.modalidad").doesNotExist());
        assertThat(auditadas("FLYER_DETALLES")).isEqualTo(2);
    }

    @Test
    @DisplayName("el aviso de datos cambiados salta también si cambia lo que pinta el flyer: ponente, rol, cupos o modalidad (R16)")
    void datosCambiadosPorElFlyer() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        String descarga = "{\"idPeticion\":\"%s\",\"versionId\":\"" + v1.getId() + "\",\"formato\":\"VERTICAL\"}";
        descargar(descarga.formatted(UUID.randomUUID())).andExpect(status().isNoContent());
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.datosCambiados").value(false));

        detalles("{\"cupos\":20}").andExpect(status().isOk()).andExpect(jsonPath("$.datosCambiados").value(true));
        descargar(descarga.formatted(UUID.randomUUID())).andExpect(status().isNoContent());
        mvc.perform(get(url(campana))).andExpect(jsonPath("$.datosCambiados").value(false));

        mvc.perform(put(url(campana) + "/ponente").contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Ana Torres\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.datosCambiados").value(true));
    }

    // ---- specs/005, T019: las maquetaciones en las vistas

    @Test
    @DisplayName("GET …/flyer y GET …/versiones/{id} traen las maquetaciones de cada versión y las cambiadas después de descargar")
    void maquetacionesEnLasVistas() throws Exception {
        VersionFlyer v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        VersionFlyer v2 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 2, VersionFlyer.Angulo.CASO,
                CONTENIDO, null, false, null, UUID.randomUUID(), ahora));
        mvc.perform(put(url(campana) + "/en-uso").contentType(MediaType.APPLICATION_JSON)
                .content("{\"versionId\":\"" + v1.getId() + "\"}")).andExpect(status().isOk());
        String maquetacion = url(campana) + "/versiones/" + v1.getId() + "/maquetaciones/";
        mvc.perform(put(maquetacion + "HISTORIA").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"revision\":0,"
                                + "\"bloques\":{\"titular\":{\"x\":96}},\"fondo\":\"#14110D\",\"actor\":\"Andy\"}"))
                .andExpect(status().isOk());
        mvc.perform(put(maquetacion + "VERTICAL").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"revision\":0,\"bloques\":{\"boton\":{\"escala\":1.2}}}"))
                .andExpect(status().isOk());
        mvc.perform(post(url(campana) + "/descargas").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"versionId\":\"" + v1.getId() + "\",\"formato\":\"HISTORIA\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(put(maquetacion + "HISTORIA").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"revision\":1,\"bloques\":{\"titular\":{\"x\":120}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2));

        mvc.perform(get(url(campana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionEnUso.maquetaciones.length()").value(2))
                .andExpect(jsonPath("$.versionEnUso.maquetaciones[0].formato").value("VERTICAL"))
                .andExpect(jsonPath("$.versionEnUso.maquetaciones[1].formato").value("HISTORIA"))
                .andExpect(jsonPath("$.versionEnUso.maquetacionCambiada.length()").value(1))
                .andExpect(jsonPath("$.versionEnUso.maquetacionCambiada[0]").value("HISTORIA"))
                // La tira: v2 primero, sin maquetación; v1 con las suyas.
                .andExpect(jsonPath("$.versiones[0].id").value(v2.getId().toString()))
                .andExpect(jsonPath("$.versiones[0].maquetaciones.length()").value(0))
                .andExpect(jsonPath("$.versiones[0].maquetacionCambiada.length()").value(0))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[0].formato").value("VERTICAL"))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[0].bloques.boton.escala").value(1.2))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[0].revision").value(1))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[0].actualizadoPor").value("consola"))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[0].fondo").doesNotExist())
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].formato").value("HISTORIA"))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].bloques.titular.x").value(120))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].fondo").doesNotExist())
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].revision").value(2))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].actualizadoPor").value("consola"))
                .andExpect(jsonPath("$.versiones[1].maquetaciones[1].actualizadoEn").exists())
                .andExpect(jsonPath("$.versiones[1].maquetacionCambiada[0]").value("HISTORIA"));

        mvc.perform(get(url(campana) + "/versiones/" + v1.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maquetaciones.length()").value(2))
                .andExpect(jsonPath("$.maquetaciones[1].bloques.titular.x").value(120))
                .andExpect(jsonPath("$.maquetacionCambiada[0]").value("HISTORIA"));
        mvc.perform(get(url(campana) + "/versiones/" + v2.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maquetaciones.length()").value(0))
                .andExpect(jsonPath("$.maquetacionCambiada.length()").value(0));
    }
}
