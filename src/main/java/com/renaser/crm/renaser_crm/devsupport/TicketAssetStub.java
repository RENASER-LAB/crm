package com.renaser.crm.renaser_crm.devsupport;

import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;

/**
 * STAND-IN DE P2 para el puerto propuesto {@code TicketAssetSource}.
 *
 * <p>Devuelve un PNG mínimo válido, <b>sin ningún QR dentro</b>. Es deliberado: P1 no firma ni
 * genera tickets y no debe aparentar que lo hace. Sirve para ejercitar el camino
 * «pedir la media → subirla → mandar la plantilla con cabecera IMAGE» sin inventar un ticket.
 *
 * <p>Cuando P2 implemente el puerto contra {@code ticket_checkin}, este stub desaparece.
 */
public class TicketAssetStub implements TicketAssetSource {

    /** PNG 1x1 transparente. Lo mínimo que Graph API acepta como media de imagen. */
    private static final byte[] PNG_1X1 = HexFormat.of().parseHex(
            "89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4"
            + "890000000a49444154789c63000100000500010d0a2db40000000049454e44ae426082");

    @Override
    public Optional<MediaAdjunto> pngDeTicket(UUID ticketId) {
        if (ticketId == null) {
            return Optional.empty();
        }
        return Optional.of(MediaAdjunto.png(PNG_1X1, "qr-" + ticketId + ".png"));
    }
}
