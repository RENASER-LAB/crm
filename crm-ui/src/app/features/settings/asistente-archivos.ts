import { Component, computed, inject, input, output, signal } from '@angular/core';
import {
  LIMITES_ASISTENTE,
  LIMITE_FOTO_BYTES,
  LIMITE_NOTA_BYTES,
  Numero,
  NumerosApi,
  TIPOS_FOTO,
  TIPOS_NOTA,
  falloNumero,
} from '../../core/numeros/numeros-api';

/** Lo que impide subir una foto, antes de molestar al servidor. */
export function errorDeFoto(a: Pick<File, 'type' | 'size'>): string | null {
  if (!(TIPOS_FOTO as readonly string[]).includes(a.type)) return 'La foto debe ser PNG o JPG.';
  if (a.size > LIMITE_FOTO_BYTES) return 'La foto pesa más de 5 MB.';
  return null;
}

/** Lo que impide subir una nota de voz. */
export function errorDeNota(a: Pick<File, 'type' | 'size'>, yaHay: number): string | null {
  if (yaHay >= LIMITES_ASISTENTE.notas) return `Ya hay ${LIMITES_ASISTENTE.notas} notas de voz: quita una para subir otra.`;
  if (!(TIPOS_NOTA as readonly string[]).includes(a.type)) return 'La nota debe ser un audio (OGG, MP3, M4A, AAC o AMR).';
  if (a.size > LIMITE_NOTA_BYTES) return 'La nota pesa más de 16 MB.';
  return null;
}

/**
 * Foto y notas de voz del asistente de un número (spec 038, C3). Los archivos se suben y se quitan al momento (no esperan al
 * «Guardar» del formulario); el CRM los guarda y avisa al bot. Al terminar, la lista de números se vuelve a leer.
 */
@Component({
  selector: 'app-asistente-archivos',
  template: `
    <div class="bloque">
      <div class="foto">
        @if (numero().asistenteFoto && !fotoRota()) {
          <img [src]="urlFoto()" alt="Foto del asistente" (error)="fotoRota.set(true)" />
        } @else {
          <span class="sin-foto" aria-hidden="true">Sin foto</span>
        }
        <div class="acciones">
          <input #foto type="file" class="oculto" accept="image/png,image/jpeg" aria-label="Archivo de la foto" (change)="subirFoto($event)" />
          <button type="button" class="subir-foto" [disabled]="ocupado()" (click)="foto.click()">
            {{ numero().asistenteFoto ? 'Cambiar foto' : 'Subir foto' }}
          </button>
          @if (numero().asistenteFoto) {
            <button type="button" class="quitar-foto" [disabled]="ocupado()" (click)="quitarFoto()">Quitar foto</button>
          }
        </div>
      </div>

      <div class="notas">
        <span class="etiqueta">Notas de voz <span class="muted">({{ notas().length }}/{{ max }})</span></span>
        @if (notas().length) {
          <ul class="lista" aria-label="Notas de voz del asistente">
            @for (nota of notas(); track nota.id) {
              <li [attr.data-nota]="nota.id">
                <span class="nombre">{{ nota.etiqueta || 'Sin etiqueta' }}</span>
                <audio controls preload="none" [src]="urlNota(nota.id)" [attr.aria-label]="'Escuchar ' + (nota.etiqueta || 'la nota')"></audio>
                <button type="button" class="quitar-nota" [disabled]="ocupado()" (click)="quitarNota(nota.id)"
                        [attr.aria-label]="'Quitar ' + (nota.etiqueta || 'la nota')">Quitar</button>
              </li>
            }
          </ul>
        }
        @if (notas().length < max) {
          <div class="nueva">
            <input name="etiquetaNota" type="text" [maxLength]="limiteEtiqueta" [value]="etiqueta()" aria-label="Etiqueta de la nota de voz"
                   placeholder="Etiqueta (ej.: saludo)" (input)="etiqueta.set($any($event.target).value)" />
            <input #nota type="file" class="oculto" accept="audio/ogg,audio/mpeg,audio/mp4,audio/aac,audio/amr" aria-label="Archivo de la nota de voz"
                   (change)="subirNota($event)" />
            <button type="button" class="subir-nota" [disabled]="ocupado()" (click)="nota.click()">Subir nota de voz</button>
          </div>
        } @else {
          <p class="muted">Ya hay {{ max }} notas de voz: quita una para subir otra.</p>
        }
      </div>

      @if (aviso(); as a) { <p [class.error]="a.malo" [attr.role]="a.malo ? 'alert' : 'status'">{{ a.texto }}</p> }
    </div>
  `,
  styles: `
    .bloque { display: grid; gap: var(--e-3); }
    .foto { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; }
    img, .sin-foto { width: 4rem; height: 4rem; border-radius: 50%; object-fit: cover; }
    .sin-foto { display: grid; place-items: center; background: var(--superficie-2); color: var(--texto-sec); font-size: var(--fs-xs); text-align: center; }
    .acciones, .nueva { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .oculto { display: none; }
    .notas { display: grid; gap: var(--e-2); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .lista li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .nombre { flex: 1 1 8rem; overflow-wrap: anywhere; }
    audio { max-width: 100%; }
    p { margin: 0; }
    .error { color: var(--peligro); }
  `,
})
export class AsistenteArchivos {
  private readonly api = inject(NumerosApi);

