// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EMBUDO_POR_DEFECTO, resolverEmbudo, type Embudo } from '@rn/contratos';
import { EMBUDO_JS } from '../src/lib/embudo';

type Crm = { url: string; codigo: string; v: number } | null;
const arrancar = new Function(`return (${EMBUDO_JS})`)() as (w: unknown, d: Document, E: unknown[], tipo: string, ss: unknown, crm?: Crm, utm?: object) => (x: string) => void;
const etapas = (embudo: Embudo = EMBUDO_POR_DEFECTO) => resolverEmbudo(null, embudo, 'Sistema_Alto').map(x => ({ e: x.evento, n: x.nombre, o: x.orden, d: x.disparador }));

/** Una ventana falsa (Pixel, scroll e IntersectionObserver) sobre el documento de happy-dom. */
function montar(E = etapas(), tipo = 'landing', almacen = new Map<string, string>(), crm: Crm = null) {
  const pixel: { nombre: string; datos: Record<string, unknown> }[] = [];
  const alScroll: (() => void)[] = [];
  let avisar: (en: unknown[]) => void = () => {};
  const beacons: { url: string; cuerpo: Record<string, unknown> }[] = [];
  const w = {
    navigator: { sendBeacon: (url: string, cuerpo: string) => { beacons.push({ url, cuerpo: JSON.parse(cuerpo) }); return true; } },
    fbq: (_t: string, nombre: string, datos: Record<string, unknown>) => void pixel.push({ nombre, datos }),
    innerHeight: 800, scrollY: 0,
    addEventListener: (t: string, f: () => void) => { if (t === 'scroll') alScroll.push(f); },
    requestAnimationFrame: (f: () => void) => f(),
    IntersectionObserver: class { constructor(f: (en: unknown[]) => void) { avisar = f; } observe() {} unobserve() {} },
  };
  const ss = (k: string, v?: string) => (v === undefined ? almacen.get(k) ?? null : void almacen.set(k, v));
  const etapa = arrancar(w, document, E, tipo, ss, crm, { source: 'facebook', content: 'anuncio-3' });
  return {
    etapa, almacen, beacons,
    nombres: () => pixel.map(p => p.nombre),
    pixel,
    ver: (el: Element, dentro = true) => avisar([{ target: el, isIntersecting: dentro }]),
    bajar: (y: number) => { w.scrollY = y; alScroll.forEach(f => f()); },
  };
}

beforeEach(() => {
  vi.useFakeTimers();
  document.body.innerHTML = `
    <section data-seccion="portada">Portada</section>
    <section data-seccion="ponentes">Ponentes</section>
    <section data-seccion="planes">Planes</section>
    <section data-seccion="registro"><div data-kit="registro"><input id="nombre"></div></section>
    <input id="fuera">`;
  Object.defineProperty(document.documentElement, 'scrollHeight', { configurable: true, get: () => 2800 });
});
afterEach(() => vi.useRealTimers());

