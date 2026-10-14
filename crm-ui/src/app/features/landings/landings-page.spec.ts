import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LandingsPage, acentoEnHex, srcGenerador } from './landings-page';

const ORIGEN = 'http://localhost:8444';

describe('srcGenerador', () => {
  it('abre el panel en modo consola con el tema, el acento, la variante y la ruta', () => {
    const url = new URL(srcGenerador(`${ORIGEN}/`, { tema: 'oscuro', acento: '#1d4ed8', varianteId: '01a13773-090d-714e-ab8b-de52111e792b', hash: '#/datos/zz-prueba' }));
    expect(Object.fromEntries(url.searchParams)).toEqual({ consola: '1', tema: 'oscuro', acento: '#1d4ed8', crm_variante: '01a13773-090d-714e-ab8b-de52111e792b' });
    expect(url.hash).toBe('#/datos/zz-prueba');
  });

  it('deja fuera lo que no tiene forma de acento, variante o ruta', () => {
    const url = new URL(srcGenerador(`${ORIGEN}/`, { tema: 'claro', acento: 'var(--azul)', varianteId: 'x"><script>', hash: '#/datos/<b>' }));
    expect([...url.searchParams.keys()]).toEqual(['consola', 'tema']);
    expect(url.hash).toBe('');
  });
});

describe('acentoEnHex', () => {
  it('el azul y la tinta según el tema; uno propio tal cual', () => {
    expect(acentoEnHex({ acento: 'azul' }, false)).toBe('#1d4ed8');
    expect(acentoEnHex({ acento: 'azul' }, true)).toBe('#2f5fe0');
    expect(acentoEnHex({ acento: 'tinta' }, true)).toBe('#ececef');
    expect(acentoEnHex({ acento: '#7c3aed' }, false)).toBe('#7c3aed');
  });
});

describe('LandingsPage', () => {
  let fetch: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    fetch = vi.fn().mockResolvedValue(new Response(null));
    vi.stubGlobal('fetch', fetch);
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: 'landings', component: LandingsPage }, { path: '**', children: [] }])] });
  });

  afterEach(() => vi.unstubAllGlobals());

  async function abrir(url = '/landings') {
    await TestBed.inject(Router).navigateByUrl(url);
    const f = TestBed.createComponent(LandingsPage);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const iframe = f.nativeElement.querySelector('iframe') as HTMLIFrameElement | null;
    return { f, iframe, el: f.nativeElement as HTMLElement };
  }

  const desdeElPanel = (iframe: HTMLIFrameElement, data: unknown, origin = ORIGEN) =>
    window.dispatchEvent(new MessageEvent('message', { data, origin, source: iframe.contentWindow }));

  it('busca el generador y lo abre con lo que pide la URL', async () => {
    const { iframe } = await abrir('/landings?crm_variante=01a13773-090d-714e-ab8b-de52111e792b&h=%23%2Fdatos%2Fzz-prueba');
    expect(fetch).toHaveBeenCalledWith(`${ORIGEN}/api/estado`, expect.objectContaining({ mode: 'no-cors', credentials: 'include' }));
    const src = new URL(iframe!.src);
    expect(src.origin).toBe(ORIGEN);
    expect(src.searchParams.get('consola')).toBe('1');
    expect(src.searchParams.get('crm_variante')).toBe('01a13773-090d-714e-ab8b-de52111e792b');
    expect(src.hash).toBe('#/datos/zz-prueba');
  });

  it('si el generador no responde, lo dice en vez de mostrar un marco vacío', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));
    const { iframe, el } = await abrir();
    expect(iframe).toBeNull();
    expect(el.textContent).toContain('El generador de landings no responde');
  });

  it('guarda la ruta del panel en la URL y abre las pantallas de la consola que pide', async () => {
    const router = TestBed.inject(Router);
    const { f, iframe } = await abrir();
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'ruta', hash: '#/datos/zz-prueba' });
    await f.whenStable();
    expect(router.url).toBe('/landings?h=%23%2Fdatos%2Fzz-prueba');
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'navegar', ruta: '/variantes/v1' }, 'https://malo.example');
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'navegar', ruta: '//malo.example' });
    await f.whenStable();
    expect(router.url).toBe('/landings?h=%23%2Fdatos%2Fzz-prueba');
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'navegar', ruta: '/variantes/v1' });
    await f.whenStable();
    expect(router.url).toBe('/variantes/v1');
  });

  it('antes de salir pregunta si hay cambios sin guardar', async () => {
    const { f, iframe } = await abrir();
    const preguntas: { id: number }[] = [];
    vi.spyOn(iframe!.contentWindow!, 'postMessage').mockImplementation((m: unknown) => { preguntas.push(m as { id: number }); });
    const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(false);

    const conCambios = f.componentInstance.puedeSalir();
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'cambios', id: preguntas[0]!.id, hay: true });
    expect(await conCambios).toBe(false);
    expect(confirmar).toHaveBeenCalledOnce();

    const sinCambios = f.componentInstance.puedeSalir();
    desdeElPanel(iframe!, { rn: 'generador', tipo: 'cambios', id: preguntas[1]!.id, hay: false });
    expect(await sinCambios).toBe(true);
    expect(confirmar).toHaveBeenCalledOnce();
  });
});
