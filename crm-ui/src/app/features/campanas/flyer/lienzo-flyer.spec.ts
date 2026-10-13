import { LiveAnnouncer } from '@angular/cdk/a11y';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, computed, inject, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Contenido, FlyerVista, Maquetacion, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import type { AvisoMaquetacion } from './avisos-maquetacion';
import { EditorMaquetacion } from './editor-maquetacion';
import { FlyerService } from './flyer.service';
import {
  LienzoFlyer,
  coloresConCambio,
  imantar,
  leerColor,
  type DestinoTexto,
  type FallaTexto,
  type TextoEscrito,
  type Valoracion,
} from './lienzo-flyer';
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
      (cambio)="cambios.push($event); version.set($event)"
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
    // aria-disabled y no disabled: el foco no se pierde mientras espera (T035).
    expect(boton('Poniendo en uso…')?.getAttribute('aria-disabled')).toBe('true');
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
    expect(boton('Recuperando…')?.getAttribute('aria-disabled')).toBe('true');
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

  // ---- T035: el foco no se pierde cuando el botón pulsado se va

  const asentar = async (f: ComponentFixture<Anfitrion>) => {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  it('tras poner en uso, su botón se va y el foco pasa al título de la versión (T035)', async () => {
    const { f, el, a, boton, pintar } = montar();
    boton('Poner en uso')!.focus();
    boton('Poner en uso')!.click();
    a.ocupado.set(true);
    pintar();
    // Mientras espera, el foco sigue en el botón: no está desactivado, solo ocupado.
    expect(document.activeElement).toBe(boton('Poniendo en uso…'));

    a.vista.set(vista({ versionEnUso: { id: 'v3', numero: 3 } }));
    a.ocupado.set(false);
    await asentar(f);
    expect(boton('Poner en uso')).toBeUndefined();
    expect(document.activeElement).toBe(el.querySelector('#t-version'));
  });

  it('si poner en uso falla, el foco se queda en «Poner en uso» (T035)', async () => {
    const { f, a, boton, pintar } = montar();
    boton('Poner en uso')!.focus();
    boton('Poner en uso')!.click();
    a.ocupado.set(true);
    pintar();
    a.aviso.set({ tono: 'mal', texto: 'No se pudo poner en uso la versión.' });
    a.ocupado.set(false);
    await asentar(f);
    expect(document.activeElement).toBe(boton('Poner en uso'));
  });

  it('tras recuperarla, su aviso se va y el foco pasa a «Poner en uso» (T035)', async () => {
    const { f, a, boton, pintar } = montar((x) => x.version.set({ ...V3, veredicto: 'NO_SIRVE' }));
    boton('Recuperarla')!.focus();
    boton('Recuperarla')!.click();
    a.ocupado.set(true);
    pintar();
    expect(document.activeElement).toBe(boton('Recuperando…'));
    a.version.set({ ...V3, veredicto: 'SIRVE' });
    a.ocupado.set(false);
    await asentar(f);
    expect(document.activeElement).toBe(boton('Poner en uso'));
  });

  it('descartar el último hallazgo lleva el foco al título de la versión; Cancelar y Esc vuelven a «Descartar» (T035)', async () => {
    const { f, el, a, boton, pintar } = montar((x) => x.version.set(CON_HALLAZGO));
    boton('Descartar')!.focus();
    boton('Descartar')!.click();
    await asentar(f);
    const area = el.querySelector<HTMLTextAreaElement>('.descarte textarea')!;
    expect(document.activeElement).toBe(area);

    // Esc y Cancelar cierran el motivo y devuelven el foco a «Descartar».
    area.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await asentar(f);
    expect(el.querySelector('.descarte')).toBeNull();
    expect(document.activeElement).toBe(boton('Descartar'));
    boton('Descartar')!.click();
    await asentar(f);
    boton('Cancelar')!.click();
    await asentar(f);
    expect(document.activeElement).toBe(boton('Descartar'));

    boton('Descartar')!.click();
    await asentar(f);
    const motivo = el.querySelector<HTMLTextAreaElement>('.descarte textarea')!;
    motivo.value = 'El sábado 27 es la segunda fecha';
    motivo.dispatchEvent(new Event('input'));
    pintar();
    boton('Descartar con este motivo')!.focus();
    boton('Descartar con este motivo')!.click();
    pintar();
    const limpia = { ...V3, hallazgos: [{ ...CON_HALLAZGO.hallazgos![0], estado: 'DESCARTADO' }] };
    http.expectOne(`${BASE}/hallazgos/h1/descarte`).flush(limpia);
    // Como el panel, el anfitrión abre al momento la versión que queda.
    await asentar(f);
    expect(a.cambios).toEqual([limpia]);
    expect(el.querySelector('.hallazgos button')).toBeNull();
    expect(document.activeElement).toBe(el.querySelector('#t-version'));
  });
});

// ---- T028: la capa de edición

