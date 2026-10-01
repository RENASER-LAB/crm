package com.renaser.crm.renaser_crm.campanas.revision;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.UUID;
import java.util.HexFormat;

/**
 * sha256 de lo que el revisor comparó: fechas, horas, sede, dirección, zona y el día de la campaña. Si al abrir la
 * campaña la huella ya no coincide, alguien cambió el evento y la revisión está desactualizada
 * (FR-013). Se calcula al leer: la edición de eventos no tiene que avisar a nadie.
 */
public final class HuellaEvento {

    private HuellaEvento() {
    }

    public static String de(DatosEvento evento) {
        StringBuilder sb = new StringBuilder()
                .append(evento.sede()).append('|')
                .append(evento.direccion()).append('|')
                .append(evento.zona()).append('|');
        evento.dias().stream()
                .sorted(Comparator.comparing(DatosEvento.Dia::fecha))
                .forEach(d -> sb.append(d.id()).append('@').append(d.fecha()).append(' ')
                        .append(d.inicio()).append('-').append(d.fin()).append(';'));
        // El día de la campaña también se revisa (DetectorDiaDeCampana): si alguien lo cambia, la
        // revisión deja de valer igual que si cambiara el evento.
        if (evento.diaCampana() != null) {
            sb.append("campana@").append(evento.diaCampana());
        }
        evento.diasCampana().stream().map(UUID::toString).sorted().forEach(d -> sb.append("+").append(d));
        return sha256(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(byte[] contenido) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
