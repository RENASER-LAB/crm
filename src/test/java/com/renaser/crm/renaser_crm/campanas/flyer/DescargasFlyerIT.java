package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ConsultaFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescargasFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DescargasFlyer.Formato;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.MaquetacionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.ObjectMapper;

/** Registrar una descarga del flyer (specs/003, T033; la marca de la maquetación, specs/005, T019). */
class DescargasFlyerIT extends PruebaDeIntegracion {

    private static final String SIN_FECHAS = """
            {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
            "bajada":"Una tarde para ordenar tus prioridades.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""";

    @Autowired
    private DescargasFlyer descargas;

    @Autowired
    private ConsultaFlyer consulta;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    @Autowired
    private MaquetacionesFlyer maquetaciones;

    @Autowired
    private ObjectMapper json;

    private Evento evento;
    private DiaEvento dia;
    private UUID campana;

    @BeforeEach
    void preparar() {
        evento = crearEvento("descargas-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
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

    private String auditoria(VersionFlyer v) {
        return jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_DESCARGADO' and entidad_id = ?")
                .param(v.getId()).query(String.class).single();
    }

    @Test
    @DisplayName("registra la huella y la hora, y lo audita con la versión y el formato")
    void registra() {
        VersionFlyer v1 = version(1, SIN_FECHAS);

        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.HISTORIA);

        var flyer = flyers.findById(campana).orElseThrow();
        assertThat(flyer.getUltimaDescargaHuella()).isNotBlank();
        assertThat(flyer.getUltimaDescargaEn()).isNotNull();
        assertThat(auditoria(v1)).isEqualTo("v1 · HISTORIA");
        assertThat(consulta.de(campana).datosCambiados()).isFalse();
    }

    @Test
    @DisplayName("si la sede cambia después de descargar, avisa; al descargar otra vez, el aviso se va")
    void datosCambiados() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL);

