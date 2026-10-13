import { Component } from '@angular/core';
import { LegalShell } from './legal-shell';

/**
 * Instrucciones de eliminación de datos.
 *
 * Es además la URL que Meta exige a una App que trata datos de personas, así que
 * tiene que ser pública, estable y describir un procedimiento que de verdad
 * funcione. Las palabras que corta el bot son las de `TextoBaja`: si allí se
 * añade una, se añade aquí.
 */
@Component({
  selector: 'app-eliminacion-datos-page',
  imports: [LegalShell],
  template: `
    <app-legal-shell
      titulo="Eliminar mis datos"
      actualizado="13 de octubre de 2026"
      entradilla="Cómo dejar de recibir mensajes y cómo pedir que borremos lo que tenemos de ti."
    >
      <h2>Dos cosas distintas</h2>
      <p>
        <strong>Darte de baja</strong> es dejar de recibir mensajes. Es inmediato y lo haces tú
        mismo desde WhatsApp.
      </p>
      <p>
        <strong>Eliminar tus datos</strong> es que borremos lo que guardamos sobre ti. Eso hay que
        pedirlo por correo y lo hacemos a mano.
      </p>

      <h2>1 · Darte de baja ahora mismo</h2>
      <p>
        Responde por WhatsApp a <span class="dato">+51 928 439 930</span> con cualquiera de estas
        palabras:
      </p>
      <ul>
        <li><span class="dato">BAJA</span></li>
        <li><span class="dato">STOP</span></li>
        <li><span class="dato">dar de baja</span></li>
        <li><span class="dato">darme de baja</span></li>
        <li><span class="dato">no me escribas</span></li>
      </ul>
      <p>
        Da igual si las escribes en mayúsculas, en minúsculas o con tilde, y da igual si van dentro
        de una frase más larga. En cuanto lo recibimos dejamos de enviarte mensajes.
      </p>
      <div class="aviso">
        <p>
          Ten en cuenta una cosa antes de hacerlo: la baja se aplica a
          <strong>tu número, para todo</strong>, y no solo a la sesión en la que estés. También
          impide que vuelvas a sacar entrada con ese mismo número: el formulario te rechazará el
          registro.
        </p>
        <p>
          Si más adelante quieres volver, no basta con registrarte otra vez — escríbenos a
          <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a> y reactivamos tu número
          a mano.
        </p>
      </div>

      <h2>2 · Pedir que borremos tus datos</h2>
      <p>
        Escribe a <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a> con el asunto
        <span class="dato">Eliminar mis datos</span> e incluye:
      </p>
      <ul>
        <li>Tu nombre y apellidos, tal como te registraste.</li>
        <li>El número de celular con el que te registraste.</li>
        <li>El correo con el que te registraste, si lo recuerdas.</li>
      </ul>
      <p>
        Necesitamos el celular porque es lo que identifica tu registro: sin él no podemos saber qué
        borrar. Si escribes desde un correo distinto al que usaste, podemos pedirte que lo confirmes
        antes de borrar nada, para que nadie pueda eliminar los datos de otra persona.
      </p>

      <h2>Qué borramos</h2>
      <ul>
        <li>Tu nombre, tu celular y tu correo.</li>
        <li>Tu inscripción a las sesiones y tu estado de asistencia.</li>
        <li>Tus entradas y sus códigos QR, que dejan de ser válidos.</li>
        <li>Tu conversación de WhatsApp con nosotros.</li>
      </ul>

      <h2>Qué se conserva, y por qué</h2>
      <p>
        Conservamos tu número en una lista interna de exclusión, sin nombre ni correo asociados. Es
        la única forma de garantizar que no volvamos a escribirte por error si alguien te vuelve a
        subir a una lista. Si borrásemos también eso, la baja duraría hasta el siguiente registro.
      </p>
      <p>
        También podemos conservar registros mínimos de auditoría —qué se envió y cuándo— si una
        obligación legal lo exige, sin usarlos para volver a contactarte.
      </p>

      <h2 id="tiktok">Los datos de TikTok</h2>
      <p>
        De TikTok solo leemos la cuenta del propio centro, no la de las personas que se inscriben.
        Para borrar lo que guardamos de ella:
      </p>
      <ul>
        <li>
          <strong>El permiso de TikTok</strong>: «Desconectar» en el CRM lo retira en TikTok y lo
          borra de nuestro servidor en el acto. También se puede retirar desde los ajustes de la
          cuenta en TikTok.
        </li>
        <li>
          <strong>Las fotos diarias de las cifras</strong>: se conservan al desconectar. Para que las
          borremos, escribe a <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a> con
          el asunto <span class="dato">Eliminar datos de TikTok</span>.
        </li>
      </ul>

      <h2>Plazo</h2>
      <p>
        La baja por WhatsApp es inmediata. Las solicitudes de eliminación por correo las atendemos
        lo antes posible y, como máximo, dentro de los plazos que fija la Ley 29733 de Protección de
        Datos Personales del Perú. Te confirmamos por correo cuando esté hecho.
      </p>

      <h2>Si tienes un problema</h2>
      <p>
        Si no te respondemos o no estás conforme con cómo lo hemos resuelto, puedes presentar un
        reclamo ante la Autoridad Nacional de Protección de Datos Personales del Perú. Antes de eso,
        inténtalo con nosotros: <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a>.
      </p>
    </app-legal-shell>
  `,
})
export class EliminacionDatosPage {}
