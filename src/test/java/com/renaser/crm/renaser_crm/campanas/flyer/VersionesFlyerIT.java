package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescarteHallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.VersionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Poner en uso y valorar versiones del flyer (specs/003, T037). */
class VersionesFlyerIT extends PruebaDeIntegracion {

    private static final String SIN_FECHAS = """
            {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
            "bajada":"Una tarde para ordenar tus prioridades.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""";

    @Autowired
    private VersionesFlyer versionesFlyer;

    @Autowired
    private DescarteHallazgoFlyer descarte;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    private DiaEvento dia;
    private UUID campana;

    @BeforeEach
    void preparar() {
        Evento evento = crearEvento("versiones-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(10), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio' where id = ?").param(dia.getId()).update();
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
    }

    private VersionFlyer version(int numero, String contenido) {
        return versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, numero, VersionFlyer.Angulo.ESPEJO, contenido,
                null, false, null, UUID.randomUUID(), reloj.instant()));
    }

    private UUID enUso() {
        return flyers.findById(campana).orElseThrow().getVersionEnUsoId();
    }

    private List<String> auditorias(String accion) {
        return jdbc.sql("select detalle from crm.auditoria where accion = ? and entidad_id in "
                        + "(select id from crm.flyer_version where campana_id = ?) order by ocurrido_en")
                .params(accion, campana).query(String.class).list();
    }

    @Test
    @DisplayName("poner en uso: una sola; repetirla no deja rastro; cambiarla dice cuál había antes")
    void ponerEnUso() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        VersionFlyer v2 = version(2, SIN_FECHAS);

        versionesFlyer.ponerEnUso(campana, v2.getId());
        versionesFlyer.ponerEnUso(campana, v2.getId());
        assertThat(enUso()).isEqualTo(v2.getId());

        versionesFlyer.ponerEnUso(campana, v1.getId());
        assertThat(enUso()).isEqualTo(v1.getId());
        assertThat(auditorias("FLYER_EN_USO")).containsExactlyInAnyOrder("v2", "v1 (antes v2)");
    }

    @Test
    @DisplayName("con un hallazgo abierto: 409 y la que estaba en uso sigue")
    void conHallazgo() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        VersionFlyer v2 = version(2, SIN_FECHAS);
        versionesFlyer.ponerEnUso(campana, v1.getId());
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v2.getId(), Hallazgo.Tipo.HORA_DISTINTA,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "7 pm", null));

        assertThatThrownBy(() -> versionesFlyer.ponerEnUso(campana, v2.getId()))
                .isInstanceOf(OperacionNoPermitidaException.class).hasMessageContaining("hallazgos abiertos");
        assertThat(enUso()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("se revisa con los días de hoy: si el día se movió fuera del flyer, 409 y el hallazgo queda guardado")
    void revisaAlPonerEnUso() {
        VersionFlyer v1 = version(1, SIN_FECHAS.replace("Una tarde para ordenar tus prioridades.",
                "Te esperamos el " + FormatoParaPersonas.fecha(dia.getFecha()) + "."));
        jdbc.sql("update crm.dia_evento set fecha = ? where id = ?").params(dia.getFecha().plusDays(1), dia.getId()).update();

        assertThatThrownBy(() -> versionesFlyer.ponerEnUso(campana, v1.getId()))
                .isInstanceOf(OperacionNoPermitidaException.class);
        assertThat(hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v1.getId())).hasSize(1);
        assertThat(enUso()).isNull();
    }

    @Test
    @DisplayName("una versión «no sirve» no entra en uso (T037)")
    void noSirveNoEntra() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.NO_SIRVE, "Suena a anuncio");

        assertThatThrownBy(() -> versionesFlyer.ponerEnUso(campana, v1.getId()))
                .isInstanceOf(OperacionNoPermitidaException.class).hasMessageContaining("no sirve");
    }

    @Test
    @DisplayName("valorar: se guarda con su motivo, se puede cambiar de opinión y repetirla no deja rastro")
    void valorar() {
        VersionFlyer v1 = version(1, SIN_FECHAS);

        VersionFlyer v = versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.SIRVE, "  Directo  ");
        assertThat(v.getVeredicto()).isEqualTo(VersionFlyer.Veredicto.SIRVE);
        assertThat(v.getMotivoValoracion()).isEqualTo("Directo");
        versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.SIRVE, "Directo");

        versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.NO_SIRVE, null);
        assertThat(versiones.findById(v1.getId()).orElseThrow().getMotivoValoracion()).isNull();
        assertThat(auditorias("FLYER_VALORADO")).containsExactlyInAnyOrder("v1 · SIRVE", "v1 · NO_SIRVE");
    }

    @Test
    @DisplayName("marcar «no sirve» la que está en uso la saca de uso (T037)")
    void noSirveSaleDeUso() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        versionesFlyer.ponerEnUso(campana, v1.getId());

        versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.NO_SIRVE, "El titular no engancha");

        assertThat(enUso()).isNull();
        assertThat(auditorias("FLYER_VALORADO")).containsExactly("v1 · NO_SIRVE · sale de uso");
    }

    @Test
    @DisplayName("una v1 «no sirve» no entra en uso sola al descartar su último hallazgo")
    void noSirveNoEntraSola() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        HallazgoFlyer h = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.HORA_DISTINTA,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "7 pm", null));
        versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.NO_SIRVE, "Muy genérico");

        descarte.descartar(campana, h.getId(), "Es la hora de apertura de puertas", null);

        assertThat(flyers.findById(campana).map(f -> f.getVersionEnUsoId()).orElse(null)).isNull();
    }

    @Test
    @DisplayName("sin veredicto o con un motivo de más de 300 caracteres: 422")
    void valoracionInvalida() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        assertThatThrownBy(() -> versionesFlyer.valorar(campana, v1.getId(), null, null))
                .isInstanceOf(DatoNoProcesableException.class);
        assertThatThrownBy(() -> versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.SIRVE, "x".repeat(301)))
                .isInstanceOf(DatoNoProcesableException.class);
    }

    @Test
    @DisplayName("archivada: 409 en los dos; una versión ajena: 404")
    void archivadaYAjena() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        assertThatThrownBy(() -> versionesFlyer.ponerEnUso(campana, UUID.randomUUID()))
                .isInstanceOf(RecursoNoEncontradoException.class);

        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThatThrownBy(() -> versionesFlyer.ponerEnUso(campana, v1.getId()))
                .isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> versionesFlyer.valorar(campana, v1.getId(), VersionFlyer.Veredicto.SIRVE, null))
                .isInstanceOf(OperacionNoPermitidaException.class);
    }
}
