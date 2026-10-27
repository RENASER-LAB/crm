package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** «El mismo texto en otro diseño» (specs/005, T003, FR-108, FR-128, research R7). */
class DisenoFlyerIT extends PruebaDeIntegracion {

    private static final String CONTENIDO = """
            {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
            "bajada":"Una tarde para ordenar tus prioridades.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""";

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    private DiaEvento dia;
    private UUID campana;

    @BeforeEach
    void preparar() {
        Evento evento = crearEvento("diseno-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(10), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio' where id = ?").param(dia.getId()).update();
        campana = crearCampana(evento);
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
    }

    private UUID crearCampana(Evento evento) {
        UUID id = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(id, evento.getId(), "c" + id.toString().substring(0, 8), cuando, cuando).update();
        return id;
    }

    /** Una versión de la IA en el editorial, con foto ideal y un titular que se pasa del techo. */
    private VersionFlyer base(String contenido) {
        return versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, versiones.siguienteNumero(campana),
                VersionFlyer.Angulo.RECUPERA, VersionFlyer.Diseno.EDITORIAL, contenido, "Retrato a cámara", false, 1,
                UUID.randomUUID(), reloj.instant()));
    }

    private void ponerEnUso(VersionFlyer v) {
        Flyer f = flyers.findById(campana).orElseGet(() -> new Flyer(campana, reloj.instant()));
        f.ponerEnUso(v.getId(), reloj.instant());
        flyers.save(f);
    }

    private UUID enUso() {
        return flyers.findById(campana).map(Flyer::getVersionEnUsoId).orElse(null);
    }

    /** Un día que la campaña no tiene, en el mismo mes que el suyo (si cambia de mes, el hallazgo es MES_INCORRECTO). */
    private LocalDate otroDiaDelMismoMes() {
        LocalDate siguiente = dia.getFecha().plusDays(1);
        return siguiente.getMonth() == dia.getFecha().getMonth() ? siguiente : dia.getFecha().minusDays(1);
    }

    private ResultActions pedir(UUID campanaId, UUID versionId, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campanaId + "/flyer/versiones/" + versionId + "/diseno")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private static String cuerpo(UUID idPeticion, String diseno) {
        return "{\"idPeticion\":\"" + idPeticion + "\",\"diseno\":\"" + diseno + "\",\"actor\":\"Andy\"}";
    }

    @Test
    @DisplayName("201 con el mismo contenido en otro diseño, y 200 con la misma versión al repetir la petición")
    void otroDiseno() throws Exception {
        VersionFlyer v1 = base(CONTENIDO);
        UUID peticion = UUID.randomUUID();

        String id = JsonPath.read(pedir(campana, v1.getId(), cuerpo(peticion, "CLARO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.numero").value(2))
                .andExpect(jsonPath("$.diseno").value("CLARO"))
                .andExpect(jsonPath("$.angulo").value("RECUPERA"))
                .andExpect(jsonPath("$.origen").value("PERSONA"))
                .andExpect(jsonPath("$.desdeChat").value(false))
                .andExpect(jsonPath("$.versionBaseId").value(v1.getId().toString()))
                .andExpect(jsonPath("$.fotoIdeal").value("Retrato a cámara"))
                .andExpect(jsonPath("$.titularSobra").value(1))
                .andExpect(jsonPath("$.contenido.titular").value("Llevas años decidiendo"))
                .andExpect(jsonPath("$.contenido.titularAcento").value("por todos menos por ti"))
                .andExpect(jsonPath("$.hallazgos").isEmpty())
                .andReturn().getResponse().getContentAsString(), "$.id");

        pedir(campana, v1.getId(), cuerpo(peticion, "CLARO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(2);
        // La base no cambia: las versiones son inmutables (FR-012).
        assertThat(versiones.findById(v1.getId()).orElseThrow().getDiseno()).isEqualTo(VersionFlyer.Diseno.EDITORIAL);
    }

    @Test
    @DisplayName("422 con el diseño de la base o sin diseño, 409 con la campaña archivada y 404 con una versión ajena")
    void errores() throws Exception {
        VersionFlyer v1 = base(CONTENIDO);

        pedir(campana, v1.getId(), cuerpo(UUID.randomUUID(), "EDITORIAL")).andExpect(status().isUnprocessableContent());
        pedir(campana, v1.getId(), "{\"idPeticion\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isUnprocessableContent());
        pedir(campana, v1.getId(), "{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"diseno\":\"DORADO\",\"actor\":\""
                + "x".repeat(61) + "\"}").andExpect(status().isUnprocessableContent());

        UUID otra = crearCampana(crearEvento("otra-" + UUID.randomUUID().toString().substring(0, 8), 15, 30));
        pedir(otra, v1.getId(), cuerpo(UUID.randomUUID(), "CLARO")).andExpect(status().isNotFound());
        pedir(campana, UUID.randomUUID(), cuerpo(UUID.randomUUID(), "CLARO")).andExpect(status().isNotFound());

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        pedir(campana, v1.getId(), cuerpo(UUID.randomUUID(), "CLARO")).andExpect(status().isConflict());

        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
    }

    @Test
    @DisplayName("si la base estaba en uso y la nueva sale limpia, la nueva pasa a estar en uso")
    void entraEnUso() throws Exception {
        VersionFlyer v1 = base(CONTENIDO);
        ponerEnUso(v1);

        String id = JsonPath.read(pedir(campana, v1.getId(), cuerpo(UUID.randomUUID(), "RETRATO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bloqueada").value(false))
                .andReturn().getResponse().getContentAsString(), "$.id");

        assertThat(enUso()).isEqualTo(UUID.fromString(id));
    }

    @Test
    @DisplayName("si la base no estaba en uso, la que está en uso no cambia")
    void noEntraEnUso() throws Exception {
        VersionFlyer v1 = base(CONTENIDO);
        VersionFlyer v2 = base(CONTENIDO);
        ponerEnUso(v1);

        pedir(campana, v2.getId(), cuerpo(UUID.randomUUID(), "DORADO")).andExpect(status().isCreated());

        assertThat(enUso()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("un hallazgo de la base se repite en la nueva, que queda bloqueada y no entra en uso")
    void hallazgoRepetido() throws Exception {
        String otroDia = FormatoParaPersonas.fecha(otroDiaDelMismoMes());
        VersionFlyer v1 = base(CONTENIDO.replace("\"accion\"", "\"pie\":\"Te esperamos el " + otroDia + "\",\"accion\""));
        ponerEnUso(v1);

        pedir(campana, v1.getId(), cuerpo(UUID.randomUUID(), "CLARO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.hallazgos[0].tipo").value("FECHA_FUERA_DEL_EVENTO"))
                .andExpect(jsonPath("$.hallazgos[0].campo").value("pie"));

        assertThat(enUso()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("la auditoría: FLYER_DISENO firmada por quien lo pidió, o «consola» sin nombre")
    void auditoria() throws Exception {
        VersionFlyer v1 = base(CONTENIDO);
        ponerEnUso(v1);

        String id = JsonPath.read(pedir(campana, v1.getId(), cuerpo(UUID.randomUUID(), "CLARO"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        String otro = JsonPath.read(pedir(campana, v1.getId(),
                        "{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"diseno\":\"DORADO\",\"actor\":\"  \"}")
                .andReturn().getResponse().getContentAsString(), "$.id");

        assertThat(jdbc.sql("select actor || ' | ' || detalle from crm.auditoria where accion = 'FLYER_DISENO' and entidad_id = ?")
                .param(UUID.fromString(id)).query(String.class).single())
                .isEqualTo("Andy | v2 · a partir de v1 · CLARO · en uso");
        assertThat(jdbc.sql("select actor || ' | ' || detalle from crm.auditoria where accion = 'FLYER_DISENO' and entidad_id = ?")
                .param(UUID.fromString(otro)).query(String.class).single())
                .isEqualTo("consola | v3 · a partir de v1 · DORADO");
    }
}
