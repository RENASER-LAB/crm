import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import type { Control } from '@rn/contratos';
import { capturasParaQa, hallazgosDeRevision, interpretarQa, pasadaQa, promptArreglosQa, qaVisualActivo, rondasQa, type MotorQa } from '../src/qa-visual.ts';
import type { ResultadoRevision } from '../src/revisar/revisar.ts';
import type { ResultadoDiseno } from '../src/disenar.ts';
import type { PedidoJson } from '../src/texto.ts';
import { tokensVacios } from '../src/costo.ts';
import { raizTemporal } from './ayuda.ts';

const paginas = [{ pagina: 'landing', ruta: '' }, { pagina: 'corta', ruta: 'corta/' }, { pagina: 'gracias', ruta: 'gracias/' }];

function revision(raiz: string, controles: Control[] = [], ok = true): ResultadoRevision {
  const dir = path.join(raiz, 'trabajo/prueba/capturas');
  fs.mkdirSync(dir, { recursive: true });
  const capturas = ['landing-movil.png', 'landing-movil-1.jpg', 'landing-escritorio.png', 'landing-escritorio-1.jpg', 'corta-movil.png', 'gracias-movil.png', 'gracias-movil-1.jpg']
    .map(f => { const a = path.join(dir, f); fs.writeFileSync(a, 'x'); return a; });
  return { evento: 'prueba', ok, fecha: '', controles: [{ id: 'build', nombre: 'El build pasa', bloquea: true, ok: true }, ...controles], avisos: [], capturas, paginas };
}

const diseno = (extra: Partial<ResultadoDiseno> = {}): ResultadoDiseno => ({
  ok: true, mensaje: 'ok', turnos: 3, revisiones: 1, escrituras: 1, tokens: { ...tokensVacios(), entrada: 100 }, costo_usd: 0, costo_sdk_usd: 0,
  skillCargada: true, denegaciones: [], resumen: '', ...extra,
});

/** Motor que devuelve las respuestas en orden y anota los pedidos. */
function motor(respuestas: unknown[], disponible: string | null = null): MotorQa & { pedidos: PedidoJson[] } {
  const pedidos: PedidoJson[] = [];
  return { pedidos, disponible: () => disponible, revisar: async p => { pedidos.push(p); return JSON.stringify(respuestas.shift() ?? { hallazgos: [] }); } };
}

const hallazgo = { pagina: 'landing', vista: 'escritorio', tipo: 'imagen_recortada', gravedad: 'alta', donde: 'portada, foto de Kelin', detalle: 'La cabeza queda cortada arriba.', arreglo: 'object-position: center top' };

describe('configuración', () => {
  it('RN_QA_VISUAL y RN_QA_VISUAL_RONDAS', () => {
    expect(qaVisualActivo(undefined)).toBe(true);
    expect(qaVisualActivo('0')).toBe(false);
    expect(qaVisualActivo('off')).toBe(false);
    expect(rondasQa(undefined)).toBe(2);
    expect(rondasQa('0')).toBe(0);
    expect(rondasQa('3')).toBe(3);
    expect(rondasQa('9')).toBe(2);
  });
});

describe('capturas, respuesta y hallazgos de la revisión', () => {
  it('elige primero las landings en las dos vistas y respeta el tope', () => {
    const raiz = raizTemporal();
    const rev = revision(raiz);
    const cs = capturasParaQa(rev.capturas, paginas);
    expect(cs.map(c => path.basename(c.archivo))).toEqual(['landing-escritorio.png', 'landing-escritorio-1.jpg', 'landing-movil.png', 'landing-movil-1.jpg', 'corta-movil.png', 'gracias-movil.png', 'gracias-movil-1.jpg']);
    expect(capturasParaQa(rev.capturas, paginas, 3)).toHaveLength(3);
  });

  it('interpreta la respuesta y descarta lo que no entiende', () => {
    const hs = interpretarQa(JSON.stringify({ hallazgos: [hallazgo, { ...hallazgo, tipo: 'raro', gravedad: 'x', pagina: 'otra' }, { detalle: '' }] }), ['landing', 'corta']);
    expect(hs).toHaveLength(2);
    expect(hs[1]).toMatchObject({ tipo: 'otro', gravedad: 'media', pagina: 'landing', origen: 'ia' });
    expect(() => interpretarQa('no es json', ['landing'])).toThrow();
  });

  it('los controles visuales que fallaron son hallazgos', () => {
    const hs = hallazgosDeRevision([
      { id: 'imagenes_repetidas', nombre: 'Ninguna imagen se repite en una página', bloquea: false, ok: false, detalle: 'corta (celular): se repite kelin-1' },
      { id: 'contraste', nombre: 'Contraste', bloquea: false, ok: false, detalle: 'landing: 2' },
      { id: 'casillas', nombre: 'Casillas', bloquea: false, ok: true },
    ]);
    expect(hs).toEqual([expect.objectContaining({ pagina: 'corta', tipo: 'imagen_repetida', gravedad: 'alta', origen: 'revision' })]);
  });

  it('el prompt de arreglos lista los hallazgos y pide corregir solo eso', () => {
    raizTemporal();
    const p = promptArreglosQa('prueba', interpretarQa(JSON.stringify({ hallazgos: [hallazgo] }), ['landing']), 1, 2);
    expect(p).toContain('ronda 1 de 2');
    expect(p).toContain('[landing · escritorio · imagen_recortada · se ve roto] portada, foto de Kelin: La cabeza queda cortada arriba. → object-position: center top');
    expect(p).toContain('Corrige solo esto');
  });
});

