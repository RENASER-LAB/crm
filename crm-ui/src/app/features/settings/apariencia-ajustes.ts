import { Component, computed, inject, signal } from '@angular/core';
import {
  ACENTOS,
  AparienciaStore,
  type Densidad,
  LOGO_MAX_BYTES,
  type Tema,
  logoAceptable,
  normalizarHex,
} from '../../core/apariencia/apariencia';

/**
 * Ajustes → Apariencia. Todo se aplica al instante y queda guardado en este navegador.
 * (Cuando la marca sea de todo el equipo, esto leerá y escribirá en el backend: ver
 * core/apariencia.)
 */
@Component({
  selector: 'app-apariencia-ajustes',
  template: `
    <div class="card bloque">
      <label class="campo">
        <span class="etiqueta">Nombre de la organización</span>
        <input type="text" maxlength="40" [value]="a().nombre"
               (change)="store.actualizar({ nombre: valor($event) })" />
      </label>

      <div class="campo">
        <span class="etiqueta" id="t-logo">Logo</span>
        <div class="logo-fila">
          <span class="logo-vista" aria-hidden="true">
            @if (a().logo; as logo) { <img [src]="logo" alt="" /> } @else { {{ store.inicial() }} }
          </span>
          <label class="boton-enlace subir">
            Subir imagen
            <input type="file" accept="image/png,image/jpeg,image/webp,image/svg+xml" class="sr-only"
                   aria-describedby="t-logo" (change)="subirLogo($event)" />
          </label>
          @if (a().logo) { <button type="button" (click)="quitarLogo()">Quitar</button> }
        </div>
        <input type="url" placeholder="o pega un enlace https://…" aria-label="Enlace del logo"
               [value]="a().logo?.startsWith('https://') ? a().logo : ''" (change)="logoPorEnlace($event)" />
        <p class="nota muted">PNG, JPG, WebP o SVG de hasta 200 KB. Se ve mejor cuadrado.</p>
        @if (errorLogo(); as e) { <p class="nota error" role="alert">{{ e }}</p> }
      </div>

      <fieldset class="campo">
        <legend class="etiqueta">Color de acento</legend>
        <div class="muestras">
          @for (c of acentos; track c.id) {
            <label class="muestra" [title]="c.etiqueta">
              <input type="radio" name="acento" class="sr-only" [checked]="a().acento === c.id"
                     (change)="store.actualizar({ acento: c.id })" />
              <span class="punto" [style.background]="c.muestra"></span>
              <span class="sr-only">{{ c.etiqueta }}</span>
            </label>
          }
          <label class="otro" [class.elegido]="esPersonalizado()">
            <input type="color" [value]="colorActual()" (change)="store.actualizar({ acento: valor($event) })" />
            <span>Otro color</span>
          </label>
        </div>
      </fieldset>

      <div class="dos">
        <fieldset class="campo">
          <legend class="etiqueta">Tema</legend>
          <div class="segmentos">
            @for (t of temas; track t.valor) {
              <label [class.elegido]="a().tema === t.valor">
                <input type="radio" name="tema" class="sr-only" [checked]="a().tema === t.valor"
                       (change)="store.actualizar({ tema: t.valor })" />
                {{ t.etiqueta }}
              </label>
            }
          </div>
        </fieldset>

        <fieldset class="campo">
          <legend class="etiqueta">Densidad</legend>
          <div class="segmentos">
            @for (d of densidades; track d.valor) {
              <label [class.elegido]="a().densidad === d.valor">
                <input type="radio" name="densidad" class="sr-only" [checked]="a().densidad === d.valor"
                       (change)="store.actualizar({ densidad: d.valor })" />
                {{ d.etiqueta }}
              </label>
            }
          </div>
        </fieldset>
      </div>

      @if (!store.persistida()) {
        <p class="nota error" role="alert">
          Este navegador no deja guardar la apariencia: se verá así hasta que cierres la pestaña.
        </p>
      }
      <div class="pie">
        <p class="nota muted">Solo cambia en este navegador. Las páginas que ve el público no cambian.</p>
        <button type="button" (click)="store.restablecer()">Volver a lo original</button>
      </div>
    </div>
  `,
  styles: `
    .bloque { padding: var(--e-4); display: flex; flex-direction: column; gap: var(--e-5); }
    .campo { display: flex; flex-direction: column; gap: var(--e-2); max-width: 28rem; margin: 0; padding: 0; border: 0; min-width: 0; }
    legend { padding: 0; margin-bottom: var(--e-2); }
    .nota { margin: 0; font-size: var(--fs-sm); }
    .logo-fila { display: flex; align-items: center; gap: var(--e-3); flex-wrap: wrap; }
    .logo-vista {
      display: grid; place-items: center; width: 3rem; height: 3rem; border-radius: var(--r-md);
      background: var(--acento); color: var(--sobre-acento); font-weight: 650; overflow: hidden;
    }
    .logo-vista img { width: 100%; height: 100%; object-fit: contain; background: var(--superficie); }
    .subir { cursor: pointer; }
    .subir:focus-within { outline: 2px solid var(--acento); outline-offset: 2px; }
    .muestras { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .muestra { display: grid; place-items: center; width: 2.25rem; height: 2.25rem; border-radius: var(--r-full); cursor: pointer; border: 2px solid transparent; }
    .muestra:has(input:checked) { border-color: var(--texto); }
    .muestra:has(input:focus-visible) { outline: 2px solid var(--acento); outline-offset: 2px; }
    .punto { width: 1.6rem; height: 1.6rem; border-radius: var(--r-full); box-shadow: inset 0 0 0 1px rgb(0 0 0 / 0.12); }
    .otro { display: inline-flex; align-items: center; gap: var(--e-2); margin-left: var(--e-2); font-size: var(--fs-sm); color: var(--texto-sec); cursor: pointer; }
    .otro.elegido { color: var(--texto); font-weight: 550; }
    input[type='color'] {
      width: 1.9rem; height: 1.9rem; padding: 0; border: 1px dashed var(--borde-fuerte); border-radius: var(--r-full);
      background: none; cursor: pointer; appearance: none;
    }
    .otro.elegido input[type='color'] { border: 2px solid var(--texto); }
    input[type='color']::-webkit-color-swatch-wrapper { padding: 3px; }
    input[type='color']::-webkit-color-swatch { border: 0; border-radius: var(--r-full); }
    input[type='color']::-moz-color-swatch { border: 0; border-radius: var(--r-full); }
    .dos { display: flex; flex-wrap: wrap; gap: var(--e-5); }
    .segmentos { display: inline-flex; padding: 3px; gap: 3px; border-radius: var(--r-md); background: var(--c-100); }
    .segmentos label { padding: 0.35rem 0.8rem; border-radius: var(--r-sm); font-size: var(--fs-sm); font-weight: 550; color: var(--texto-sec); cursor: pointer; }
    .segmentos label.elegido { background: var(--superficie); color: var(--texto); box-shadow: var(--sombra-1); }
    .segmentos label:has(input:focus-visible) { outline: 2px solid var(--acento); outline-offset: 1px; }
    .pie { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; justify-content: space-between; padding-top: var(--e-3); border-top: 1px solid var(--borde); }
    .sr-only { position: absolute; width: 1px; height: 1px; margin: -1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
  `,
})
export class AparienciaAjustes {
  protected readonly store = inject(AparienciaStore);
  protected readonly a = this.store.apariencia;
  protected readonly acentos = ACENTOS;
  protected readonly temas: { valor: Tema; etiqueta: string }[] = [
    { valor: 'claro', etiqueta: 'Claro' },
    { valor: 'oscuro', etiqueta: 'Oscuro' },
    { valor: 'sistema', etiqueta: 'Como el sistema' },
  ];
  protected readonly densidades: { valor: Densidad; etiqueta: string }[] = [
    { valor: 'comoda', etiqueta: 'Cómoda' },
    { valor: 'compacta', etiqueta: 'Compacta' },
  ];
  protected readonly errorLogo = signal<string | null>(null);

