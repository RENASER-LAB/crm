package com.renaser.crm.renaser_crm.campanas.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos.AlmacenNoDisponibleException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Spec 053: guardar desde un archivo, leer un tramo y que no quede nada, en disco y en S3 (con un cliente simulado: nunca AWS). */
class AlmacenPorPartesTest {

    @TempDir Path carpeta;

    @Test
    @DisplayName("disco: un tramo es exactamente ese tramo, y una clave no sale de la carpeta")
    void disco() throws Exception {
        var almacen = new AlmacenLandingsEnDisco(carpeta.resolve("almacen"));
        Path origen = Files.writeString(carpeta.resolve("o"), "0123456789");
        almacen.guardarDesde("a/b", origen, "text/plain");
        try (InputStream in = almacen.abrir("a/b", 3, 4)) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.US_ASCII)).isEqualTo("3456");
        }
        almacen.eliminar("a/b");
        almacen.eliminar("a/b");
        assertThatThrownBy(() -> almacen.abrir("a/b", 0, 1)).isInstanceOf(AlmacenNoDisponibleException.class);
        assertThatThrownBy(() -> almacen.guardarDesde("../fuera", origen, "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("S3: pide solo el tramo, y dejarlo a medias corta la descarga en vez de leer el resto")
    void tramoDeS3() throws Exception {
        S3Client s3 = mock(S3Client.class);
        var cortado = new AtomicBoolean();
        var cuerpo = AbortableInputStream.create(new ByteArrayInputStream("3456".getBytes(StandardCharsets.US_ASCII)), () -> cortado.set(true));
        when(s3.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(GetObjectResponse.builder().build(), cuerpo));
        try (InputStream in = new AlmacenLandingsS3(s3, "b").abrir("campanas/chat/x", 3, 4)) {
            assertThat(in.read()).isEqualTo('3');
        }
        assertThat(cortado).isTrue();
        var pedido = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3).getObject(pedido.capture());
        assertThat(pedido.getValue().range()).isEqualTo("bytes=3-6");
    }

    @Test
    @DisplayName("S3 sin permiso de borrar: el objeto queda vacío; con otro fallo no se da por borrado")
    void borrarSinPermiso() {
        S3Client s3 = mock(S3Client.class);
        var almacen = new AlmacenLandingsS3(s3, "b");
        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(403).message("AccessDenied").build());
        almacen.eliminar("campanas/chat/x");
        var pedido = ArgumentCaptor.forClass(PutObjectRequest.class);
        var cuerpo = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(pedido.capture(), cuerpo.capture());
        assertThat(pedido.getValue().key()).isEqualTo("campanas/chat/x");
        assertThat(cuerpo.getValue().optionalContentLength()).contains(0L);

        S3Client caido = mock(S3Client.class);
        when(caido.deleteObject(any(DeleteObjectRequest.class))).thenThrow(S3Exception.builder().statusCode(503).build());
        assertThatThrownBy(() -> new AlmacenLandingsS3(caido, "b").eliminar("x")).isInstanceOf(AlmacenNoDisponibleException.class);
        verify(caido, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }
}
