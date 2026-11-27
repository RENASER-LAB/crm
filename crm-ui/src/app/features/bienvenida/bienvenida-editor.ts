import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import {
  BienvenidaApi,
  BienvenidaArchivo,
  BienvenidaVista,
  DuenoBienvenida,
  OrdenBienvenida,
  TipoPaso,
  mensajeDeBienvenida,
} from '../../core/bienvenida/bienvenida-api';
import { redaccionesLimpias } from '../../core/grupos/publicaciones-api';
import { Redacciones } from '../../shared/ui/redacciones';

/** Lo que WhatsApp admite por tipo de archivo (specs/019): el cliente avisa antes de subir. */
export const REGLAS_ARCHIVO = {
  IMAGEN: { mimes: ['image/jpeg', 'image/png'], maxBytes: 5 * 1024 * 1024, accept: 'image/jpeg,image/png', lleva: 'JPG o PNG de hasta 5 MB' },
  VIDEO: { mimes: ['video/mp4', 'video/3gpp'], maxBytes: 16 * 1024 * 1024, accept: 'video/mp4,video/3gpp', lleva: 'MP4 o 3GP de hasta 16 MB' },
  DOCUMENTO: { mimes: ['application/pdf'], maxBytes: 100 * 1024 * 1024, accept: 'application/pdf', lleva: 'PDF de hasta 100 MB' },
} as const;

export const MAX_PASOS = 5;
export const MAX_TEXTO = 1024;

export const NOMBRES_TIPO: Record<TipoPaso, string> = { TEXTO: 'Texto', IMAGEN: 'Imagen', VIDEO: 'Video', DOCUMENTO: 'Documento' };
const ICONOS: Record<TipoPaso, string> = { TEXTO: '💬', IMAGEN: '🖼️', VIDEO: '🎬', DOCUMENTO: '📄' };

/** El motivo, en llano, por el que el archivo no sirve para ese tipo; `null` si sirve. */
export function errorDeArchivo(tipo: TipoPaso, archivo: { name: string; type: string; size: number }): string | null {
  if (tipo === 'TEXTO') return 'Un paso de texto no lleva archivo.';
  const regla = REGLAS_ARCHIVO[tipo];
  if (!(regla.mimes as readonly string[]).includes(archivo.type)) {
    return `«${archivo.name}» no sirve como ${NOMBRES_TIPO[tipo].toLowerCase()}: WhatsApp acepta ${regla.lleva}.`;
  }
  if (archivo.size > regla.maxBytes) {
    return `«${archivo.name}» pesa ${tamano(archivo.size)} y WhatsApp acepta ${regla.lleva}.`;
  }
  return null;
}

export function tamano(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1).replace('.0', '')} MB`;
  return `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

interface PasoEditable {
  clave: number;
  tipo: TipoPaso;
  texto: string;
  /** Las redacciones 2 y 3 del texto (spec 044, G9); la primera es `texto`. */
  variantes: string[];
  archivo: BienvenidaArchivo | null;
  plantilla: string;
  subiendo: boolean;
  errorArchivo: string | null;
}

/** Con una sola redacción no se manda lista: el paso sigue siendo el de siempre (spec 044, FR-37). */
function redaccionesDe(p: PasoEditable): { redacciones?: string[] } {
  const todas = redaccionesLimpias([p.texto, ...p.variantes]);
  return todas.length > 1 ? { redacciones: todas } : {};
}

let siguiente = 0;
function vacio(tipo: TipoPaso = 'TEXTO'): PasoEditable {
  return { clave: ++siguiente, tipo, texto: '', variantes: [], archivo: null, plantilla: '', subiendo: false, errorArchivo: null };
}

/**
 * «Al confirmarse» (specs/019): lo que recibe una persona cuando queda confirmada o paga. Sirve para una campaña
 * (`dueno="campana"`) y para un evento (`dueno="evento"`, el respaldo de sus campañas). Hasta 5 pasos —texto,
 * imagen, video o documento— que salen antes o después de la entrada, con una vista previa tipo WhatsApp.
 */
