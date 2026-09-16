package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.QrPng;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementación real del puerto que P1 propuso como HUECO B: el PNG del QR que necesita la
 * cabecera IMAGE de la plantilla {@code qr_acceso}, y que ahora usa también el correo de la
 * entrada.
 *
 * <p>Al estar anotada como {@code @Service}, el {@code TicketAssetStub} de {@code devsupport}
 * —que devolvía un PNG de 1x1 sin QR dentro— se apaga solo por su
 * {@code @ConditionalOnMissingBean}. No hay que borrar nada.
 *
 * <p><b>Un ticket invalidado no devuelve imagen.</b> El contrato del puerto dice que {@code empty}
 * significa «inexistente o invalidado» y que quien lo consume no debe mandar la plantilla sin
 * imagen. Reemitir un QR invalida el anterior, y mandar el viejo dejaría a alguien en la puerta
 * con un código que el escáner rechaza.
 */
@Service
public class QrTicketAssetSource implements TicketAssetSource {

    private final TicketCheckinRepository tickets;
    private final QrPng qr;

    public QrTicketAssetSource(TicketCheckinRepository tickets, QrPng qr) {
        this.tickets = tickets;
        this.qr = qr;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MediaAdjunto> pngDeTicket(UUID ticketId) {
        if (ticketId == null) {
            return Optional.empty();
        }
        return tickets.findById(ticketId)
                .filter(ticket -> !ticket.estaInvalidado())
                .map(ticket -> MediaAdjunto.png(qr.de(ticket.getToken()),
                        "entrada-" + ticketId + ".png"));
    }
}
