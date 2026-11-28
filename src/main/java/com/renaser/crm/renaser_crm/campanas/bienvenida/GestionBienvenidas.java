package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;

/** Armar, cambiar y borrar bienvenidas, y subir sus archivos (specs/019). */
@Service
public class GestionBienvenidas {

    private final Bienvenidas bienvenidas;
    private final AlmacenLandings almacen;
    private final Clock reloj;

    public GestionBienvenidas(Bienvenidas bienvenidas, AlmacenLandings almacen, Clock reloj) {
        this.bienvenidas = bienvenidas;
        this.almacen = almacen;
        this.reloj = reloj;
    }

    public Optional<Bienvenida> de(Bienvenida.Dueno dueno, UUID duenoId) {
        return bienvenidas.de(dueno, duenoId);
    }

    /** Reemplaza la del mismo dueño entera. Los pasos ya vienen validados por {@link PasoBienvenida}. */
    @Transactional
    public Bienvenida guardar(Bienvenida.Dueno dueno, UUID duenoId, Bienvenida.Orden orden, List<PasoBienvenida> pasos) {
        Bienvenida b = new Bienvenida(UUID.randomUUID(), dueno, duenoId, orden, pasos);
        bienvenidas.guardar(b, reloj.instant());
        return b;
    }

    @Transactional
    public void borrar(Bienvenida.Dueno dueno, UUID duenoId) {
        bienvenidas.borrar(dueno, duenoId);
    }

    /**
     * Valida con los límites de WhatsApp y guarda el archivo en el almacén de campañas. La clave nunca se reutiliza:
     * cambiar el video de una bienvenida es subir otro.
     */
    public PasoBienvenida.Archivo subir(PasoBienvenida.Tipo tipo, String nombre, String mime, byte[] contenido) {
        String limpio = nombre == null || nombre.isBlank() ? "archivo" : nombre.strip().replaceAll("[^A-Za-z0-9._-]", "_");
        PasoBienvenida.Archivo archivo = new PasoBienvenida.Archivo(
                "bienvenidas/" + tipo.name().toLowerCase(Locale.ROOT) + "/" + UUID.randomUUID() + "-" + limpio,
                limpio, mime == null ? "" : mime.toLowerCase(Locale.ROOT), contenido == null ? 0 : contenido.length);
        PasoBienvenida.exigirArchivo(tipo, archivo);
        almacen.guardar(archivo.clave(), contenido, archivo.mime());
        return archivo;
    }

    public byte[] leer(String clave) {
        // Las bienvenidas y la biblioteca de material de las marcas (spec 040): la firma del enlace ya limita a lo que el CRM firmó;
        // aquí solo se descarta cualquier otra carpeta del almacén (el logo, por ejemplo, no se sirve por esta ruta pública).
        if (!clave.startsWith("bienvenidas/") && !clave.matches("marcas/[0-9a-f-]{36}/(material|testimonios)/[^/]+")) {
            throw new IllegalArgumentException("No es un archivo de bienvenida, de material ni de testimonio");
        }
        return almacen.leer(clave);
    }
}