@Component({
  selector: 'app-bienvenida-editor',
  imports: [Redacciones],
  template: `
    <div class="editor">
      <p class="muted ayuda">
        Lo que le llega a cada persona cuando se confirma o paga, junto con su entrada: hasta {{ max }} mensajes con
        texto, imagen, video o documento.
        @if (dueno() === 'evento') { Cada campaña puede tener la suya, y manda sobre esta. }
      </p>

      @if (cargando()) {
        <p class="muted" role="status">Cargando la bienvenida…</p>
      } @else if (errorCarga(); as e) {
        <div class="fila-error" role="alert">
          <p>{{ e }}</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else {
        <div class="cuerpo">
          <div class="pasos">
            @if (!pasos().length) {
              <p class="vacio" role="status">Todavía no hay mensajes. Agrega el primero.</p>
            }
            <ol class="lista" aria-label="Pasos de la bienvenida">
              @for (p of pasos(); track p.clave; let i = $index; let ultimo = $last) {
                <li class="paso" [attr.data-paso]="i + 1">
                  <div class="cabecera">
                    <strong>Mensaje {{ i + 1 }}</strong>
                    <span class="acciones">
                      <button type="button" class="enlace" [disabled]="i === 0" (click)="mover(i, -1)"
                              [attr.aria-label]="'Subir el mensaje ' + (i + 1)">↑ Subir</button>
                      <button type="button" class="enlace" [disabled]="ultimo" (click)="mover(i, 1)"
                              [attr.aria-label]="'Bajar el mensaje ' + (i + 1)">↓ Bajar</button>
                      <button type="button" class="enlace peligro" (click)="quitar(i)"
                              [attr.aria-label]="'Quitar el mensaje ' + (i + 1)">Quitar</button>
                    </span>
                  </div>

                  <label class="campo">
                    <span class="etiqueta">Tipo</span>
                    <select [attr.name]="'tipo-' + p.clave" (change)="cambiarTipo(i, $any($event.target).value)">
                      @for (t of tipos; track t) { <option [value]="t" [selected]="t === p.tipo">{{ nombres[t] }}</option> }
                    </select>
                  </label>

                  @if (p.tipo !== 'TEXTO') {
                    <div class="campo">
                      <label class="etiqueta" [attr.for]="'arch-' + p.clave">Archivo ({{ reglas[p.tipo].lleva }})</label>
                      <input type="file" [id]="'arch-' + p.clave" [accept]="reglas[p.tipo].accept" [disabled]="p.subiendo"
                             [attr.aria-describedby]="'arch-ayuda-' + p.clave" (change)="elegirArchivo(i, $event)" />
                      <small class="muted" [id]="'arch-ayuda-' + p.clave" aria-live="polite">
                        @if (p.subiendo) { Subiendo…
                        } @else if (p.archivo; as a) { Subido: {{ a.nombre }} ({{ tam(a.bytes) }})
                        } @else { Todavía sin archivo. }
                      </small>
                      @if (p.errorArchivo; as e) { <small class="error-campo" role="alert">{{ e }}</small> }
                    </div>
                  }

                  <app-redacciones [idBase]="'texto-' + p.clave" [etiqueta]="p.tipo === 'TEXTO' ? 'Texto' : 'Pie del archivo (opcional)'"
                                   [valores]="[p.texto, ...p.variantes]" (cambio)="ponerRedacciones(i, $event)" />

                  <div class="campo">
                    <label class="etiqueta" [attr.for]="'plantilla-' + p.clave">Plantilla de respaldo (opcional)</label>
                    <input [id]="'plantilla-' + p.clave" [value]="p.plantilla" placeholder="Nombre de la plantilla aprobada"
                           [attr.aria-describedby]="'plantilla-ayuda-' + p.clave"
                           (input)="poner(i, 'plantilla', $any($event.target).value)" />
                    <small class="muted" [id]="'plantilla-ayuda-' + p.clave">Se usa si pasaron más de 24 h desde su último mensaje; sin ella ese mensaje no sale.</small>
                  </div>
                </li>
              }
            </ol>

            <button type="button" class="agregar" [disabled]="pasos().length >= max" (click)="agregar()">
              + Agregar mensaje
            </button>
            @if (pasos().length >= max) { <small class="muted">Llegaste al máximo de {{ max }} mensajes.</small> }

            <fieldset class="orden" [disabled]="!pasos().length">
              <legend class="etiqueta">¿Cuándo salen?</legend>
              <label><input type="radio" [name]="grupoOrden" value="ANTES_DE_LA_ENTRADA" [checked]="orden() === 'ANTES_DE_LA_ENTRADA'"
                            (change)="orden.set('ANTES_DE_LA_ENTRADA')" /> Antes de la entrada</label>
              <label><input type="radio" [name]="grupoOrden" value="DESPUES_DE_LA_ENTRADA" [checked]="orden() === 'DESPUES_DE_LA_ENTRADA'"
                            (change)="orden.set('DESPUES_DE_LA_ENTRADA')" /> Después de la entrada</label>
            </fieldset>

            @if (problema(); as m) { <p class="error-campo" role="status">{{ m }}</p> }
            @if (error(); as e) { <p class="error-campo" role="alert">{{ e }}</p> }
            @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }

            <div class="botones">
              <button type="button" class="primary" [disabled]="!puedeGuardar()" (click)="guardar()">
                {{ guardando() ? 'Guardando…' : 'Guardar bienvenida' }}
              </button>
              @if (existe()) {
                @if (confirmandoBorrar()) {
                  <span role="group" aria-label="Confirmar">¿Borrar la bienvenida?
                    <button type="button" class="peligro-lleno" (click)="borrar()" [disabled]="guardando()">Sí, borrar</button>
                    <button type="button" class="enlace" (click)="confirmandoBorrar.set(false)">No</button>
                  </span>
                } @else {
                  <button type="button" class="enlace peligro" (click)="confirmandoBorrar.set(true)">Borrar bienvenida</button>
                }
              }
            </div>
          </div>

          <aside class="previa" aria-label="Vista previa de la bienvenida">
            <h3>Vista previa</h3>
            <div class="chat">
              @if (!pasos().length) { <p class="muted">Aquí verás los mensajes en orden.</p> }
              @for (b of burbujas(); track $index) {
                <div class="burbuja" [class.entrada]="b.entrada" [attr.data-tipo]="b.tipo">
                  @if (b.entrada) {
                    <span aria-hidden="true">🎟️</span> {{ b.texto }}
                  } @else {
                    @if (b.tipo !== 'TEXTO') {
                      <div class="adjunto"><span aria-hidden="true">{{ b.icono }}</span>
                        <span class="nombre">{{ b.archivo || 'Sin archivo todavía' }}</span></div>
                    }
                    @if (b.texto) { <p class="texto">{{ b.texto }}</p> }
                    @if (b.nota) { <small class="nota">{{ b.nota }}</small> }
                  }
                </div>
              }
            </div>
          </aside>
        </div>
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .editor { display: grid; gap: var(--e-3); }
    .ayuda { margin: 0; }
    .cuerpo { display: grid; grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr); gap: var(--e-5); align-items: start; }
    .pasos { display: grid; gap: var(--e-3); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .paso { display: grid; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie); }
    .cabecera { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: var(--e-2); }
    .acciones { display: inline-flex; flex-wrap: wrap; gap: var(--e-2); }
    .campo { display: grid; gap: var(--e-1); }
    .campo small { font-size: var(--fs-xs); }
    .campo textarea { resize: vertical; }
    .num { font-variant-numeric: tabular-nums; }
    .orden { display: grid; gap: var(--e-2); border: 0; padding: 0; margin: 0; }
    .orden label { display: flex; align-items: center; gap: var(--e-2); min-height: 2.75rem; }
    .agregar { justify-self: start; min-height: 2.75rem; }
    .botones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .vacio { margin: 0; color: var(--texto-sec); }
    .error-campo { color: var(--mal-texto); font-weight: 550; margin: 0; }
    .ok { color: var(--ok-texto); margin: 0; }
    .previa { position: sticky; top: var(--e-3); display: grid; gap: var(--e-2); }
    .previa h3 { margin: 0; font-size: var(--fs-base); }
    .chat { display: grid; gap: var(--e-2); padding: var(--e-3); border-radius: var(--r-md); background: var(--ok-fondo); min-height: 6rem; }
    .burbuja { justify-self: start; max-width: 90%; padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--superficie);
               box-shadow: var(--sombra-1); display: grid; gap: var(--e-1); overflow-wrap: anywhere; }
    .burbuja.entrada { background: var(--info-fondo); color: var(--info-texto); font-weight: 550; }
    .burbuja p { margin: 0; white-space: pre-wrap; }
    .adjunto { display: flex; align-items: center; gap: var(--e-2); padding: var(--e-2); border-radius: var(--r-sm); background: var(--superficie-2); }
    .nota { color: var(--aviso-texto); }
    @media (max-width: 52rem) { .cuerpo { grid-template-columns: minmax(0, 1fr); } .previa { position: static; } }
  `,
})
export class BienvenidaEditor {
  private readonly api = inject(BienvenidaApi);
  private static contador = 0;