const caja = (x: number, y: number, ancho: number, alto: number): Caja => ({ x, y, ancho, alto });
/**
 * Cuatro bloques de un vertical: la foto a sangre, el titular, la bajada y la marca. Con los colores
 * del dorado (la versión abierta es dorada): el titular, marfil, el oro con degradado y su raya.
 */
const BLOQUES: BloquePintado[] = [
  {
    id: 'titular',
    inicial: caja(100, 200, 400, 100),
    talla: 80,
    colores: ['#f7f2e6', 'url(#dorado-oro)', '#c9a066'],
  },
  { id: 'bajada', inicial: caja(100, 400, 600, 80), talla: 30, colores: ['#f7f2e6'] },
  { id: 'marca', inicial: caja(700, 1200, 300, 60), talla: 40, colores: [] },
  { id: 'foto', inicial: caja(0, 0, 1080, 1350), talla: null, colores: [] },
].map((b) => ({ ...b, final: b.inicial, cortado: false }) as BloquePintado);
/** El SVG del flyer: cada bloque en su `<g data-bloque>`, hijo directo del `<svg>` (T021). */
const SVG_BLOQUES =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1080 1350" width="1080" height="1350">' +
  '<g data-bloque="foto"><rect width="1080" height="1350"/></g>' +
  '<g data-bloque="titular"><text>Resuelves lo de todos</text></g>' +
  '<g data-bloque="bajada"><text>Una tarde</text></g>' +
  '<g data-bloque="marca"><text>RENASER</text></g></svg>';
const CONTENIDO: Contenido = {
  antetitulo: 'SESIÓN PRIVADA',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo espera',
  bajada: 'Una tarde para mirar tus prioridades.',
  puntos: ['Tus prioridades, claras'],
  accion: 'RESERVA TU LUGAR',
  notaMargen: 'Lo que nadie te pregunta',
};
const V_MAQ: VersionFlyer = {
  ...V3,
  maquetaciones: [],
  contenido: CONTENIDO,
  fotoIdeal: 'Una mujer mirando por la ventana',
};

