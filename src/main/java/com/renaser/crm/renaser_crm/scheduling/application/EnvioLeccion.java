package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;
import java.util.OptionalInt;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.shared.Variantes;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PendientesDeLeccion;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Envía una lección (spec 044, G5, G6) cuando su fila {@code leccion:<orden>} despierta. Lee la lección <b>ahora</b>: si el equipo la cambió, sale
 * la de hoy; si la quitó, queda {@code SUPRIMIDO}. Cómo sale lo resuelve {@link EnvioDePasoConRespaldo} (libre con la ventana abierta, plantilla de
 * respaldo con la cerrada, sin respaldo {@code SUPRIMIDO}), el mismo de la bienvenida.
 *
 * <p><b>El audio</b> no lleva pie en WhatsApp: con la ventana abierta sale el texto con la pregunta y enseguida el audio; con la cerrada sale la plantilla
 * de aviso y el audio queda {@code pendiente} hasta que la persona responda (FR-21, {@link PendientesDeLeccion}). Todo envío lleva su propósito
 * ({@code LECCION} o {@code PEDIDO_RESUMEN}) para que el bot sepa a qué responde la persona (D-05).
 */
@Component
public class EnvioLeccion {

    /** G9: de 1 a 3 redacciones del recordatorio; a cada persona le toca siempre la misma. Detrás va la pregunta. */
    static final java.util.List<String> RECORDATORIOS = java.util.List.of(
            "Hola, te dejé una pregunta en la lección anterior y me encantaría saber tu respuesta para enviarte la siguiente.",
            "¿Pudiste ver la lección anterior? Cuéntame tu respuesta a esta pregunta y te mando la que sigue.",
            "Te escribo para recordarte la pregunta de la lección anterior: con tu respuesta te envío la siguiente clase.");

    static final String SIN_LECCION = "LECCION_SIN_PASO: la lección cambió o se borró después de programarse";

    private final ObjectProvider<LeccionesDe> lecciones;
    private final ObjectProvider<PendientesDeLeccion> pendientes;
    private final EnvioDePasoConRespaldo pasoConRespaldo;
    private final MensajeriaSaliente mensajeria;
    private final ObjectProvider<AvanceDeLecciones> avance;
    private final Clock reloj;

    public EnvioLeccion(ObjectProvider<LeccionesDe> lecciones, ObjectProvider<PendientesDeLeccion> pendientes,
                        EnvioDePasoConRespaldo pasoConRespaldo, MensajeriaSaliente mensajeria,
                        ObjectProvider<AvanceDeLecciones> avance, Clock reloj) {
        this.avance = avance;
        this.reloj = reloj;
        this.lecciones = lecciones;
        this.pendientes = pendientes;
        this.pasoConRespaldo = pasoConRespaldo;
        this.mensajeria = mensajeria;
    }