  readonly dueno = input.required<DuenoBienvenida>();
  readonly id = input.required<string>();

  protected readonly tipos: TipoPaso[] = ['TEXTO', 'IMAGEN', 'VIDEO', 'DOCUMENTO'];
  protected readonly nombres = NOMBRES_TIPO;
  protected readonly reglas = REGLAS_ARCHIVO;
  protected readonly max = MAX_PASOS;
  protected readonly maxTexto = MAX_TEXTO;
  protected readonly grupoOrden = `orden-bienvenida-${++BienvenidaEditor.contador}`;

  protected readonly pasos = signal<PasoEditable[]>([]);
  protected readonly orden = signal<OrdenBienvenida>('ANTES_DE_LA_ENTRADA');
  protected readonly existe = signal(false);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly confirmandoBorrar = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  /** Lo que falta para poder guardar, en una frase; `null` si ya se puede. */
  protected readonly problema = computed<string | null>(() => {
    const ps = this.pasos();
    if (!ps.length) return null;
    for (let i = 0; i < ps.length; i++) {
      const p = ps[i];
      if (p.tipo === 'TEXTO' && !p.texto.trim()) return `El mensaje ${i + 1} es de texto y está vacío.`;
      if (p.tipo !== 'TEXTO' && p.subiendo) return `El archivo del mensaje ${i + 1} todavía se está subiendo.`;
      if (p.tipo !== 'TEXTO' && !p.archivo) return `Al mensaje ${i + 1} le falta el ${NOMBRES_TIPO[p.tipo].toLowerCase()}.`;
    }
    return null;
  });
  protected readonly puedeGuardar = computed(() => this.pasos().length > 0 && !this.problema() && !this.guardando());

