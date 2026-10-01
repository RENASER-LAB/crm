import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute } from '@angular/router';
import { estaVencido, leerToken } from '../../core/checkin/ticket';
import { decodificarPase, type Pase } from '../../core/qr/pase';
import { svgDe } from '../../core/qr/qr-svg';
import { formatoDia } from '../../shared/fechas';

/**
 * La entrada del asistente: `/entrada#<pase>`.
 *
 * Es la única página del proyecto que abre alguien de fuera del equipo, casi
 * siempre desde el móvil y en la cola de la puerta. De ahí las tres decisiones
 * que la gobiernan:
 *
 * 1. **No pide nada a la API.** Todo lo que dibuja viene del fragmento de la
 *    URL. En el local no hay cobertura y la entrada tiene que verse igual.
 * 2. **El QR sobre blanco, pase lo que pase.** El lector de la puerta necesita
 *    contraste; un tema oscuro heredado del sistema haría fallar la lectura.
 * 3. **Empuja a la captura de pantalla.** Es lo que de verdad garantiza que la
 *    entrada esté disponible aunque se quede sin datos o sin batería el correo.
 */
@Component({
  selector: 'app-entrada-page',
  template: `
    @if (pase(); as p) {
      <article class="entrada" [class.vencida]="vencida()">
        <header>
          <div class="marca">RENASER</div>
          @if (p.sesion) {
            <h1>{{ p.sesion }}</h1>
          } @else {
            <h1>Tu entrada</h1>
          }
          @if (p.fecha) {
            <p class="fecha">{{ dia(p.fecha) }}</p>
          }
        </header>

        <div class="lienzo">
          <div class="qr-codigo" [innerHTML]="svg()"></div>
          @if (vencida()) {
            <p class="sello">CADUCADA</p>
          }
        </div>

        @if (p.nombre) {
          <p class="nombre">{{ p.nombre }}</p>
        }

        @if (vencida()) {
          <p class="aviso malo">
            Esta entrada corresponde a un día que ya terminó. Si crees que es un error,
            escríbenos por WhatsApp y te enviamos una nueva.
          </p>
        } @else {
          <ol class="instrucciones">
            <li><span><strong>Toma una captura de pantalla.</strong> Así la tienes aunque te quedes sin datos.</span></li>
            <li><span><strong>Sube el brillo al máximo</strong> cuando te toque pasar.</span></li>
            <li><span>Muestra este código en la puerta. Se escanea en un segundo.</span></li>
          </ol>
        }

        <footer>
          <p class="unica">Este código es personal y sirve una sola vez.</p>
        </footer>
      </article>
    } @else {
      <article class="entrada rota">
        <div class="marca">RENASER</div>
        <h1>No pudimos leer tu entrada</h1>
        <p class="aviso malo">
          Puede que el enlace se haya cortado al copiarlo. Ábrelo directamente desde el
          correo o el mensaje que te enviamos, sin copiar y pegar.
        </p>
      </article>
    }
  `,
  styles: `
    /* Blanco fijo: esta página no hereda el tema del sistema porque el lector de
       la puerta necesita el contraste máximo entre el código y su fondo. */
    :host {
      display: flex;
      justify-content: center;
      min-height: 100dvh;
      padding: var(--e-4);
      background: #f4f4f5;
      color: #18181b;
      color-scheme: light;
    }

    .entrada {
      width: 100%;
      max-width: 27rem;
      align-self: start;
      padding: var(--e-5);
      background: #ffffff;
      border-radius: var(--r-lg);
      box-shadow: 0 10px 40px -12px rgb(24 24 27 / 0.22);
      text-align: center;
    }

    .marca {
      font-size: 0.875rem;
      font-weight: 700;
      letter-spacing: 0.18em;
      color: #71717a;
    }

    h1 {
      margin: var(--e-2) 0 0;
      font-size: 1.35rem;
      line-height: 1.2;
      letter-spacing: -0.02em;
    }

    .fecha {
      margin: var(--e-1) 0 0;
      color: #52525b;
      font-size: 0.9375rem;
      text-transform: capitalize;
    }

    /* El lienzo es el blanco que rodea al código. La zona muda ya la trae el SVG,
       pero un margen generoso extra evita que el borde del móvil o el dedo del
       asistente entren en el encuadre del lector. */
    .lienzo {
      position: relative;
      margin: var(--e-5) 0;
      padding: var(--e-3);
      background: #ffffff;
      border: 1px solid var(--c-200);
      border-radius: var(--r-md);
    }

    .sello {
      position: absolute;
      inset: 50% 0 auto;
      transform: translateY(-50%) rotate(-11deg);
      margin: 0;
      padding: var(--e-2) 0;
      background: rgb(180 35 24 / 0.92);
      color: #ffffff;
      font-size: 1.5rem;
      font-weight: 700;
      letter-spacing: 0.14em;
    }

    .vencida .qr-codigo { opacity: 0.25; }

    .nombre {
      margin: 0;
      font-size: 1.05rem;
      font-weight: 600;
    }

    .instrucciones {
      margin: var(--e-5) 0 0;
      padding: 0;
      list-style: none;
      display: grid;
      gap: var(--e-2);
      text-align: left;
      font-size: 0.9375rem;
      line-height: 1.45;
      color: #3f3f46;
      counter-reset: paso;

      /* Dos hijos de rejilla exactos: el número y un único <span> con todo el
         texto. Si el texto va suelto en el <li>, el navegador lo coloca en una
         celda propia de 1.5rem y la frase sale una palabra por línea. */
      li {
        display: grid;
        grid-template-columns: 1.5rem 1fr;
        align-items: start;
        gap: var(--e-2);
        counter-increment: paso;
      }
      li::before {
        content: counter(paso);
        display: grid;
        place-items: center;
        width: 1.5rem;
        height: 1.5rem;
        border-radius: var(--r-full);
        background: #18181b;
        color: #ffffff;
        font-size: 0.875rem;
        font-weight: 700;
      }
      strong { font-weight: 620; }
    }

    .aviso {
      margin: var(--e-4) 0 0;
      font-size: 0.9375rem;
      line-height: 1.5;
      text-align: left;
    }
    .aviso.malo { color: #b42318; }

    footer {
      margin-top: var(--e-5);
      padding-top: var(--e-3);
      border-top: 1px solid var(--c-200);
    }

    .unica {
      margin: 0;
      font-size: 0.875rem;
      color: #71717a;
    }

    .rota h1 { margin-top: var(--e-3); }

    /* Impresa, la entrada no necesita sombras ni fondos: solo el código nítido. */
    @media print {
      :host { background: #ffffff; padding: 0; }
      .entrada { box-shadow: none; max-width: none; }
      .instrucciones { display: none; }
    }
  `,
})
export class EntradaPage {
  private readonly sanitizer = inject(DomSanitizer);

