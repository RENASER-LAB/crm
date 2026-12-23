package com.renaser.crm.renaser_crm.campanas.infraestructura;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** El almacén de dev y tests: una carpeta. Mismo contrato que S3, sin AWS. */
public class AlmacenLandingsEnDisco implements AlmacenLandings {

    private final Path raiz;

    public AlmacenLandingsEnDisco(Path raiz) {
        this.raiz = raiz.toAbsolutePath().normalize();
    }

    /** El disco no guarda el tipo: quien lee ya lo sabe por la base. */
    @Override
    public void guardar(String clave, byte[] contenido, String tipo) {
        Path destino = resolver(clave);
        try {
            Files.createDirectories(destino.getParent());
            Files.write(destino, contenido);
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo escribir " + clave, e);
        }
    }

    @Override
    public byte[] leer(String clave) {
        try {
            return Files.readAllBytes(resolver(clave));
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo leer " + clave, e);
        }
    }

    @Override
    public void borrar(String clave) {
        try {
            Files.deleteIfExists(resolver(clave));
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo borrar " + clave, e);
        }
    }

    @Override
    public void guardarDesde(String clave, Path archivo, String tipo) {
        Path destino = resolver(clave);
        try {
            Files.createDirectories(destino.getParent());
            Files.copy(archivo, destino, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo escribir " + clave, e);
        }
    }

    @Override
    public InputStream abrir(String clave, long desde, long largo) {
        try {
            InputStream entrada = Files.newInputStream(resolver(clave));
            try {
                entrada.skipNBytes(desde);
            } catch (IOException e) {
                entrada.close();
                throw e;
            }
            return new Tramo(entrada, largo, entrada);
        } catch (IOException e) {
            throw new AlmacenNoDisponibleException("No se pudo leer " + clave, e);
        }
    }

    /** Una clave nunca sale de la carpeta, aunque lleve {@code ..}. */
    private Path resolver(String clave) {
        Path destino = raiz.resolve(clave).normalize();
        if (!destino.startsWith(raiz)) {
            throw new IllegalArgumentException("Clave fuera del almacén: " + clave);
        }
        return destino;
    }
}