    public EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config) {
        OptionalInt orden = AgendaLecciones.orden(fila.getPlantilla());
        LeccionesDe fuente = lecciones.getIfAvailable();
        if (orden.isEmpty() || fuente == null) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_LECCION, null);
        }
        Optional<LeccionesDe.Paso> paso;
        try {
            paso = fuente.paso(contexto.asistenteId(), contexto.evento().id(), orden.getAsInt());
        } catch (RuntimeException e) {
            return pasoConRespaldo.reintentar(fila, "lección ilegible: " + e.getMessage());
        }
        if (paso.isEmpty()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_LECCION, null);
        }
        LeccionesDe.Paso p = paso.get();
        Optional<EnvioEjecutor.Resultado> espera = esperarRespuesta(fila, contexto, config, fuente, p);
        if (espera.isPresent()) {
            return espera.get();
        }
        EnvioEjecutor.Resultado enviada = salir(fila, contexto, config, p);
        if (enviada.estado() == EstadoEnvio.ENVIADO && !"PEDIDO_RESUMEN".equals(p.tipo())) {
            AvanceDeLecciones libro = avance.getIfAvailable();
            if (libro != null) {
                libro.enviada(contexto.asistenteId(), p.orden(), reloj.instant());
            }
        }
        return enviada;
    }

    /**
     * A-03: la lección N&gt;1 sale cuando la persona responde la anterior. Sin respuesta se le recuerda la pregunta una vez y, pasado el plazo, sale la
     * siguiente igual. {@code empty} = nada que esperar (es la primera, es un pedido de resumen que sale por la hora del evento, o no hay cuaderno).
     */
    private Optional<EnvioEjecutor.Resultado> esperarRespuesta(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config,
                                                               LeccionesDe fuente, LeccionesDe.Paso p) {
        AvanceDeLecciones libro = avance.getIfAvailable();
        if (libro == null || "PEDIDO_RESUMEN".equals(p.tipo())) {
            return Optional.empty();
        }
        Optional<LeccionesDe.Paso> anterior = fuente.para(contexto.asistenteId(), contexto.evento().id())
                .flatMap(plan -> plan.pasos().stream().filter(x -> x.orden() < p.orden() && !"PEDIDO_RESUMEN".equals(x.tipo()))
                        .max(Comparator.comparingInt(LeccionesDe.Paso::orden)));
        if (anterior.isEmpty()) {
            return Optional.empty();
        }
        Instant ahora = reloj.instant();
        RitmoDeLecciones.Decision decision = RitmoDeLecciones.decidir(libro.de(contexto.asistenteId(), anterior.get().orden()), ahora,
                fila.getMomentoLogico());
        return switch (decision) {
            case RitmoDeLecciones.Enviar e -> Optional.empty();
            case RitmoDeLecciones.Esperar e -> Optional.of(EnvioEjecutor.Resultado.esperarHasta(
                    "LECCION_ESPERA_RESPUESTA: la lección " + anterior.get().orden() + " aún sin respuesta", e.hasta()));
            case RitmoDeLecciones.Recordar r -> {
                EnvioEjecutor.Resultado recordatorio = recordar(fila, contexto, config, anterior.get());
                if (recordatorio.estado() == EstadoEnvio.DIFERIDO && recordatorio.reintentarEn() == null) {
                    yield Optional.of(recordatorio);   // el calendario de contacto lo retiene: se reintenta igual que cualquier envío
                }
                libro.recordada(contexto.asistenteId(), anterior.get().orden(), ahora);
                yield Optional.of(EnvioEjecutor.Resultado.esperarHasta("LECCION_RECORDATORIO: se le recordó la pregunta de la lección "
                        + anterior.get().orden() + " (" + recordatorio.estado() + ")", r.seguirEn()));
            }
        };
    }

    /** El recordatorio es la pregunta de la lección anterior, como mensaje libre o con la plantilla de esa lección si la ventana cerró. */
    private EnvioEjecutor.Resultado recordar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config, LeccionesDe.Paso anterior) {
        String texto = Variantes.elegir(RECORDATORIOS, contexto.asistenteId() + ":recordatorio:" + anterior.orden()) + "\n\n" + anterior.pregunta();
        return pasoConRespaldo.enviar(fila, contexto, config,
                new EnvioDePasoConRespaldo.Paso("leccion_recordatorio", anterior.orden(), anterior.tipo(), texto, null, anterior.plantillaRespaldo()),
                "LECCION", "leccion:" + anterior.orden());
    }

    private EnvioEjecutor.Resultado salir(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config, LeccionesDe.Paso p) {
        MedioPorEnlace medio;
        try {
            // El audio no lleva pie: el texto va solo y el audio va aparte.
            medio = p.esAudio() ? null
                    : pasoConRespaldo.medio(fila, p.tipoPieza(), p.archivoClave(), p.archivoMime(), p.archivoNombre());
        } catch (RuntimeException e) {
            return pasoConRespaldo.reintentar(fila, "sin enlace para el archivo: " + e.getMessage());
        }
        String proposito = "PEDIDO_RESUMEN".equals(p.tipo()) ? "PEDIDO_RESUMEN" : "LECCION";
        EnvioEjecutor.Resultado resultado = pasoConRespaldo.enviar(fila, contexto, config,
                new EnvioDePasoConRespaldo.Paso("leccion", p.orden(), p.tipo(), p.texto(), medio, p.plantillaRespaldo()),
                proposito, "leccion:" + p.orden());
        if (!p.esAudio() || resultado.estado() != EstadoEnvio.ENVIADO) {
            return resultado;
        }
        return entregarAudio(fila, contexto, p, resultado);
    }

    /** Con la ventana abierta el audio sale detrás del texto; con el respaldo, queda esperando la respuesta de la persona. */
    private EnvioEjecutor.Resultado entregarAudio(EnvioProgramadoEntity fila, MessagingContext contexto, LeccionesDe.Paso p,
                                                  EnvioEjecutor.Resultado texto) {
        if (texto.motivo() != null && texto.motivo().contains("plantilla de respaldo")) {
            PendientesDeLeccion cola = pendientes.getIfAvailable();
            if (cola != null) {
                cola.dejar(contexto.asistenteId(), contexto.evento().id(), p.orden(), fila.getMomentoLogico());
            }
            return texto;
        }
        MedioPorEnlace audio;
        try {
            audio = pasoConRespaldo.medio(fila, p.tipoPieza(), p.archivoClave(), p.archivoMime(), p.archivoNombre());
        } catch (RuntimeException e) {
            return pasoConRespaldo.reintentar(fila, "sin enlace para el audio: " + e.getMessage());
        }
        PeticionEnvio peticion = PeticionEnvio.medio(contexto.asistenteId(), contexto.telefonoE164(), audio, null, OrigenEnvio.AGENDA)
                .conClave(EnvioEjecutor.clave(fila, ":audio"), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp())
                .conProposito("LECCION", "leccion:" + p.orden());
        ResultadoEnvio r = mensajeria.enviar(peticion);
        // El texto ya salió: un fallo del audio no repite el texto (su clave lógica lo haría idempotente) y se anota en el motivo.
        return r.salio() ? texto : new EnvioEjecutor.Resultado(EstadoEnvio.ENVIADO, texto.motivo() + " (el audio no salió: " + r.motivo() + ")",
                texto.outboxId(), texto.providerMessageId());
    }
}
