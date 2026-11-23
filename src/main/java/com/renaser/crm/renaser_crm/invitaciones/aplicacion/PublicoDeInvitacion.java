package com.renaser.crm.renaser_crm.invitaciones.aplicacion;

import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico;
import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico.Persona;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import com.renaser.crm.renaser_crm.shared.ports.ContactosDelBot;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * A quién se puede invitar a un evento: los contactos del bot en cada número del evento (sin números, el principal)
 * menos los inscritos, las bajas del CRM y los ya invitados. Solo teléfonos; no envía nada.
 */
@Service
public class PublicoDeInvitacion {

    private final ContactosDelBot bot;
    private final InvitacionesJdbc jdbc;

    public PublicoDeInvitacion(ContactosDelBot bot, InvitacionesJdbc jdbc) {
        this.bot = bot;
        this.jdbc = jdbc;
    }

    /** @throws ContactosDelBot.NoDisponible si el bot no contesta */
    public List<Persona> de(UUID eventoId) {
        List<UUID> cuentas = new ArrayList<>(jdbc.numeros(eventoId).stream().map(InvitacionesJdbc.NumeroDatos::cuentaId).toList());
        if (cuentas.isEmpty()) {
            cuentas.add(null); // el número principal
        }
        List<Persona> contactos = new ArrayList<>();
        for (UUID cuenta : cuentas) {
            bot.deLaCuenta(cuenta).forEach(c -> contactos.add(new Persona(c.telefono(), c.nombre(), cuenta)));
        }
        return Publico.calcular(contactos, jdbc.inscritos(eventoId), jdbc.bajas(), jdbc.invitados(eventoId));
    }
}
