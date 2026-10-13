import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  InjectionToken,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { FlyerVista, Foco } from '../../../core/api/models';
import { tamanoLegible } from '../../../core/campanas/campanas-api';
import { blobADataUri } from './exportar-png';
import { FlyerService } from './flyer.service';
import { rescatarFoco } from './foco';

/** 7 MB, como el servidor (FR-017). */
export const FOTO_MAX_BYTES = 7_340_032;
/** Por debajo de esto, en el formato historia (1080 de ancho) la foto se amplía y puede verse borrosa. */
export const LADO_MINIMO = 1080;

export const ENCUADRES: { id: Foco; nombre: string }[] = [
  { id: 'IZQUIERDA', nombre: 'Izquierda' },
  { id: 'CENTRO', nombre: 'Centro' },
  { id: 'DERECHA', nombre: 'Derecha' },
];

/** Lo que se puede decir antes de subir: así no se gasta una subida de 7 MB en balde. */
export function errorDeFoto(archivo: Pick<File, 'name' | 'size'>): string | null {
  if (archivo.size === 0) {
    return `«${archivo.name}» está vacío.`;
  }
  if (archivo.size > FOTO_MAX_BYTES) {
    return `«${archivo.name}» pesa ${tamanoLegible(archivo.size)} y el máximo es 7 MB. Redúcela o expórtala en JPEG.`;
  }
  return null;
}

/** Lo que dice el servidor al rechazar la foto, en claro. El 415 ya explica si es un PDF o un HEIC. */
export function errorDeSubidaFoto(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const detalle = (e.error as { detail?: string } | null)?.detail;
    if (e.status === 413) {
      return detalle?.includes('7 MB')
        ? detalle
        : 'La foto pasa de 7 MB. Redúcela o expórtala en JPEG.';
    }
    if (e.status === 415) {
      return detalle ?? 'No es una imagen PNG, JPEG ni WebP.';
    }
    if (e.status === 409 && detalle) {
      return detalle;
    }
    if (e.status === 502) {
      return 'El almacén de archivos no respondió. No cambió nada: inténtalo en un minuto.';
    }
  }
  return 'No se pudo subir la foto. Vuelve a intentarlo.';
}

function claveDe(foto: FlyerVista['foto']): string | null {
  return foto ? `${foto.tipo}|${foto.bytes}` : null;
}

/** El aviso de foto pequeña (entrevista de T030): avisa, nunca impide. */
export function avisoDeResolucion(ancho: number, alto: number): string | null {
  if (Math.min(ancho, alto) >= LADO_MINIMO) {
    return null;
  }
  return `La foto mide ${ancho} × ${alto} px: en el flyer puede verse borrosa. Para que se vea nítida, usa una de al menos ${LADO_MINIMO} px de lado corto.`;
}

/** Las medidas de una imagen en `data:`. Inyectable: en las pruebas no hay un navegador que la dibuje. */
export const MEDIR_IMAGEN = new InjectionToken<
  (uri: string) => Promise<{ ancho: number; alto: number }>
>('MEDIR_IMAGEN', {
  providedIn: 'root',
  factory: () => (uri: string) =>
    new Promise((listo, falla) => {
      const img = new Image();
      img.onload = () => listo({ ancho: img.naturalWidth, alto: img.naturalHeight });
      img.onerror = () => falla(new Error('No se pudo leer la foto'));
      img.src = uri;
    }),
});

/**
 * La foto de quien da la sesión (specs/003, FR-017, FR-018, T035): subirla y cambiar el encuadre
 * sin volver a subirla. Al cargarla mide sus píxeles y, si el lado corto no llega a 1080, avisa de
 * que puede verse borrosa, sin impedir nada (entrevista de T030).
 *
 * Entrega la foto en `data:` (`imagen`) para que la pantalla la componga sin pedirla otra vez.
 */
