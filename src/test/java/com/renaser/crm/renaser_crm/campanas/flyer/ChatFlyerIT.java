package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ChatFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.MaquetacionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

/**
 * El chat del flyer con el agente (specs/003, historia 7, T065), con el corrector simulado. La copia
 * de la maquetación de la base, specs/005, T017.
 */
class ChatFlyerIT extends PruebaDeIntegracion {

    @MockitoBean
    private CorrectorFlyer corrector;

    @Autowired
    private ChatFlyer chat;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private MensajeFlyerRepository mensajes;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    @Autowired
    private UsoIaRepository usos;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private ObjectMapper json;

    /** Real; solo la prueba de la copia que falla lo cambia. */
    @MockitoSpyBean
    private MaquetacionesFlyer maquetaciones;

    private static final ContenidoFlyer BASE = new ContenidoFlyer("SESIÓN PRIVADA", "Resuelves lo de todos",
            "y lo tuyo espera", "Una tarde para mirar tus prioridades con calma.", null, null,
            List.of("Un plan para 90 días"), "RESERVA TU LUGAR", null, null);
    private static final RedactorFlyer.Uso USO = new RedactorFlyer.Uso("deepseek-flash", 1200, 800, 300);

    private UUID campana;
    private VersionFlyer v1;
    private Instant ahora;

