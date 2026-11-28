package com.renaser.crm.renaser_crm.citas.infraestructura;

import com.renaser.crm.renaser_crm.citas.aplicacion.ConstructorDeAvisos;
import com.renaser.crm.renaser_crm.citas.aplicacion.RepositorioDeCitas;
import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita.Estado;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Entrega los avisos de las citas que ya vencieron (spec 040, FR-21 a FR-23, FR-30 y FR-53): cada tanto toma los {@code cita_aviso}
 * {@code PENDIENTE} con {@code enviar_en <= ahora} y los entrega al bot por la ruta del número ({@link RutaDeSalida}, origen {@code AGENDA}), que
 * decide baja, ventana de 24 h, horario de contacto, topes y plantilla aprobada. <b>No pasa por el gate del CRM</b> (que solo conoce asistentes):
 * la autorización de trámite la acredita la credencial del CRM en el bot.
 *
 * <p>Cada aviso queda con su resultado: {@code ENVIADO} (el bot lo aceptó o lo dejó en su cola), {@code OMITIDO} con el motivo del bot, o sigue
 * {@code PENDIENTE} y se reintenta con espera creciente; uno que ya no puede llegar antes de la cita queda {@code OMITIDO vencido}. La clave de cada
 * envío es estable ({@code cita-aviso:<id>}): un reinicio o un reintento no lo duplica.
 */
@Component
public class EnvioDeAvisos {

    private static final Logger log = LoggerFactory.getLogger(EnvioDeAvisos.class);
    static final int LOTE = 50;

    private final RepositorioDeCitas repositorio;
    private final ConstructorDeAvisos constructor;
    private final ObjectProvider<RutaDeSalida> ruta;
    private final JdbcClient jdbc;
    private final Clock reloj;

    public EnvioDeAvisos(RepositorioDeCitas repositorio, ConstructorDeAvisos constructor, ObjectProvider<RutaDeSalida> ruta, JdbcClient jdbc,
                         Clock reloj) {
        this.repositorio = repositorio;
        this.constructor = constructor;
        this.ruta = ruta;
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    /** Un barrido: devuelve cuántos avisos cambiaron de estado. */
    public int procesar() {
        int cambios = 0;
        for (AvisoDeCita aviso : repositorio.pendientesHasta(reloj.instant(), LOTE)) {
            try {
                if (entregar(aviso)) cambios++;
            } catch (RuntimeException e) {
                log.warn("cita.aviso.error aviso={} causa={}", aviso.id(), e.getClass().getSimpleName());
            }
        }
        return cambios;
    }

    private boolean entregar(AvisoDeCita aviso) {
        Instant ahora = reloj.instant();
        Cita cita = repositorio.cita(aviso.citaId()).orElse(null);
        if (cita == null) return cerrar(aviso, Estado.CANCELADO, "cita_inexistente");
        Agenda agenda = repositorio.agenda(cita.agendaId()).orElseThrow();
        boolean reagendar = aviso.tipo() == TipoDeAviso.REAGENDAR;
        if (!reagendar && cita.estado() != EstadoDeCita.AGENDADA) return cerrar(aviso, Estado.CANCELADO, "cita_no_agendada");
        if (!reagendar && !ahora.isBefore(cita.inicio())) return cerrar(aviso, Estado.OMITIDO, "vencido");
        if (jdbc.sql("select count(*) from crm.supresion_global where telefono_normalizado = ?").param(cita.telefono()).query(Long.class)
                .single() > 0) return cerrar(aviso, Estado.OMITIDO, "baja");
        var armado = constructor.armar(agenda, cita, aviso);
        if (armado.peticion() == null) return cerrar(aviso, Estado.OMITIDO, armado.omitir());
        RutaDeSalida salida = ruta.getIfAvailable();
        if (salida == null) return reintentar(aviso, cita, agenda, "conversacion_no_configurada");
        RutaDeSalida.Delegado d = salida.delegar(armado.peticion());
        log.info("cita.aviso tipo={} estado={} telefono={}", aviso.tipo(), d.estado(), Telefonos.enmascarar(cita.telefono()));
        return switch (d.estado()) {
            case ENVIADO -> cerrar(aviso, Estado.ENVIADO, null);
            // El bot lo aceptó y lo dejó en su cola (su calendario decide cuándo): ya no es cosa del CRM y su vigencia termina con la cita.
            case DIFERIDO -> d.motivo() != null && d.motivo().startsWith("delegado_") ? cerrar(aviso, Estado.ENVIADO, d.motivo())
                    : reintentar(aviso, cita, agenda, d.motivo());
            case SUPRIMIDO -> cerrar(aviso, Estado.OMITIDO, "baja");
            case RECHAZADO, FALLIDO -> cerrar(aviso, Estado.OMITIDO, d.motivo() == null ? d.estado().name().toLowerCase() : d.motivo());
        };
    }

    private boolean cerrar(AvisoDeCita aviso, Estado estado, String motivo) {
        repositorio.marcarAviso(aviso.id(), estado, motivo, aviso.intentos() + 1, estado == Estado.ENVIADO ? reloj.instant() : null,
                aviso.enviarEn());
        return true;
    }

    /** El bot no está o difiere: espera creciente (1, 2, 4… hasta 30 min); si ya no llega antes de la cita, {@code OMITIDO vencido} (FR-22). */
    private boolean reintentar(AvisoDeCita aviso, Cita cita, Agenda agenda, String motivo) {
        Instant ahora = reloj.instant();
        int intentos = aviso.intentos() + 1;
        Instant proximo = ahora.plus(Duration.ofMinutes(Math.min(30, 1L << Math.min(intentos, 5))));
        if (aviso.tipo() != TipoDeAviso.REAGENDAR && !proximo.isBefore(cita.inicio())) {
            repositorio.marcarAviso(aviso.id(), Estado.OMITIDO, "vencido", intentos, null, aviso.enviarEn());
        } else {
            repositorio.marcarAviso(aviso.id(), Estado.PENDIENTE, motivo, intentos, null, proximo);
        }
        return true;
    }
}
