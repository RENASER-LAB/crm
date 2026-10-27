package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Fuente;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;

/**
 * De dónde viene quien escribe (FR-026), contra la base: código → atribución → registro próximo →
 * interesado con campaña → recorrido de las últimas 24 h. Corta en la primera que encuentra.
 */
class OrigenDelContactoDbIT extends PruebaConCampanasEncendidas {

    private static final String TELEFONO = "+51987650301";

    @Autowired private OrigenDelContacto origenes;
    @Autowired private InteresadosSink interesados;
    @Autowired private RecorridoBot recorrido;

    private Evento evento;
    private DiaEvento dia;
    private Campana campana;
    private Variante verde;

    @BeforeEach
    void preparar() {
        evento = crearEvento("origen-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDiaFuturo(evento);
        campana = campana(evento, dia, "Riqueza · Mié 16");
        verde = variante(campana, "Verde");
    }

    @Test
    @DisplayName("es la implementación real del puerto (sustituye a la nula)")
    void eslaReal() {
        assertThat(origenes).isInstanceOf(com.renaser.crm.renaser_crm.campanas.aplicacion.OrigenDelContactoDb.class);
    }

    @Test
    @DisplayName("el código de una variante da campaña, variante, evento y día; el de la campaña, sin variante")
    void porCodigo() {
        Origen porVariante = origenes.resolver(TELEFONO, "Hola, quiero info de Riqueza (c:" + verde.getCodigo() + ")")
                .orElseThrow();
        assertThat(porVariante).isEqualTo(new Origen(evento.getId(), campana.getId(), verde.getId(), dia.getId(),
                false, Fuente.CODIGO));

        Origen porCampana = origenes.resolver(TELEFONO, "Hola (c:" + campana.getCodigo() + ")").orElseThrow();
        assertThat(porCampana.varianteId()).isNull();
        assertThat(porCampana.campanaId()).isEqualTo(campana.getId());
        assertThat(porCampana.fuente()).isEqualTo(Fuente.CODIGO);
    }

    @Test
    @DisplayName("el código en mayúsculas vale igual, y el de una variante archivada también (nunca se pierde un contacto)")
    void mayusculasYArchivada() {
        verde.archivar(reloj.instant());
        variantes.save(verde);

        assertThat(origenes.resolver(TELEFONO, "HOLA (C:" + verde.getCodigo().toUpperCase() + ")"))
                .map(Origen::varianteId).contains(verde.getId());
    }

    @Test
    @DisplayName("un código desconocido es como no traer código: se sigue por el teléfono")
    void codigoDesconocido() {
        assertThat(origenes.resolver(TELEFONO, "Hola (c:zzzzzzzz)")).isEmpty();

        interesados.registrar(TELEFONO, evento.getId(), InteresadosSink.ORIGEN_MENU, InteresadosSink.Temperatura.TIBIO,
                null, campana.getId(), verde.getId());
        assertThat(origenes.resolver(TELEFONO, "Hola (c:zzzzzzzz)")).map(Origen::fuente).contains(Fuente.INTERESADO);
    }

    @Test
    @DisplayName("la atribución gana al registro; sin atribución, el registro en un evento próximo (sin campaña)")
    void atribucionYRegistro() {
        UUID asistente = registrar(evento, dia.getFecha(), TELEFONO);

        Origen registro = origenes.resolver(TELEFONO, "hola").orElseThrow();
        assertThat(registro).isEqualTo(new Origen(evento.getId(), null, null, null, false, Fuente.REGISTRO));

        atribuir(asistente, campana, verde);
        Origen atribucion = origenes.resolver(TELEFONO, "hola").orElseThrow();
        assertThat(atribucion.fuente()).isEqualTo(Fuente.ATRIBUCION);
        assertThat(atribucion.varianteId()).isEqualTo(verde.getId());
        assertThat(atribucion.diaEventoId()).isEqualTo(dia.getId());
    }

    @Test
    @DisplayName("un registro en un evento que ya pasó no cuenta como origen")
    void registroPasado() {
        Evento pasado = crearEvento("pasado-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        DiaEvento ayer = crearDia(pasado, LocalDate.now(zona).minusDays(3), LocalTime.of(9, 0), LocalTime.of(18, 0));
        jdbc.sql("""
                insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)
                values (?, ?, 'Homer', ?, 'REGISTRADO', ?, ?)""")
                .params(UUID.randomUUID(), pasado.getId(), TELEFONO, Timestamp.from(reloj.instant()),
                        Timestamp.from(reloj.instant()))
                .update();

        assertThat(ayer.getFecha()).isBefore(LocalDate.now(zona));
        assertThat(origenes.resolver(TELEFONO, "hola")).isEmpty();
    }

    @Test
    @DisplayName("el recorrido con campaña vale 24 h; más viejo ya no")
    void recorridoDeLasUltimas24h() {
        recorrido.anotar(TELEFONO, evento.getId(), null, RecorridoBot.Paso.CAMPANA_ENTRADA, campana.getId(), verde.getId());
        assertThat(origenes.resolver(TELEFONO, "hola")).map(Origen::fuente).contains(Fuente.RECORRIDO);

        jdbc.sql("update crm.bot_recorrido set creado_en = ? where telefono_normalizado = ?")
                .params(Timestamp.from(reloj.instant().minusSeconds(25 * 3600L)), TELEFONO).update();
        assertThat(origenes.resolver(TELEFONO, "hola")).isEmpty();
    }

    @Test
    @DisplayName("la ruta encendida viaja en el origen")
    void rutaActiva() {
        campana.cambiarRuta(true, reloj.instant());
        campanas.save(campana);

        assertThat(origenes.resolver(TELEFONO, "(c:" + verde.getCodigo() + ")")).map(Origen::rutaActiva).contains(true);
    }

    @Test
    @DisplayName("cliente que repite: su atribución de otro evento no le tapa la campaña por la que llega a este")
    void clienteQueRepiteSeAtribuyeALaCampanaDeEsteEvento() {
        Evento anterior = crearEvento("anterior-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        DiaEvento diaAnterior = crearDiaFuturo(anterior);
        Campana deAntes = campana(anterior, diaAnterior, "Taller de antes");
        atribuir(registrar(anterior, diaAnterior.getFecha(), TELEFONO), deAntes, null);
        // Ahora llega por el enlace de una campaña del evento nuevo (el bot lo anota en su recorrido).
        recorrido.anotar(TELEFONO, evento.getId(), null, RecorridoBot.Paso.CAMPANA_ENTRADA, campana.getId(), verde.getId());

        assertThat(origenes.resolver(TELEFONO, "hola")).map(Origen::campanaId).contains(deAntes.getId());
        Origen enEste = origenes.resolverEnEvento(TELEFONO, evento.getId()).orElseThrow();
        assertThat(enEste.campanaId()).isEqualTo(campana.getId());
        assertThat(enEste.varianteId()).isEqualTo(verde.getId());
        assertThat(enEste.fuente()).isEqualTo(Fuente.RECORRIDO);
        assertThat(origenes.resolverEnEvento(TELEFONO, anterior.getId())).map(Origen::campanaId).contains(deAntes.getId());
        assertThat(origenes.resolverEnEvento(TELEFONO, UUID.randomUUID())).isEmpty();
    }
}
