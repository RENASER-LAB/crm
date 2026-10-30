import { Component, inject, signal } from '@angular/core';
import { ColaEscaneos } from '../../core/checkin/cola-escaneos';
import { SettingsStore } from '../../core/settings/settings-store';
import { AparienciaAjustes } from './apariencia-ajustes';
import { CalendarioContactoTarjeta } from './calendario-contacto';
import { CobrosAjustes } from './cobros-ajustes';
import { FaqBot } from './faq-bot';
import { GruposWhatsapp } from './grupos-whatsapp';
import { NumerosWhatsapp } from './numeros-whatsapp';
import { RedesLimites } from './redes-limites';

@Component({
  selector: 'app-settings-page',
  imports: [AparienciaAjustes, CalendarioContactoTarjeta, CobrosAjustes, FaqBot, GruposWhatsapp, NumerosWhatsapp, RedesLimites],
  template: `
    <header class="page-head"><h1>Ajustes</h1></header>

    <!-- Para todo el equipo (spec 011, T027): lo demás de esta página es de este dispositivo. -->
    <section aria-labelledby="t-faq">
      <h2 id="t-faq">Lo que el bot sabe en general</h2>
      <app-faq-bot />
    </section>

    <section aria-labelledby="t-numeros">
      <h2 id="t-numeros">Números de WhatsApp</h2>
      <app-numeros-whatsapp />
    </section>

    <section aria-labelledby="t-grupos">
      <h2 id="t-grupos">Grupos de WhatsApp</h2>
      <app-grupos-whatsapp />
    </section>

    <section aria-labelledby="t-cobros">
      <h2 id="t-cobros">Cobros</h2>
      <app-cobros-ajustes />
    </section>

    <section aria-labelledby="t-redes">
      <h2 id="t-redes">Redes: límites y avisos</h2>
      <app-redes-limites />
    </section>

    <section aria-labelledby="t-calendario">
      <h2 id="t-calendario">Calendario de contacto</h2>
      <app-calendario-contacto />
    </section>

    <section>
      <h2>Apariencia</h2>
      <app-apariencia-ajustes />
    </section>

    <section>
      <h2>Quién opera</h2>
      <div class="card bloque">
        <label>
          <span class="etiqueta">Nombre del staff</span>
          <input
            type="text"
            placeholder="Nombre y apellido"
            [value]="settings.staffUsuario()"
            (input)="settings.staffUsuario.set($any($event.target).value)"
          />
        </label>
        <p class="nota muted">
          Queda registrado en la auditoría de cada check-in manual. Sin esto no se puede
          dejar entrar a nadie a mano.
        </p>
      </div>
    </section>

    <section>
      <h2>Este dispositivo</h2>
      <div class="card bloque">
        <div>
          <span class="etiqueta">Identificador</span>
          <p class="id"><code>{{ settings.dispositivoId }}</code></p>
        </div>
        <p class="nota muted">
          Se generó solo la primera vez y acompaña a cada escaneo. Sirve para saber por
          qué puerta entró cada persona.
        </p>
      </div>
    </section>

    <section>
      <h2>Cola de escaneos</h2>
      <div class="card bloque">
        <div class="fila">
          <div>
            <span class="etiqueta">Sin enviar</span>
            <p class="num grande">{{ cola.pendientes() }}</p>
          </div>
          <button (click)="sincronizar()" [disabled]="cola.pendientes() === 0 || sincronizando()">
            {{ sincronizando() ? 'Enviando…' : 'Enviar ahora' }}
          </button>
        </div>

        @if (!cola.persiste()) {
          <p class="nota error">
            Este navegador no permite guardar en el dispositivo. Los escaneos se pierden si
            cierras la aplicación: no la cierres con la cola llena.
          </p>
        } @else {
          <p class="nota muted">
            Cada escaneo se guarda antes de enviarse y se reintenta solo al volver la red.
          </p>
        }
      </div>
    </section>
  `,
  styles: `
    section { margin-bottom: var(--e-5); }
    h2 { margin-bottom: var(--e-2); }

    .bloque {
      padding: var(--e-4);
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }

    label { display: flex; flex-direction: column; gap: var(--e-1); max-width: 24rem; }

    .fila { display: flex; align-items: flex-end; justify-content: space-between; gap: var(--e-4); }

    .id { margin: 0.2rem 0 0; word-break: break-all; }
    .grande { margin: 0.1rem 0 0; font-size: 1.75rem; font-weight: 620; line-height: 1; }
    .nota { margin: 0; font-size: 0.875rem; max-width: 46ch; }
  `,
})
export class SettingsPage {
  protected readonly settings = inject(SettingsStore);
  protected readonly cola = inject(ColaEscaneos);

  protected readonly sincronizando = signal(false);

  constructor() {
    // La pantalla puede abrirse sin haber pasado por el escáner: hay que
    // preguntar por la cola para que el contador no muestre cero de mentira.
    void this.cola.iniciar();
  }

  protected async sincronizar(): Promise<void> {
    this.sincronizando.set(true);
    try {
      await this.cola.sincronizar();
    } finally {
      this.sincronizando.set(false);
    }
  }
}