        jdbc.sql("update crm.dia_evento set sede = 'Hotel Libertador' where id = ?").param(dia.getId()).update();
        assertThat(consulta.de(campana).datosCambiados()).isTrue();

        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL);
        assertThat(consulta.de(campana).datosCambiados()).isFalse();
    }

    @Test
    @DisplayName("con un hallazgo abierto: 409 y no se registra nada")
    void hallazgoAbierto() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.CONTACTO_EN_IMAGEN,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "987 654 321", null));

        assertThatThrownBy(() -> descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.CUADRADO))
                .isInstanceOf(OperacionNoPermitidaException.class)
                .hasMessageContaining("hallazgos abiertos");
        assertThat(flyers.findById(campana).orElseThrow().getUltimaDescargaHuella()).isNull();
    }

    @Test
    @DisplayName("revisa la versión con los días de hoy: si el día de la campaña se movió, 409 y el hallazgo queda guardado (T033)")
    void revisaAlDescargar() {
        String contenido = SIN_FECHAS.replace("Una tarde para ordenar tus prioridades.",
                "Te esperamos el " + FormatoParaPersonas.fecha(dia.getFecha()) + ".");
        VersionFlyer v1 = version(1, contenido);
        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL);

        // Alguien mueve el día de la campaña un día después, fuera del flyer.
        jdbc.sql("update crm.dia_evento set fecha = ? where id = ?").params(dia.getFecha().plusDays(1), dia.getId()).update();

        assertThatThrownBy(() -> descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL))
                .isInstanceOf(OperacionNoPermitidaException.class)
                .hasMessageContaining("1 de ellos nuevos");
        assertThat(hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v1.getId())).singleElement()
                .satisfies(h -> {
                    assertThat(h.getEstado()).isEqualTo(HallazgoFlyer.Estado.ABIERTO);
                    assertThat(h.getCampo()).isEqualTo("bajada");
                });
    }

    @Test
    @DisplayName("días que no caben (dos sedes): 409")
    void diasNoCaben() {
        DiaEvento otro = crearDia(evento, dia.getFecha().plusDays(1), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Hotel' where id = ?").param(otro.getId()).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, otro.getId()).update();
        VersionFlyer v1 = version(1, SIN_FECHAS);

        assertThatThrownBy(() -> descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL))
                .isInstanceOf(OperacionNoPermitidaException.class)
                .hasMessageContaining("no caben");
    }

    @Test
    @DisplayName("una versión que no está en uso también se descarga; archivada y pasada, también")
    void otrasVersionesArchivadaYPasada() {
        version(1, SIN_FECHAS);
        VersionFlyer v2 = version(2, SIN_FECHAS);
        descargas.registrar(campana, UUID.randomUUID(), v2.getId(), Formato.CUADRADO);
        assertThat(auditoria(v2)).isEqualTo("v2 · CUADRADO");

        jdbc.sql("update crm.dia_evento set fecha = ? where id = ?").params(LocalDate.now(zona).minusDays(3), dia.getId()).update();
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        VersionFlyer v3 = version(3, SIN_FECHAS);
        descargas.registrar(campana, UUID.randomUUID(), v3.getId(), Formato.HISTORIA);
        assertThat(auditoria(v3)).isEqualTo("v3 · HISTORIA · campaña pasada");
        assertThat(consulta.de(campana).diasDeLaCampana()).singleElement().satisfies(d -> assertThat(d.terminado()).isTrue());
    }

    @Test
    @DisplayName("una versión de otra campaña, o una campaña que no existe: 404")
    void noExiste() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        assertThatThrownBy(() -> descargas.registrar(campana, UUID.randomUUID(), UUID.randomUUID(), Formato.VERTICAL))
                .isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> descargas.registrar(UUID.randomUUID(), UUID.randomUUID(), v1.getId(), Formato.VERTICAL))
                .isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("la misma descarga dos veces (un reintento, un doble clic): una sola auditoría y sin volver a revisar")
    void idempotente() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        UUID peticion = UUID.randomUUID();

        descargas.registrar(campana, peticion, v1.getId(), Formato.VERTICAL);
        jdbc.sql("update crm.dia_evento set sede = 'Hotel Libertador' where id = ?").param(dia.getId()).update();
        descargas.registrar(campana, peticion, v1.getId(), Formato.VERTICAL);

        assertThat(auditoria(v1)).isEqualTo("v1 · VERTICAL");
        // La segunda no guardó la huella nueva: sigue avisando de que los datos cambiaron.
        assertThat(consulta.de(campana).datosCambiados()).isTrue();
    }

    // ---- specs/005, T019: «cambió después de descargar», por versión y formato (FR-123, R5)

    private String fila(VersionFlyer v, MaquetacionFlyer.Formato formato) {
        return jdbc.sql("""
                select revision || ' ' || bloques || ' ' || coalesce(cast(descargada_revision as varchar), '-')
                    || ' ' || case when descargada_en is null then 'sin-descarga' else 'descargada' end
                from crm.flyer_maquetacion where version_id = ? and formato = ?""")
                .params(v.getId(), formato.name()).query(String.class).optional().orElse("sin fila");
    }

    private void maquetar(VersionFlyer v, MaquetacionFlyer.Formato formato, int revision, String bloques) {
        maquetaciones.guardar(campana, v.getId(), formato, UUID.randomUUID(), revision, json.readTree(bloques), null, "Andy");
    }

    @Test
    @DisplayName("la descarga crea la fila de la maquetación si falta (revisión 0, sin ajustes) y la marca; un guardado después la avisa")
    void marcaLaMaquetacion() {
        VersionFlyer v1 = version(1, SIN_FECHAS);

        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.HISTORIA);

        assertThat(fila(v1, MaquetacionFlyer.Formato.HISTORIA)).isEqualTo("0 {} 0 descargada");
        assertThat(fila(v1, MaquetacionFlyer.Formato.VERTICAL)).isEqualTo("sin fila");
        assertThat(consulta.de(campana).versiones().getFirst().maquetacionCambiada()).isEmpty();

        maquetar(v1, MaquetacionFlyer.Formato.HISTORIA, 0, "{\"titular\":{\"x\":120}}");

        assertThat(consulta.de(campana).versiones().getFirst().maquetacionCambiada())
                .containsExactly(MaquetacionFlyer.Formato.HISTORIA);
        assertThat(consulta.version(campana, v1.getId()).maquetacionCambiada())
                .containsExactly(MaquetacionFlyer.Formato.HISTORIA);

        // Descargar otra vez la pone al día, sin subir la revisión.
        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.HISTORIA);
        assertThat(fila(v1, MaquetacionFlyer.Formato.HISTORIA)).isEqualTo("1 {\"titular\":{\"x\":120}} 1 descargada");
        assertThat(consulta.version(campana, v1.getId()).maquetacionCambiada()).isEmpty();
    }

    @Test
    @DisplayName("una fila guardada antes de descargar no avisa; cada formato se marca por su lado")
    void marcaPorFormato() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        maquetar(v1, MaquetacionFlyer.Formato.VERTICAL, 0, "{\"boton\":{\"x\":10}}");
        maquetar(v1, MaquetacionFlyer.Formato.CUADRADO, 0, "{\"boton\":{\"x\":20}}");
        // Guardada pero nunca descargada: no es «cambió después de descargar».
        assertThat(consulta.version(campana, v1.getId()).maquetacionCambiada()).isEmpty();

        descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.VERTICAL);
        maquetar(v1, MaquetacionFlyer.Formato.VERTICAL, 1, "{\"boton\":{\"x\":11}}");
        maquetar(v1, MaquetacionFlyer.Formato.CUADRADO, 1, "{\"boton\":{\"x\":21}}");

        assertThat(fila(v1, MaquetacionFlyer.Formato.CUADRADO)).isEqualTo("2 {\"boton\":{\"x\":21}} - sin-descarga");
        assertThat(consulta.version(campana, v1.getId()).maquetacionCambiada())
                .containsExactly(MaquetacionFlyer.Formato.VERTICAL);
    }

    @Test
    @DisplayName("una descarga rechazada (409) o repetida no marca la maquetación")
    void rechazadaNoMarca() {
        VersionFlyer v1 = version(1, SIN_FECHAS);
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v1.getId(), Hallazgo.Tipo.CONTACTO_EN_IMAGEN,
                Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA, "pie", "987 654 321", null));
        assertThatThrownBy(() -> descargas.registrar(campana, UUID.randomUUID(), v1.getId(), Formato.CUADRADO))
                .isInstanceOf(OperacionNoPermitidaException.class);
        assertThat(fila(v1, MaquetacionFlyer.Formato.CUADRADO)).isEqualTo("sin fila");

        VersionFlyer v2 = version(2, SIN_FECHAS);
        UUID peticion = UUID.randomUUID();
        descargas.registrar(campana, peticion, v2.getId(), Formato.CUADRADO);
        maquetar(v2, MaquetacionFlyer.Formato.CUADRADO, 0, "{\"boton\":{\"x\":20}}");
        descargas.registrar(campana, peticion, v2.getId(), Formato.CUADRADO);
        assertThat(fila(v2, MaquetacionFlyer.Formato.CUADRADO)).isEqualTo("1 {\"boton\":{\"x\":20}} 0 descargada");
    }
}