  protected readonly colorActual = computed(() => normalizarHex(this.a().acento) ?? '#18181b');
  protected readonly esPersonalizado = computed(() => !this.acentos.some((c) => c.id === this.a().acento));

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected subirLogo(e: Event): void {
    const input = e.target as HTMLInputElement;
    const archivo = input.files?.[0];
    input.value = '';
    if (!archivo) return;
    if (archivo.size > LOGO_MAX_BYTES) {
      this.errorLogo.set('La imagen pesa más de 200 KB. Prueba con una más pequeña.');
      return;
    }
    const lector = new FileReader();
    lector.onload = () => this.ponerLogo(String(lector.result));
    lector.onerror = () => this.errorLogo.set('No pudimos leer esa imagen.');
    lector.readAsDataURL(archivo);
  }

  protected logoPorEnlace(e: Event): void {
    const url = this.valor(e).trim();
    if (!url) return this.quitarLogo();
    this.ponerLogo(url);
  }

  protected quitarLogo(): void {
    this.errorLogo.set(null);
    this.store.actualizar({ logo: null });
  }

  private ponerLogo(logo: string): void {
    if (!logoAceptable(logo)) {
      this.errorLogo.set('Ese logo no sirve: usa una imagen de hasta 200 KB o un enlace que empiece con https://.');
      return;
    }
    this.errorLogo.set(null);
    this.store.actualizar({ logo });
  }
}