describe('etapas del embudo en el navegador', () => {
  it('al abrir la landing manda «Entró» con su orden, y una sola vez por sesión', () => {
    const t = montar();
    expect(t.pixel).toEqual([{ nombre: 'Etapa_Sistema_Alto_Entro', datos: { etapa: 'Entró', orden: 1, de: 6 } }]);
    expect(montar(etapas(), 'landing', t.almacen).nombres()).toEqual([]);
  });

  it('el cuestionario también cuenta como entrar; gracias no', () => {
    expect(montar(etapas(), 'registro').nombres()).toEqual(['Etapa_Sistema_Alto_Entro']);
    expect(montar(etapas(), 'gracias').nombres()).toEqual([]);
  });

  it('una sección cuenta cuando se queda un segundo en el medio de la pantalla', () => {
    const t = montar();
    const ponentes = document.querySelector('[data-seccion="ponentes"]')!;
    t.ver(ponentes);
    vi.advanceTimersByTime(500);
    t.ver(ponentes, false); // pasó de largo
    vi.advanceTimersByTime(1000);
    expect(t.nombres()).not.toContain('Etapa_Sistema_Alto_Vio_Ponentes');
    t.ver(ponentes);
    vi.advanceTimersByTime(1000);
    expect(t.nombres()).toContain('Etapa_Sistema_Alto_Vio_Ponentes');
    t.ver(ponentes);
    vi.advanceTimersByTime(1000);
    expect(t.nombres().filter(n => n.endsWith('Vio_Ponentes'))).toHaveLength(1);
  });

  it('al llegar al final cuentan las secciones que se ven aunque no lleguen al medio', () => {
    const t = montar();
    const planes = document.querySelector('[data-seccion="planes"]')!;
    planes.getBoundingClientRect = () => ({ top: 650, bottom: 790 }) as DOMRect;
    t.bajar(1000);
    expect(t.nombres()).not.toContain('Etapa_Sistema_Alto_Vio_Precios');
    t.bajar(2000);
    expect(t.nombres()).toContain('Etapa_Sistema_Alto_Vio_Precios');
  });

  it('bajar: cuenta el porcentaje de lo que se puede bajar', () => {
    const t = montar(etapas([{ nombre: 'Bajó a la mitad', disparador: 'bajo:50' }, { nombre: 'Llegó al final', disparador: 'bajo:100' }]));
    expect(t.nombres()).toEqual([]);
    t.bajar(1000); // 1000 de 2000
    expect(t.nombres()).toEqual(['Etapa_Sistema_Alto_Bajo_A_La_Mitad']);
    t.bajar(2000);
    expect(t.nombres()).toEqual(['Etapa_Sistema_Alto_Bajo_A_La_Mitad', 'Etapa_Sistema_Alto_Llego_Al_Final']);
  });

  it('empezar el formulario es escribir dentro del registro, no en otro lado', () => {
    const t = montar();
    document.getElementById('fuera')!.dispatchEvent(new Event('input', { bubbles: true }));
    expect(t.nombres()).not.toContain('Etapa_Sistema_Alto_Empezo_Formulario');
    document.getElementById('nombre')!.dispatchEvent(new Event('input', { bubbles: true }));
    document.getElementById('nombre')!.dispatchEvent(new Event('input', { bubbles: true }));
    expect(t.nombres().filter(n => n.endsWith('Empezo_Formulario'))).toHaveLength(1);
  });

  it('publicada en el CRM, cada etapa también va a su recorrido con la misma visita y las UTM, sin datos de la persona', () => {
    const crm = { url: '/l/v1c3w1dc/etapas', codigo: 'v1c3w1dc', v: 2 };
    const t = montar(etapas(), 'landing', new Map(), crm);
    t.etapa('registro');
    t.etapa('registro');
    expect(t.beacons.map(b => b.url)).toEqual([crm.url, crm.url]);
    const [entro, registro] = t.beacons.map(b => b.cuerpo);
    expect(entro).toEqual({ v: 2, visita: expect.stringMatching(/^[0-9a-f-]{36}$/), evento: 'Etapa_Sistema_Alto_Entro', nombre: 'Entró', orden: 1,
      disparador: 'entro', utm: { source: 'facebook', content: 'anuncio-3' } });
    expect(registro!.visita).toBe(entro!.visita);
    expect(registro!.evento).toBe('Etapa_Sistema_Alto_Se_Registro');
    // Otra página de la misma visita (el cuestionario) sigue con el mismo id.
    const otra = montar(etapas(), 'registro', t.almacen, crm);
    otra.etapa('paso:1');
    expect(otra.beacons).toEqual([]); // «Entró» ya se contó en esta visita
    expect(t.almacen.get('rn-visita')).toBe(entro!.visita);
  });

  it('sin CRM (vista previa o landing suelta) no manda nada afuera', () => {
    const t = montar();
    t.etapa('registro');
    expect(t.beacons).toEqual([]);
    expect(t.nombres()).toContain('Etapa_Sistema_Alto_Se_Registro');
  });

  it('las demás las avisa quien las ve (clics y registro), y las que no están en el embudo no mandan nada', () => {
    const t = montar();
    t.etapa('registro');
    t.etapa('registro');
    t.etapa('clic:pago');
    t.etapa('clic:whatsapp');
    expect(t.nombres()).toEqual(['Etapa_Sistema_Alto_Entro', 'Etapa_Sistema_Alto_Se_Registro', 'Etapa_Sistema_Alto_Toco_Pagar']);
  });
});
