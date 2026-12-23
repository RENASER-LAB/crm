package com.renaser.crm.renaser_crm.campanas.infraestructura;

import java.io.InputStream;
import java.nio.file.Path;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * El HTML en S3. Credenciales de la cadena por defecto del SDK: en la EC2, el rol de instancia
 * (el mismo mecanismo que ECR y SSM). Nunca claves en el {@code .env}.
 *
 * <p>Permisos mínimos del rol: {@code s3:GetObject} y {@code s3:PutObject} sobre
 * {@code arn:aws:s3:::<bucket>/campanas/*}.
 */
public class AlmacenLandingsS3 implements AlmacenLandings {

    private final S3Client s3;
    private final String bucket;

    public AlmacenLandingsS3(S3Client s3, String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    @Override
    public void guardar(String clave, byte[] contenido, String tipo) {
        try {
            s3.putObject(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(clave)
                            .contentType(tipo)
                            .serverSideEncryption(ServerSideEncryption.AES256)
                            .build(),
                    RequestBody.fromBytes(contenido));
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException("S3 no guardó " + clave, e);
        }
    }

    @Override
    public byte[] leer(String clave) {
        try {
            return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(clave).build())
                    .asByteArray();
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException("S3 no devolvió " + clave, e);
        }
    }

    /** El SDK lee el archivo por partes: uno de 100 MB no ocupa memoria. */
    @Override
    public void guardarDesde(String clave, Path archivo, String tipo) {
        try {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(clave).contentType(tipo)
                    .serverSideEncryption(ServerSideEncryption.AES256).build(), RequestBody.fromFile(archivo));
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException("S3 no guardó " + clave, e);
        }
    }

    @Override
    public InputStream abrir(String clave, long desde, long largo) {
        try {
            var objeto = s3.getObject(GetObjectRequest.builder().bucket(bucket).key(clave)
                    .range("bytes=" + desde + "-" + (desde + largo - 1)).build());
            // Cerrarlo a medias leería el resto para reusar la conexión: si alguien deja un video, se corta.
            return new Tramo(objeto, largo, () -> {
                objeto.abort();
                objeto.close();
            });
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException("S3 no devolvió " + clave, e);
        }
    }

    /**
     * El rol de la instancia puede escribir en {@code campanas/*} pero no borrar (docs/16, §8). Sin ese permiso, el objeto se deja vacío: lo que
     * importa es que el archivo de la persona ya no exista.
     */
    @Override
    public void eliminar(String clave) {
        try {
            borrar(clave);
        } catch (AlmacenNoDisponibleException e) {
            if (!(e.getCause() instanceof S3Exception s3e) || s3e.statusCode() != 403) throw e;
            guardar(clave, new byte[0], "application/octet-stream");
        }
    }

    @Override
    public void borrar(String clave) {
        try {
            s3.deleteObject(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.builder().bucket(bucket).key(clave).build());
        } catch (SdkException e) {
            throw new AlmacenNoDisponibleException("S3 no borró " + clave, e);
        }
    }
}
