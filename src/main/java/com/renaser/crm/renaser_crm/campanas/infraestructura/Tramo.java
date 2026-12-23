package com.renaser.crm.renaser_crm.campanas.infraestructura;

import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Los próximos {@code largo} bytes de un archivo abierto; al cerrarse hace lo que corresponda según se haya leído entero o no (spec 053). */
final class Tramo extends FilterInputStream {

    private final Closeable cierre;
    private long queda;

    Tramo(InputStream entrada, long largo, Closeable cierre) {
        super(entrada);
        this.queda = largo;
        this.cierre = cierre;
    }

    @Override
    public int read() throws IOException {
        if (queda <= 0) return -1;
        int leido = in.read();
        if (leido >= 0) queda--;
        return leido;
    }

    @Override
    public int read(byte[] b, int desde, int largo) throws IOException {
        if (largo == 0) return 0;
        if (queda <= 0) return -1;
        int leidos = in.read(b, desde, (int) Math.min(largo, queda));
        if (leidos > 0) queda -= leidos;
        return leidos;
    }

    @Override
    public long skip(long n) throws IOException {
        long saltados = in.skip(Math.min(n, queda));
        queda -= saltados;
        return saltados;
    }

    @Override
    public int available() throws IOException {
        return (int) Math.min(in.available(), queda);
    }

    @Override
    public boolean markSupported() {
        return false;
    }

    @Override
    public void close() throws IOException {
        cierre.close();
    }
}
