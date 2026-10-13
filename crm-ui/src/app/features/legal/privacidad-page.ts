import { Component } from '@angular/core';
import { LegalShell } from './legal-shell';

/**
 * Política de privacidad. Describe el flujo que existe hoy —el de `/pase`— y no
 * un tratamiento genérico: si mañana cambia lo que se recoge, esta página cambia.
 */
@Component({
  selector: 'app-privacidad-page',
  imports: [LegalShell],
  template: `
    <app-legal-shell
      titulo="Política de privacidad"
      actualizado="13 de octubre de 2026"
      entradilla="Qué datos te pedimos cuando sacas tu entrada, para qué los usamos y cómo pedir que los borremos."
    >
      <h2>Quién trata tus datos</h2>
      <p>
        RENASER (Renaser Lab), organizador de las sesiones a las que te inscribes desde esta
        web. Para cualquier asunto sobre tus datos personales escríbenos a
        <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a>.
      </p>

      <h2>Qué datos recogemos</h2>
      <p>Cuando rellenas el formulario para sacar tu entrada te pedimos cuatro cosas:</p>
      <ul>
        <li><strong>La sesión</strong> a la que quieres asistir.</li>
        <li><strong>Tu nombre y apellidos</strong>, que aparecen en tu entrada y que usamos para dirigirnos a ti.</li>
        <li><strong>Tu número de celular</strong>, que es por donde te llega el seguimiento por WhatsApp.</li>
        <li><strong>Tu correo electrónico</strong>, al que enviamos una copia de tu entrada con el código QR.</li>
      </ul>
      <p>Además, el sistema guarda por su cuenta:</p>
      <ul>
        <li>
          <strong>El consentimiento que marcaste</strong>: el texto exacto que aceptaste, su versión,
          la fecha y la dirección IP desde la que lo hiciste. Lo guardamos para poder demostrar que
          nos autorizaste a escribirte, no para perfilarte.
        </li>
        <li><strong>Tu entrada y su código QR</strong>, y el momento en que se escanea en la puerta.</li>
        <li><strong>Tu estado de asistencia</strong>: registrado, confirmado, asistió o no asistió.</li>
        <li>
          <strong>Los mensajes de WhatsApp</strong> que intercambias con nuestro número, en los dos
          sentidos. Un número conectado a la API de WhatsApp no tiene bandeja de entrada propia:
          guardarlos es la única forma que tenemos de leerte y de responderte.
        </li>
      </ul>
      <p>No te pedimos documento de identidad, ni datos de pago, ni datos de salud.</p>

      <h2>Para qué los usamos</h2>
      <ul>
        <li>Emitirte la entrada con código QR y enviártela por correo.</li>
        <li>Confirmarte el registro y recordarte la sesión por WhatsApp.</li>
        <li>Decirte dónde y a qué hora es, y responder tus dudas sobre ella.</li>
        <li>Controlar el acceso en la puerta el día del evento.</li>
        <li>Hacer seguimiento después del evento y, si lo pides, darte de baja.</li>
      </ul>
      <p>
        No vendemos tus datos, no los cedemos a terceros con fines comerciales y no los usamos para
        publicidad de otras empresas.
      </p>

      <h2>Con qué permiso</h2>
      <p>
        Con el tuyo. Antes de registrarte marcas una casilla que dice, literalmente:
        «Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y la
        información de esta sesión. Puedo pedir la baja en cualquier momento respondiendo BAJA».
      </p>
      <p>
        Sin esa casilla marcada no te registramos y no te escribimos. Ese consentimiento es
        revocable en cualquier momento, y revocarlo no te cuesta nada ni te penaliza.
      </p>

      <h2>Quién más los ve</h2>
      <p>Solo el equipo de RENASER y los proveedores que hacen falta para que esto funcione:</p>
      <ul>
        <li>
          <strong>Meta Platforms</strong>, a través de la API de WhatsApp Business, para entregar y
          recibir los mensajes. Meta trata esos mensajes según sus propias condiciones.
        </li>
        <li><strong>Amazon Web Services</strong>, donde está alojado el sistema y la base de datos.</li>
        <li>
          <strong>TikTok</strong>, solo para leer las cifras de la cuenta del propio centro, como se
          explica <a href="/privacidad#tiktok">más abajo</a>. No recibe tus datos de inscripción.
        </li>
        <li><strong>Nuestro proveedor de correo</strong>, para enviarte la entrada.</li>
      </ul>
      <p>
        Fuera de eso, solo entregamos datos si nos lo exige una autoridad competente conforme a la
        ley peruana.
      </p>

      <h2>Cuánto tiempo los guardamos</h2>
      <p>
        Mientras hagan falta para la sesión a la que te inscribiste y su seguimiento posterior, o
        hasta que nos pidas que los borremos, lo que ocurra antes.
      </p>
      <div class="aviso">
        <p>
          Con transparencia: hoy el borrado por antigüedad <strong>no está automatizado</strong>.
          Es una tarea pendiente en nuestro sistema. Mientras tanto, la vía segura y efectiva para
          que dejemos de tratar tus datos es que nos lo pidas —se atiende siempre—, y está explicada
          en <a href="/eliminacion-datos">Eliminar mis datos</a>.
        </p>
      </div>

      <h2 id="tiktok">La cuenta de TikTok del centro</h2>
      <p>
        Nuestro CRM interno puede conectarse a la cuenta de TikTok <strong>del propio
        centro</strong> (@centrorenaser_oficial) para que el equipo vea cómo va. Lo conecta una
        persona del equipo, que entra con esa cuenta en TikTok y acepta. Con ese permiso, el CRM
        solo <strong>lee</strong>:
      </p>
      <ul>
        <li><strong>El perfil de la cuenta</strong>: su nombre, su usuario y su foto.</li>
        <li>
          <strong>Sus cifras</strong>: seguidores, cuentas seguidas, «me gusta» totales y número de
          vídeos.
        </li>
        <li>
          <strong>Sus vídeos públicos</strong>: el título, la fecha, la duración, la portada, el
          enlace y cuántas vistas, «me gusta», comentarios y compartidos tiene cada uno.
        </li>
      </ul>
      <p>
        No publica nada, no envía mensajes y no lee quién ve los vídeos, quién los comenta ni qué
        escribe: solo los números. Tampoco usa estos datos para publicidad ni los cede a nadie.
      </p>
      <p>Para eso guarda:</p>
      <ul>
        <li>
          <strong>El permiso que da TikTok</strong>, cifrado y solo en nuestro servidor. Nunca llega
          al navegador.
        </li>
        <li>
          <strong>Una foto diaria de las cifras</strong> de la cuenta y de sus vídeos recientes, para
          ver la evolución día a día.
        </li>
      </ul>
      <p>
        <strong>Cómo se borra</strong>: al pulsar «Desconectar» en el CRM se retira el permiso en
        TikTok y se borra el que guardábamos; también puede retirarse desde los ajustes de TikTok.
        Las fotos diarias ya guardadas se conservan como historia de la cuenta del centro hasta que
        se pida borrarlas escribiendo a
        <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a>.
      </p>

      <h2>Qué derechos tienes</h2>
      <p>
        La Ley 29733 de Protección de Datos Personales del Perú te reconoce derecho a acceder a tus
        datos, a rectificarlos si están mal, a cancelarlos y a oponerte a que los tratemos. Para
        ejercerlos escribe a
        <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a> indicando tu nombre y el
        número de celular con el que te registraste. También puedes presentar un reclamo ante la
        Autoridad Nacional de Protección de Datos Personales.
      </p>

      <h2>Menores de edad</h2>
      <p>
        Nuestras sesiones están dirigidas a personas mayores de edad. Si eres menor, necesitas la
        autorización de tu padre, madre o tutor para registrarte.
      </p>

      <h2>Cambios en esta política</h2>
      <p>
        Si cambia lo que recogemos o para qué lo usamos, actualizamos esta página y cambiamos la
        fecha de arriba. Si el cambio es relevante y afecta a tus comunicaciones, te avisamos por
        el mismo canal por el que te escribimos.
      </p>
    </app-legal-shell>
  `,
})
export class PrivacidadPage {}
