import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, inject, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import { LienzoFlyer, type Valoracion } from './lienzo-flyer';
import type { FormatoFlyer } from './plantilla';
import type { Aviso } from './textos-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const SVG =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1080 1350"><text>Resuelves lo de todos</text></svg>';

const V3: VersionFlyer = {
  id: 'v3',
  numero: 3,
  angulo: 'RECUPERA',
  diseno: 'DORADO',
  origen: 'IA',
  desdeChat: true,
  costo: 0.0042,
  creadoEn: '2026-10-07T15:10:00Z',
  veredicto: null,
  bloqueada: false,
  hallazgos: [],
};

const CON_HALLAZGO: VersionFlyer = {
  ...V3,
  bloqueada: true,
  hallazgos: [
    {
      id: 'h1',
      tipo: 'FECHA_FUERA_DEL_EVENTO',
      campo: 'bajada',
      fragmento: 'el sábado 27',
      esperado: 'sábado 26',
      estado: 'ABIERTO',
    },
  ],
};

function vista(extra: Partial<FlyerVista> = {}): FlyerVista {
  return {
    campanaId: 'c1',
    archivada: false,
    datosCambiados: false,
    campanaPasada: false,
    programa: 'Sistema',
    versionEnUso: { id: 'v1', numero: 1 },
    versiones: [{ id: 'v3' }, { id: 'v1' }],
    ...extra,
  };
}

@Component({
  imports: [LienzoFlyer],
  template: `
    <app-lienzo-flyer
      campanaId="c1"
      [vista]="vista()"
      [version]="version()"
      [svg]="svg()"
      descripcion="Flyer: Resuelves lo de todos"
      [formato]="formato()"
      [ocupado]="ocupado()"
      [aviso]="aviso()"
      (ponerEnUso)="enUso.push($event)"
      (valorar)="valoraciones.push($event)"
      (corregir)="corregidas.push($event)"
      (cambio)="cambios.push($event)"
    />
  `,
})
class Anfitrion {
  private readonly sanitizer = inject(DomSanitizer);
  readonly vista = signal<FlyerVista>(vista());
  readonly version = signal<VersionFlyer | null>(V3);
  readonly svg = signal<SafeHtml | null>(this.sanitizer.bypassSecurityTrustHtml(SVG));
  readonly formato = signal<FormatoFlyer>('vertical');
  readonly ocupado = signal(false);
  readonly aviso = signal<Aviso | null>(null);
  readonly enUso: string[] = [];
  readonly valoraciones: Valoracion[] = [];
  readonly corregidas: VersionFlyer[] = [];
  readonly cambios: VersionFlyer[] = [];
}