describe('pasada de QA visual (motor simulado)', () => {
  it('sin hallazgos no corrige nada', async () => {
    const raiz = raizTemporal();
    const m = motor([{ hallazgos: [] }]);
    let corregidas = 0;
    const avisos: string[] = [];
    const r = await pasadaQa({ id: 'prueba', rev: revision(raiz), motor: m, avisos, corregir: async () => { corregidas++; return diseno(); }, revisar: async () => revision(raiz) });
    expect(corregidas).toBe(0);
    expect(m.pedidos).toHaveLength(1);
    expect(m.pedidos[0].imagenes).toHaveLength(7);
    expect(m.pedidos[0].entrada).toContain('landing · escritorio 1440 px · primera pantalla');
    expect(r.informe).toMatchObject({ ia: true, rondas: 0, pendientes: [] });
    expect(avisos).toEqual([]);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba/qa-visual.json'))).toBe(true);
  });

  it('con hallazgos hace una ronda de arreglos, vuelve a revisar y mira otra vez', async () => {
    const raiz = raizTemporal();
    const m = motor([{ hallazgos: [hallazgo] }, { hallazgos: [] }]);
    const prompts: string[] = [];
    let revisiones = 0;
    const r = await pasadaQa({
      id: 'prueba', rev: revision(raiz), motor: m, avisos: [], rondas: 2,
      corregir: async p => { prompts.push(p); return diseno(); }, revisar: async () => { revisiones++; return revision(raiz); },
    });
    expect(prompts).toHaveLength(1);
    expect(prompts[0]).toContain('La cabeza queda cortada arriba.');
    expect(revisiones).toBe(1);
    expect(m.pedidos).toHaveLength(2);
    expect(r.disenos).toHaveLength(1);
    expect(r.informe).toMatchObject({ rondas: 1, hallazgos_iniciales: 1, pendientes: [] });
  });

  it('se detiene en el tope de rondas y avisa lo que quedó', async () => {
    const raiz = raizTemporal();
    const m = motor([{ hallazgos: [hallazgo] }, { hallazgos: [hallazgo] }, { hallazgos: [hallazgo] }]);
    let corregidas = 0;
    const avisos: string[] = [];
    const r = await pasadaQa({ id: 'prueba', rev: revision(raiz), motor: m, avisos, rondas: 2, corregir: async () => { corregidas++; return diseno(); }, revisar: async () => revision(raiz) });
    expect(corregidas).toBe(2);
    expect(r.informe.pendientes).toHaveLength(1);
    expect(avisos.at(-1)).toMatch(/dejó 1 detalle\(s\) sin corregir: landing: La cabeza queda cortada/);
  });

  it('si la ronda rompe algo que bloquea, vuelve al diseño anterior', async () => {
    const raiz = raizTemporal();
    const landing = path.join(raiz, 'sitio/src/eventos/prueba/landing/Landing.astro');
    fs.mkdirSync(path.dirname(landing), { recursive: true });
    fs.writeFileSync(landing, 'antes');
    const roto = revision(raiz, [{ id: 'kit', nombre: 'Usa el kit', bloquea: true, ok: false }], false);
    const respuestas = [roto, revision(raiz)];
    const avisos: string[] = [];
    const r = await pasadaQa({
      id: 'prueba', rev: revision(raiz), motor: motor([{ hallazgos: [hallazgo] }]), avisos,
      corregir: async () => { fs.writeFileSync(landing, 'después, roto'); return diseno(); },
      revisar: async () => respuestas.shift()!,
    });
    expect(fs.readFileSync(landing, 'utf8')).toBe('antes');
    expect(r.rev.ok).toBe(true);
    expect(r.informe.revertida).toBe(true);
    expect(avisos.join(' ')).toMatch(/rompió algo que bloquea \(usa el kit\): se dejó el diseño anterior/);
  });

  it('sin la suscripción se salta la IA con un aviso, pero corrige lo que marcó la revisión', async () => {
    const raiz = raizTemporal();
    const m = motor([], 'el generador usa la clave de la API');
    const avisos: string[] = [];
    let corregidas = 0;
    const control: Control = { id: 'imagenes_repetidas', nombre: 'Ninguna imagen se repite', bloquea: false, ok: false, detalle: 'landing (escritorio): se repite kelin-1' };
    const r = await pasadaQa({
      id: 'prueba', rev: revision(raiz, [control]), motor: m, avisos, rondas: 1,
      corregir: async () => { corregidas++; return diseno(); }, revisar: async () => revision(raiz),
    });
    expect(m.pedidos).toHaveLength(0);
    expect(avisos[0]).toMatch(/revisión visual con IA se saltó: el generador usa la clave/);
    expect(corregidas).toBe(1);
    expect(r.informe).toMatchObject({ ia: false, rondas: 1, pendientes: [] });
  });

  it('si la IA falla, sigue sin ella y no rompe', async () => {
    const raiz = raizTemporal();
    const avisos: string[] = [];
    const r = await pasadaQa({
      id: 'prueba', rev: revision(raiz), avisos, motor: { disponible: () => null, revisar: async () => { throw new Error('Se llegó al límite de uso.'); } },
      corregir: async () => diseno(), revisar: async () => revision(raiz),
    });
    expect(r.rev.ok).toBe(true);
    expect(avisos[0]).toMatch(/no pudo terminar \(Se llegó al límite de uso\)/);
  });
});
