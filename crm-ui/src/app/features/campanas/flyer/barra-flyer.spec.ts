import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { BarraFlyer } from './barra-flyer';
import type { EstadoGuardado } from './editor-maquetacion';
import type { FormatoFlyer } from './plantilla';

@Component({
  imports: [BarraFlyer],
  template: `
    <app-barra-flyer
      campana="Sábado 26"
      [(formato)]="formato"
      [bloqueo]="bloqueo()"
      costo="Costo de IA: 0,01 USD"
      [ocupada]="ocupada()"
      [archivada]="archivada()"
      [guardado]="guardado()"
      [puedeDeshacer]="puedeDeshacer()"
      [puedeRehacer]="puedeRehacer()"
      [recordatorio]="recordatorio()"
      (descargar)="pedidas.push($event)"
      (deshacer)="pasos.push('deshacer')"
      (rehacer)="pasos.push('rehacer')"
      (reintentar)="pasos.push('reintentar')"
    />
    <button type="button" id="fuera">Fuera</button>
  `,
})
class Anfitrion {
  readonly formato = signal<FormatoFlyer>('vertical');
  readonly bloqueo = signal<string | null>(null);
  readonly ocupada = signal(false);
  readonly archivada = signal(false);
  readonly guardado = signal<EstadoGuardado | null>(null);
  readonly puedeDeshacer = signal(false);
  readonly puedeRehacer = signal(false);
  readonly recordatorio = signal<string | null>(null);
  readonly pedidas: FormatoFlyer[][] = [];
  readonly pasos: string[] = [];
}

function montar() {
  const f = TestBed.createComponent(Anfitrion);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const select = () => el.querySelector<HTMLSelectElement>('.formato select')!;
  const botones = () => [...el.querySelectorAll<HTMLButtonElement>('button')];
  const boton = (texto: string) => botones().find((b) => b.textContent?.trim().startsWith(texto));
  /** La flecha de «Otros formatos»: solo se nombra con `aria-label`. */
  const flecha = () => el.querySelector<HTMLButtonElement>('button[aria-label="Otros formatos"]')!;
  return { f, el, a: f.componentInstance, select, boton, flecha };
}