/** El lienzo del flyer: la versión abierta, con su barra y sus avisos (specs/005, T007). */
describe('LienzoFlyer', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function montar(cambiar?: (a: Anfitrion) => void) {
    const f = TestBed.createComponent(Anfitrion);
    cambiar?.(f.componentInstance);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const botones = () => [...el.querySelectorAll<HTMLButtonElement>('button')];
    const boton = (texto: string) => botones().find((b) => b.textContent?.trim() === texto);
    const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
    const pintar = () => f.detectChanges();
    return { f, el, a: f.componentInstance, boton, texto, pintar };
  }

  it('pinta el SVG en línea, con su rol, su descripción y el formato que se ve', () => {
    const { el, a, pintar } = montar();
    const lienzo = el.querySelector('.lienzo')!;
    expect(lienzo.getAttribute('role')).toBe('img');
    expect(lienzo.getAttribute('aria-label')).toBe('Flyer: Resuelves lo de todos');
    expect(lienzo.getAttribute('data-formato')).toBe('vertical');
    expect(lienzo.querySelector('svg text')?.textContent).toBe('Resuelves lo de todos');

    a.formato.set('historia');
    pintar();
    expect(el.querySelector('.lienzo')?.getAttribute('data-formato')).toBe('historia');
  });

  it('la barra dice número, ángulo, diseño, si está en uso, origen, fecha y costo', () => {
    const { el, texto } = montar();
    expect(el.querySelector('h2')?.textContent?.trim()).toBe('v3 · Lo que recupera · dorado');
    expect(texto()).toContain('No está en uso');
    expect(el.querySelector('.origen')?.textContent?.trim()).toBe(
      `IA · chat · ${formatoFechaHora('2026-10-07T15:10:00Z')} · US$ 0.0042`,
    );
  });

  it('a mano y sin IA; en uso con su marca y sin «Poner en uso»', () => {
    const { el, a, boton, pintar } = montar((x) =>
      x.version.set({ ...V3, id: 'v1', numero: 1, origen: 'PERSONA', desdeChat: false }),
    );
    expect(el.querySelector('.origen')?.textContent).toMatch(/^A mano · .+ · sin IA$/);
    expect(el.querySelector('.estado[data-tono="ok"]')?.textContent).toBe('En uso');
    expect(boton('Poner en uso')).toBeUndefined();

    a.version.set({ ...V3, veredicto: 'SIRVE' });
    pintar();
    expect(el.querySelector('.estado[data-tono="info"]')?.textContent).toBe('Sirve');
  });

  it('«Poner en uso» pide al panel la versión abierta y, mientras espera, lo dice', () => {
    const { a, boton, pintar } = montar();
    boton('Poner en uso')!.click();
    expect(a.enUso).toEqual(['v3']);

    a.ocupado.set(true);
    pintar();
    expect(boton('Poniendo en uso…')?.disabled).toBe(true);
    expect(boton('Sirve')?.disabled).toBe(true);
    expect(boton('No sirve')?.disabled).toBe(true);
  });

  it('con hallazgos: aviso encima, «Poner en uso» desactivado con el motivo a la vista, y «Corregir a mano»', () => {
    const { el, a, boton, texto } = montar((x) => x.version.set(CON_HALLAZGO));
    expect(texto()).toContain('La v3 tiene un hallazgo');
    expect(texto()).toContain('En la bajada: «el sábado 27»');

    const poner = boton('Poner en uso')!;
    expect(poner.disabled).toBe(true);
    const motivo = el.querySelector(`#${poner.getAttribute('aria-describedby')}`);
    expect(motivo?.textContent).toContain('Tiene hallazgos abiertos');
    poner.click();
    expect(a.enUso).toEqual([]);

    boton('Corregir a mano')!.click();
    expect(a.corregidas).toEqual([CON_HALLAZGO]);
  });

  it('descartar un hallazgo con su motivo devuelve la versión que queda', () => {
    const { el, a, boton, pintar } = montar((x) => x.version.set(CON_HALLAZGO));
    boton('Descartar')!.click();
    pintar();
    const area = el.querySelector<HTMLTextAreaElement>('.descarte textarea')!;
    area.value = 'El sábado 27 es la segunda fecha';
    area.dispatchEvent(new Event('input'));
    pintar();
    boton('Descartar con este motivo')!.click();

    const req = http.expectOne(`${BASE}/hallazgos/h1/descarte`);
    expect(req.request.body.motivo).toBe('El sábado 27 es la segunda fecha');
    const limpia = { ...V3, hallazgos: [{ ...CON_HALLAZGO.hallazgos![0], estado: 'DESCARTADO' }] };
    req.flush(limpia);
    return new Promise<void>((listo) =>
      setTimeout(() => {
        expect(a.cambios).toEqual([limpia]);
        listo();
      }),
    );
  });

  it('«no sirve»: desactiva «Poner en uso» con el motivo, y enseña por qué no sirve', () => {
    const { el, boton, texto } = montar((x) =>
      x.version.set({ ...V3, veredicto: 'NO_SIRVE', motivoValoracion: 'Suena a anuncio' }),
    );
    const poner = boton('Poner en uso')!;
    expect(poner.disabled).toBe(true);
    expect(el.querySelector(`#${poner.getAttribute('aria-describedby')}`)?.textContent).toContain(
      'Marcada «no sirve»',
    );
    expect(texto()).toContain('Por qué no sirve: Suena a anuncio');
    expect(el.querySelector('.estado[data-tono="aviso"]')?.textContent).toBe('No sirve');
    expect(boton('No sirve')?.getAttribute('aria-pressed')).toBe('true');
  });

  it('«Sirve» se pide al momento; «No sirve» pide un motivo opcional y lo manda sin espacios', () => {
    const { el, a, boton, pintar } = montar();
    boton('Sirve')!.click();
    expect(a.valoraciones).toEqual([{ versionId: 'v3', veredicto: 'SIRVE', motivo: null }]);

    boton('No sirve')!.click();
    pintar();
    expect(boton('No sirve')?.getAttribute('aria-expanded')).toBe('true');
    const area = el.querySelector<HTMLTextAreaElement>('.no-sirve textarea')!;
    expect(area.maxLength).toBe(300);
    area.value = '  Suena a anuncio  ';
    area.dispatchEvent(new Event('input'));
    pintar();
    expect(el.querySelector('.no-sirve small')?.textContent).toContain('19/300');
    boton('Guardar «no sirve»')!.click();
    expect(a.valoraciones[1]).toEqual({
      versionId: 'v3',
      veredicto: 'NO_SIRVE',
      motivo: 'Suena a anuncio',
    });

    // Sin motivo también vale: va como null, no como cadena vacía.
    area.value = '   ';
    area.dispatchEvent(new Event('input'));
    pintar();
    boton('Guardar «no sirve»')!.click();
    expect(a.valoraciones[2]).toEqual({ versionId: 'v3', veredicto: 'NO_SIRVE', motivo: null });
  });

  it('si la valoración falla, el motivo sigue escrito junto al aviso; con la versión nueva se cierra', () => {
    const { el, a, boton, pintar } = montar();
    boton('No sirve')!.click();
    pintar();
    const area = el.querySelector<HTMLTextAreaElement>('.no-sirve textarea')!;
    area.value = 'Muy largo';
    area.dispatchEvent(new Event('input'));
    pintar();
    boton('Guardar «no sirve»')!.click();

    a.ocupado.set(true);
    pintar();
    expect(boton('Guardando…')?.disabled).toBe(true);
    a.ocupado.set(false);
    a.aviso.set({ tono: 'mal', texto: 'No se pudo guardar la valoración. Vuelve a intentarlo.' });
    pintar();
    expect(el.querySelector('[role="alert"]')?.textContent?.trim()).toBe(
      'No se pudo guardar la valoración. Vuelve a intentarlo.',
    );
    expect(el.querySelector<HTMLTextAreaElement>('.no-sirve textarea')?.value).toBe('Muy largo');

    a.aviso.set(null);
    a.version.set({ ...V3, veredicto: 'NO_SIRVE', motivoValoracion: 'Muy largo' });
    pintar();
    expect(el.querySelector('.no-sirve')).toBeNull();
  });

  it('marcar «no sirve» la que está en uso avisa antes de que salga de uso', () => {
    const { el, a, boton, pintar } = montar((x) => x.version.set({ ...V3, id: 'v1', numero: 1 }));
    boton('No sirve')!.click();
    pintar();
    expect(el.querySelector('.no-sirve .caja')?.textContent).toContain(
      'al marcarla «no sirve» sale',
    );
    expect(boton('Marcar «no sirve» y sacarla de uso')).toBeDefined();

    // Cancelar cierra la pregunta sin pedir nada al panel.
    boton('Cancelar')!.click();
    pintar();
    expect(el.querySelector('.no-sirve')).toBeNull();
    expect(a.valoraciones).toEqual([]);
  });

  it('en una versión ya «no sirve», el motivo se puede corregir', () => {
    const { el, boton, pintar } = montar((x) =>
      x.version.set({ ...V3, veredicto: 'NO_SIRVE', motivoValoracion: 'Suena a anuncio' }),
    );
    boton('No sirve')!.click();
    pintar();
    expect(el.querySelector<HTMLTextAreaElement>('.no-sirve textarea')?.value).toBe(
      'Suena a anuncio',
    );
  });

  it('campaña archivada: se ve la versión y sus hallazgos, pero no hay nada que cambiar', () => {
    const { el, boton, texto } = montar((x) => {
      x.vista.set(vista({ archivada: true }));
      x.version.set(CON_HALLAZGO);
    });
    expect(el.querySelector('.lienzo svg')).not.toBeNull();
    expect(texto()).toContain('La v3 tiene un hallazgo');
    for (const t of ['Poner en uso', 'Sirve', 'No sirve', 'Corregir a mano', 'Descartar']) {
      expect(boton(t)).toBeUndefined();
    }
  });

  it('avisa de los datos cambiados desde la última descarga y de la campaña pasada (FR-028 de la 003)', () => {
    const { a, texto, pintar } = montar();
    expect(texto()).not.toContain('cambiaron desde la última descarga');

    a.vista.set(vista({ datosCambiados: true, campanaPasada: true }));
    pintar();
    expect(texto()).toContain(
      'Los datos de la campaña cambiaron desde la última descarga: el flyer que circula ya no coincide.',
    );
    expect(texto()).toContain('Todos los días que anuncia el flyer ya pasaron.');
  });

  it('avisa si el nombre del evento sale cortado en el diseño de la versión (R14 de la 003)', () => {
    const { a, texto, pintar } = montar();
    expect(texto()).not.toContain('El nombre del evento es largo');

    a.vista.set(
      vista({
        programa:
          'Programa intensivo de alto rendimiento para empresarias, emprendedores y creadores de contenido',
      }),
    );
    a.version.set({ ...V3, diseno: 'CLARO' });
    pintar();
    expect(texto()).toContain('El nombre del evento es largo para el diseño claro');
  });

  it('dice si «El caso» no encontró caso y si al titular le sobran palabras', () => {
    const { texto } = montar((x) => x.version.set({ ...V3, sinCaso: true, titularSobra: 2 }));
    expect(texto()).toContain('«El caso» no encontró un caso verificable');
    expect(texto()).toContain('Al titular le sobran 2 palabras para el formato cuadrado.');
  });

  it('un aviso bueno del panel se lee como estado, no como alerta', () => {
    const { el, a, pintar } = montar();
    a.aviso.set({ tono: 'ok', texto: 'La v3 está en uso.' });
    pintar();
    const caja = el.querySelector('.version .caja.ok')!;
    expect(caja.getAttribute('role')).toBe('status');
    expect(caja.textContent?.trim()).toBe('La v3 está en uso.');
  });

  it('sin versión abierta: pinta lo que se escribe, o dice que no hay versiones', () => {
    const { el, a, texto, pintar } = montar((x) => x.version.set(null));
    expect(el.querySelector('h2')).toBeNull();
    expect(el.querySelector('.lienzo svg')).not.toBeNull();

    a.svg.set(null);
    a.vista.set(vista({ versiones: [], versionEnUso: null }));
    pintar();
    expect(texto()).toContain('Todavía no hay versiones.');
  });

  it('enfocar() lleva el foco al título de la versión', () => {
    const { f, el } = montar();
    const lienzo = f.debugElement.children[0].componentInstance as LienzoFlyer;
    lienzo.enfocar();
    expect(document.activeElement).toBe(el.querySelector('h2'));
  });
});