  /** La vista previa: los mensajes en orden, con la entrada antes o después según se elija. */
  protected readonly burbujas = computed(() => {
    const mensajes = this.pasos().map((p) => ({
      entrada: false,
      tipo: p.tipo,
      icono: ICONOS[p.tipo],
      archivo: p.archivo?.nombre ?? null,
      texto: p.texto.trim(),
      nota: p.plantilla.trim() ? `Pasadas 24 h: plantilla «${p.plantilla.trim()}»` : 'Pasadas 24 h sin su último mensaje, este no sale',
    }));
    const entrada = { entrada: true, tipo: 'TEXTO' as TipoPaso, icono: '🎟️', archivo: null, texto: 'Tu entrada', nota: '' };
    if (!mensajes.length) return [];
    return this.orden() === 'ANTES_DE_LA_ENTRADA' ? [...mensajes, entrada] : [entrada, ...mensajes];
  });

  constructor() {
    effect(() => {
      this.dueno();
      this.id();
      untracked(() => void this.cargar());
    });
  }

  tam = tamano;

  async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    this.aviso.set(null);
    try {
      const v = await this.api.obtener(this.dueno(), this.id());
      this.aplicar(v);
    } catch (e) {
      this.errorCarga.set(mensajeDeBienvenida(e, 'No se pudo cargar la bienvenida.'));
    } finally {
      this.cargando.set(false);
    }
  }

  private aplicar(v: BienvenidaVista | null): void {
    this.existe.set(!!v);
    this.orden.set(v?.orden ?? 'ANTES_DE_LA_ENTRADA');
    this.pasos.set(
      [...(v?.pasos ?? [])]
        .sort((a, b) => a.posicion - b.posicion)
        .map((p) => ({ ...vacio(p.tipo), texto: p.texto ?? '', variantes: (p.redacciones ?? []).slice(1), archivo: p.archivo ?? null, plantilla: p.plantillaRespaldo ?? '' })),
    );
    this.confirmandoBorrar.set(false);
  }

  protected agregar(): void {
    if (this.pasos().length >= MAX_PASOS) return;
    this.pasos.update((ps) => [...ps, vacio()]);
    this.aviso.set(null);
  }

  protected quitar(i: number): void {
    this.pasos.update((ps) => ps.filter((_, j) => j !== i));
    this.aviso.set(null);
  }

  protected mover(i: number, delta: -1 | 1): void {
    const j = i + delta;
    this.pasos.update((ps) => {
      if (j < 0 || j >= ps.length) return ps;
      const copia = [...ps];
      [copia[i], copia[j]] = [copia[j], copia[i]];
      return copia;
    });
    this.aviso.set(null);
  }

  protected ponerRedacciones(i: number, valores: string[]): void {
    this.cambiar(i, { texto: valores[0] ?? '', variantes: valores.slice(1) });
  }

  protected poner(i: number, campo: 'texto' | 'plantilla', valor: string): void {
    this.cambiar(i, { [campo]: valor });
  }

  protected cambiarTipo(i: number, tipo: TipoPaso): void {
    const p = this.pasos()[i];
    if (!p || p.tipo === tipo) return;
    const sirve = !!p.archivo && tipo !== 'TEXTO' && (REGLAS_ARCHIVO[tipo].mimes as readonly string[]).includes(p.archivo.mime);
    this.cambiar(i, { tipo, archivo: sirve ? p.archivo : null, errorArchivo: null });
  }

  protected async elegirArchivo(i: number, evento: Event): Promise<void> {
    const entrada = evento.target as HTMLInputElement;
    const archivo = entrada.files?.[0];
    const p = this.pasos()[i];
    if (!archivo || !p || p.tipo === 'TEXTO') return;
    const motivo = errorDeArchivo(p.tipo, archivo);
    if (motivo) {
      entrada.value = '';
      this.cambiar(i, { errorArchivo: motivo });
      return;
    }
    const clave = p.clave;
    const tipo = p.tipo;
    this.cambiarPorClave(clave, { subiendo: true, errorArchivo: null });
    try {
      const subido = await this.api.subir(tipo, archivo);
      this.cambiarPorClave(clave, { archivo: subido, subiendo: false });
    } catch (e) {
      this.cambiarPorClave(clave, { subiendo: false, errorArchivo: mensajeDeBienvenida(e, 'No se pudo subir el archivo. Vuelve a intentarlo.') });
    }
  }

  private cambiar(i: number, parche: Partial<PasoEditable>): void {
    this.pasos.update((ps) => ps.map((p, j) => (j === i ? { ...p, ...parche } : p)));
    this.aviso.set(null);
  }

  private cambiarPorClave(clave: number, parche: Partial<PasoEditable>): void {
    this.pasos.update((ps) => ps.map((p) => (p.clave === clave ? { ...p, ...parche } : p)));
  }

  protected async guardar(): Promise<void> {
    if (!this.puedeGuardar()) return;
    this.guardando.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const v = await this.api.guardar(this.dueno(), this.id(), {
        orden: this.orden(),
        pasos: this.pasos().map((p, i) => ({
          posicion: i + 1,
          tipo: p.tipo,
          texto: p.texto.trim() || null,
          ...redaccionesDe(p),
          archivo: p.tipo === 'TEXTO' ? null : p.archivo,
          plantillaRespaldo: p.plantilla.trim() || null,
        })),
      });
      this.aplicar(v);
      this.aviso.set('Bienvenida guardada.');
    } catch (e) {
      this.error.set(mensajeDeBienvenida(e));
    } finally {
      this.guardando.set(false);
    }
  }

  protected async borrar(): Promise<void> {
    this.guardando.set(true);
    this.error.set(null);
    try {
      await this.api.borrar(this.dueno(), this.id());
      this.aplicar(null);
      this.aviso.set('Bienvenida borrada.');
    } catch (e) {
      this.error.set(mensajeDeBienvenida(e, 'No se pudo borrar la bienvenida.'));
    } finally {
      this.guardando.set(false);
    }
  }
}
