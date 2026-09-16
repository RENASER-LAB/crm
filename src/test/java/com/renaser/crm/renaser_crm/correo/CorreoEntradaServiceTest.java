package com.renaser.crm.renaser_crm.correo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.shared.QrPng;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * El correo de la entrada, con el {@code JavaMailSender} doblado: aquí no sale nada a la red.
 *
 * <p>Lo que se comprueba no es el aspecto del mensaje sino las tres promesas que lo hacen útil:
 * que el QR va incrustado y no enlazado, que hay una alternativa en texto plano, y sobre todo
 * que <b>un fallo de SMTP nunca sube</b> — porque quien llama es el registro.
 */
class CorreoEntradaServiceTest {

    private static final String TOKEN = "eyJ2IjoxfQ.firma";
    private static final LocalDate FECHA = LocalDate.of(2026, 9, 16);

    private JavaMailSender emisor;
    private CorreoEntradaService servicio;

    @BeforeEach
    void preparar() {
        emisor = Mockito.mock(JavaMailSender.class);
        when(emisor.createMimeMessage())
                .thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        servicio = new CorreoEntradaService(emisor, config(true), new QrPng());
    }

    private CorreoProperties config(boolean habilitado) {
        return new CorreoProperties(habilitado, "entradas@renaser.pe", "RENASER",
                "hola@renaser.pe", "https://crm.renaser.pe/");
    }

    @Test
    @DisplayName("manda el QR incrustado, no como imagen remota que Gmail bloquearía")
    void elQrViajaIncrustado() throws Exception {
        servicio.enviar(entrada("ana@example.com"));

        String crudo = mensajeEnviado();
        assertThat(crudo).contains("Content-ID: <qr-entrada>");
        assertThat(crudo).contains("image/png");
        assertThat(crudo).contains("cid:qr-entrada");
    }

    @Test
    @DisplayName("lleva el enlace a /entrada como respaldo de la imagen")
    void llevaElEnlaceDeRespaldo() throws Exception {
        servicio.enviar(entrada("ana@example.com"));

        assertThat(mensajeEnviado()).contains("https://crm.renaser.pe/entrada#");
    }

    @Test
    @DisplayName("lleva alternativa en texto plano, que es lo que miran los filtros de spam")
    void llevaTextoPlano() throws Exception {
        servicio.enviar(entrada("ana@example.com"));

        String crudo = mensajeEnviado();
        assertThat(crudo).contains("text/plain");
        assertThat(crudo).contains("text/html");
    }

    @Test
    @DisplayName("un SMTP caído no tumba el registro")
    void elFalloDeSmtpNoSube() {
        Mockito.doThrow(new MailSendException("SMTP caído")).when(emisor).send(any(MimeMessage.class));

        // Sin assertThatNoException: lo que se afirma es justamente que no pasa nada.
        servicio.enviar(entrada("ana@example.com"));
    }

    @Test
    @DisplayName("apagado no manda nada")
    void apagadoNoManda() {
        new CorreoEntradaService(emisor, config(false), new QrPng())
                .enviar(entrada("ana@example.com"));

        verify(emisor, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("sin destinatario no se intenta nada")
    void sinDestinatarioNoManda() {
        servicio.enviar(entrada(null));
        servicio.enviar(entrada("   "));

        verify(emisor, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("sin remitente configurado no se manda, en vez de salir con un De: inválido")
    void sinRemitenteNoManda() {
        CorreoProperties sinRemitente =
                new CorreoProperties(true, null, "RENASER", null, "https://crm.renaser.pe");

        new CorreoEntradaService(emisor, sinRemitente, new QrPng()).enviar(entrada("ana@example.com"));

        verify(emisor, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("sin baseEntrada sale igual: el QR solo ya sirve en la puerta")
    void sinBaseEntradaMandaSoloElQr() throws Exception {
        CorreoProperties sinBase =
                new CorreoProperties(true, "entradas@renaser.pe", "RENASER", null, "");

        new CorreoEntradaService(emisor, sinBase, new QrPng()).enviar(entrada("ana@example.com"));

        String crudo = mensajeEnviado();
        assertThat(crudo).contains("Content-ID: <qr-entrada>");
        assertThat(crudo).doesNotContain("/entrada#");
    }

    private EntradaPorCorreo entrada(String destinatario) {
        return new EntradaPorCorreo(destinatario, "Ana Quispe", null, FECHA, TOKEN);
    }

    private String mensajeEnviado() throws Exception {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(emisor).send(captor.capture());
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        captor.getValue().writeTo(salida);
        return salida.toString(StandardCharsets.UTF_8);
    }
}
