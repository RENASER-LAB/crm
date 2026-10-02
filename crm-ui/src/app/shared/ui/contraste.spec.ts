/// <reference types="node" />
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';

/**
 * La paleta del rediseño (specs/004) cumple las reglas de 40+ en claro y en oscuro: se leen los
 * tokens de styles.scss tal como los resuelve el navegador en la consola y se mide el contraste
 * WCAG de cada pareja que se pinta junta. Si alguien cambia un color y baja de la regla, falla aquí
 * y no en los ojos de quien opera.
 */

function leerEstilos(): string {
  const candidatos = [resolve(process.cwd(), 'src/styles.scss'), resolve(process.cwd(), 'crm-ui/src/styles.scss')];
  const ruta = candidatos.find((c) => existsSync(c));
  if (!ruta) throw new Error(`No encuentro styles.scss desde ${process.cwd()}`);
  return readFileSync(ruta, 'utf8');
}

/** Declaraciones `--x: valor` de cada bloque cuyo selector sea exactamente `selector`, en orden. */
function bloque(css: string, selector: string): Record<string, string> {
  const sinComentarios = css.replace(/\/\*[\s\S]*?\*\//g, '');
  const tokens: Record<string, string> = {};
  const patron = /([^{}]+)\{([^{}]*)\}/g;
  for (const m of sinComentarios.matchAll(patron)) {
    if (m[1].trim() !== selector) continue;
    for (const d of m[2].matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) tokens[d[1]] = d[2].trim();
  }
  return tokens;
}

function resolver(tokens: Record<string, string>, nombre: string, vistos = new Set<string>()): string {
  const valor = tokens[nombre];
  if (valor === undefined) throw new Error(`Falta el token ${nombre}`);
  const ref = /^var\((--[\w-]+)\)$/.exec(valor);
  if (!ref) return valor;
  if (vistos.has(nombre)) throw new Error(`Referencia circular en ${nombre}`);
  vistos.add(nombre);
  return resolver(tokens, ref[1], vistos);
}

function luminancia(hex: string): number {
  const h = hex.replace('#', '');
  if (!/^[0-9a-f]{6}$/i.test(h)) throw new Error(`Se esperaba un color #rrggbb y llegó «${hex}»`);
  const canal = (i: number) => {
    const c = parseInt(h.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * canal(0) + 0.7152 * canal(2) + 0.0722 * canal(4);
}

function contraste(a: string, b: string): number {
  const [x, y] = [luminancia(a), luminancia(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
}

/** [texto, fondo, mínimo]. 7:1 para lo que se lee; 4,5:1 para placeholders y texto sobre el azul. */
const PAREJAS: readonly [string, string, number][] = [
  ['--texto', '--superficie', 7],
  ['--texto-sec', '--superficie', 7],
  ['--texto-sec', '--bg', 7],
  ['--texto-ter', '--superficie', 4.5],
  ['--sobre-azul', '--azul', 4.5],
  ['--azul-texto', '--superficie', 4.5],
  ['--azul-texto', '--bg', 4.5],
  ['--azul-texto', '--azul-suave', 4.5],
  ['--lateral-texto', '--lateral-fondo', 7],
  ['--lateral-titulo', '--lateral-fondo', 7],
  ['--lateral-texto-fuerte', '--lateral-fondo', 7],
];

describe('paleta del rediseño (specs/004): contraste para personas de 40+', () => {
  const css = leerEstilos();
  const base = bloque(css, ':root');
  const consola = { ...base, ...bloque(css, ':root[data-consola]') };
  const oscura = { ...consola, ...bloque(css, ":root[data-tema='oscuro']") };

  for (const [tema, tokens] of [
    ['claro', consola],
    ['oscuro', oscura],
  ] as const) {
    for (const [texto, fondo, minimo] of PAREJAS) {
      it(`${tema}: ${texto} sobre ${fondo} llega a ${minimo}:1`, () => {
        const ratio = contraste(resolver(tokens, texto), resolver(tokens, fondo));
        expect(ratio).toBeGreaterThanOrEqual(minimo);
      });
    }
  }

  // El acento por defecto (data-acento="azul"), que es más específico que el tema oscuro.
  const azul = bloque(css, ":root[data-consola][data-acento='azul']");
  const PAREJAS_ACENTO: readonly [string, string, number][] = [
    ['--sobre-acento', '--acento', 4.5],
    ['--acento-texto', '--superficie', 4.5],
    ['--acento-texto', '--bg', 4.5],
    ['--acento-texto', '--acento-suave', 4.5],
  ];
  for (const [tema, tokens] of [
    ['claro', { ...consola, ...azul }],
    ['oscuro', { ...oscura, ...azul }],
  ] as const) {
    for (const [texto, fondo, minimo] of PAREJAS_ACENTO) {
      it(`${tema}, acento azul: ${texto} sobre ${fondo} llega a ${minimo}:1`, () => {
        const ratio = contraste(resolver(tokens, texto), resolver(tokens, fondo));
        expect(ratio).toBeGreaterThanOrEqual(minimo);
      });
    }
  }

  it('el acento azul sale de --azul, que cambia con el tema', () => {
    expect(resolver({ ...consola, ...azul }, '--acento')).toBe('#1d4ed8');
    expect(resolver({ ...oscura, ...azul }, '--acento')).toBe('#2f5fe0');
  });

  it('las pantallas públicas conservan sus roles: la paleta nueva solo vive bajo data-consola', () => {
    expect(resolver(base, '--bg')).not.toBe(resolver(consola, '--bg'));
    expect(base['--bg']).toBe('var(--c-50)');
    expect(base['--texto']).toBe('var(--c-900)');
  });

  it('los tres estados de la puerta no cambian (se leen en un pasillo oscuro)', () => {
    expect(base['--puerta-ok']).toBe('#15803d');
    expect(base['--puerta-warn']).toBe('#f59e0b');
    expect(base['--puerta-warn-texto']).toBe('#18181b');
    expect(base['--puerta-bad']).toBe('#b42318');
  });
});