/** La barra de arriba del flyer (specs/005, T005; tipo Canva desde la revisión del 12/10). */
describe('BarraFlyer', () => {
  it('pinta la campaña, el costo y los tres formatos en un desplegable, con el que se ve elegido', () => {
    const { el, select } = montar();
    expect(el.querySelector('.campana')?.textContent).toBe('Sábado 26');
    expect(el.querySelector('.meta .costo')?.textContent).toBe('Costo de IA: 0,01 USD');
    const opciones = [...select().options];
    expect(opciones.map((o) => o.value)).toEqual(['vertical', 'cuadrado', 'historia']);
    expect(opciones.map((o) => o.textContent?.trim())).toEqual([
      'Vertical · 1080 × 1350',
      'Cuadrado · 1080 × 1080',
      'Historia · 1080 × 1920',
    ]);
    expect(select().value).toBe('vertical');
    expect(el.querySelector('input[type="radio"]')).toBeNull();
  });

  it('el desplegable lleva su etiqueta «Formato»', () => {
    const { select } = montar();
    const etiqueta = select().closest('label');
    expect(etiqueta?.classList).toContain('formato');
    expect(etiqueta?.querySelector('span')?.textContent).toBe('Formato');
  });

  it('elegir otro formato en el desplegable cambia el formato del panel', () => {
    const { f, a, select } = montar();
    select().value = 'historia';
    select().dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(a.formato()).toBe('historia');
    expect(select().value).toBe('historia');
  });

  it('si el panel cambia el formato desde fuera, el desplegable lo sigue', () => {
    const { f, a, select } = montar();
    a.formato.set('cuadrado');
    f.detectChanges();
    expect(select().value).toBe('cuadrado');
    expect([...select().options].map((o) => o.selected)).toEqual([false, true, false]);
  });

  it('«Descargar» es la acción principal, con su icono, y baja el formato que se ve', () => {
    const { f, a, select, boton } = montar();
    const bajar = boton('Descargar')!;
    expect(bajar.textContent?.trim()).toBe('Descargar');
    expect(bajar.classList).toContain('primary');
    expect(bajar.classList).toContain('bajar');
    expect(bajar.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    bajar.click();
    expect(a.pedidas).toEqual([['vertical']]);

    select().value = 'cuadrado';
    select().dispatchEvent(new Event('change'));
    f.detectChanges();
    boton('Descargar')!.click();
    expect(a.pedidas[1]).toEqual(['cuadrado']);
  });

  it('la flecha «Otros formatos» ofrece los otros dos y «Los tres formatos»; elegir uno lo baja y cierra el menú', () => {
    const { f, el, a, boton, flecha } = montar();
    const abrir = flecha();
    expect(abrir.classList).toContain('primary');
    expect(abrir.classList).toContain('mas');
    expect(abrir.querySelector('span')?.getAttribute('aria-hidden')).toBe('true');
    expect(abrir.getAttribute('aria-expanded')).toBe('false');

    abrir.click();
    f.detectChanges();
    expect(abrir.getAttribute('aria-expanded')).toBe('true');
    const menu = el.querySelector('.menu')!;
    expect(abrir.getAttribute('aria-controls')).toBe(menu.id);
    expect(menu.getAttribute('role')).toBe('group');
    expect(menu.getAttribute('aria-label')).toBe('Otros formatos');
    const opciones = [...menu.querySelectorAll('button')].map((b) =>
      b.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(opciones).toEqual(['Cuadrado 1080 × 1080', 'Historia 1080 × 1920', 'Los tres formatos']);

    (menu.querySelectorAll('button')[1] as HTMLButtonElement).click();
    f.detectChanges();
    expect(a.pedidas).toEqual([['historia']]);
    expect(el.querySelector('.menu')).toBeNull();

    abrir.click();
    f.detectChanges();
    boton('Los tres formatos')!.click();
    expect(a.pedidas[1]).toEqual(['vertical', 'cuadrado', 'historia']);
  });

  it('el menú ofrece siempre los dos formatos que no se ven', () => {
    const { f, el, a, flecha } = montar();
    a.formato.set('historia');
    f.detectChanges();
    flecha().click();
    f.detectChanges();
    const opciones = [...el.querySelectorAll('.menu button')].map((b) =>
      b.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(opciones).toEqual(['Vertical 1080 × 1350', 'Cuadrado 1080 × 1080', 'Los tres formatos']);
  });

  it('Escape cierra el menú y devuelve el foco a la flecha; un clic fuera también lo cierra', () => {
    const { f, el, flecha } = montar();
    const abrir = flecha();
    abrir.click();
    f.detectChanges();
    el.querySelector('.menu')!.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
    expect(document.activeElement).toBe(abrir);

    abrir.click();
    f.detectChanges();
    (el.querySelector('#fuera') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
  });

  it('con un motivo, la descarga se desactiva y el motivo se lee a la vista, enlazado al botón (FR-105)', () => {
    const { f, el, a, boton, flecha } = montar();
    expect(boton('Descargar')!.hasAttribute('aria-describedby')).toBe(false);
    a.bloqueo.set('Con hallazgos abiertos no se descarga.');
    f.detectChanges();

    const bajar = boton('Descargar')!;
    expect(bajar.disabled).toBe(true);
    expect(flecha().disabled).toBe(true);
    const motivo = el.querySelector('.motivo')!;
    expect(motivo.textContent).toBe('Con hallazgos abiertos no se descarga.');
    expect(bajar.getAttribute('aria-describedby')).toBe(motivo.id);
    // El motivo se lee antes que el desplegable del formato.
    expect(
      motivo.compareDocumentPosition(el.querySelector('.formato')!) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    bajar.click();
    expect(a.pedidas).toEqual([]);
  });

  it('mientras descarga, el botón lo dice y no deja pedir otra; el foco no se pierde (T035)', () => {
    const { f, a, boton, flecha } = montar();
    boton('Descargar')!.focus();
    a.ocupada.set(true);
    f.detectChanges();
    // Desactivados con aria-disabled: siguen enfocables y el foco se queda donde estaba.
    const bajar = boton('Descargando…')!;
    expect(bajar.getAttribute('aria-disabled')).toBe('true');
    expect(flecha().getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(bajar);
    bajar.click();
    flecha().click();
    f.detectChanges();
    expect(a.pedidas).toEqual([]);
    expect(f.nativeElement.querySelector('.menu')).toBeNull();
  });

  it('teclado: Esc con el foco en la flecha cierra el menú; elegir una opción devuelve el foco a la flecha; salir con Tab lo cierra (T035)', () => {
    const { f, el, a, flecha } = montar();
    const abrir = flecha();
    abrir.focus();
    abrir.click();
    f.detectChanges();
    abrir.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
    expect(document.activeElement).toBe(abrir);

    abrir.click();
    f.detectChanges();
    const opcion = el.querySelector<HTMLButtonElement>('.menu button')!;
    opcion.focus();
    opcion.click();
    f.detectChanges();
    expect(a.pedidas).toEqual([['cuadrado']]);
    expect(el.querySelector('.menu')).toBeNull();
    expect(document.activeElement).toBe(abrir);

    abrir.click();
    f.detectChanges();
    const fuera = el.querySelector<HTMLButtonElement>('#fuera')!;
    el.querySelector('.menu button')!.dispatchEvent(
      new FocusEvent('focusout', { bubbles: true, relatedTarget: fuera }),
    );
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
  });

  it('archivada: lo avisa bajo el nombre, pero se sigue pudiendo descargar', () => {
    const { f, el, a, boton } = montar();
    a.archivada.set(true);
    f.detectChanges();
    expect(el.querySelector('.meta .archivada')?.textContent).toContain('no se cambia');
    boton('Descargar')!.click();
    expect(a.pedidas).toEqual([['vertical']]);
  });

  it('dos barras en la misma página no comparten ids', () => {
    const ids = () => {
      const { f, a, el, flecha } = montar();
      a.bloqueo.set('No se descarga.');
      f.detectChanges();
      return [flecha().getAttribute('aria-controls'), el.querySelector('.motivo')!.id];
    };
    const una = ids();
    const otra = ids();
    expect(una[0]).not.toBe(otra[0]);
    expect(una[1]).not.toBe(otra[1]);
  });

  // ---- T029: el guardado de la maquetación, deshacer y rehacer, y el recordatorio de la descarga

  it('sin nada que cambiar, no dice nada del guardado ni ofrece deshacer', () => {
    const { el, boton } = montar();
    expect(el.querySelector('.guardado')).toBeNull();
    expect(boton('Deshacer')).toBeUndefined();
    expect(boton('Rehacer')).toBeUndefined();
  });

  it('dice «Guardado», «Guardando…», «Sin guardar» u otra persona la cambió, como estado (FR-113)', () => {
    const { f, el, a } = montar();
    const estado = () => el.querySelector('.guardado');
    const dice: [EstadoGuardado, string][] = [
      ['GUARDADO', 'Guardado'],
      ['GUARDANDO', 'Guardando…'],
      ['SIN_GUARDAR', 'Sin guardar'],
      ['CONFLICTO', 'Otra persona la cambió'],
    ];
    for (const [g, texto] of dice) {
      a.guardado.set(g);
      f.detectChanges();
      expect(estado()?.textContent?.trim()).toBe(texto);
      expect(estado()?.getAttribute('role')).toBe('status');
      expect(estado()?.getAttribute('data-estado')).toBe(g);
      // «Guardando…» no se anuncia: solo cómo queda (T035).
      expect(estado()?.getAttribute('aria-busy')).toBe(g === 'GUARDANDO' ? 'true' : null);
    }
  });

  it('«Sin guardar» ofrece «Reintentar»; los otros estados, no', () => {
    const { f, a, boton } = montar();
    a.guardado.set('GUARDADO');
    f.detectChanges();
    expect(boton('Reintentar')).toBeUndefined();
    a.guardado.set('SIN_GUARDAR');
    f.detectChanges();
    boton('Reintentar')!.click();
    expect(a.pasos).toEqual(['reintentar']);
  });

  it('«Deshacer» y «Rehacer» se activan cuando hay pasos y lo piden al panel, con su atajo (FR-114)', () => {
    const { f, a, boton } = montar();
    a.guardado.set('GUARDADO');
    f.detectChanges();
    // Sin pasos: desactivados con aria-disabled, para que el foco no se pierda al deshacer el último.
    expect(boton('Deshacer')?.getAttribute('aria-disabled')).toBe('true');
    expect(boton('Rehacer')?.getAttribute('aria-disabled')).toBe('true');
    boton('Deshacer')!.click();
    boton('Rehacer')!.click();
    expect(a.pasos).toEqual([]);
    expect(boton('Deshacer')?.getAttribute('aria-keyshortcuts')).toBe('Control+Z');
    expect(boton('Rehacer')?.getAttribute('aria-keyshortcuts')).toBe('Control+Shift+Z Control+Y');

    a.puedeDeshacer.set(true);
    f.detectChanges();
    boton('Deshacer')!.click();
    a.puedeRehacer.set(true);
    f.detectChanges();
    boton('Rehacer')!.click();
    expect(a.pasos).toEqual(['deshacer', 'rehacer']);

    // Al deshacer el último paso, el botón sigue enfocable y el foco no se va.
    boton('Deshacer')!.focus();
    a.puedeDeshacer.set(false);
    f.detectChanges();
    expect(boton('Deshacer')?.getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(boton('Deshacer'));
  });

  it('con avisos, recuerda que sale tal como se ve, sin pedir confirmación ni desactivar «Descargar»', () => {
    const { f, el, a, boton } = montar();
    expect(el.querySelector('.recordatorio')).toBeNull();
    a.recordatorio.set('Sale tal como se ve, con 2 avisos de maquetación.');
    f.detectChanges();
    const r = el.querySelector('.recordatorio')!;
    expect(r.textContent?.trim()).toBe('Sale tal como se ve, con 2 avisos de maquetación.');
    expect(r.getAttribute('role')).toBe('status');
    expect(boton('Descargar')?.disabled).toBe(false);
  });
});