  /**
   * Del router y no de `location.hash`: cambiar solo el fragmento no recrea el
   * componente, así que leerlo una vez en el constructor deja la entrada
   * anterior en pantalla. Pasa de verdad —alguien con dos días inscritos abre
   * el segundo enlace— y el asistente acabaría enseñando el QR equivocado.
   */
  private readonly fragmento = toSignal(inject(ActivatedRoute).fragment, {
    initialValue: null,
  });

  protected readonly pase = computed<Pase | null>(() => {
    const fragmento = this.fragmento();
    return fragmento ? decodificarPase(fragmento) : null;
  });

  protected readonly vencida = computed(() => {
    const token = this.pase()?.token;
    if (!token) return false;

    const leido = leerToken(token);
    // Un token que no se deja leer aquí igual puede ser bueno para el servidor:
    // esta página no valida nada, solo avisa de lo evidente.
    return leido !== null && estaVencido(leido.claims);
  });

  /**
   * El SVG lo produce `svgDe` a partir del token: de la entrada solo salen
   * números —la matriz de módulos— y el único texto que se inserta, el título,
   * va escapado en el propio generador. No hay camino por el que el fragmento
   * de la URL llegue al DOM como marcado, así que el bypass es seguro.
   */
  protected readonly svg = computed<SafeHtml>(() => {
    const pase = this.pase();
    if (!pase) return '';

    return this.sanitizer.bypassSecurityTrustHtml(
      svgDe(pase.token, { titulo: 'Código QR de tu entrada' }),
    );
  });

  protected readonly dia = formatoDia;
}
