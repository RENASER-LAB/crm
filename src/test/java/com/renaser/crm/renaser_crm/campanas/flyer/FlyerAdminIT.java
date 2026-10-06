package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.hamcrest.Matchers.closeTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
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

/** {@code GET /api/admin/campanas/{campanaId}/flyer} (specs/003, T014). */
class FlyerAdminIT extends PruebaDeIntegracion {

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
        versiones.save(VersionFlyer.aMano(Uuid7.nuevo(reloj), campana, 2, VersionFlyer.Angulo.ESPEJO, CONTENIDO,
                v1.getId(), UUID.randomUUID(), ahora));
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA, "pie", "domingo 27", "sábado 26 de setiembre"));
        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, v1.getId(), UsoIa.Tipo.TEXTO_FLYER, "deepseek-flash",
                1200, 800, 300, new BigDecimal("0.004200"), ahora));
        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, null, UsoIa.Tipo.TEXTO_FLYER, "sin-tarifa",
                null, null, null, null, ahora));

        Flyer flyer = new Flyer(campana, ahora);
        flyer.ponerEnUso(v1.getId(), ahora);
        flyer.cambiarPonente("Ana Torres", ahora);
        flyer.ponerFoto("flyers/" + campana + "/foto.jpg", "image/jpeg", 2_000_000, ahora);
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
                .andExpect(jsonPath("$.versiones.length()").value(2))
                .andExpect(jsonPath("$.versiones[0].numero").value(2))
                .andExpect(jsonPath("$.versiones[0].origen").value("PERSONA"))
                .andExpect(jsonPath("$.versiones[0].bloqueada").value(false))
                .andExpect(jsonPath("$.versiones[1].titularAcento").value("por todos menos por ti"))
                .andExpect(jsonPath("$.versiones[1].bloqueada").value(true))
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
}
