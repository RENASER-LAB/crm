import { Component, computed, inject, input, linkedSignal, resource, signal } from '@angular/core';
import { BandejaApi } from '../../core/conversaciones/bandeja-api';
import { Numero, NumerosApi, etiquetaNumero } from '../../core/numeros/numeros-api';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
import { GUARDAR_ARCHIVO } from '../campanas/flyer/descarga';

/** Del más reciente al más antiguo; los que no tienen fechas, al final. */
export function ordenarPorFecha(eventos: EventoAdminResumen[]): EventoAdminResumen[] {
  return [...eventos].sort((a, b) => {
    if (!a.primerDia && !b.primerDia) return a.nombre.localeCompare(b.nombre, 'es');
    if (!a.primerDia) return 1;
    if (!b.primerDia) return -1;
    return b.primerDia.localeCompare(a.primerDia);
  });
}

/**
 * Panel «Exportar a Excel» de Conversaciones (spec 024): la lista de números que le escribieron al
 * bot, de todos los chats o de un evento. Baja un `.xlsx` con Número y Nombre. Si nadie le ha
 * escrito no baja nada y lo dice; si el bot no responde, avisa sin dejar un archivo a medias.
 */
@Component({
  selector: 'app-exportar-contactos',
  template: `
    <section class="exp" aria-label="Exportar contactos a Excel">
      <label class="exp-campo">
        <span>Qué chats exportar</span>
        <select
          [value]="eventoId()"
          (change)="elegir($any($event.target).value)"
          [disabled]="descargando()"
        >
          <option value="">Todos los chats</option>
          @for (e of eventos(); track e.id) {
            <option [value]="e.id">{{ e.nombre }}</option>
          }
        </select>
      </label>
      @if (numeros().length > 1) {
        <label class="exp-campo">
          <span>De qué número</span>
          <select
            [value]="cuentaId()"
            (change)="elegirNumero($any($event.target).value)"
            [disabled]="descargando()"
          >
            <option value="">Todos los números</option>
            @for (n of numeros(); track n.id) {
              <option [value]="n.id" [selected]="n.id === cuentaId()">{{ etiqueta(n) }}</option>
            }
          </select>
        </label>
      }
      <button
        type="button"
        class="primary exp-boton"
        (click)="descargar()"
        [attr.aria-disabled]="descargando() || null"
      >
        {{ descargando() ? 'Descargando…' : 'Descargar' }}
      </button>
      <p
        class="exp-aviso"
        [class.mala]="aviso()?.tipo === 'error'"
        aria-live="polite"
        [attr.role]="aviso()?.tipo === 'error' ? 'alert' : null"
      >
        {{ aviso()?.texto }}
      </p>
    </section>
  `,
  styles: `
    :host {
      display: block;
      margin-bottom: var(--e-3);
    }
    .exp {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--e-2) var(--e-3);
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
      background: var(--superficie);
    }
    .exp-campo {
      display: grid;
      gap: 0.25rem;
      flex: 1 1 16rem;
      min-width: 0;
      font-size: var(--fs-sm);
      font-weight: 550;
    }
    .exp-campo select {
      width: 100%;
      min-width: 0;
    }
    /* No se apaga con «disabled»: perdería el foco y no se sabría que terminó. */
    .exp-boton { border-radius: var(--r-full); background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }
    .exp-boton[aria-disabled] { opacity: 0.6; cursor: progress; }
    .exp-aviso {
      flex: 1 0 100%;
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .exp-aviso:empty {
      display: none;
    }
    .exp-aviso.mala {
      color: var(--mal-texto);
    }
    @media (max-width: 640px) {
      .exp-campo {
        flex-basis: 100%;
      }
      .exp-boton {
        width: 100%;
      }
    }
  `,
})
export class ExportarContactos {
  private readonly bandeja = inject(BandejaApi);
  private readonly gestion = inject(GestionEventos);
  private readonly guardar = inject(GUARDAR_ARCHIVO);
  private readonly numerosApi = inject(NumerosApi);

  /** Si la lista de eventos no carga, igual se puede exportar «Todos los chats». */
  private readonly lista = resource({
    loader: () => this.gestion.listar().catch(() => [] as EventoAdminResumen[]),
  });
  protected readonly eventos = computed(() => ordenarPorFecha(this.lista.value() ?? []));

  /** Los números de WhatsApp (spec 025): la opción «De qué número» sale solo si hay más de uno. */
  private readonly listaNumeros = resource({
    loader: () => this.numerosApi.listar().catch(() => [] as Numero[]),
  });
  protected readonly numeros = computed(() => this.listaNumeros.value() ?? []);
  /** El que se está viendo: es el que se quiere exportar. */
  readonly numero = input('');
  protected readonly cuentaId = linkedSignal(() => this.numero());
  protected readonly eventoId = signal('');
  protected readonly descargando = signal(false);
  protected readonly aviso = signal<{ tipo: 'info' | 'error'; texto: string } | null>(null);

  protected elegir(id: string): void {
    this.eventoId.set(id);
    this.aviso.set(null);
  }

  protected elegirNumero(id: string): void {
    this.cuentaId.set(id);
    this.aviso.set(null);
  }

  protected etiqueta(n: Numero): string {
    return etiquetaNumero(n);
  }

  protected async descargar(): Promise<void> {
    if (this.descargando()) return;
    const evento = this.eventoId();
    const cuenta = this.cuentaId();
    this.descargando.set(true);
    this.aviso.set(null);
    try {
      const archivo = await this.bandeja.exportarContactos(evento || undefined, cuenta || undefined);
      if (!archivo) {
        this.aviso.set({
          tipo: 'info',
          texto: cuenta
            ? evento
              ? 'Nadie de este evento le ha escrito a este número todavía'
              : 'Nadie le ha escrito a este número todavía'
            : evento
              ? 'Nadie de este evento le ha escrito al bot todavía'
              : 'Nadie le ha escrito al bot todavía',
        });
      } else {
        this.guardar(archivo.blob, archivo.nombre);
      }
    } catch {
      this.aviso.set({ tipo: 'error', texto: 'No se pudo armar la lista, intenta en un momento' });
    } finally {
      this.descargando.set(false);
    }
  }
}
