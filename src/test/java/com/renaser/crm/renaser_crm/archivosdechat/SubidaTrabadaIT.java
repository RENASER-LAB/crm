package com.renaser.crm.renaser_crm.archivosdechat;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.ArchivosDeChatJdbc;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Spec 053: con el servidor de verdad, una subida del chat que deja de llegar suelta su turno. Las demás rutas esperan lo de siempre. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"renaser.archivos-de-chat.subida-trabada-ms=1000", "server.tomcat.connection-timeout=4s"})
class SubidaTrabadaIT extends PruebaDeIntegracion {

    static final byte[] FOTO = ArchivosDePrueba.jpeg(1200, 900, 3);
    static final UUID CHAT = Uuid7.nuevo();

    @LocalServerPort int puerto;
    @Autowired ArchivosDeChatJdbc repositorio;

    private Socket subir(byte[] cuerpo, int cuantos) throws IOException {
        UUID id = Uuid7.nuevo();
        repositorio.insertar(new ArchivoDeChat(id, CHAT, "campanas/chat/" + CHAT + "/" + id, "image", false, "a.jpg", "image/jpeg", cuerpo.length, null, null,
                null, ArchivoDeChat.SUBIENDO, null, null, null, reloj.instant(), null));
        Socket s = new Socket("127.0.0.1", puerto);
        s.setSoTimeout(20_000);
        s.getOutputStream().write(("PUT /api/bandeja/conversaciones/" + CHAT + "/archivos/" + id + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n"
                + "Content-Length: " + cuerpo.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        s.getOutputStream().write(cuerpo, 0, cuantos);
        s.getOutputStream().flush();
        return s;
    }

    private static String respuesta(Socket s) throws IOException {
        try (s) {
            return new String(s.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("cuatro subidas trabadas no dejan esperando a la quinta, y el servidor las corta después sin dejar nada")
    void cuatroTrabadas() throws Exception {
        Set<String> habia = temporales();
        List<Socket> trabadas = new ArrayList<>();
        for (int i = 0; i < 4; i++) trabadas.add(subir(FOTO, 10));
        Thread.sleep(300);
        long antes = System.nanoTime();
        assertThat(respuesta(subir(FOTO, FOTO.length))).startsWith("HTTP/1.1 200").contains("LISTO");
        assertThat(Duration.ofNanos(System.nanoTime() - antes)).isBetween(Duration.ofMillis(400), Duration.ofSeconds(3));
        // El servidor puede contestar él mismo que se agotó la espera (408).
        for (Socket s : trabadas) assertThat(respuesta(s)).containsPattern("^HTTP/1\\.1 4\\d\\d");
        assertThat(temporales()).isEqualTo(habia);
    }

    @Test
    @DisplayName("una pausa más larga no corta la subida de un archivo de bienvenida")
    void bienvenidaConPausa() throws Exception {
        byte[] cabeza = ("--x\r\nContent-Disposition: form-data; name=\"tipo\"\r\n\r\nIMAGEN\r\n--x\r\nContent-Disposition: form-data; name=\"archivo\"; "
                + "filename=\"a.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] pie = "\r\n--x--\r\n".getBytes(StandardCharsets.US_ASCII);
        try (Socket s = new Socket("127.0.0.1", puerto)) {
            s.setSoTimeout(20_000);
            var salida = s.getOutputStream();
            salida.write(("POST /api/admin/bienvenidas/archivos HTTP/1.1\r\nHost: localhost\r\nContent-Type: multipart/form-data; boundary=x\r\nContent-Length: "
                    + (cabeza.length + FOTO.length + pie.length) + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            salida.write(cabeza);
            salida.write(FOTO, 0, 10);
            salida.flush();
            Thread.sleep(2500);
            salida.write(FOTO, 10, FOTO.length - 10);
            salida.write(pie);
            salida.flush();
            assertThat(respuesta(s)).startsWith("HTTP/1.1 201");
        }
    }

    private static Set<String> temporales() {
        return Set.of(Path.of(System.getProperty("java.io.tmpdir")).toFile().list((d, n) -> n.startsWith(ArchivosDeChat.TEMPORAL)));
    }
}
