import { Component } from '@angular/core';
import { LegalShell } from './legal-shell';

/**
 * Términos del servicio. Cubre lo único que una persona de fuera puede hacer
 * aquí: sacar una entrada, usarla en la puerta y hablar con el bot de WhatsApp.
 */
@Component({
  selector: 'app-terminos-page',
  imports: [LegalShell],
  template: `
    <app-legal-shell
      titulo="Términos del servicio"
      actualizado="13 de octubre de 2026"
      entradilla="Las reglas de tu entrada, del control de acceso y del seguimiento por WhatsApp."
    >
      <h2>Qué es esto</h2>
      <p>
        Una web de RENASER (Renaser Lab) para inscribirte a nuestras sesiones presenciales,
        recibir tu entrada con código QR y acompañarte por WhatsApp hasta el día del evento. Al
        registrarte aceptas estos términos.
      </p>

      <h2>Tu registro</h2>
      <ul>
        <li>Los datos que pones tienen que ser tuyos y ser correctos. Con un celular equivocado no te llega nada.</li>
        <li>
          El registro de cada sesión <strong>se cierra poco antes de que empiece</strong>. Pasada esa
          hora la sesión aparece como cerrada y ya no se puede sacar entrada.
        </li>
        <li>
          El registro es <strong>por número de celular y sesión</strong>. Si vuelves a enviar el
          formulario con el mismo número, no creamos un registro nuevo: te devolvemos la misma
          entrada. Es lo que hace la gente cuando pierde el correo.
        </li>
        <li>Las plazas son limitadas. Registrarte no te garantiza el acceso si se llena el aforo.</li>
      </ul>

      <h2>Tu entrada y el código QR</h2>
      <ul>
        <li>Es <strong>personal e intransferible</strong>, y está emitida a tu nombre.</li>
        <li>
          Sirve <strong>una sola vez</strong> y para <strong>el día que indica</strong>. Si te
          inscribes a varios días, cada día tiene su propio código.
        </li>
        <li>
          Un código ya escaneado no vuelve a valer. Si lo compartes y alguien entra antes que tú, te
          quedas fuera.
        </li>
        <li>Te recomendamos guardar una captura de pantalla: en el local puede no haber cobertura.</li>
      </ul>

      <h2>El seguimiento por WhatsApp</h2>
      <ul>
        <li>
          Te escribimos desde <span class="dato">+51 928 439 930</span> para confirmarte el
          registro, recordarte la sesión, darte la ubicación y hacer seguimiento.
        </li>
        <li>
          Quien te responde es un <strong>asistente automático</strong>. Contesta sobre tu sesión:
          fecha, hora, lugar, tu inscripción y tu entrada. Puede equivocarse, y no sustituye a una
          persona del equipo. Si algo importa, escríbenos a
          <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a>.
        </li>
        <li>
          <strong>No es un canal de emergencias</strong> ni de asesoría médica, legal, psicológica
          ni financiera.
        </li>
        <li>
          Limitamos cuántos mensajes te enviamos al día. No vas a recibir una avalancha, y si no
          quieres ninguno, puedes darte de baja cuando quieras.
        </li>
        <li>
          Los mensajes que nos envías quedan guardados para poder leerte y responderte, como se
          explica en la <a href="/privacidad">política de privacidad</a>.
        </li>
      </ul>

      <h2>Cómo dejar de recibir mensajes</h2>
      <p>
        Responde <span class="dato">BAJA</span> por WhatsApp y dejamos de escribirte. Las
        condiciones completas, y la diferencia entre darte de baja y borrar tus datos, están en
        <a href="/eliminacion-datos">Eliminar mis datos</a>.
      </p>

      <h2>Lo que esperamos de ti</h2>
      <ul>
        <li>No usar datos de otra persona para registrarte.</li>
        <li>No revender ni falsificar entradas.</li>
        <li>No intentar forzar, saturar ni colarte en este sistema.</li>
      </ul>
      <p>
        Si algo de esto ocurre, podemos anular la entrada y cancelar el registro sin aviso previo.
      </p>

      <h2>Lo que no podemos prometerte</h2>
      <ul>
        <li>
          Las sesiones pueden <strong>cambiar de fecha, de lugar o cancelarse</strong>. Si pasa, te
          avisamos por los canales para los que nos diste permiso.
        </li>
        <li>
          El servicio puede tener cortes. WhatsApp es de un tercero y su disponibilidad no depende
          de nosotros; un mensaje puede llegar tarde o no llegar.
        </li>
        <li>
          Nuestras sesiones son de formación y desarrollo personal. El contenido es informativo y
          no garantiza ningún resultado concreto.
        </li>
      </ul>

      <h2 id="tiktok">La conexión con TikTok</h2>
      <p>
        El CRM interno del equipo puede conectarse a la cuenta de TikTok del propio centro con el
        inicio de sesión de TikTok. Es una herramienta de uso interno: solo la usa el equipo de
        RENASER, solo con la cuenta del centro y solo para <strong>leer</strong> su perfil, sus
        cifras y sus vídeos públicos.
      </p>
      <ul>
        <li>No publica, no edita ni borra nada en TikTok, y no envía mensajes.</li>
        <li>
          La conexión se puede retirar en cualquier momento: con «Desconectar» en el CRM o desde los
          ajustes de la cuenta en TikTok.
        </li>
        <li>
          Qué se lee, qué se guarda y cómo se borra está en la
          <a href="/privacidad#tiktok">política de privacidad</a>.
        </li>
        <li>El uso de TikTok se rige además por los términos de TikTok.</li>
      </ul>

      <h2>Cambios y ley aplicable</h2>
      <p>
        Podemos actualizar estos términos; la fecha de arriba dice cuándo fue la última vez. Se
        rigen por la ley peruana.
      </p>
    </app-legal-shell>
  `,
})
export class TerminosPage {}