@Component({
  imports: [LienzoFlyer],
  providers: [EditorMaquetacion],
  template: `
    <app-lienzo-flyer
      campanaId="c1"
      [vista]="vista()"
      [version]="version()"
      [svg]="svg"
      formato="vertical"
      [bloques]="bloques()"
      [avisosMaquetacion]="avisos()"
      [escribirTexto]="escribir"
      (irA)="destinos.push($event)"
    />
  `,
})
class AnfitrionCapa {
  readonly editor = inject(EditorMaquetacion);
  readonly vista = signal<FlyerVista>(vista());
  readonly version = signal<VersionFlyer>(V_MAQ);
  readonly svg = inject(DomSanitizer).bypassSecurityTrustHtml(SVG_BLOQUES);
  /** Lo que el lienzo pidió guardar (T032) y adónde quiso llevar el aviso de un bloque. */
  readonly pedidos: TextoEscrito[] = [];
  readonly destinos: DestinoTexto[] = [];
  /** Lo que responde el panel: null si se guardó. */
  responder: (t: TextoEscrito) => Promise<FallaTexto | null> = async () => null;
  readonly escribir = (t: TextoEscrito) => {
    this.pedidos.push(t);
    return this.responder(t);
  };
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
        // Del lienzo a la pantalla, la mitad y corrida (10, 20); de vuelta, la inversa.
        getScreenCTM: () => ({
          a: 0.5,
          b: 0,
          c: 0,
          d: 0.5,
          e: 10,
          f: 20,
          inverse: () => ({ a: 2, b: 0, c: 0, d: 2, e: -20, f: -40 }),
        }),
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
    expect(anuncios.at(-1)).toBe('Titular: 250 desde la izquierda, 250 desde arriba, tamaño 100 %');
    // Un paso de deshacer.
    expect(a().editor.deshacer()).toBe(true);
    expect(bloques()).toEqual({});
    expect(a().editor.puedeDeshacer()).toBe(false);
  });

  it('si elegir el bloque mueve el lienzo antes del primer movimiento, el bloque no salta (T037)', () => {
    montar();
    // El toque: el titular en (200, 250) del lienzo, (110, 145) de la pantalla.
    puntero('pointerdown', rect('titular'), 200, 250);
    // Al elegirlo, algo crece encima y el lienzo baja 100 px en la pantalla.
    Object.assign(capa()!, {
      getScreenCTM: () => ({
        a: 0.5,
        b: 0,
        c: 0,
        d: 0.5,
        e: 10,
        f: 120,
        inverse: () => ({ a: 2, b: 0, c: 0, d: 2, e: -20, f: -240 }),
      }),
    });
    // El puntero se mueve 50 y 15 px de la pantalla: el bloque, 100 y 30 del lienzo.
    puntero('pointermove', capa()!, 0, 0, { clientX: 160, clientY: 160 });
    puntero('pointerup', capa()!, 0, 0, { clientX: 160, clientY: 160 });
    pintar();
    expect(bloques()).toEqual({ titular: { x: 200, y: 230 } });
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
    expect(anuncios.at(-1)).toBe('Titular: 100 desde la izquierda, 200 desde arriba, tamaño 175 %');
  });

  it('en la foto, las asas cambian el ancho y el alto', () => {
    montar();
    elegir('foto');
    puntero('pointerdown', el().querySelector('.asa[data-asa="nw"]')!, 0, 0);
    puntero('pointermove', capa()!, 100, 50);
    puntero('pointerup', capa()!, 100, 50);
    pintar();
    expect(bloques()).toEqual({ foto: { x: 100, y: 50, ancho: 980, alto: 1300 } });
    expect(anuncios.at(-1)).toBe(
      'Foto: 100 desde la izquierda, 50 desde arriba, 980 de ancho y 1300 de alto',
    );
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
    expect(anuncios.at(-1)).toBe('Titular: 105 desde la izquierda, 200 desde arriba, tamaño 100 %');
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
    expect(anuncios.at(-1)).toBe('Titular: 100 desde la izquierda, 235 desde arriba, tamaño 105 %');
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
    expect(anuncios.at(-1)).toBe('Titular: 40 desde la izquierda, 200 desde arriba, tamaño 100 %');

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
    // aria-disabled: tras restablecer, el foco se queda en el botón (T035).
    expect(boton('Restablecer bloque')?.getAttribute('aria-disabled')).toBe('true');
    expect(boton('Restablecer formato')?.getAttribute('aria-disabled')).toBe('true');

    boton('Traer al centro')!.click();
    pintar();
    expect(bloques().bajada).toEqual({ x: 240, y: 635 });
    expect(boton('Restablecer bloque')?.getAttribute('aria-disabled')).toBeNull();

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

  it('restablecer no saca el foco del botón, y Deshacer de fuera del lienzo dice lo que pasó (T035)', () => {
    montar();
    elegir('bajada');
    boton('Traer al centro')!.click();
    pintar();
    const restablecer = boton('Restablecer bloque')!;
    restablecer.focus();
    restablecer.click();
    pintar();
    expect(bloques()).toEqual({});
    // Ya no hay nada que restablecer: aria-disabled, y el foco se queda donde estaba.
    expect(restablecer.getAttribute('aria-disabled')).toBe('true');
    expect(restablecer.disabled).toBe(false);
    expect(document.activeElement).toBe(restablecer);
    restablecer.click();
    pintar();
    expect(anuncios.at(-1)).toBe('Bajada volvió a como está en el diseño.');

    // «Deshacer» de la barra de arriba lo hace el lienzo, que lo anuncia como Ctrl+Z.
    const lienzo = f.debugElement.query((d) => d.componentInstance instanceof LienzoFlyer)
      .componentInstance as LienzoFlyer;
    lienzo.deshacer();
    expect(bloques().bajada).toEqual({ x: 240, y: 635 });
    expect(anuncios.at(-1)).toBe('Se deshizo el último cambio.');
    lienzo.rehacer();
    expect(bloques()).toEqual({});
    expect(anuncios.at(-1)).toBe('Se rehízo el cambio.');
    lienzo.rehacer();
    expect(anuncios.at(-1)).toBe('No hay nada que rehacer.');
  });

  it('enfocar() con un bloque elegido lleva el foco a su rectángulo: no hay título que enfocar (T035)', () => {
    montar();
    elegir('bajada');
    (document.body as HTMLElement).focus();
    const lienzo = f.debugElement.query((d) => d.componentInstance instanceof LienzoFlyer)
      .componentInstance as LienzoFlyer;
    lienzo.enfocar();
    expect(document.activeElement).toBe(rect('bajada'));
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

  // ---- T032: escribir en el lienzo

  const campoTexto = () => el().querySelector<HTMLFormElement>('form.escribir');
  const texto = (nombre: string) =>
    campoTexto()!.querySelector<HTMLInputElement | HTMLTextAreaElement>(`[name="${nombre}"]`)!;
  const contadorDe = (nombre: string) =>
    el().querySelector(`#${texto(nombre).getAttribute('aria-describedby')!.split(' ')[0]}`)!;
  const escribirEn = (nombre: string, valor: string) => {
    texto(nombre).value = valor;
    texto(nombre).dispatchEvent(new Event('input', { bubbles: true }));
    pintar();
  };
  const teclaEn = (nombre: string, key: string) => {
    const ev = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    texto(nombre).dispatchEvent(ev);
    pintar();
    return ev;
  };
  const dobleClic = (id: string) => {
    rect(id).dispatchEvent(new MouseEvent('dblclick', { bubbles: true, cancelable: true }));
    pintar();
  };
  const asentar = async () => {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    pintar();
  };
  const V_NUEVA: VersionFlyer = {
    ...V_MAQ,
    id: 'v4',
    numero: 4,
    origen: 'PERSONA',
    contenido: { ...CONTENIDO, titular: 'Vuelve a decidir' },
  };

  it('doble clic en un bloque del contenido abre encima un campo con sus textos, en su caja final y con su contador', async () => {
    montar();
    dobleClic('titular');
    await asentar();
    const c = campoTexto()!;
    expect(c).not.toBeNull();
    // La caja del titular (100, 200, 400 de ancho) pasada a la pantalla con getScreenCTM: la mitad y
    // corrida (10, 20). Un bloque estrecho no deja escribir cómodo: el campo mide al menos 288 px.
    expect(c.style.left).toBe('60px');
    expect(c.style.top).toBe('120px');
    expect(c.style.width).toBe('288px');
    // El titular tiene sus dos mitades, cada una con su contador del límite de FR-002 (45).
    expect(texto('titular').value).toBe('Resuelves lo de todos');
    expect(texto('titularAcento').value).toBe('y lo tuyo espera');
    expect(c.querySelector('label')?.textContent).toBe('Primera mitad del titular');
    expect(contadorDe('titular').textContent?.trim()).toBe('21/45');
    expect(contadorDe('titularAcento').textContent?.trim()).toBe('16/45');
    expect(document.activeElement).toBe(texto('titular'));
    // Elige el bloque, sin asas que asomen bajo el campo; la barra dice cómo se escribe.
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Titular');
    expect(el().querySelector('.asa')).toBeNull();
    expect(el().querySelector('.barra-bloque .nota')?.textContent).toContain(
      'Doble clic o Intro para escribir su texto.',
    );

    escribirEn('titular', 'Vuelve a decidir');
    expect(contadorDe('titular').textContent?.trim()).toBe('16/45');
    // La bajada va en un área de dos líneas.
    teclaEn('titular', 'Escape');
    dobleClic('bajada');
    await asentar();
    expect(texto('bajada').tagName).toBe('TEXTAREA');
    expect(contadorDe('bajada').textContent?.trim()).toBe('37/100');
  });

  it('Intro con el bloque enfocado abre el campo; Intro guarda una versión con todo lo cambiado, sobre la abierta', async () => {
    montar();
    rect('titular').focus();
    const intro = tecla('titular', 'Enter');
    expect(intro.defaultPrevented).toBe(true);
    await asentar();
    expect(campoTexto()).not.toBeNull();

    // Las dos mitades cambiadas: una sola versión.
    escribirEn('titular', 'Vuelve a decidir');
    escribirEn('titularAcento', 'lo que es tuyo');
    expect(a().pedidos).toHaveLength(0);
    const ev = teclaEn('titularAcento', 'Enter');
    expect(ev.defaultPrevented).toBe(true);
    await asentar();
    expect(a().pedidos).toHaveLength(1);
    const p = a().pedidos[0];
    expect(p.base).toBe(V_MAQ);
    expect(p.bloque).toBe('titular');
    expect(p.idPeticion).toMatch(/\S/);
    // El contenido entero de la base, con lo cambiado y sin las casillas vacías.
    expect(p.contenido).toEqual({
      ...CONTENIDO,
      titular: 'Vuelve a decidir',
      titularAcento: 'lo que es tuyo',
      pregunta: null,
      etiquetas: null,
      pie: null,
    });
  });

  it('Espacio elige el bloque sin abrir el campo, como antes', () => {
    montar();
    rect('titular').focus();
    tecla('titular', ' ');
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Titular');
    expect(campoTexto()).toBeNull();
    expect(anuncios.at(-1)).toBe('Titular: 100 desde la izquierda, 200 desde arriba, tamaño 100 %');
    // «Escribir el texto» de la barra también lo abre.
    boton('Escribir el texto')!.click();
    pintar();
    expect(campoTexto()).not.toBeNull();
  });

  it('salir del campo guarda; pasar de una mitad a la otra no es salir', async () => {
    montar();
    dobleClic('titular');
    await asentar();
    escribirEn('titular', 'Vuelve a decidir');
    texto('titularAcento').focus();
    pintar();
    expect(a().pedidos).toHaveLength(0);
    rect('bajada').focus();
    pintar();
    await asentar();
    expect(a().pedidos).toHaveLength(1);
    expect(a().pedidos[0].contenido.titular).toBe('Vuelve a decidir');
  });

  it('al guardarse se abre la versión nueva y el campo se cierra', async () => {
    montar();
    // El panel responde cuando la prueba quiere: antes, abre la versión nueva.
    let responder!: () => void;
    a().responder = () =>
      new Promise((r) => {
        responder = () => {
          a().version.set(V_NUEVA);
          r(null);
        };
      });
    dobleClic('titular');
    await asentar();
    escribirEn('titular', 'Vuelve a decidir');
    teclaEn('titular', 'Enter');
    // Mientras guarda, el campo lo dice y no deja escribir ni pedir otra.
    expect(boton('Guardando…')?.getAttribute('aria-disabled')).toBe('true');
    expect((texto('titular') as HTMLInputElement).readOnly).toBe(true);
    teclaEn('titular', 'Enter');
    await asentar();
    expect(a().pedidos).toHaveLength(1);
    expect(campoTexto()).not.toBeNull();
    responder();
    await asentar();
    expect(campoTexto()).toBeNull();
  });

  it('Esc descarta lo escrito sin crear versión, y el foco vuelve al bloque', async () => {
    montar();
    dobleClic('titular');
    await asentar();
    escribirEn('titular', 'Otra cosa');
    const esc = teclaEn('titular', 'Escape');
    expect(esc.defaultPrevented).toBe(true);
    await asentar();
    expect(campoTexto()).toBeNull();
    expect(a().pedidos).toHaveLength(0);
    expect(document.activeElement).toBe(rect('titular'));
    expect(anuncios.at(-1)).toBe('Se descartó lo escrito: el texto sigue como estaba.');

    // Sin cambios, Intro solo cierra: no hay versión que crear.
    dobleClic('titular');
    await asentar();
    teclaEn('titular', 'Enter');
    await asentar();
    expect(campoTexto()).toBeNull();
    expect(a().pedidos).toHaveLength(0);
  });

  it('abierto con «Escribir el texto», Esc devuelve el foco a ese botón, no al bloque (T035)', async () => {
    montar();
    elegir('titular');
    boton('Escribir el texto')!.focus();
    boton('Escribir el texto')!.click();
    await asentar();
    expect(document.activeElement).toBe(texto('titular'));
    teclaEn('titular', 'Escape');
    await asentar();
    expect(campoTexto()).toBeNull();
    expect(document.activeElement).toBe(boton('Escribir el texto'));
  });

  it('la ayuda de los bloques dice dónde está su barra, y el anuncio usa las palabras de sus campos (T035)', () => {
    montar();
    const ayuda = el().querySelector(`#${rect('titular').getAttribute('aria-describedby')}`)!;
    expect(ayuda.textContent).toContain('su barra, con la posición exacta, los colores y la letra');
    rect('titular').focus();
    tecla('titular', ' ');
    expect(anuncios.at(-1)).toBe('Titular: 100 desde la izquierda, 200 desde arriba, tamaño 100 %');
    expect(anuncios.at(-1)).not.toMatch(/\bx \d|\by \d/);
  });

  it('si no se guardó, el foco va al texto que hay que corregir, también si se pulsó «Guardar» (T035)', async () => {
    montar();
    a().responder = async () => ({
      texto: 'No se guardó: hay que corregir lo marcado.',
      fallas: [{ campo: 'titularAcento', mensaje: 'Sobra una palabra.' }],
    });
    dobleClic('titular');
    await asentar();
    escribirEn('titularAcento', 'y lo tuyo espera siempre');
    const guardar = [...campoTexto()!.querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === 'Guardar',
    )!;
    guardar.focus();
    campoTexto()!.dispatchEvent(new Event('submit', { cancelable: true }));
    pintar();
    // Mientras guarda, «Guardando…» sigue enfocable: el foco no se pierde.
    expect(document.activeElement?.textContent?.trim()).toBe('Guardando…');
    await asentar();
    await asentar();
    expect(texto('titularAcento').getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(texto('titularAcento'));
  });

  it('un texto que pasa de su límite no se guarda: ni con Intro ni al salir', async () => {
    montar();
    dobleClic('titular');
    await asentar();
    escribirEn('titular', 'x'.repeat(46));
    expect(contadorDe('titular').textContent?.trim()).toBe('46/45');
    expect(contadorDe('titular').classList).toContain('pasa');
    expect(texto('titular').getAttribute('aria-invalid')).toBe('true');
    expect(campoTexto()!.textContent).toContain('Tiene 46 caracteres; el máximo es 45.');

    teclaEn('titular', 'Enter');
    await asentar();
    expect(a().pedidos).toHaveLength(0);
    expect(campoTexto()!.querySelector('[role="alert"]')?.textContent).toContain(
      'No se guardó: un texto pasa de su límite',
    );
    rect('bajada').focus();
    await asentar();
    expect(a().pedidos).toHaveLength(0);
    expect(campoTexto()).not.toBeNull();

    // Acortado, se guarda.
    texto('titular').focus();
    escribirEn('titular', 'x'.repeat(45));
    teclaEn('titular', 'Enter');
    await asentar();
    expect(a().pedidos).toHaveLength(1);
  });

  it('si el servidor no lo acepta, el campo sigue abierto con la falla en su texto; reintentar repite el idPeticion', async () => {
    montar();
    a().responder = async () => ({
      texto: 'No se guardó: hay que corregir lo marcado.',
      fallas: [
        { campo: 'titular', mensaje: 'El titular habla del formato del evento.' },
        { campo: 'notaMargen', mensaje: 'La nota al margen lleva de 3 a 5 palabras (tiene 2).' },
      ],
    });
    dobleClic('titular');
    await asentar();
    escribirEn('titular', 'Un taller de dos horas');
    teclaEn('titular', 'Enter');
    await asentar();
    expect(campoTexto()).not.toBeNull();
    expect(texto('titular').getAttribute('aria-invalid')).toBe('true');
    expect(campoTexto()!.textContent).toContain('El titular habla del formato del evento.');
    // La falla de un texto de otro bloque se dice en el aviso del campo.
    expect(campoTexto()!.querySelector('[role="alert"]')?.textContent).toContain(
      'La nota al margen lleva de 3 a 5 palabras',
    );

    teclaEn('titular', 'Enter');
    await asentar();
    expect(a().pedidos).toHaveLength(2);
    expect(a().pedidos[1].idPeticion).toBe(a().pedidos[0].idPeticion);

    // Un cambio pide uno nuevo, y borra la falla de ese texto.
    escribirEn('titular', 'Vuelve a decidir');
    expect(campoTexto()!.textContent).not.toContain('El titular habla del formato del evento.');
    teclaEn('titular', 'Enter');
    await asentar();
    expect(a().pedidos[2].idPeticion).not.toBe(a().pedidos[0].idPeticion);
  });

  it('los bloques que no son contenido no se escriben: dicen de dónde sale su texto y llevan a la pestaña Datos o a la Foto', async () => {
    montar();
    dobleClic('marca');
    await asentar();
    expect(campoTexto()).toBeNull();
    expect(el().querySelector('.barra-bloque h2')?.textContent?.trim()).toBe('Marca');
    expect(el().querySelector('.origen-texto')?.textContent).toContain(
      'Quien da la sesión se cambia en la pestaña Datos',
    );
    expect(anuncios.at(-1)).toContain('Marca: La marca es la de la campaña');
    expect(boton('Escribir el texto')).toBeUndefined();
    boton('Abrir la pestaña Datos')!.click();
    expect(a().destinos).toEqual(['datos']);

    rect('foto').focus();
    tecla('foto', 'Enter');
    await asentar();
    expect(campoTexto()).toBeNull();
    expect(el().querySelector('.origen-texto')?.textContent).toContain(
      'se cambia en la pestaña Foto',
    );
    boton('Abrir la pestaña Foto')!.click();
    expect(a().destinos).toEqual(['datos', 'foto']);
    expect(a().pedidos).toHaveLength(0);
  });

  // ---- T033: colores, letras y fondo

  const estilo = () => el().querySelector<HTMLFieldSetElement>('.barra-bloque fieldset.estilo');
  const fondo = () => el().querySelector<HTMLFieldSetElement>('fieldset.fondo-formato');
  const entrada = (nombre: string) =>
    el().querySelector<HTMLInputElement | HTMLSelectElement>(`.lado [name="${nombre}"]`)!;
  /** Cambia un campo como la persona: `input` mientras elige y `change` al cerrar o confirmar. */
  const poner = (nombre: string, valor: string, evento: 'input' | 'change' = 'change') => {
    entrada(nombre).value = valor;
    entrada(nombre).dispatchEvent(new Event(evento, { bubbles: true }));
    pintar();
  };

  it('colores: un cuadro de color con su nombre a la vista y su valor escrito por papel; el titular, uno por mitad', () => {
    montar();
    elegir('titular');
    expect(estilo()?.querySelector('legend')?.textContent?.trim()).toBe('Colores y letra');
    const colores = [...estilo()!.querySelectorAll<HTMLInputElement>('input[type="color"]')];
    // Cada cuadro tiene su etiqueta visible, con el papel de `PAPELES`.
    expect(
      colores.map((c) => el().querySelector(`label[for="${c.id}"]`)?.textContent?.trim()),
    ).toEqual(['Primera mitad', 'Segunda mitad', 'Raya']);
    expect(colores.map((c) => c.value)).toEqual(['#f7f2e6', '#f0d9a6', '#c9a066']);
    // Al lado, su valor escrito; el oro con degradado no tiene uno y lo dice.
    expect([0, 1, 2].map((i) => entrada(`hex-${i}`).value)).toEqual(['#f7f2e6', '', '#c9a066']);
    expect(entrada('hex-0').getAttribute('aria-label')).toBe('Primera mitad, escrito');
    expect(estilo()!.textContent).toContain('Ahora lleva el degradado del diseño.');
    // Los colores del diseño, como atajo del cuadro.
    const lista = el().querySelector<HTMLDataListElement>(`#${colores[0].getAttribute('list')}`)!;
    expect([...lista.querySelectorAll('option')].map((o) => o.value)).toContain('#f0d9a6');

    poner('color-0', '#FF0000');
    expect(bloques().titular).toEqual({ colores: ['#ff0000'] });
    expect(anuncios.at(-1)).toBe('Titular, primera mitad: #ff0000.');
    expect(entrada('hex-0').value).toBe('#ff0000');

    // La otra mitad, escrita: cada mitad lleva el suyo.
    poner('hex-1', '#00AA00');
    expect(bloques().titular).toEqual({ colores: ['#ff0000', '#00aa00'] });
    expect(entrada('hex-1').value).toBe('#00aa00');
    expect(estilo()!.textContent).not.toContain('degradado');
  });

  it('cambiar un papel posterior al oro con degradado lo deja liso, con el acento del diseño', () => {
    montar();
    elegir('titular');
    poner('hex-2', '#123456');
    expect(bloques().titular).toEqual({ colores: ['#f7f2e6', '#f0d9a6', '#123456'] });
  });

  it('el cuadro cambia el lienzo al momento y lo elegido hasta cerrarlo es un solo paso de deshacer', () => {
    montar();
    elegir('bajada');
    poner('color-0', '#111111', 'input');
    expect(bloques().bajada).toEqual({ colores: ['#111111'] });
    poner('color-0', '#222222', 'input');
    poner('color-0', '#333333');
    expect(bloques().bajada).toEqual({ colores: ['#333333'] });
    expect(anuncios.filter((x) => x.startsWith('Bajada, texto'))).toEqual([
      'Bajada, texto: #333333.',
    ]);
    // El siguiente color, otro paso.
    poner('color-0', '#444444');
    a().editor.deshacer();
    expect(bloques().bajada).toEqual({ colores: ['#333333'] });
    a().editor.deshacer();
    expect(bloques()).toEqual({});
    expect(a().editor.puedeDeshacer()).toBe(false);
  });

  it('un color mal escrito no cambia nada y dice cómo escribirlo; #abc vale por #aabbcc', () => {
    montar();
    elegir('bajada');
    poner('hex-0', 'rojo');
    expect(bloques()).toEqual({});
    expect(entrada('hex-0').value).toBe('#f7f2e6');
    expect(entrada('hex-0').getAttribute('aria-invalid')).toBe('true');
    expect(el().querySelector('.barra-bloque [role="alert"]')?.textContent).toContain(
      'Escríbelo como #1a2b3c',
    );

    poner('hex-0', 'abc');
    expect(bloques().bajada).toEqual({ colores: ['#aabbcc'] });
    expect(el().querySelector('.barra-bloque [role="alert"]')).toBeNull();
    expect(entrada('hex-0').getAttribute('aria-invalid')).toBeNull();
  });

  it('la letra: las tres que carga la consola, Playfair solo en negrita, o la del diseño', () => {
    montar();
    elegir('titular');
    const select = entrada('letra') as HTMLSelectElement;
    expect(el().querySelector('.barra-bloque .letra span')?.textContent).toBe('Letra');
    expect([...select.options].map((o) => o.textContent?.trim())).toEqual([
      'La del diseño',
      'Geist',
      'Instrument Serif',
      'Playfair Display (solo en negrita)',
    ]);
    expect(select.value).toBe('');

    poner('letra', 'PLAYFAIR');
    expect(bloques().titular).toEqual({ letra: 'PLAYFAIR' });
    expect(anuncios.at(-1)).toBe('Titular: letra Playfair Display, solo en negrita.');
    expect((entrada('letra') as HTMLSelectElement).value).toBe('PLAYFAIR');

    poner('letra', '');
    expect(bloques()).toEqual({});
    expect(anuncios.at(-1)).toBe('Titular: la letra del diseño.');
  });

  it('el tamaño de la letra es el «Tamaño (%)»: la escala del bloque, sin otro campo', () => {
    montar();
    elegir('titular');
    expect(estilo()!.textContent).toContain('El tamaño de la letra es el «Tamaño (%)» de arriba.');
    poner('escala', '120');
    expect(bloques().titular).toEqual({ escala: 1.2 });
  });

  it('«Restablecer colores y letra» vuelve a los del diseño sin mover el bloque', () => {
    montar();
    elegir('titular');
    const restablecer = () => boton('Restablecer colores y letra')!;
    expect(restablecer().getAttribute('aria-disabled')).toBe('true');
    tecla('titular', 'ArrowRight');
    poner('color-0', '#ff0000');
    poner('letra', 'GEIST');
    expect(bloques().titular).toEqual({ x: 105, y: 200, colores: ['#ff0000'], letra: 'GEIST' });

    restablecer().click();
    pintar();
    expect(bloques().titular).toEqual({ x: 105, y: 200 });
    expect(anuncios.at(-1)).toBe(
      'Titular volvió a los colores y la letra del diseño. Ctrl + Z lo deshace.',
    );
    expect(restablecer().getAttribute('aria-disabled')).toBe('true');
    expect(entrada('hex-0').value).toBe('#f7f2e6');
    a().editor.deshacer();
    expect(bloques().titular).toEqual({ x: 105, y: 200, colores: ['#ff0000'], letra: 'GEIST' });
  });

  it('la foto no tiene colores ni letra; un bloque sin colores del diseño solo ofrece la letra', () => {
    montar();
    elegir('foto');
    expect(estilo()).toBeNull();
    elegir('marca');
    expect(estilo()?.querySelectorAll('input[type="color"]')).toHaveLength(0);
    expect(entrada('letra')).not.toBeNull();
  });

  it('con el lienzo sin selección, «Color del fondo» del formato, que se restablece y se deshace', () => {
    montar();
    expect(fondo()?.querySelector('legend')?.textContent?.trim()).toBe('Fondo');
    const cuadro = entrada('fondo') as HTMLInputElement;
    expect(el().querySelector(`label[for="${cuadro.id}"]`)?.textContent?.trim()).toBe(
      'Color del fondo',
    );
    // El del diseño dorado.
    expect(cuadro.value).toBe('#070b16');
    expect(entrada('hex-fondo').value).toBe('#070b16');
    expect(fondo()!.textContent).toContain('Solo cambia el formato vertical.');
    expect(boton('Restablecer fondo')?.getAttribute('aria-disabled')).toBe('true');

    poner('fondo', '#fbf1e4', 'input');
    poner('fondo', '#ffffff');
    expect(a().editor.maquetacion()).toEqual({ bloques: {}, fondo: '#ffffff' });
    expect(anuncios.at(-1)).toBe('Fondo: #ffffff.');
    poner('hex-fondo', 'nada');
    expect(a().editor.maquetacion().fondo).toBe('#ffffff');
    expect(fondo()!.querySelector('[role="alert"]')?.textContent).toContain('no se entiende');
    expect(entrada('hex-fondo').value).toBe('#ffffff');

    boton('Restablecer fondo')!.click();
    pintar();
    expect(a().editor.maquetacion().fondo).toBeNull();
    expect(anuncios.at(-1)).toBe('El fondo volvió al del diseño. Ctrl + Z lo deshace.');
    a().editor.deshacer();
    expect(a().editor.maquetacion().fondo).toBe('#ffffff');
    a().editor.deshacer();
    expect(a().editor.maquetacion().fondo).toBeNull();

    // Con un bloque elegido, la barra del bloque ocupa su sitio.
    elegir('titular');
    expect(fondo()).toBeNull();
  });

  it('no ofrece el fondo por debajo de 1024 px ni en una campaña archivada', () => {
    ancha = false;
    montar();
    expect(fondo()).toBeNull();
    f.destroy();
    ancha = true;
    montar(true);
    expect(fondo()).toBeNull();
  });

  it('el aviso de contraste sale en la barra del bloque, en una zona que se anuncia', () => {
    montar();
    elegir('titular');
    a().avisos.set([
      {
        tipo: 'contraste',
        bloque: 'titular',
        contraste: { medido: 1.1, minimo: 3 },
        texto:
          'El texto del titular se distingue poco de lo que tiene detrás y cuesta leerlo. Prueba un color más claro o más oscuro.',
      },
    ]);
    pintar();
    const zona = el().querySelector('.barra-bloque .avisos-bloque')!;
    expect(zona.getAttribute('aria-live')).toBe('polite');
    expect(zona.textContent).toContain('El texto del titular se distingue poco');
    expect(el().querySelector('.avisos-maq')?.textContent).toContain('Puede leerse mal.');
  });
});

describe('colores escritos y cambiados (T033)', () => {
  it('leerColor entiende #rrggbb, sin # y #rgb; lo demás es null', () => {
    expect(leerColor(' #1A2B3C ')).toBe('#1a2b3c');
    expect(leerColor('1a2b3c')).toBe('#1a2b3c');
    expect(leerColor('#abc')).toBe('#aabbcc');
    expect(leerColor('rojo')).toBeNull();
    expect(leerColor('#12345')).toBeNull();
    expect(leerColor('')).toBeNull();
  });

  it('coloresConCambio no deja huecos: antes, el color de ahora (el degradado, liso); después, lo cambiado', () => {
    const actuales = ['#f7f2e6', 'url(#dorado-oro)', '#c9a066'];
    expect(coloresConCambio(actuales, 0, 0, '#FF0000', '#f0d9a6')).toEqual(['#ff0000']);
    expect(coloresConCambio(actuales, 0, 2, '#123456', '#f0d9a6')).toEqual([
      '#f7f2e6',
      '#f0d9a6',
      '#123456',
    ]);
    // Los de después que ya estaban cambiados se conservan.
    expect(coloresConCambio(['#111111', '#222222', '#333333'], 3, 0, '#000000', '#f0d9a6')).toEqual(
      ['#000000', '#222222', '#333333'],
    );
  });
});
