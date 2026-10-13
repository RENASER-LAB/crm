package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

/**
 * Las entidades del flyer (specs/003, T008–T011 y T055; specs/005, T016) contra V21, V22 y V24 reales,
 * en H2: se guardan y se leen con sus reglas, y el contenido de una versión no se puede sobrescribir.
 */
class EntidadesFlyerIT extends PruebaDeIntegracion {

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    @Autowired
    private UsoIaRepository usos;

    @Autowired
    private MensajeFlyerRepository mensajes;

    @Autowired
    private MaquetacionFlyerRepository maquetaciones;

    private UUID campana;
    private Instant ahora;

    @BeforeEach
    void preparar() {
        ahora = reloj.instant().truncatedTo(ChronoUnit.MILLIS);
        Evento evento = crearEvento("flyers-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado 26', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
    }

    private VersionFlyer nuevaVersion(String contenido) {
        return versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, versiones.siguienteNumero(campana),
                VersionFlyer.Angulo.ESPEJO, contenido, "Persona mirando a cámara", false, null, UUID.randomUUID(), ahora));
    }

    @Test
    @DisplayName("versión: el número sigue en la campaña y la petición repetida encuentra la misma")
    void numeroYPeticion() {
        assertThat(versiones.siguienteNumero(campana)).isEqualTo(1);
        VersionFlyer v1 = nuevaVersion("{\"titular\":\"uno\"}");
        assertThat(versiones.siguienteNumero(campana)).isEqualTo(2);
        nuevaVersion("{\"titular\":\"dos\"}");

        assertThat(versiones.findByCampanaIdAndIdPeticion(campana, v1.getIdPeticion())).map(VersionFlyer::getId)
                .contains(v1.getId());
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).extracting(VersionFlyer::getNumero)
                .containsExactly(2, 1);
        assertThat(versiones.findByIdAndCampanaId(v1.getId(), UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("versión: la valoración se guarda, el contenido no se sobrescribe aunque se fuerce")
    void contenidoInmutable() throws Exception {
        VersionFlyer guardada = nuevaVersion("{\"titular\":\"original\"}");

        VersionFlyer leida = versiones.findById(guardada.getId()).orElseThrow();
        Field contenido = VersionFlyer.class.getDeclaredField("contenido");
        contenido.setAccessible(true);
        contenido.set(leida, "{\"titular\":\"cambiado a la fuerza\"}");
        leida.valorar(VersionFlyer.Veredicto.NO_SIRVE, "Muy genérico", ahora);
        versiones.save(leida);

        VersionFlyer otraVez = versiones.findById(guardada.getId()).orElseThrow();
        assertThat(otraVez.getContenido()).isEqualTo("{\"titular\":\"original\"}");
        assertThat(otraVez.getVeredicto()).isEqualTo(VersionFlyer.Veredicto.NO_SIRVE);
        assertThat(otraVez.getMotivoValoracion()).isEqualTo("Muy genérico");
        assertThat(versiones.findByCampanaIdAndVeredictoOrderByNumeroDesc(campana, VersionFlyer.Veredicto.NO_SIRVE))
                .extracting(VersionFlyer::getId).containsExactly(guardada.getId());
    }

    @Test
    @DisplayName("flyer: se guarda con su versión en uso, sus días como JSON, la foto y el foco")
    void flyer() {
        VersionFlyer v1 = nuevaVersion("{}");
        UUID dia = UUID.randomUUID();
        Flyer flyer = new Flyer(campana, ahora);
        flyer.ponerEnUso(v1.getId(), ahora);
        flyer.anunciarDias(List.of(dia), ahora);
        flyer.ponerFoto("campanas/" + campana + "/flyer/foto-0123456789abcdef.webp", "image/webp", 2_000_000, ahora);
        flyer.enfocar(Flyer.Foco.IZQUIERDA, ahora);
        flyers.save(flyer);

        Flyer leido = flyers.findById(campana).orElseThrow();
        assertThat(leido.getVersionEnUsoId()).isEqualTo(v1.getId());
        assertThat(leido.getDiasAnunciados()).containsExactly(dia);
        assertThat(leido.getFotoTipo()).isEqualTo("image/webp");
        assertThat(leido.getFotoFoco()).isEqualTo(Flyer.Foco.IZQUIERDA);
        assertThat(jdbc.sql("select dias_anunciados from crm.flyer where campana_id = ?").param(campana)
                .query(String.class).single()).isEqualTo("[\"" + dia + "\"]");

        leido.anunciarDias(null, ahora);
        flyers.save(leido);
        assertThat(flyers.findById(campana).orElseThrow().getDiasAnunciados()).isNull();
    }

    @Test
    @DisplayName("hallazgos: los bloqueantes primero, y descartar desbloquea la versión")
    void hallazgos() {
        VersionFlyer v = nuevaVersion("{}");
        hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v.getId(), Hallazgo.Tipo.OTRO, Hallazgo.Severidad.AVISO,
                Hallazgo.Origen.DETERMINISTA, "bajada", "algo", null));
        HallazgoFlyer fecha = hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v.getId(),
                Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO, Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.DETERMINISTA,
                "pie", "domingo 27", "sábado 26 de setiembre"));

        assertThat(hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v.getId()))
                .extracting(HallazgoFlyer::getSeveridad)
                .containsExactly(Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Severidad.AVISO);
        assertThat(hallazgos.bloqueada(v.getId())).isTrue();

        HallazgoFlyer leido = hallazgos.findById(fecha.getId()).orElseThrow();
        leido.descartar("Es la fecha límite de inscripción", "consola", ahora);
        hallazgos.save(leido);
        assertThat(hallazgos.bloqueada(v.getId())).isFalse();
        assertThat(hallazgos.findByVersionIdIn(List.of(v.getId()))).hasSize(2);
    }

    @Test
    @DisplayName("uso de IA: sin costos conocidos la suma es nula, nunca 0; los desconocidos se cuentan aparte")
    void costos() {
        assertThat(usos.costoConocido(campana)).isNull();

        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, null, UsoIa.Tipo.TEXTO_FLYER, "modelo-sin-tarifa",
                1200, null, 300, null, ahora));
        assertThat(usos.costoConocido(campana)).isNull();
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(1);

        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, null, UsoIa.Tipo.TEXTO_FLYER, "deepseek-flash",
                1200, 800, 300, new BigDecimal("0.004200"), ahora));
        usos.save(new UsoIa(Uuid7.nuevo(reloj), campana, null, UsoIa.Tipo.FONDO_FLYER, "imagenes",
                null, null, null, new BigDecimal("0.001000"), ahora));
        assertThat(usos.costoConocido(campana)).isEqualByComparingTo("0.005200");
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(1);
        assertThat(usos.countByCampanaId(campana)).isEqualTo(3);
    }

    @Test
    @DisplayName("V22: la versión guarda su diseño y si salió del chat; el flyer, el rol, los cupos y la modalidad")
    void disenoYDetalles() {
        VersionFlyer dorada = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, versiones.siguienteNumero(campana),
                VersionFlyer.Angulo.RECUPERA, VersionFlyer.Diseno.DORADO, "{}", null, false, null, UUID.randomUUID(), ahora));
        VersionFlyer delChat = versiones.save(VersionFlyer.delChat(Uuid7.nuevo(reloj), campana,
                versiones.siguienteNumero(campana), VersionFlyer.Angulo.RECUPERA, VersionFlyer.Diseno.DORADO, "{}",
                null, null, UUID.randomUUID(), ahora));

        VersionFlyer leida = versiones.findById(delChat.getId()).orElseThrow();
        assertThat(leida.getDiseno()).isEqualTo(VersionFlyer.Diseno.DORADO);
        assertThat(leida.isDesdeChat()).isTrue();
        assertThat(leida.getVersionBaseId()).isNull();
        assertThat(versiones.findById(dorada.getId()).orElseThrow().isDesdeChat()).isFalse();
        // Las de siempre, sin diseño explícito, quedan editoriales.
        assertThat(nuevaVersion("{}").getDiseno()).isEqualTo(VersionFlyer.Diseno.EDITORIAL);

        Flyer flyer = new Flyer(campana, ahora);
        flyer.cambiarDetalles("Arquitecta de empresarios y creadores", 30, Flyer.Modalidad.PRESENCIAL, ahora);
        flyers.save(flyer);
        Flyer leido = flyers.findById(campana).orElseThrow();
        assertThat(leido.getRolPonente()).isEqualTo("Arquitecta de empresarios y creadores");
        assertThat(leido.getCupos()).isEqualTo(30);
        assertThat(leido.getModalidad()).isEqualTo(Flyer.Modalidad.PRESENCIAL);
    }

    @Test
    @DisplayName("V22: la conversación pone cada respuesta tras su pregunta aunque tengan la misma hora; la petición encuentra el mensaje")
    void conversacion() {
        VersionFlyer base = nuevaVersion("{}");
        VersionFlyer nueva = nuevaVersion("{\"titular\":\"corto\"}");
        UUID peticion = UUID.randomUUID();
        MensajeFlyer pregunta = mensajes.save(MensajeFlyer.dePersona(Uuid7.nuevo(reloj), campana,
                "Haz el titular más corto", base.getId(), peticion, "consola", ahora));
        MensajeFlyer respuesta = mensajes.save(MensajeFlyer.delAgente(Uuid7.nuevo(reloj), pregunta,
                MensajeFlyer.Tipo.CAMBIO, "Listo: lo acorté.", nueva.getId(), ahora));
        MensajeFlyer otra = mensajes.save(MensajeFlyer.dePersona(Uuid7.nuevo(reloj), campana,
                "¿Qué te parece?", nueva.getId(), UUID.randomUUID(), "consola", ahora.plusSeconds(30)));

        // La pregunta y su respuesta tienen la misma hora: el orden sale de en_respuesta_a.
        assertThat(mensajes.conversacion(campana)).extracting(MensajeFlyer::getId)
                .containsExactly(pregunta.getId(), respuesta.getId(), otra.getId());
        assertThat(mensajes.findByCampanaIdAndIdPeticion(campana, peticion)).map(MensajeFlyer::getId)
                .contains(pregunta.getId());
        assertThat(mensajes.findByEnRespuestaA(pregunta.getId())).map(MensajeFlyer::getVersionCreadaId)
                .contains(nueva.getId());
        assertThat(mensajes.findByEnRespuestaA(otra.getId())).isEmpty();
        assertThat(mensajes.findById(respuesta.getId()).orElseThrow().getTipo()).isEqualTo(MensajeFlyer.Tipo.CAMBIO);
    }

    @Test
    @DisplayName("V24: la maquetación se guarda y se actualiza, la revisión sube con cada guardado y la descarga no la sube")
    void maquetacion() {
        VersionFlyer v = nuevaVersion("{\"titular\":\"original\"}");
        MaquetacionFlyer nueva = maquetaciones.save(MaquetacionFlyer.guardada(Uuid7.nuevo(reloj), campana, v.getId(),
                MaquetacionFlyer.Formato.HISTORIA, "{\"titular\":{\"x\":96}}", null, "huella-1", "Andy", ahora));
        assertThat(nueva.getRevision()).isEqualTo(1);

        MaquetacionFlyer leida = maquetaciones.findByVersionIdAndFormato(v.getId(), MaquetacionFlyer.Formato.HISTORIA)
                .orElseThrow();
        assertThat(leida.getBloques()).isEqualTo("{\"titular\":{\"x\":96}}");
        assertThat(leida.getActualizadoPor()).isEqualTo("Andy");
        assertThat(leida.getDescargadaRevision()).isNull();
        assertThat(leida.cambiadaTrasDescargar()).isFalse();

        leida.guardar("{\"titular\":{\"x\":120}}", "#14110d", "huella-2", "consola", ahora.plusSeconds(5));
        MaquetacionFlyer guardada = maquetaciones.save(leida);
        assertThat(guardada.getRevision()).isEqualTo(2);

        MaquetacionFlyer descargada = maquetaciones.findById(nueva.getId()).orElseThrow();
        descargada.marcarDescarga(ahora.plusSeconds(10));
        descargada = maquetaciones.save(descargada);
        assertThat(descargada.getRevision()).isEqualTo(2);
        assertThat(descargada.getDescargadaRevision()).isEqualTo(2);
        assertThat(descargada.cambiadaTrasDescargar()).isFalse();

        MaquetacionFlyer otraVez = maquetaciones.findById(nueva.getId()).orElseThrow();
        otraVez.guardar("{}", null, "huella-3", "consola", ahora.plusSeconds(15));
        otraVez = maquetaciones.save(otraVez);
        assertThat(otraVez.getRevision()).isEqualTo(3);
        assertThat(otraVez.cambiadaTrasDescargar()).isTrue();
        assertThat(jdbc.sql("select revision || ' ' || descargada_revision || ' ' || bloques from crm.flyer_maquetacion where id = ?")
                .param(nueva.getId()).query(String.class).single()).isEqualTo("3 2 {}");
        // Una descarga sin fila previa la crea en la revisión 0, sin ajustes.
        MaquetacionFlyer vacia = maquetaciones.save(MaquetacionFlyer.delDiseno(Uuid7.nuevo(reloj), campana, v.getId(),
                MaquetacionFlyer.Formato.CUADRADO, "vacia", "consola", ahora));
        assertThat(vacia.getRevision()).isZero();
        assertThat(maquetaciones.findByVersionIdIn(List.of(v.getId()))).extracting(MaquetacionFlyer::getFormato)
                .containsExactlyInAnyOrder(MaquetacionFlyer.Formato.HISTORIA, MaquetacionFlyer.Formato.CUADRADO);
        // flyer_version sigue sin poder cambiarse: guardar la maquetación no la toca.
        assertThat(versiones.findById(v.getId()).orElseThrow().getContenido()).isEqualTo("{\"titular\":\"original\"}");
    }

    @Test
    @DisplayName("V24: dos guardados sobre la misma revisión no se pisan; el segundo choca (@Version)")
    void maquetacionConcurrente() {
        VersionFlyer v = nuevaVersion("{}");
        MaquetacionFlyer m = maquetaciones.save(MaquetacionFlyer.guardada(Uuid7.nuevo(reloj), campana, v.getId(),
                MaquetacionFlyer.Formato.VERTICAL, "{}", null, "h", "consola", ahora));
        MaquetacionFlyer una = maquetaciones.findById(m.getId()).orElseThrow();
        MaquetacionFlyer otra = maquetaciones.findById(m.getId()).orElseThrow();

        una.guardar("{\"pie\":{\"x\":1}}", null, "h1", "Andy", ahora);
        maquetaciones.save(una);
        otra.guardar("{\"pie\":{\"x\":2}}", null, "h2", "Ana", ahora);

        assertThatThrownBy(() -> maquetaciones.save(otra)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(maquetaciones.findById(m.getId()).orElseThrow().getActualizadoPor()).isEqualTo("Andy");
    }
}
