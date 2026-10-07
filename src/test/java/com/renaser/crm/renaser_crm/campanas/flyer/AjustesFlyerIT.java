package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RevisionDeNuevo;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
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

/** Los días anunciados y el ponente del flyer (specs/003, T032). */
class AjustesFlyerIT extends PruebaDeIntegracion {

    @Autowired
    private AjustesFlyer ajustes;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    private UUID campana;
    private DiaEvento viernes;
    private DiaEvento sabado;
    private DiaEvento domingo;

    @BeforeEach
    void preparar() {
        Evento evento = crearEvento("ajustes-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        LocalDate base = LocalDate.now(zona).plusDays(7);
        while (base.getDayOfWeek() != java.time.DayOfWeek.FRIDAY) {
            base = base.plusDays(1);
        }
        viernes = crearDia(evento, base, LocalTime.of(17, 0), LocalTime.of(21, 0));
        sabado = crearDia(evento, base.plusDays(1), LocalTime.of(17, 0), LocalTime.of(21, 0));
        domingo = crearDia(evento, base.plusDays(2), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio' where evento_id = ?").param(evento.getId()).update();
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Fin de semana', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
        for (DiaEvento d : List.of(viernes, sabado, domingo)) {
            jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, d.getId()).update();
        }
    }

    private long auditorias(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ? and entidad_id = ?")
                .params(accion, campana).query(Long.class).single();
    }

    /** La v1, con el sábado escrito en la bajada, como podría dejarlo una corrección a mano. */
    private VersionFlyer v1QueNombraElSabado() {
        String sab = FormatoParaPersonas.fecha(sabado.getFecha());
        String contenido = """
                {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
                "bajada":"Te esperamos el %s.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""".formatted(sab);
        return versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO, contenido,
                null, false, null, UUID.randomUUID(), reloj.instant()));
    }

    private List<HallazgoFlyer> de(VersionFlyer v) {
        return hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v.getId());
    }

    @Test
    @DisplayName("limitar los días los guarda y lo audita; repetirlo no deja otro rastro; null vuelve a todos")
    void limitar() {
        Flyer flyer = ajustes.anunciarDias(campana, List.of(sabado.getId(), sabado.getId()));
        assertThat(flyer.getDiasAnunciados()).containsExactly(sabado.getId());

        ajustes.anunciarDias(campana, List.of(sabado.getId()));
        assertThat(auditorias("FLYER_DIAS")).isEqualTo(1);

        assertThat(ajustes.anunciarDias(campana, null).getDiasAnunciados()).isNull();
        assertThat(auditorias("FLYER_DIAS")).isEqualTo(2);
    }

    @Test
    @DisplayName("una lista vacía o un día de otra campaña: 422, y no cambia nada")
    void diasInvalidos() {
        assertThatThrownBy(() -> ajustes.anunciarDias(campana, List.of())).isInstanceOf(DatoNoProcesableException.class);
        assertThatThrownBy(() -> ajustes.anunciarDias(campana, List.of(sabado.getId(), UUID.randomUUID())))
                .isInstanceOf(DatoNoProcesableException.class)
                .hasMessageContaining("no son de la campaña");
        assertThat(flyers.findById(campana)).isEmpty();
        assertThat(auditorias("FLYER_DIAS")).isZero();
    }

    @Test
    @DisplayName("al cambiar los días se revisan de nuevo las versiones: aparece, se cierra solo y vuelve (T032)")
    void revisaDeNuevo() {
        VersionFlyer v1 = v1QueNombraElSabado();

        // Sin el sábado, la bajada nombra un día que no se anuncia: hallazgo nuevo, y la v1 no entra en uso.
        ajustes.anunciarDias(campana, List.of(viernes.getId()));
        assertThat(de(v1)).singleElement().satisfies(h -> {
            assertThat(h.getEstado()).isEqualTo(HallazgoFlyer.Estado.ABIERTO);
            assertThat(h.getCampo()).isEqualTo("bajada");
        });
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isNull();
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_DIAS' and entidad_id = ?")
                .param(campana).query(String.class).single()).contains("1 hallazgos nuevos");

        // Otra vez todos: el hallazgo deja de aplicar, se cierra solo, y la v1 queda libre y entra en uso.
        ajustes.anunciarDias(campana, null);
        assertThat(de(v1)).singleElement().satisfies(h -> {
            assertThat(h.getEstado()).isEqualTo(HallazgoFlyer.Estado.DESCARTADO);
            assertThat(h.getDescartadoPor()).isEqualTo(RevisionDeNuevo.SISTEMA);
            assertThat(h.getMotivoDescarte()).isEqualTo("Ya no aplica: cambiaron los días anunciados");
        });
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(v1.getId());

        // Sin el sábado de nuevo: lo que cerró el sistema vuelve a abrirse. La v1 sigue en uso, bloqueada.
        ajustes.anunciarDias(campana, List.of(viernes.getId()));
        assertThat(de(v1)).hasSize(2).filteredOn(h -> h.getEstado() == HallazgoFlyer.Estado.ABIERTO).hasSize(1);
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(v1.getId());
        assertThat(hallazgos.bloqueada(v1.getId())).isTrue();
    }

    @Test
    @DisplayName("lo que descartó una persona se respeta al volver a revisar")
    void respetaLoDescartado() {
        VersionFlyer v1 = v1QueNombraElSabado();
        ajustes.anunciarDias(campana, List.of(viernes.getId()));
        HallazgoFlyer h = de(v1).getFirst();
        h.descartar("Es la fecha del cierre de inscripción", "Ana Torres", reloj.instant());
        hallazgos.save(h);

        ajustes.anunciarDias(campana, List.of(viernes.getId(), domingo.getId()));

        assertThat(de(v1)).singleElement().satisfies(x -> {
            assertThat(x.getEstado()).isEqualTo(HallazgoFlyer.Estado.DESCARTADO);
            assertThat(x.getDescartadoPor()).isEqualTo("Ana Torres");
        });
    }

    @Test
    @DisplayName("el ponente: se pone, repetirlo no deja rastro, en blanco se quita")
    void ponente() {
        assertThat(ajustes.cambiarPonente(campana, "  Ana Torres ").getNombrePonente()).isEqualTo("Ana Torres");
        ajustes.cambiarPonente(campana, "Ana Torres");
        assertThat(auditorias("FLYER_PONENTE")).isEqualTo(1);

        assertThat(ajustes.cambiarPonente(campana, " ").getNombrePonente()).isNull();
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_PONENTE' and entidad_id = ?")
                .param(campana).query(String.class).list()).containsExactlyInAnyOrder("Ana Torres", "quitado");
    }

    @Test
    @DisplayName("un ponente con teléfono, correo, @usuario o enlace, o de más de 60 caracteres: 422")
    void ponenteInvalido() {
        for (String nombre : List.of("Ana Torres 987 654 321", "ana@renaser.pe", "Ana @anatorres", "Ana www.ana.pe",
                "A".repeat(61))) {
            assertThatThrownBy(() -> ajustes.cambiarPonente(campana, nombre))
                    .as(nombre).isInstanceOf(DatoNoProcesableException.class);
        }
        assertThat(ajustes.cambiarPonente(campana, "A".repeat(60)).getNombrePonente()).hasSize(60);
    }

    @Test
    @DisplayName("archivada: 409 en los dos; una campaña que no existe: 404")
    void archivada() {
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThatThrownBy(() -> ajustes.anunciarDias(campana, null)).isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> ajustes.cambiarPonente(campana, "Ana")).isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> ajustes.cambiarPonente(UUID.randomUUID(), "Ana"))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }
}
