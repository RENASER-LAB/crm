package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * El «paso con respaldo» de la agenda (specs/019, extraído en la spec 044, D-02): un paso de contenido libre (texto o archivo con su pie)
 * que sale como mensaje libre con la ventana de 24 h abierta y, con la cerrada, como su plantilla de respaldo.
 * Lo usan la bienvenida y la lección, así que la regla vive en un solo lugar.
 *
 * <ol>
 *   <li>Intenta el mensaje libre. Con la ventana abierta, sale.</li>
 *   <li>Si el gate o el canal dicen que la ventana está cerrada: la plantilla de respaldo (con el archivo en el encabezado) o, sin
 *       plantilla, {@code SUPRIMIDO} con {@value #VENTANA_CERRADA_SIN_PLANTILLA}.</li>
 *   <li>Si el canal falla, la fila se reintenta un número acotado de veces y después queda {@code FALLIDO}.</li>
 * </ol>
 *
 * <p>El enlace del archivo vence a {@link #VIGENCIA_ENLACE} del instante lógico de la fila, no de ahora: el mismo envío arma siempre la
 * misma solicitud y un reintento no choca con la idempotencia del servicio de conversación.
 */
@Component
public class EnvioDePasoConRespaldo {

    private static final Logger log = LoggerFactory.getLogger(EnvioDePasoConRespaldo.class);

    static final String VENTANA_CERRADA_SIN_PLANTILLA = "VENTANA_CERRADA_SIN_PLANTILLA";
    static final Duration VIGENCIA_ENLACE = Duration.ofDays(7);

    /**
     * Lo que sale en un paso, sin saber de dónde viene.
     *
     * @param etiqueta          quién lo manda ({@code bienvenida}, {@code leccion}): arma el motivo y el registro
     * @param posicion          el número del paso dentro de su serie (para el registro)
     * @param medio             el archivo por enlace; {@code null} en un texto
     * @param plantillaRespaldo para la ventana cerrada; {@code null} = ese paso no sale fuera de la ventana
     */
    public record Paso(String etiqueta, int posicion, String tipo, String texto, MedioPorEnlace medio, String plantillaRespaldo) {
    }

    private final ObjectProvider<EnlacesDeArchivos> enlaces;
    private final MensajeriaSaliente mensajeria;
    private final SchedulingProperties propiedades;

    public EnvioDePasoConRespaldo(ObjectProvider<EnlacesDeArchivos> enlaces, MensajeriaSaliente mensajeria,
                                  SchedulingProperties propiedades) {
        this.enlaces = enlaces;
        this.mensajeria = mensajeria;
        this.propiedades = propiedades;
    }

    public EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config, Paso paso) {
        return enviar(fila, contexto, config, paso, null, null);
    }

    /** Con el propósito del envío (spec 044, D-05); {@code null} = sin propósito, como la bienvenida. */
    public EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config, Paso paso,
                                          String proposito, String propositoRef) {
        PeticionEnvio libre = conProposito( (paso.medio() == null
                ? PeticionEnvio.texto(contexto.asistenteId(), contexto.telefonoE164(), paso.texto(), OrigenEnvio.AGENDA)
                : PeticionEnvio.medio(contexto.asistenteId(), contexto.telefonoE164(), paso.medio(), paso.texto(),
                        OrigenEnvio.AGENDA))
                .conClave(EnvioEjecutor.clave(fila, ""), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp()),
                proposito, propositoRef);
        ResultadoEnvio resultado = mensajeria.enviar(libre);
        log.info("{}.libre asistenteId={} paso={} tipo={} estado={} motivo={}", paso.etiqueta(), contexto.asistenteId(),
                paso.posicion(), paso.tipo(), resultado.estado(), resultado.motivo());
        if (resultado.salio()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.ENVIADO, paso.etiqueta() + ": mensaje libre (ventana de 24 h abierta)",
                    resultado.outboxId(), resultado.providerMessageId());
        }
        return desenlace(fila, resultado, () -> conRespaldo(fila, contexto, config, paso, resultado, proposito, propositoRef), true);
    }

    private EnvioEjecutor.Resultado conRespaldo(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config,
                                                Paso paso, ResultadoEnvio libre, String proposito,
                                                String propositoRef) {
        if (paso.plantillaRespaldo() == null) {
            log.info("{}.sin_respaldo asistenteId={} paso={}", paso.etiqueta(), contexto.asistenteId(), paso.posicion());
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO,
                    VENTANA_CERRADA_SIN_PLANTILLA + " (" + libre.motivo() + ")", libre.outboxId());
        }
        var params = ParametrosPlantilla.nombreYEvento(contexto, config);
        PeticionEnvio plantilla = conProposito((paso.medio() == null
                ? PeticionEnvio.plantilla(contexto.asistenteId(), contexto.telefonoE164(), paso.plantillaRespaldo(), params,
                        OrigenEnvio.AGENDA)
                : PeticionEnvio.plantillaConMedio(contexto.asistenteId(), contexto.telefonoE164(), paso.plantillaRespaldo(),
                        params, paso.medio(), OrigenEnvio.AGENDA))
                .conClave(EnvioEjecutor.clave(fila, ":respaldo"), fila.getMomentoLogico()).conCuenta(contexto.cuentaWhatsapp()),
                proposito, propositoRef);
        ResultadoEnvio resultado = mensajeria.enviar(plantilla);
        log.info("{}.respaldo asistenteId={} paso={} plantilla={} estado={} motivo={}", paso.etiqueta(), contexto.asistenteId(),
                paso.posicion(), paso.plantillaRespaldo(), resultado.estado(), resultado.motivo());
        if (resultado.salio()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.ENVIADO,
                    paso.etiqueta() + ": plantilla de respaldo (ventana de 24 h cerrada)", resultado.outboxId(),
                    resultado.providerMessageId());
        }
        return desenlace(fila, resultado, null, false);
    }

    private static PeticionEnvio conProposito(PeticionEnvio peticion, String proposito, String propositoRef) {
        return proposito == null ? peticion : peticion.conProposito(proposito, propositoRef);
    }

    /**
     * Qué hacer con un envío que no salió: el calendario de contacto lo difiere o lo suprime; la ventana cerrada pasa al respaldo (solo
     * desde el mensaje libre); un fallo del canal se reintenta; lo demás se traduce tal cual.
     */
    private EnvioEjecutor.Resultado desenlace(EnvioProgramadoEntity fila, ResultadoEnvio resultado,
                                              java.util.function.Supplier<EnvioEjecutor.Resultado> alRespaldo, boolean puedeCaer) {
        Optional<EnvioEjecutor.Resultado> deCalendario = EnvioEjecutor.porCalendario(fila, resultado);
        if (deCalendario.isPresent()) {
            return deCalendario.get();
        }
        if (puedeCaer && cerroLaVentana(resultado)) {
            return alRespaldo.get();
        }
        if (resultado.estado() == ResultadoEnvio.Estado.FALLIDO) {
            return reintentar(fila, resultado.motivo());
        }
        return new EnvioEjecutor.Resultado(EnvioEjecutor.aEstadoEnvio(resultado.estado()), resultado.motivo(),
                resultado.outboxId(), resultado.providerMessageId());
    }

    /** El archivo de un paso por enlace firmado; {@code null} en un texto (sin clave). */
    public MedioPorEnlace medio(EnvioProgramadoEntity fila, String tipo, String archivoClave, String archivoMime,
                                String archivoNombre) {
        if (archivoClave == null) {
            return null;
        }
        EnlacesDeArchivos fuente = enlaces.getIfAvailable();
        if (fuente == null) {
            throw new IllegalStateException("no hay quien firme enlaces de archivos");
        }
        String enlace = fuente.enlace(archivoClave, archivoMime, fila.getMomentoLogico().plus(VIGENCIA_ENLACE));
        return new MedioPorEnlace(MedioPorEnlace.Tipo.valueOf(tipo), enlace, archivoMime, archivoNombre);
    }

    /**
     * La ventana de 24 h cerrada, dicha por el gate del CRM ({@code VENTANA_CERRADA}), por el servicio de conversación
     * ({@code ventana_cerrada}) o por Meta (131047, {@code ventana_24h_cerrada}).
     */
    static boolean cerroLaVentana(ResultadoEnvio resultado) {
        if (resultado.motivo() == null || resultado.estado() == ResultadoEnvio.Estado.ENVIADO) {
            return false;
        }
        String motivo = resultado.motivo().toLowerCase(Locale.ROOT);
        return motivo.contains("ventana_cerrada") || motivo.contains("ventana_24h_cerrada") || motivo.contains("131047");
    }

    /** Falla del canal o dato que falta: se reintenta acotado, como cualquier fila de la agenda; después, FALLIDO. */
    public EnvioEjecutor.Resultado reintentar(EnvioProgramadoEntity fila, String motivo) {
        if (fila.getIntentos() + 1 < propiedades.maxIntentosDatos()) {
            log.warn("agenda.reintento id={} intento={}/{} motivo={}", fila.getId(), fila.getIntentos() + 1,
                    propiedades.maxIntentosDatos(), motivo);
            return new EnvioEjecutor.Resultado(EstadoEnvio.DIFERIDO, motivo, null);
        }
        log.error("agenda.abandonada id={} intentos={} motivo={}", fila.getId(), fila.getIntentos() + 1, motivo);
        return new EnvioEjecutor.Resultado(EstadoEnvio.FALLIDO, motivo, null);
    }
}
