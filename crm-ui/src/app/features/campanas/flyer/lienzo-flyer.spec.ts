import { LiveAnnouncer } from '@angular/cdk/a11y';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, computed, inject, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { FlyerVista, Maquetacion, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import type { AvisoMaquetacion } from './avisos-maquetacion';
import { EditorMaquetacion } from './editor-maquetacion';
import { FlyerService } from './flyer.service';
import { LienzoFlyer, imantar, type Valoracion } from './lienzo-flyer';
import { cajaFinal, type BloquePintado, type Caja } from './maquetacion';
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

  it('«Poner en uso» es la acción principal del lienzo; la descarga está solo en la barra', () => {
    const { el, boton } = montar();
    expect(boton('Poner en uso')?.classList).toContain('primary');
    expect(
      [...el.querySelectorAll('button')].some((b) => /Descarga/.test(b.textContent ?? '')),
    ).toBe(false);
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

  it('campaña archivada: una versión «no sirve» no ofrece recuperarla', () => {
    const { el, boton } = montar((x) => {
      x.vista.set(vista({ archivada: true }));
      x.version.set({ ...V3, veredicto: 'NO_SIRVE' });
    });
    expect(el.querySelector('.lienzo svg')).not.toBeNull();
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

// ---- T028: la capa de edición

const caja = (x: number, y: number, ancho: number, alto: number): Caja => ({ x, y, ancho, alto });
/** Cuatro bloques de un vertical: la foto a sangre, el titular, la bajada y la marca. */
const BLOQUES: BloquePintado[] = [
  { id: 'titular', inicial: caja(100, 200, 400, 100), talla: 80 },
  { id: 'bajada', inicial: caja(100, 400, 600, 80), talla: 30 },
  { id: 'marca', inicial: caja(700, 1200, 300, 60), talla: 40 },
  { id: 'foto', inicial: caja(0, 0, 1080, 1350), talla: null },
].map((b) => ({ ...b, final: b.inicial, cortado: false, colores: [] }) as BloquePintado);
/** El SVG del flyer: cada bloque en su `<g data-bloque>`, hijo directo del `<svg>` (T021). */
const SVG_BLOQUES =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1080 1350" width="1080" height="1350">' +
  '<g data-bloque="foto"><rect width="1080" height="1350"/></g>' +
  '<g data-bloque="titular"><text>Resuelves lo de todos</text></g>' +
  '<g data-bloque="bajada"><text>Una tarde</text></g>' +
  '<g data-bloque="marca"><text>RENASER</text></g></svg>';
const V_MAQ: VersionFlyer = { ...V3, maquetaciones: [] };

@Component({
  imports: [LienzoFlyer],
  providers: [EditorMaquetacion],
  template: `
    <app-lienzo-flyer
      campanaId="c1"
      [vista]="vista()"
      [version]="version"
      [svg]="svg"
      formato="vertical"
      [bloques]="bloques()"
      [avisosMaquetacion]="avisos()"
    />
  `,
})
class AnfitrionCapa {
  readonly editor = inject(EditorMaquetacion);
  readonly vista = signal<FlyerVista>(vista());
  readonly version = V_MAQ;
  readonly svg = inject(DomSanitizer).bypassSecurityTrustHtml(SVG_BLOQUES);
  readonly avisos = signal<AvisoMaquetacion[]>([]);
  /** Como el panel: las cajas finales salen de la maquetación del editor. */
  readonly bloques = computed(() =>
    BLOQUES.map((b) => ({
      ...b,
      final: cajaFinal(b.inicial, this.editor.maquetacion().bloques[b.id]),
    })),
  );
}

describe('LienzoFlyer: la capa de edición (T028)', () => {
  let f: ComponentFixture<AnfitrionCapa>;
  let ancha: boolean;
  let cuadros: FrameRequestCallback[];
  let anuncios: string[];
  const el = () => f.nativeElement as HTMLElement;
  const a = () => f.componentInstance;
  const bloques = () => a().editor.maquetacion().bloques;
  const capa = () => el().querySelector<SVGSVGElement>('svg.capa');
  const rect = (id: string) => el().querySelector<SVGRectElement>(`rect.bloque[data-id="${id}"]`)!;
  const grupo = (id: string) => el().querySelector(`.lienzo svg > g[data-bloque="${id}"]`)!;
  const boton = (texto: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find(
      (b) => b.textContent?.trim() === texto,
    );
  const campo = (nombre: string) =>
    el().querySelector<HTMLInputElement>(`.barra-bloque input[name="${nombre}"]`)!;
  const pintar = () => f.detectChanges();
  /** Los cuadros pedidos con `requestAnimationFrame`, que la prueba pasa cuando quiere. */
  const pasarCuadro = () => {
    const pendientes = cuadros;
    cuadros = [];
    pendientes.forEach((c) => c(0));
    pintar();
  };
  /**
   * La pantalla a la mitad del lienzo y corrida: el lienzo = 2 × pantalla − (20, 40). Así se ve que
   * el puntero pasa por `getScreenCTM().inverse()`.
   */
  const enPantalla = (x: number, y: number) => ({ clientX: (x + 20) / 2, clientY: (y + 40) / 2 });
  const puntero = (tipo: string, en: Element, x: number, y: number, extra: PointerEventInit = {}) =>
    en.dispatchEvent(
      new PointerEvent(tipo, {
        bubbles: true,
        cancelable: true,
        pointerId: 1,
        button: 0,
        ...enPantalla(x, y),
        ...extra,
      }),
    );
  const tecla = (id: string, key: string, extra: KeyboardEventInit = {}) => {
    const ev = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...extra });
    rect(id).dispatchEvent(ev);
    pintar();
    return ev;
  };
  /** Un toque sin mover: elige el bloque. */
  const elegir = (id: string) => {
    const c = BLOQUES.find((b) => b.id === id)!.inicial;
    puntero('pointerdown', rect(id), c.x + 10, c.y + 10);
    puntero('pointerup', capa()!, c.x + 10, c.y + 10);
    pintar();
  };

  beforeEach(() => {
    ancha = true;
    cuadros = [];
    anuncios = [];
    const ventana = document.defaultView!;
    Object.defineProperty(ventana, 'matchMedia', {
      configurable: true,
      value: (consulta: string) => ({
        matches: consulta === '(min-width: 64rem)' && ancha,
        media: consulta,
        addEventListener: () => undefined,
        removeEventListener: () => undefined,
      }),
    });
    vi.stubGlobal('requestAnimationFrame', (c: FrameRequestCallback) => cuadros.push(c));
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    vi.spyOn(TestBed.inject(FlyerService), 'guardarMaquetacion').mockResolvedValue({
      revision: 1,
    } as Maquetacion);
    vi.spyOn(TestBed.inject(LiveAnnouncer), 'announce').mockImplementation(async (m) => {
      anuncios.push(String(m));
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    delete (document.defaultView as unknown as Record<string, unknown>)['matchMedia'];
  });

  function montar(archivada = false) {
    f = TestBed.createComponent(AnfitrionCapa);
    a().editor.abrir('c1', V_MAQ, 'vertical', archivada);
    pintar();
    const c = capa();
    if (c) {
      Object.assign(c, {
        getScreenCTM: () => ({ inverse: () => ({ a: 2, b: 0, c: 0, d: 2, e: -20, f: -40 }) }),
      });
    }
  }

  it('un segundo <svg> con el mismo viewBox, encima del flyer y fuera de él: el PNG no la lleva', () => {
    montar();
    expect(capa()?.getAttribute('viewBox')).toBe('0 0 1080 1350');
    expect(el().querySelector('.lienzo svg.capa')).toBeNull();
    expect(capa()?.parentElement?.classList).toContain('hoja');
    elegir('titular');
    const flyer = el().querySelector('.lienzo svg')!;
    expect(flyer.querySelector('[role="button"], [tabindex], .asa, .guia')).toBeNull();
    expect(flyer.outerHTML).not.toContain('data-id');
  });

  it('no se monta por debajo de 1024 px ni en una campaña archivada', () => {
    ancha = false;
    montar();
    expect(capa()).toBeNull();
    expect(el().querySelector('.lienzo svg')).not.toBeNull();
    f.destroy();

    ancha = true;
    montar(true);
    expect(capa()).toBeNull();
  });

  it('un rectángulo enfocable por bloque, con su nombre, en orden de lectura y la foto debajo', () => {
    montar();
    const rects = [...el().querySelectorAll('rect.bloque')];
    expect(rects.map((r) => r.getAttribute('aria-label'))).toEqual([
      'Foto',
      'Titular',
      'Bajada',
      'Marca',
    ]);
    for (const r of rects) {
      expect(r.getAttribute('role')).toBe('button');
      expect(r.getAttribute('tabindex')).toBe('0');
    }
    expect(rect('titular').getAttribute('x')).toBe('100');
    expect(rect('titular').getAttribute('width')).toBe('400');
  });

  it('mover un bloque no cambia el orden de Tab ni le quita el foco', () => {
    montar();
    const orden = () =>
      [...el().querySelectorAll('rect.bloque')].map((r) => r.getAttribute('data-id'));
    const antes = orden();
    rect('titular').focus();
    // El titular baja por debajo de la marca: sigue en su sitio del orden y con el foco.
    puntero('pointerdown', rect('titular'), 200, 250);
    puntero('pointermove', capa()!, 200, 1290);
    puntero('pointerup', capa()!, 200, 1290);
    pintar();
    expect(bloques().titular?.y).toBeGreaterThan(1200);
    expect(orden()).toEqual(antes);
    expect(document.activeElement).toBe(rect('titular'));
  });

  it('tocar un bloque lo elige: marco con 4 asas y la barra del bloque en lugar de la versión', () => {
    montar();
    expect(el().querySelector('#t-version')).not.toBeNull();
    elegir('titular');
    expect(bloques()).toEqual({});
    expect(rect('titular').getAttribute('aria-pressed')).toBe('true');
    expect(el().querySelector('.marco-elegido')?.getAttribute('x')).toBe('100');
    expect([...el().querySelectorAll('.asa')].map((x) => x.getAttribute('data-asa'))).toEqual([
      'nw',
      'ne',
      'sw',
      'se',
    ]);
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Titular');
    expect(el().querySelector('#t-version')).toBeNull();

    // Tocar fuera de los bloques lo suelta.
    capa()!.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerId: 2 }));
    pintar();
    expect(el().querySelector('.barra-bloque')).toBeNull();
    expect(el().querySelector('.asa')).toBeNull();
    expect(el().querySelector('#t-version')).not.toBeNull();
  });

  it('arrastrar: mientras se mueve solo cambia el transform del bloque, en un cuadro; al soltar, un solo cambio', () => {
    montar();
    const ajustar = vi.spyOn(a().editor, 'ajustar');
    puntero('pointerdown', rect('titular'), 200, 250);
    puntero('pointermove', capa()!, 300, 280);
    puntero('pointermove', capa()!, 350, 300);
    // Hasta el cuadro, nada cambia en el DOM.
    expect(grupo('titular').getAttribute('transform')).toBeNull();
    pasarCuadro();
    expect(grupo('titular').getAttribute('transform')).toBe(
      'translate(250 250) scale(1) translate(-100 -200)',
    );
    expect(rect('titular').getAttribute('x')).toBe('250');
    // El editor no se entera hasta soltar.
    expect(ajustar).not.toHaveBeenCalled();
    expect(bloques()).toEqual({});

    puntero('pointerup', capa()!, 350, 300);
    pintar();
    expect(ajustar).toHaveBeenCalledTimes(1);
    expect(bloques()).toEqual({ titular: { x: 250, y: 250 } });
    expect(anuncios.at(-1)).toBe('Titular: x 250, y 250, 100 %');
    // Un paso de deshacer.
    expect(a().editor.deshacer()).toBe(true);
    expect(bloques()).toEqual({});
    expect(a().editor.puedeDeshacer()).toBe(false);
  });

  it('un toque sin mover no cambia nada, y cancelar el arrastre deja el bloque donde estaba', () => {
    montar();
    elegir('bajada');
    expect(bloques()).toEqual({});
    expect(a().editor.puedeDeshacer()).toBe(false);

    puntero('pointerdown', rect('bajada'), 200, 420);
    puntero('pointermove', capa()!, 400, 600);
    pasarCuadro();
    expect(grupo('bajada').getAttribute('transform')).not.toBeNull();
    capa()!.dispatchEvent(new PointerEvent('pointercancel', { bubbles: true, pointerId: 1 }));
    pintar();
    expect(grupo('bajada').getAttribute('transform')).toBeNull();
    expect(bloques()).toEqual({});
  });

  it('las asas cambian la escala del texto, con la esquina opuesta quieta', () => {
    montar();
    elegir('titular');
    const asa = el().querySelector('.asa[data-asa="se"]')!;
    puntero('pointerdown', asa, 500, 300);
    puntero('pointermove', capa()!, 700, 400);
    pasarCuadro();
    expect(grupo('titular').getAttribute('transform')).toBe(
      'translate(100 200) scale(1.75) translate(-100 -200)',
    );
    puntero('pointerup', capa()!, 700, 400);
    pintar();
    expect(bloques()).toEqual({ titular: { x: 100, y: 200, escala: 1.75 } });
    expect(rect('titular').getAttribute('width')).toBe('700');
    expect(anuncios.at(-1)).toBe('Titular: x 100, y 200, 175 %');
  });

  it('en la foto, las asas cambian el ancho y el alto', () => {
    montar();
    elegir('foto');
    puntero('pointerdown', el().querySelector('.asa[data-asa="nw"]')!, 0, 0);
    puntero('pointermove', capa()!, 100, 50);
    puntero('pointerup', capa()!, 100, 50);
    pintar();
    expect(bloques()).toEqual({ foto: { x: 100, y: 50, ancho: 980, alto: 1300 } });
    expect(anuncios.at(-1)).toBe('Foto: x 100, y 50, 980 × 1300');
  });

  it('el imán pega a menos de 8 px del borde de otro bloque y dibuja la guía; Alt lo desactiva', () => {
    montar();
    // El titular, 5 px a la derecha del borde de la bajada (x 100) y 20 más abajo.
    puntero('pointerdown', rect('titular'), 200, 250);
    puntero('pointermove', capa()!, 205, 270);
    pasarCuadro();
    expect([...el().querySelectorAll('line.guia')].map((l) => l.getAttribute('x1'))).toContain(
      '100',
    );
    puntero('pointerup', capa()!, 205, 270);
    pintar();
    expect(bloques().titular).toEqual({ x: 100, y: 220 });
    expect(el().querySelector('line.guia')).toBeNull();

    a().editor.deshacer();
    pintar();
    puntero('pointerdown', rect('titular'), 200, 250);
    puntero('pointermove', capa()!, 205, 270, { altKey: true });
    puntero('pointerup', capa()!, 205, 270, { altKey: true });
    pintar();
    expect(bloques().titular).toEqual({ x: 105, y: 220 });
  });

  it('el imán también pega a los bordes y al centro del lienzo', () => {
    const lienzo = { ancho: 1080, alto: 1350 };
    // El centro de una caja de 400 a 6 px del centro del lienzo (540).
    expect(imantar(caja(346, 900, 400, 100), [], lienzo)).toEqual({
      caja: caja(340, 900, 400, 100),
      guias: { x: [540], y: [] },
    });
    expect(imantar(caja(5, 1247, 100, 100), [], lienzo).caja).toEqual(caja(0, 1250, 100, 100));
    // A 8 px ya no pega, y sin imán tampoco.
    expect(imantar(caja(8, 500, 100, 100), [], lienzo).caja.x).toBe(8);
    expect(imantar(caja(5, 500, 100, 100), [], lienzo, false).caja.x).toBe(5);
  });

  it('teclado: flechas 5 px, Mayús 40, Alt+↑/↓ la escala, Ctrl+Z deshace y Ctrl+Mayús+Z o Ctrl+Y rehacen, y cada paso se anuncia', () => {
    montar();
    rect('titular').focus();
    tecla('titular', 'ArrowRight');
    expect(bloques().titular).toEqual({ x: 105, y: 200 });
    expect(anuncios.at(-1)).toBe('Titular: x 105, y 200, 100 %');
    // La flecha también lo elige: se ve su barra.
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Titular');

    tecla('titular', 'ArrowDown', { shiftKey: true });
    expect(bloques().titular).toEqual({ x: 105, y: 240 });
    tecla('titular', 'ArrowLeft');
    tecla('titular', 'ArrowUp');
    expect(bloques().titular).toEqual({ x: 100, y: 235 });

    const alt = tecla('titular', 'ArrowUp', { altKey: true });
    expect(alt.defaultPrevented).toBe(true);
    expect(bloques().titular).toEqual({ x: 100, y: 235, escala: 1.05 });
    expect(anuncios.at(-1)).toBe('Titular: x 100, y 235, 105 %');
    tecla('titular', 'ArrowDown', { altKey: true });
    tecla('titular', 'ArrowDown', { altKey: true });
    expect(bloques().titular?.escala).toBe(0.95);

    tecla('titular', 'z', { ctrlKey: true });
    expect(bloques().titular?.escala).toBe(1);
    expect(anuncios.at(-1)).toBe('Se deshizo el último cambio.');
    tecla('titular', 'Z', { ctrlKey: true, shiftKey: true });
    expect(bloques().titular?.escala).toBe(0.95);
    expect(anuncios.at(-1)).toBe('Se rehízo el cambio.');
    tecla('titular', 'z', { ctrlKey: true });
    tecla('titular', 'y', { ctrlKey: true });
    expect(bloques().titular?.escala).toBe(0.95);

    // Esc lo suelta.
    tecla('titular', 'Escape');
    expect(el().querySelector('.barra-bloque')).toBeNull();
  });

  it('en la foto, Alt+↑ agranda su marco un 5 %', () => {
    montar();
    tecla('foto', 'ArrowUp', { altKey: true });
    expect(bloques().foto).toEqual({ ancho: 1134, alto: 1418 });
  });

  it('Supr y Retroceso no borran nada (FR-117), y la barra no ofrece borrar', () => {
    montar();
    elegir('titular');
    tecla('titular', 'ArrowRight');
    const antes = JSON.stringify(a().editor.maquetacion());
    for (const k of ['Delete', 'Backspace']) {
      const ev = tecla('titular', k);
      expect(ev.defaultPrevented).toBe(true);
    }
    expect(JSON.stringify(a().editor.maquetacion())).toBe(antes);
    expect(el().querySelectorAll('rect.bloque')).toHaveLength(4);
    expect(grupo('titular')).not.toBeNull();
    expect(anuncios.at(-1)).toContain('Los bloques no se borran desde el lienzo');
    const textos = [...el().querySelectorAll('.barra-bloque button')].map((b) => b.textContent);
    expect(textos.join(' ')).not.toMatch(/borrar|eliminar|quitar/i);
  });

  it('la barra del bloque deja escribir la posición y el tamaño; lo que no es un número no cambia nada', () => {
    montar();
    elegir('titular');
    expect(campo('x').value).toBe('100');
    expect(campo('y').value).toBe('200');
    expect(campo('escala').value).toBe('100');
    expect(campo('ancho')).toBeNull();

    campo('x').value = '40';
    campo('x').dispatchEvent(new Event('change'));
    pintar();
    expect(bloques().titular).toEqual({ x: 40 });
    expect(anuncios.at(-1)).toBe('Titular: x 40, y 200, 100 %');

    campo('escala').value = '150';
    campo('escala').dispatchEvent(new Event('change'));
    pintar();
    expect(bloques().titular).toEqual({ x: 40, escala: 1.5 });

    // Fuera de los límites se acota; lo que no es un número vuelve a lo que había.
    campo('escala').value = '900';
    campo('escala').dispatchEvent(new Event('change'));
    pintar();
    expect(bloques().titular?.escala).toBe(5);
    expect(campo('escala').value).toBe('500');
    campo('y').value = 'abc';
    campo('y').dispatchEvent(new Event('change'));
    pintar();
    expect(campo('y').value).toBe('200');
    expect(bloques().titular?.y).toBeUndefined();
  });

  it('en la foto, la barra pide el ancho y el alto en vez del tamaño', () => {
    montar();
    elegir('foto');
    expect(campo('escala')).toBeNull();
    expect(campo('ancho').value).toBe('1080');
    campo('alto').value = '1000';
    campo('alto').dispatchEvent(new Event('change'));
    pintar();
    expect(bloques().foto).toEqual({ alto: 1000 });
  });

  it('«Traer al centro», «Restablecer bloque», «Restablecer formato» y «Listo»', () => {
    montar();
    elegir('bajada');
    expect(boton('Restablecer bloque')?.disabled).toBe(true);
    expect(boton('Restablecer formato')?.disabled).toBe(true);

    boton('Traer al centro')!.click();
    pintar();
    expect(bloques().bajada).toEqual({ x: 240, y: 635 });
    expect(boton('Restablecer bloque')?.disabled).toBe(false);

    boton('Restablecer bloque')!.click();
    pintar();
    expect(bloques()).toEqual({});
    expect(anuncios.at(-1)).toBe('Bajada volvió a como está en el diseño.');

    tecla('bajada', 'ArrowDown');
    elegir('titular');
    tecla('titular', 'ArrowDown');
    expect(Object.keys(bloques())).toEqual(['bajada', 'titular']);
    boton('Restablecer formato')!.click();
    pintar();
    expect(bloques()).toEqual({});
    // Se puede deshacer, como cualquier otro paso.
    a().editor.deshacer();
    expect(Object.keys(bloques())).toEqual(['bajada', 'titular']);

    pintar();
    boton('Listo')!.click();
    pintar();
    expect(el().querySelector('.barra-bloque')).toBeNull();
    expect(el().querySelector('#t-version')).not.toBeNull();
  });

  it('los avisos se ven en el bloque y en una lista junto al lienzo, que lleva a su bloque', async () => {
    montar();
    a().avisos.set([
      {
        tipo: 'fuera',
        bloque: 'marca',
        texto: 'La marca se sale del lienzo: la parte de fuera no se ve en el flyer.',
      },
    ]);
    pintar();
    const lista = el().querySelector('.avisos-maq')!;
    expect(lista.querySelector('h3')?.textContent).toContain('Avisos de la maquetación (1)');
    expect(lista.textContent).toContain('Fuera del lienzo.');
    expect(lista.textContent).toContain('No impiden guardar ni descargar');
    expect(rect('marca').classList).toContain('con-aviso');
    expect(rect('marca').getAttribute('aria-label')).toBe('Marca, con 1 aviso');
    expect(el().querySelectorAll('.marca-aviso')).toHaveLength(1);

    lista.querySelector<HTMLButtonElement>('button.ir')!.click();
    pintar();
    await f.whenStable();
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Marca');
    expect(el().querySelector('.barra-bloque .caja.aviso')?.textContent).toContain(
      'La marca se sale del lienzo',
    );
    expect(document.activeElement).toBe(rect('marca'));
  });
});
