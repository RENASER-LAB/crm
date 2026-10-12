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
      [bloqueoDescarga]="bloqueoDescarga()"
      [descargando]="descargando()"
      (ponerEnUso)="enUso.push($event)"
      (valorar)="valoraciones.push($event)"
      (descargar)="descargas = descargas + 1"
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
  readonly bloqueoDescarga = signal<string | null>(null);
  readonly descargando = signal(false);
  readonly enUso: string[] = [];
  descargas = 0;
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

    // La valoración ya no se marca junto a «En uso» (FR-129).
    a.version.set({ ...V3, veredicto: 'SIRVE' });
    pintar();
    expect([...el.querySelectorAll('.estado')].map((e) => e.textContent?.trim())).toEqual([
      'No está en uso',
    ]);
  });

  it('«Poner en uso» pide al panel la versión abierta y, mientras espera, lo dice', () => {
    const { a, boton, pintar } = montar();
    boton('Poner en uso')!.click();
    expect(a.enUso).toEqual(['v3']);

    a.ocupado.set(true);
    pintar();
    expect(boton('Poniendo en uso…')?.disabled).toBe(true);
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

  it('no pide la valoración: sin «Sirve», «No sirve» ni motivo (FR-129)', () => {
    const { el, boton, texto } = montar();
    expect(boton('Sirve')).toBeUndefined();
    expect(boton('No sirve')).toBeUndefined();
    expect(el.querySelector('textarea')).toBeNull();
    expect(texto()).not.toMatch(/sirve/i);
  });

  it('«Descargar PNG» es la acción principal, con su icono, y pide la descarga al panel', () => {
    const { a, boton, pintar } = montar();
    const descargar = boton('Descargar PNG')!;
    expect(descargar.classList).toContain('primary');
    expect(descargar.classList).toContain('descargar');
    expect(descargar.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    expect(boton('Poner en uso')?.classList).not.toContain('primary');
    descargar.click();
    expect(a.descargas).toBe(1);

    a.descargando.set(true);
    pintar();
    expect(boton('Descargando…')?.disabled).toBe(true);
  });

  it('con un motivo para no descargar, «Descargar PNG» se desactiva y el motivo se lee enlazado', () => {
    const { el, a, boton, pintar } = montar();
    expect(boton('Descargar PNG')?.hasAttribute('aria-describedby')).toBe(false);

    a.bloqueoDescarga.set('Tiene hallazgos abiertos: corrígela antes de descargarla.');
    pintar();
    const descargar = boton('Descargar PNG')!;
    expect(descargar.disabled).toBe(true);
    const motivo = el.querySelector(`#${descargar.getAttribute('aria-describedby')}`);
    expect(motivo?.textContent?.trim()).toBe(
      'Tiene hallazgos abiertos: corrígela antes de descargarla.',
    );
    descargar.click();
    expect(a.descargas).toBe(0);
  });

  it('una versión que ya estaba «no sirve» no se pone en uso, pero se puede recuperar', () => {
    const { el, a, boton, pintar, texto } = montar((x) =>
      x.version.set({ ...V3, veredicto: 'NO_SIRVE', motivoValoracion: 'Suena a anuncio' }),
    );
    expect(boton('Poner en uso')).toBeUndefined();
    expect(el.querySelector('.descartada')?.textContent).toContain(
      'Esta versión se descartó antes: no se puede poner en uso.',
    );
    expect(texto()).not.toContain('Suena a anuncio');

    boton('Recuperarla')!.click();
    expect(a.valoraciones).toEqual([{ versionId: 'v3', veredicto: 'SIRVE', motivo: null }]);

    a.ocupado.set(true);
    pintar();
    expect(boton('Recuperando…')?.disabled).toBe(true);
    expect(boton('Descargar PNG')?.disabled).toBe(false);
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

  it('campaña archivada: se descarga, pero una versión «no sirve» no ofrece recuperarla', () => {
    const { el, a, boton } = montar((x) => {
      x.vista.set(vista({ archivada: true }));
      x.version.set({ ...V3, veredicto: 'NO_SIRVE' });
    });
    const descargar = boton('Descargar PNG')!;
    expect(descargar.disabled).toBe(false);
    descargar.click();
    expect(a.descargas).toBe(1);
    expect(boton('Recuperarla')).toBeUndefined();
    expect(el.querySelector('.descartada')).toBeNull();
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
