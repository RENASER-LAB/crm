import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

/**
 * El marco común de /privacidad, /terminos y /eliminacion-datos.
 *
 * Las tres son públicas y las abre gente de fuera del equipo desde el móvil
 * —incluido el revisor de Meta, que exige una URL de política y otra de
 * eliminación de datos para publicar la App—. De ahí las mismas decisiones que
 * gobiernan /entrada y /pase:
 *
 * 1. **Paleta clara fijada a mano.** Un tema oscuro heredado del sistema deja
 *    estas páginas ilegibles en la mitad de los móviles, y son documentos que
 *    alguien puede tener que leer entero.
 * 2. **Sin barra de navegación** (`fullscreen: true` en la ruta): quien las abre
 *    no tiene por qué ver la consola interna.
 * 3. **Sin llamadas a la API.** Son texto: tienen que cargar aunque el backend
 *    esté caído, que es justo cuando alguien busca cómo darse de baja.
 */
@Component({
  selector: 'app-legal-shell',
  imports: [RouterLink],
  template: `
    <article class="hoja">
      <header>
        <div class="marca">RENASER</div>
        <h1>{{ titulo() }}</h1>
        <p class="entradilla">{{ entradilla() }}</p>
        <p class="fecha">Última actualización: {{ actualizado() }}</p>
      </header>

      <div class="cuerpo">
        <ng-content />
      </div>

      <footer>
        <p class="contacto">
          ¿Dudas sobre tus datos? Escríbenos a
          <a href="mailto:renaserlab@gmail.com">renaserlab&#64;gmail.com</a>.
        </p>
        <nav class="otras">
          <a routerLink="/privacidad">Privacidad</a>
          <a routerLink="/terminos">Términos</a>
          <a routerLink="/eliminacion-datos">Eliminar mis datos</a>
        </nav>
      </footer>
    </article>
  `,
  styles: `
    :host {
      display: block;
      min-height: 100dvh;
      background: #f4f5f7;
      color: #18181b;
      font: 15px/1.6 system-ui, -apple-system, 'Segoe UI', sans-serif;
      padding: 24px 16px 48px;
    }

    .hoja {
      max-width: 680px;
      margin: 0 auto;
      background: #fff;
      border: 1px solid #e4e4e7;
      border-radius: 20px;
      padding: 30px 24px;
      box-shadow: 0 18px 50px rgb(0 0 0 / 8%);
    }

    .marca {
      font-size: 10.5px;
      font-weight: 800;
      letter-spacing: .14em;
      text-transform: uppercase;
      color: #15803d;
    }

    h1 {
      margin: 8px 0 8px;
      font-size: 26px;
      line-height: 1.15;
      letter-spacing: -.03em;
    }

    .entradilla { margin: 0 0 10px; color: #52525b; }
    .fecha { margin: 0; font-size: 13px; color: #71717a; }

    .cuerpo { margin-top: 26px; }

    .cuerpo ::ng-deep h2 {
      margin: 30px 0 10px;
      font-size: 17px;
      letter-spacing: -.01em;
    }

    .cuerpo ::ng-deep h2:first-child { margin-top: 0; }
    .cuerpo ::ng-deep p { margin: 0 0 12px; }
    .cuerpo ::ng-deep ul { margin: 0 0 12px; padding-left: 20px; }
    .cuerpo ::ng-deep li { margin-bottom: 7px; }
    .cuerpo ::ng-deep a { color: #15803d; }

    /* El dato que la gente viene a copiar: que se vea como un dato y no como texto. */
    .cuerpo ::ng-deep .dato {
      display: inline-block;
      background: #f4f4f5;
      border: 1px solid #e4e4e7;
      border-radius: 6px;
      padding: 1px 7px;
      font-family: ui-monospace, 'SF Mono', Menlo, monospace;
      font-size: 13.5px;
    }

    .cuerpo ::ng-deep .aviso {
      background: #fffbeb;
      border: 1px solid #fde68a;
      border-radius: 12px;
      padding: 14px 16px;
      color: #92400e;
    }

    .cuerpo ::ng-deep .aviso p:last-child { margin-bottom: 0; }

    footer {
      margin-top: 34px;
      padding-top: 20px;
      border-top: 1px solid #e4e4e7;
    }

    .contacto { margin: 0 0 14px; color: #52525b; font-size: 14px; }
    .contacto a, footer a { color: #15803d; }

    .otras {
      display: flex;
      flex-wrap: wrap;
      gap: 8px 18px;
      font-size: 14px;
    }
  `,
})
export class LegalShell {
  readonly titulo = input.required<string>();
  readonly entradilla = input.required<string>();
  readonly actualizado = input('21 de septiembre de 2026');
}
