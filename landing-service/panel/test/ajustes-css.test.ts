import { describe, expect, it } from 'vitest';
import { Ajustes, PROPIEDADES, ajustesCss, CORTE_ESCRITORIO } from '@rn/contratos';

// La copia en JS del frontend (vista en vivo del editor visual) tiene que dar lo mismo que la del contrato.
const js = await import(new URL('../public/js/ajustes-css.js', import.meta.url).href) as {
  ajustesCss: (a: unknown, pagina: string) => string; PROPIEDADES: string[]; CORTE_ESCRITORIO: number;
  valorValido: (v: string) => boolean; selectorValido: (s: string) => boolean;
};

const casos = [
  {},
  { tema: { '--rn-acento': '#ff6a00', '--cr-naranja': 'rgb(244, 112, 15)' } },
  {
    tema: { '--rn-fondo': '#0b0604' },
    reglas: [
      { id: 'a1', pagina: 'landing', selector: '[data-seccion="portada"] .titulo', etiqueta: 'Título', propiedades: { 'font-size': '64px', 'font-weight': '700' } },
      { id: 'a2', pagina: 'landing', dispositivo: 'escritorio', selector: '[data-seccion="portada"] .titulo', propiedades: { 'font-size': '120px' } },
      { id: 'a3', pagina: 'landing', dispositivo: 'celular', selector: '#top > section:nth-of-type(3)', propiedades: { display: 'none' } },
      { id: 'a4', pagina: 'corta', dispositivo: 'celular', selector: '[data-seccion="metodo"]', propiedades: { 'padding-top': '12px' } },
      { id: 'a5', pagina: 'landing', dispositivo: 'todos', selector: 'main#top', propiedades: { display: 'flex', 'flex-direction': 'column' } },
      { id: 'a6', pagina: 'landing', selector: '[data-seccion="ponentes"] img', propiedades: { 'object-position': '60% 28%', 'border-radius': '24px' } },
    ],
  },
  { reglas: [{ id: 'g1', pagina: 'gracias', dispositivo: 'escritorio', selector: '.x', propiedades: { color: '#fff' } }] },
];

describe('ajustesCss en JS (editor visual)', () => {
  it('da el mismo CSS que el contrato, página por página', () => {
    for (const crudo of casos) {
      const a = Ajustes.parse(crudo);
      for (const pagina of ['landing', 'corta', 'registro', 'gracias']) expect(js.ajustesCss(a, pagina)).toBe(ajustesCss(a, pagina));
    }
  });

  it('usa las mismas propiedades y el mismo corte de escritorio', () => {
    expect(js.PROPIEDADES).toEqual([...PROPIEDADES]);
    expect(js.CORTE_ESCRITORIO).toBe(CORTE_ESCRITORIO);
  });

  it('rechaza lo mismo que el contrato', () => {
    const base = { id: 'x', pagina: 'landing', selector: '.a' };
    for (const v of ['url(https://x.y/a.png)', 'red;}body{display:none', '/* x */ red', 'expression(alert(1))', '', ' ']) {
      expect(js.valorValido(v)).toBe(false);
      expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: { color: v } }] }).success).toBe(false);
    }
    for (const v of ['#ff6a00', '42px', 'clamp(2rem, 6vw, 4rem)', '60% 30%', 'none']) {
      expect(js.valorValido(v)).toBe(true);
      expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: { color: v } }] }).success).toBe(true);
    }
    for (const s of ['.a{}', 'a</style>', '@media x', '.a;b']) {
      expect(js.selectorValido(s)).toBe(false);
      expect(Ajustes.safeParse({ reglas: [{ ...base, selector: s, propiedades: { color: 'red' } }] }).success).toBe(false);
    }
  });
});