@Component({
  selector: 'app-foto-flyer',
  template: `
    @if (foto(); as f) {
      <div class="foto">
        @if (uri(); as u) {
          <img [src]="u" alt="La foto del flyer" class="miniatura" />
        }
        <div class="datos">
          <p>
            <strong>Foto subida</strong>{{ ' ' }}
            <span class="muted">{{ formato(f.tipo) }} · {{ peso(f.bytes) }}</span>
          </p>
          @if (medidas(); as m) {
            <p class="muted">{{ m.ancho }} × {{ m.alto }} px</p>
          }
          @if (!archivada()) {
            <div class="encuadres" role="group" aria-label="Encuadre de la foto">
              <span class="nota">Encuadre</span>
              @for (e of encuadres; track e.id) {
                <button
                  type="button"
                  [attr.aria-pressed]="f.foco === e.id"
                  [class.elegido]="f.foco === e.id"
                  [attr.aria-disabled]="ocupado() || null"
                  (click)="enfocar(e.id)"
                >
                  {{ e.nombre }}
                </button>
              }
            </div>
          }
        </div>
      </div>
      @if (resolucion(); as r) {
        <p class="caja aviso" role="status">{{ r }}</p>
      }
    }
    @if (!archivada()) {
      <label
        class="zona"
        [class.encima]="encima()"
        (dragover)="$event.preventDefault(); encima.set(true)"
        (dragleave)="encima.set(false)"
        (drop)="soltar($event)"
      >
        <input
          #archivo
          type="file"
          accept="image/png,image/jpeg,image/webp"
          (change)="elegir($event)"
          [disabled]="ocupado()"
        />
        <strong>{{
          ocupado()
            ? 'Subiendo…'
            : foto()
              ? 'Cambiar la foto'
              : 'Sube la foto de quien da la sesión'
        }}</strong>
        <small class="muted"
          >PNG, JPEG o WebP, hasta 7 MB. Mejor si mide al menos 1080 px de lado corto.</small
        >
      </label>
    }
    @if (aviso(); as a) {
      <p class="caja mal" role="alert">{{ a }}</p>
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .foto {
      display: flex;
      gap: var(--e-3);
      align-items: flex-start;
      flex-wrap: wrap;
    }
    .miniatura {
      width: 96px;
      height: 120px;
      object-fit: cover;
      border-radius: var(--r-sm);
      border: 1px solid var(--borde);
    }
    .datos {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    .encuadres {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
      align-items: center;
    }
    .encuadres button {
      min-height: 44px;
    }
    .encuadres button.elegido {
      border-color: var(--tinta);
      font-weight: 650;
    }
    .zona {
      position: relative;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--e-1);
      padding: var(--e-5) var(--e-4);
      border: 2px dashed var(--borde-fuerte);
      border-radius: var(--r-md);
      text-align: center;
      cursor: pointer;
    }
    .zona.encima,
    .zona:hover {
      background: var(--superficie-2);
      border-color: var(--tinta);
    }
    /* El campo de archivo es invisible (tapa la zona): el foco del teclado se ve en la zona (T035). */
    .zona:has(input:focus-visible) {
      outline: 3px solid var(--tinta);
      outline-offset: 2px;
    }
    .zona input {
      position: absolute;
      inset: 0;
      opacity: 0;
      cursor: pointer;
    }
  `,
})
export class FotoFlyer {
  readonly campanaId = input.required<string>();
  readonly foto = input<FlyerVista['foto']>(null);
  readonly archivada = input(false);
  /** El flyer tal como queda tras subir o encuadrar. */
  readonly cambio = output<FlyerVista>();
  /** La foto en `data:`, o null si no hay: para componer la vista previa y el PNG. */
  readonly imagen = output<string | null>();

  private readonly flyer = inject(FlyerService);
  private readonly medir = inject(MEDIR_IMAGEN);
  private readonly documento = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  private readonly archivo = viewChild<ElementRef<HTMLInputElement>>('archivo');

  protected readonly encuadres = ENCUADRES;
  protected readonly ocupado = signal(false);
  protected readonly encima = signal(false);
  protected readonly aviso = signal<string | null>(null);
  protected readonly uri = signal<string | null>(null);
  protected readonly medidas = signal<{ ancho: number; alto: number } | null>(null);
  protected readonly resolucion = computed(() => {
    const m = this.medidas();
    return m ? avisoDeResolucion(m.ancho, m.alto) : null;
  });

  /** La foto cambia si cambia su tipo o su peso; cambiar el encuadre no obliga a pedirla otra vez. */
  private readonly clave = computed(() => claveDe(this.foto()));
  private cargada: string | null = null;

  constructor() {
    effect(() => {
      const clave = this.clave();
      if (clave !== this.cargada) {
        this.cargada = clave;
        void this.cargar(clave !== null);
      }
    });
  }

  protected formato(tipo: string | undefined): string {
    return (tipo ?? '').replace('image/', '').toUpperCase();
  }

  protected peso(bytes: number | undefined): string {
    return bytes ? tamanoLegible(bytes) : '';
  }

  protected elegir(e: Event): void {
    const entrada = e.target as HTMLInputElement;
    const archivo = entrada.files?.[0];
    entrada.value = '';
    if (archivo) {
      void this.subir(archivo);
    }
  }

  protected soltar(e: DragEvent): void {
    e.preventDefault();
    this.encima.set(false);
    const archivo = e.dataTransfer?.files?.[0];
    if (archivo) {
      void this.subir(archivo);
    }
  }

  protected async subir(archivo: File): Promise<void> {
    const antes = errorDeFoto(archivo);
    this.aviso.set(antes);
    if (antes || this.ocupado()) {
      return;
    }
    this.ocupado.set(true);
    try {
      const vista = await this.flyer.subirFoto(this.campanaId(), archivo);
      // Se pide aquí, y no cuando la pantalla repinte: puede ser otra foto con el mismo tipo y peso.
      this.cargada = claveDe(vista.foto);
      this.cambio.emit(vista);
      await this.cargar(true);
    } catch (e) {
      this.aviso.set(errorDeSubidaFoto(e));
    } finally {
      this.ocupado.set(false);
      // Mientras sube, el campo de archivo se desactiva y pierde el foco: vuelve a él (T035).
      afterNextRender(() => rescatarFoco(this.documento, this.archivo()?.nativeElement), {
        injector: this.injector,
      });
    }
  }

  protected async enfocar(foco: Foco): Promise<void> {
    if (this.ocupado() || this.foto()?.foco === foco) {
      return;
    }
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      this.cambio.emit(await this.flyer.enfocar(this.campanaId(), foco));
    } catch (e) {
      this.aviso.set(errorDeSubidaFoto(e));
    } finally {
      this.ocupado.set(false);
    }
  }

  private async cargar(hay: boolean): Promise<void> {
    if (!hay) {
      this.uri.set(null);
      this.medidas.set(null);
      this.imagen.emit(null);
      return;
    }
    try {
      const uri = await blobADataUri(await this.flyer.foto(this.campanaId()));
      this.uri.set(uri);
      this.imagen.emit(uri);
      this.medidas.set(await this.medir(uri).catch(() => null));
    } catch {
      this.aviso.set('No se pudo cargar la foto. Recarga la página.');
    }
  }
}