  readonly numero = input.required<Numero>();
  /** Algo cambió en el servidor: la pantalla vuelve a leer los números. */
  readonly cambiado = output<void>();

  protected readonly max = LIMITES_ASISTENTE.notas;
  protected readonly limiteEtiqueta = LIMITES_ASISTENTE.etiquetaNota;
  protected readonly etiqueta = signal('');
  protected readonly ocupado = signal(false);
  protected readonly fotoRota = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  protected readonly notas = computed(() => this.numero().asistenteNotasVoz ?? []);
  protected readonly urlFoto = computed(() => this.api.urlFoto(this.numero().id, this.numero().revision));

  protected urlNota(id: string): string {
    return this.api.urlNota(this.numero().id, id);
  }

  protected subirFoto(evento: Event): Promise<void> {
    const archivo = tomar(evento);
    if (!archivo) return Promise.resolve();
    const mal = errorDeFoto(archivo);
    if (mal) return this.rechazar(mal);
    return this.hacer(() => this.api.subirFoto(this.numero().id, archivo), 'Foto guardada.', () => this.fotoRota.set(false));
  }

  protected quitarFoto(): Promise<void> {
    return this.hacer(() => this.api.quitarFoto(this.numero().id), 'Foto quitada.');
  }

  protected subirNota(evento: Event): Promise<void> {
    const archivo = tomar(evento);
    if (!archivo) return Promise.resolve();
    const mal = errorDeNota(archivo, this.notas().length);
    if (mal) return this.rechazar(mal);
    const etiqueta = this.etiqueta();
    return this.hacer(() => this.api.subirNota(this.numero().id, archivo, etiqueta), 'Nota de voz guardada.', () => this.etiqueta.set(''));
  }

  protected quitarNota(id: string): Promise<void> {
    return this.hacer(() => this.api.quitarNota(this.numero().id, id), 'Nota quitada.');
  }

  private rechazar(texto: string): Promise<void> {
    this.aviso.set({ texto, malo: true });
    return Promise.resolve();
  }

  private async hacer(llamada: () => Promise<unknown>, listo: string, alTerminar?: () => void): Promise<void> {
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      await llamada();
      alTerminar?.();
      this.aviso.set({ texto: listo, malo: false });
      this.cambiado.emit();
    } catch (e) {
      const f = falloNumero(e, 'No se pudo guardar el archivo. Vuelve a intentarlo.');
      this.aviso.set({ texto: f.message, malo: true });
      // Un 409 de la revisión o de «demasiadas notas» significa que el servidor ya tiene otra cosa: se vuelve a leer.
      if (f.status === 409) this.cambiado.emit();
    } finally {
      this.ocupado.set(false);
    }
  }
}

function tomar(evento: Event): File | null {
  const campo = evento.target as HTMLInputElement;
  const archivo = campo.files?.[0] ?? null;
  campo.value = '';
  return archivo;
}
