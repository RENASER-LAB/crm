package com.renaser.crm.renaser_crm.correo;

import com.renaser.crm.renaser_crm.shared.QrPng;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Manda la entrada con el QR.
 *
 * <p><b>Asíncrono y a prueba de fallos, a propósito.</b> Un SMTP lento o caído no puede tumbar un
 * registro: la persona ya vio su QR en la pantalla de la landing, que es la vía principal. El
 * correo es el respaldo para cuando cierre esa pestaña. Por eso esto no propaga nunca una
 * excepción — la deja en el log y sigue.
 *
 * <p>El QR viaja <b>incrustado</b> ({@code cid:}), no como enlace a una imagen remota: Gmail y
 * Outlook bloquean las imágenes externas por defecto, y una entrada que no se ve es una entrada
 * que no sirve. Debajo va siempre el enlace a {@code /entrada}, que es lo que salva a quien lea
 * el correo en un cliente que no pinte imágenes.
 */
@Service
public class CorreoEntradaService {

    private static final Logger log = LoggerFactory.getLogger(CorreoEntradaService.class);
    private static final String CID_QR = "qr-entrada";
    private static final DateTimeFormatter DIA_LARGO =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.forLanguageTag("es"));

    private final JavaMailSender correo;
    private final CorreoProperties config;
    private final QrPng qr;

    public CorreoEntradaService(JavaMailSender correo, CorreoProperties config, QrPng qr) {
        this.correo = correo;
        this.config = config;
        this.qr = qr;
    }

    /**
     * Manda la entrada. Nunca lanza: el registro no puede fallar porque el correo falle.
     *
     * <p>Corre fuera del hilo de la petición, así que cuando la landing recibe su {@code 201} el
     * correo puede no haber salido todavía. Es lo correcto: el QR ya va en esa misma respuesta.
     */
    @Async
    public void enviar(EntradaPorCorreo entrada) {
        if (!config.habilitado()) {
            return;
        }
        if (!config.tieneRemitente()) {
            log.warn("correo.sin_remitente: renaser.correo.remitente está vacío, no se manda nada");
            return;
        }
        if (entrada == null || !entrada.tieneDestinatario()) {
            return;
        }
        try {
            byte[] png = entrada.tieneToken() ? qr.de(entrada.token()) : null;
            String enlace = Pase.url(config.baseEntrada(), entrada.token(), entrada.nombre(),
                    entrada.sesion(), entrada.fecha());
            if (png == null && enlace == null) {
                log.warn("correo.sin_contenido a={}: ni QR ni enlace, no se manda",
                        enmascarar(entrada.destinatario()));
                return;
            }
            correo.send(construir(entrada, png, enlace));
            log.info("correo.entrada_enviada a={} conQr={} conEnlace={}",
                    enmascarar(entrada.destinatario()), png != null, enlace != null);
        } catch (RuntimeException e) {
            // Sin traza completa: el asunto y el destinatario bastan para diagnosticar, y la
            // traza de un fallo de SMTP llena el log sin añadir nada.
            log.error("correo.fallo a={} motivo={}", enmascarar(entrada.destinatario()),
                    e.getMessage());
        }
    }

    private MimeMessage construir(EntradaPorCorreo entrada, byte[] png, String enlace) {
        MimeMessage mensaje = correo.createMimeMessage();
        try {
            // multipart=true porque el QR va incrustado como parte relacionada del cuerpo.
            MimeMessageHelper ayuda = new MimeMessageHelper(mensaje, true, "UTF-8");
            ayuda.setTo(entrada.destinatario());
            ayuda.setFrom(config.remitente(), config.nombreRemitente());
            if (config.responderA() != null && !config.responderA().isBlank()) {
                ayuda.setReplyTo(config.responderA());
            }
            ayuda.setSubject(asunto(entrada));
            ayuda.setText(textoPlano(entrada, enlace), html(entrada, png != null, enlace));
            if (png != null) {
                ayuda.addInline(CID_QR, new ByteArrayResource(png), "image/png");
            }
            return mensaje;
        } catch (jakarta.mail.MessagingException | UnsupportedEncodingException e) {
            throw new IllegalStateException("No se pudo componer el correo de la entrada", e);
        }
    }

    private String asunto(EntradaPorCorreo entrada) {
        return entrada.sesion() == null || entrada.sesion().isBlank()
                ? "Tu entrada para RENASER WEEK"
                : "Tu entrada · " + entrada.sesion();
    }

    /**
     * Alternativa en texto plano. No es decorativa: sin ella los filtros de spam puntúan peor el
     * mensaje, y hay quien lee el correo en un cliente que no pinta HTML.
     */
    private String textoPlano(EntradaPorCorreo entrada, String enlaceEntrada) {
        StringBuilder t = new StringBuilder();
        t.append("Hola ").append(primerNombre(entrada.nombre())).append(",\n\n");
        t.append("Esta es tu entrada");
        if (entrada.sesion() != null && !entrada.sesion().isBlank()) {
            t.append(" para ").append(entrada.sesion());
        }
        t.append(".\n\n");
        if (enlaceEntrada != null) {
            t.append("Ábrela aquí y muéstrala en la puerta:\n");
            t.append(enlaceEntrada).append("\n\n");
        }
        t.append("Guarda este correo o toma una captura: es lo que te deja entrar.\n\n");
        t.append("— RENASER\n");
        return t.toString();
    }

    private String html(EntradaPorCorreo entrada, boolean conQr, String enlaceEntrada) {
        String nombre = escapar(primerNombre(entrada.nombre()));
        String sesion = entrada.sesion() == null ? "" : escapar(entrada.sesion());
        String fecha = entrada.fecha() == null ? "" : escapar(DIA_LARGO.format(entrada.fecha()));
        String enlace = enlaceEntrada == null ? "" : escapar(enlaceEntrada);

        StringBuilder h = new StringBuilder();
        // Estilos en línea y tabla de un solo carril: es lo único que Gmail, Outlook y Apple Mail
        // renderizan igual. Nada de flexbox ni de <style> en la cabecera.
        h.append("<table width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f4f4f5;padding:24px 0;font-family:-apple-system,Segoe UI,Roboto,Helvetica,Arial,sans-serif\"><tr><td align=\"center\">");
        h.append("<table width=\"420\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:420px;background:#ffffff;border:1px solid #e4e4e7;border-radius:16px;padding:28px 24px\">");
        h.append("<tr><td align=\"center\" style=\"font-size:11px;font-weight:700;letter-spacing:.14em;text-transform:uppercase;color:#15803d;padding-bottom:8px\">Registro confirmado</td></tr>");
        h.append("<tr><td align=\"center\" style=\"font-size:22px;line-height:1.2;color:#18181b;font-weight:700;padding-bottom:4px\">Esta es tu entrada, ")
                .append(nombre).append("</td></tr>");
        if (!sesion.isEmpty()) {
            h.append("<tr><td align=\"center\" style=\"font-size:14px;color:#52525b;padding-bottom:2px\">")
                    .append(sesion).append("</td></tr>");
        }
        // Sólo si no hay sesión: la etiqueta que elige la persona en la landing ya lleva el día
        // dentro («… — Miércoles 16 de septiembre»), y repetirlo debajo se lee como un error.
        if (!fecha.isEmpty() && sesion.isEmpty()) {
            h.append("<tr><td align=\"center\" style=\"font-size:13px;color:#71717a;padding-bottom:18px\">")
                    .append(fecha).append("</td></tr>");
        }
        if (conQr) {
            h.append("<tr><td align=\"center\" style=\"padding:8px 0 16px\">");
            h.append("<img src=\"cid:").append(CID_QR)
                    .append("\" width=\"260\" height=\"260\" alt=\"Código QR de tu entrada\" ")
                    .append("style=\"display:block;width:260px;height:260px;border:1px solid #e4e4e7;border-radius:12px\">");
            h.append("</td></tr>");
        }
        if (!enlace.isEmpty()) {
            h.append("<tr><td align=\"center\" style=\"padding-bottom:14px\">");
            h.append("<a href=\"").append(enlace)
                    .append("\" style=\"display:inline-block;background:#18181b;color:#ffffff;text-decoration:none;font-size:13px;font-weight:700;padding:13px 26px;border-radius:999px\">Abrir mi entrada</a>");
            h.append("</td></tr>");
        }
        h.append("<tr><td align=\"center\" style=\"font-size:13px;line-height:1.5;color:#3f3f46\"><strong>Guarda este correo</strong> o toma una captura. Así la tienes en la puerta aunque te quedes sin datos.</td></tr>");
        h.append("<tr><td align=\"center\" style=\"font-size:11px;color:#a1a1aa;padding-top:18px\">Este código es personal y sirve una sola vez.</td></tr>");
        h.append("</table></td></tr></table>");
        return h.toString();
    }

    private static String primerNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return "";
        }
        return nombre.trim().split("\\s+")[0];
    }

    /** Ni el log de producción ni el de desarrollo tienen por qué llevar correos completos. */
    private static String enmascarar(String correo) {
        int arroba = correo.indexOf('@');
        if (arroba <= 1) {
            return "***" + (arroba < 0 ? "" : correo.substring(arroba));
        }
        return correo.charAt(0) + "***" + correo.substring(arroba);
    }

    private static String escapar(String texto) {
        return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