    @BeforeEach
    void preparar() {
        reset(corrector);
        ahora = reloj.instant();
        Evento evento = crearEvento("chat-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        DiaEvento dia = crearDia(evento, LocalDate.now(zona).plusDays(5), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio Central' where id = ?").param(dia.getId()).update();
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
        jdbc.sql("insert into crm.evento_info (id, evento_id, tipo, texto, orden) values (?, ?, 'HORARIO', 'Dura cuatro horas.', 0)")
                .params(UUID.randomUUID(), evento.getId()).update();
        v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.RECUPERA,
                VersionFlyer.Diseno.DORADO, json.writeValueAsString(BASE), "Retrato con luz natural", false, null,
                UUID.randomUUID(), ahora));
    }

    private void ponerEnUso(VersionFlyer v) {
        Flyer f = flyers.findById(campana).orElseGet(() -> new Flyer(campana, ahora));
        f.ponerEnUso(v.getId(), ahora);
        flyers.save(f);
    }

    private static CorrectorFlyer.Resultado cambio(String titular, String bajada) {
        return new CorrectorFlyer.Resultado(true, null, CorrectorFlyer.Tipo.CAMBIO, "Acorté el titular.",
                new RedactorFlyer.Borrador(BASE.antetitulo(), titular, BASE.titularAcento(), bajada, null, null,
                        BASE.puntos(), BASE.accion(), null, null),
                null, null, USO, true);
    }

    private void responde(CorrectorFlyer.Resultado r) {
        doAnswer(inv -> r).when(corrector).corregir(any());
    }

    private long auditadas() {
        return jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_CHAT' and entidad_id = ?")
                .param(campana).query(Long.class).single();
    }

    @Test
    @DisplayName("un cambio crea una versión de IA desde el chat, con el ángulo y el diseño de la base, y guarda la pareja")
    void cambio() {
        responde(cambio("Resuelves todo", BASE.bajada()));
        UUID peticion = UUID.randomUUID();

        ChatFlyer.Pareja p = chat.enviar(campana, peticion, v1.getId(), "  Haz el titular más corto ", "Andy");

        assertThat(p.nueva()).isTrue();
        assertThat(p.enUso()).isFalse();
        VersionFlyer v = p.version();
        assertThat(v.getNumero()).isEqualTo(2);
        assertThat(v.getOrigen()).isEqualTo(VersionFlyer.Origen.IA);
        assertThat(v.isDesdeChat()).isTrue();
        assertThat(v.getAngulo()).isEqualTo(VersionFlyer.Angulo.RECUPERA);
        assertThat(v.getDiseno()).isEqualTo(VersionFlyer.Diseno.DORADO);
        assertThat(v.getIdPeticion()).isEqualTo(peticion);
        assertThat(v.getVersionBaseId()).isNull();
        assertThat(v.getFotoIdeal()).isEqualTo("Retrato con luz natural");
        assertThat(v.getContenido()).contains("\"titular\":\"Resuelves todo\"");

        assertThat(mensajes.conversacion(campana)).extracting(MensajeFlyer::getAutor, MensajeFlyer::getTexto,
                        MensajeFlyer::getTipo, MensajeFlyer::getVersionCreadaId)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(MensajeFlyer.Autor.PERSONA, "Haz el titular más corto", null, null),
                        org.assertj.core.groups.Tuple.tuple(MensajeFlyer.Autor.AGENTE, "Acorté el titular.",
                                MensajeFlyer.Tipo.CAMBIO, v.getId()));
        assertThat(p.persona().getActor()).isEqualTo("Andy");
        assertThat(usos.costoDeVersion(v.getId())).isNotNull().isPositive();
        assertThat(auditadas()).isEqualTo(1);

        // Al agente le llega la versión que se ve, con el contexto de la campaña.
        ArgumentCaptor<CorrectorFlyer.Peticion> pedida = ArgumentCaptor.forClass(CorrectorFlyer.Peticion.class);
        verify(corrector).corregir(pedida.capture());
        CorrectorFlyer.Peticion pp = pedida.getValue();
        assertThat(pp.angulo()).isEqualTo(VersionFlyer.Angulo.RECUPERA);
        assertThat(pp.contenido()).isEqualTo(BASE);
        assertThat(pp.instruccion()).isEqualTo("Haz el titular más corto");
        assertThat(pp.evento().info()).containsExactly("Dura cuatro horas.");
        assertThat(pp.dias()).singleElement().satisfies(d -> assertThat(d.sede()).isEqualTo("Auditorio Central"));
        assertThat(pp.marca().nombre()).isEqualTo("RENASER");
    }

    @Test
    @DisplayName("un cambio sobre la versión en uso la reemplaza si sale sin hallazgos (FR-040)")
    void cambioSobreLaVersionEnUso() {
        ponerEnUso(v1);
        responde(cambio("Resuelves todo", BASE.bajada()));

        ChatFlyer.Pareja p = chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", null);

        assertThat(p.enUso()).isTrue();
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(p.version().getId());
        assertThat(p.persona().getActor()).isEqualTo("consola");
    }

    @Test
    @DisplayName("un cambio con una fecha queda con su hallazgo y no reemplaza a la que está en uso")
    void cambioConUnaFecha() {
        ponerEnUso(v1);
        responde(cambio("Resuelves todo", "Te esperamos el lunes 1 de enero."));

        ChatFlyer.Pareja p = chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Di cuándo es", null);

        assertThat(hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(p.version().getId())).isNotEmpty();
        assertThat(p.enUso()).isFalse();
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("NO_PERMITIDO y RESPUESTA guardan la pareja sin versión, con su uso")
    void sinCambio() {
        responde(new CorrectorFlyer.Resultado(true, null, CorrectorFlyer.Tipo.NO_PERMITIDO,
                "Los cupos se cambian en la pantalla.", null, null, null, USO, true));
        ChatFlyer.Pareja no = chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Pon 10 cupos", null);
        assertThat(no.version()).isNull();
        assertThat(no.agente().getTipo()).isEqualTo(MensajeFlyer.Tipo.NO_PERMITIDO);

        responde(new CorrectorFlyer.Resultado(true, null, CorrectorFlyer.Tipo.RESPUESTA, "Está claro.", null, null,
                null, USO, true));
        ChatFlyer.Pareja respuesta = chat.enviar(campana, UUID.randomUUID(), v1.getId(), "¿Qué te parece?", null);
        assertThat(respuesta.version()).isNull();
        assertThat(respuesta.agente().getTexto()).isEqualTo("Está claro.");

        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
        assertThat(mensajes.conversacion(campana)).hasSize(4);
        assertThat(usos.countByCampanaId(campana)).isEqualTo(2);
        assertThat(auditadas()).isEqualTo(2);
    }

    @Test
    @DisplayName("repetir el envío devuelve lo guardado sin llamar otra vez al agente")
    void repetir() {
        responde(cambio("Resuelves todo", BASE.bajada()));
        UUID peticion = UUID.randomUUID();
        ChatFlyer.Pareja primera = chat.enviar(campana, peticion, v1.getId(), "Más corto", null);

        ChatFlyer.Pareja otra = chat.enviar(campana, peticion, v1.getId(), "Más corto", null);

        assertThat(otra.nueva()).isFalse();
        assertThat(otra.version().getId()).isEqualTo(primera.version().getId());
        assertThat(otra.agente().getId()).isEqualTo(primera.agente().getId());
        verify(corrector, times(1)).corregir(any());
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);
    }

    @Test
    @DisplayName("sin respuesta del agente: 503 y no se guarda ningún mensaje; si la llamada llegó, su uso sí (FR-031)")
    void sinAgente() {
        responde(CorrectorFlyer.Resultado.noDisponible("tiempo_agotado"));
        RedactorNoDisponibleException e = catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", null));
        assertThat(e.motivo()).isEqualTo("tiempo_agotado");
        assertThat(mensajes.conversacion(campana)).isEmpty();
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(1);

        responde(CorrectorFlyer.Resultado.sinLlamada("agente no disponible"));
        assertThat(catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", null))).isNotNull();
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);

        // Un CAMBIO que no cumple FR-002 tampoco se guarda.
        responde(cambio("x".repeat(60), BASE.bajada()));
        assertThat(catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más largo", null)).motivo())
                .contains("no cumplió los límites");
        assertThat(mensajes.conversacion(campana)).isEmpty();
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
    }

    @Test
    @DisplayName("422 con un mensaje vacío o de más de 500 caracteres; 404 con una versión ajena; 409 archivada: sin llamar")
    void errores() {
        assertThat(catchThrowableOfType(DatoNoProcesableException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "   ", null))).isNotNull();
        assertThat(catchThrowableOfType(DatoNoProcesableException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "x".repeat(501), null))).isNotNull();
        assertThat(catchThrowableOfType(RecursoNoEncontradoException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), UUID.randomUUID(), "Más corto", null))).isNotNull();
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThat(catchThrowableOfType(OperacionNoPermitidaException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", null))).isNotNull();
        verify(corrector, never()).corregir(any());
        assertThat(mensajes.conversacion(campana)).isEmpty();
    }

    // ---- specs/005, FR-118: la versión del chat lleva la maquetación de su base

    private void maquetar(MaquetacionFlyer.Formato formato, String bloques) {
        maquetaciones.guardar(campana, v1.getId(), formato, UUID.randomUUID(), 0, json.readTree(bloques), "#14110d", "Andy");
    }

    private List<String> filasDe(UUID version) {
        return jdbc.sql("""
                select formato || ' ' || revision || ' ' || bloques || ' ' || coalesce(fondo, '-') || ' '
                    || coalesce(cast(descargada_revision as varchar), '-')
                from crm.flyer_maquetacion where version_id = ? order by formato""")
                .param(version).query(String.class).list();
    }

    @Test
    @DisplayName("FR-118: un cambio del chat trae la maquetación de su base, con la revisión 1 y sin la descarga; la auditoría lo dice")
    void copiaLaMaquetacion() {
        maquetar(MaquetacionFlyer.Formato.HISTORIA, "{\"titular\":{\"x\":96,\"escala\":1.1}}");
        maquetar(MaquetacionFlyer.Formato.CUADRADO, "{\"tarjeta\":{\"y\":700}}");
        jdbc.sql("update crm.flyer_maquetacion set descargada_en = actualizado_en, descargada_revision = revision where version_id = ?")
                .param(v1.getId()).update();
        responde(cambio("Resuelves todo", BASE.bajada()));

        ChatFlyer.Pareja p = chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", "Andy");

        assertThat(filasDe(p.version().getId())).containsExactly(
                "CUADRADO 1 {\"tarjeta\":{\"y\":700}} #14110d -",
                "HISTORIA 1 {\"titular\":{\"escala\":1.1,\"x\":96}} #14110d -");
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_CHAT' and entidad_id = ?")
                .param(campana).query(String.class).single())
                .isEqualTo("sobre v1 · CAMBIO · v2 · maquetación copiada de v1");
    }

    @Test
    @DisplayName("FR-118: si falla la copia de la maquetación, no nace la versión ni se guarda la conversación")
    void copiaFallida() {
        maquetar(MaquetacionFlyer.Formato.HISTORIA, "{\"titular\":{\"x\":96}}");
        responde(cambio("Resuelves todo", BASE.bajada()));
        doThrow(new IllegalStateException("la copia se cayó")).when(maquetaciones).copiarDeBase(any(), any());

        assertThat(catchThrowableOfType(IllegalStateException.class,
                () -> chat.enviar(campana, UUID.randomUUID(), v1.getId(), "Más corto", null))).hasMessage("la copia se cayó");

        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
        assertThat(mensajes.conversacion(campana)).isEmpty();
        assertThat(auditadas()).isZero();
    }
}
