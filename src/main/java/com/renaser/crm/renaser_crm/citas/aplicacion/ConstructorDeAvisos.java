package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Arma el envío de un aviso <b>en el momento de enviarlo</b> (spec 040, FR-21 a FR-23): así cambiar el enlace de la agenda llega a los avisos que aún
 * no salieron. Variables fijas de las plantillas: {@code {{1}}} nombre (o «hola»), {@code {{2}}} fecha y hora local, {@code {{3}}} responsable y
 * {@code {{4}}} enlace (o «te lo enviamos antes»). Origen {@code AGENDA}: el bot aplica baja, ventana, horario de contacto y plantillas aprobadas.
 *
 * <p>Por chat (ventana abierta) la confirmación y la preparación inmediata salen como texto libre de la agenda; el resto, como plantilla aprobada,
 * porque no se sabe si la ventana sigue abierta. Los textos por defecto son neutros y la agenda los reemplaza por los suyos.
 */
@Component
public class ConstructorDeAvisos {

    public static final String SIN_ENLACE = "te lo enviamos antes";
    public static final String SALUDO = "hola";
    static final String TEXTO_CONFIRMACION = "Tu cita quedó agendada: {fecha}, con {responsable} ({duracion} min). {enlace}";

    /** Lo que sale, o por qué no puede salir. */
    public record Armado(PeticionEnvio peticion, String omitir) {
    }

    public Armado armar(Agenda a, Cita c, AvisoDeCita aviso) {
        if (a.cuentaId() == null) return new Armado(null, "agenda_sin_numero");
        ZonedDateTime local = c.inicio().atZone(a.zonaId());
        String fecha = FormatoParaPersonas.fecha(local.toLocalDate()) + ", " + FormatoParaPersonas.hora(local.toLocalTime());
        String nombre = c.nombre() == null || c.nombre().isBlank() ? SALUDO : c.nombre();
        String enlace = a.enlaceVideollamada() == null ? SIN_ENLACE : a.enlaceVideollamada();
        String clave = "cita-aviso:" + aviso.id();
        var vence = aviso.tipo() == TipoDeAviso.REAGENDAR ? null : c.inicio();
        boolean porChat = c.origen() == OrigenDeCita.BOT;
        if (aviso.tipo() == TipoDeAviso.CONFIRMACION && porChat) {
            return texto(a, c, aviso, clave, textoConfirmacion(a, c, fecha, enlace), vence);
        }
        if (aviso.tipo() == TipoDeAviso.PREPARACION && porChat && a.preparacionMinAntes() == null) {
            return texto(a, c, aviso, clave, a.textoPreparacion(), vence);
        }
        String plantilla = a.plantilla(aviso.tipo());
        if (plantilla == null) return new Armado(null, "plantilla_sin_nombre");
        List<String> params = switch (aviso.tipo()) {
            case PREPARACION -> List.of(nombre, a.textoPreparacion() == null ? "" : a.textoPreparacion().replaceAll("\\s+", " "));
            case REAGENDAR -> List.of(nombre, fecha);
            default -> List.of(nombre, fecha, a.responsable(), enlace);
        };
        List<String> botones = aviso.tipo() == TipoDeAviso.PREPARACION ? List.of() : List.of("CITA_REAGENDAR:" + c.id());
        return new Armado(new PeticionEnvio(null, c.telefono(), PeticionEnvio.Tipo.PLANTILLA, plantilla, params, null, null, null, null,
                OrigenEnvio.AGENDA, clave, aviso.enviarEn(), null, botones, a.cuentaId(), vence), null);
    }

    private Armado texto(Agenda a, Cita c, AvisoDeCita aviso, String clave, String texto, java.time.Instant vence) {
        if (texto == null || texto.isBlank()) return new Armado(null, "texto_vacio");
        return new Armado(new PeticionEnvio(null, c.telefono(), PeticionEnvio.Tipo.TEXTO, null, null, null, null, texto, null,
                OrigenEnvio.AGENDA, clave, aviso.enviarEn(), null, List.of(), a.cuentaId(), vence), null);
    }

    /** El texto libre de la confirmación: el de la agenda o el neutro, con {@code {nombre}}, {@code {fecha}}, {@code {responsable}}, {@code {duracion}} y {@code {enlace}}. */
    public String textoConfirmacion(Agenda a, Cita c, String fecha, String enlace) {
        String base = Optional.ofNullable(a.textos().get(TipoDeAviso.CONFIRMACION.clave())).filter(s -> !s.isBlank()).orElse(TEXTO_CONFIRMACION);
        return base.replace("{nombre}", c.nombre() == null ? "" : c.nombre()).replace("{fecha}", fecha)
                .replace("{responsable}", a.responsable()).replace("{duracion}", String.valueOf(a.duracionMin()))
                .replace("{enlace}", enlace).strip();
    }

    /** Para la respuesta del bot al agendar por chat: el mismo texto que saldría como confirmación. */
    public String textoDeConfirmacion(Agenda a, Cita c) {
        ZonedDateTime local = c.inicio().atZone(a.zonaId());
        return textoConfirmacion(a, c, FormatoParaPersonas.fecha(local.toLocalDate()) + ", " + FormatoParaPersonas.hora(local.toLocalTime()),
                a.enlaceVideollamada() == null ? SIN_ENLACE : a.enlaceVideollamada());
    }

    public String horaLocal(Agenda a, Cita c) {
        return horaLocal(a, c.inicio());
    }

    public String horaLocal(Agenda a, java.time.Instant inicio) {
        ZonedDateTime local = inicio.atZone(a.zonaId());
        return FormatoParaPersonas.fecha(local.toLocalDate()) + ", " + FormatoParaPersonas.hora(local.toLocalTime());
    }
}
