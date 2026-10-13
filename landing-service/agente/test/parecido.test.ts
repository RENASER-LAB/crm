import fs from 'node:fs';
import path from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import { prepararBrief } from '../src/brief.ts';
import { copiarDiseno, eventoParecido, normalizarUrl } from '../src/parecido.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

let raiz = '';
beforeEach(() => { raiz = raizTemporal(); });

/** Un evento anterior: sus archivos de diseño y lo que dejó en trabajo/. */
function eventoAnterior(id: string, o: { molde?: string; secciones: string[]; ok?: boolean; variantes?: string[] }) {
  const ev = path.join(raiz, 'sitio/src/eventos', id), tr = path.join(raiz, 'trabajo', id);
  const archivos: Record<string, string> = {
    'tema.css': ':root{}', 'landing/Landing.astro': '<p>hola</p>', 'secciones/Portada.astro': '<h1/>', 'gracias/Gracias.astro': '<p/>',
    'corta/Landing.astro': '<p/>', 'registro/Cabecera.astro': '<p/>', 'registro/cuestionario.json': '{}', 'evento.json': '{}',
    'ajustes.json': '{}', 'medios/kelin-1.webp': 'x', 'fuentes/inter.woff2': 'viejo',
  };
  for (const [f, t] of Object.entries(archivos)) { fs.mkdirSync(path.dirname(path.join(ev, f)), { recursive: true }); fs.writeFileSync(path.join(ev, f), t); }
  fs.mkdirSync(tr, { recursive: true });
  fs.writeFileSync(path.join(tr, 'brief.json'), JSON.stringify(briefBase({ evento: id, variantes: o.variantes ?? ['landing', 'corta'], referencias: o.molde ? [{ url: o.molde, modo: 'modelo' }] : [] })));
  fs.writeFileSync(path.join(tr, 'revision.json'), JSON.stringify({ ok: o.ok ?? true }));
  fs.writeFileSync(path.join(tr, 'secciones.json'), JSON.stringify({ landing: o.secciones }));
}

describe('evento parecido', () => {
  it('normaliza los links del molde', () => {
    expect(normalizarUrl('https://www.Open.Cruip.com/?x=1')).toBe('open.cruip.com');
    expect(normalizarUrl('https://open.cruip.com/landing/')).toBe('open.cruip.com/landing');
  });

  it('prefiere el mismo molde; si no, el que comparte más secciones; ignora los que no pasaron la revisión', () => {
    eventoAnterior('con-molde', { molde: 'https://open.cruip.com/', secciones: ['portada', 'registro'] });
    eventoAnterior('mismas-secciones', { secciones: ['portada', 'problema', 'para_quien', 'registro'] });
    eventoAnterior('roto', { molde: 'https://open.cruip.com/', secciones: ['portada', 'problema', 'para_quien', 'registro'], ok: false });
    const sinMolde = prepararBrief(briefBase());
    const p1 = eventoParecido(sinMolde.brief, { landing: ['portada', 'problema', 'para_quien', 'registro'] });
    expect(p1).toMatchObject({ evento: 'mismas-secciones', mismoMolde: false, comunes: ['portada', 'problema', 'para_quien', 'registro'] });
    const conMolde = prepararBrief(briefBase({ referencias: [{ url: 'https://www.open.cruip.com', modo: 'modelo' }] }));
    expect(eventoParecido(conMolde.brief, { landing: ['portada', 'problema', 'para_quien', 'registro'] })).toMatchObject({ evento: 'con-molde', mismoMolde: true });
  });

  it('sin eventos aprobados no hay parecido', () => {
    eventoAnterior('roto', { secciones: ['portada'], ok: false });
    expect(eventoParecido(prepararBrief(briefBase()).brief, { landing: ['portada'] })).toBeNull();
  });

  it('copia el diseño sin datos, fotos, ajustes ni páginas que sobran, y sin pisar las fuentes', () => {
    eventoAnterior('con-molde', { molde: 'https://open.cruip.com/', secciones: ['portada'] });
    const nuevo = path.join(raiz, 'sitio/src/eventos/prueba-dos');
    fs.mkdirSync(path.join(nuevo, 'fuentes'), { recursive: true });
    fs.writeFileSync(path.join(nuevo, 'fuentes/inter.woff2'), 'nuevo');
    const corto = prepararBrief(briefBase({ variantes: ['landing'], registro: { modo: 'corto' } })).brief;
    const copiados = copiarDiseno('con-molde', corto);
    expect(copiados).toEqual(['gracias/Gracias.astro', 'landing/Landing.astro', 'secciones/Portada.astro', 'tema.css']);
    expect(fs.readFileSync(path.join(nuevo, 'fuentes/inter.woff2'), 'utf8')).toBe('nuevo');
    for (const f of ['evento.json', 'ajustes.json', 'medios', 'corta', 'registro']) expect(fs.existsSync(path.join(nuevo, f)), f).toBe(false);
    // Con cuestionario y la variante corta, esas páginas sí van (pero nunca el cuestionario.json).
    const largo = prepararBrief(briefBase({ evento: 'prueba-tres', variantes: ['landing', 'corta'] })).brief;
    const todos = copiarDiseno('con-molde', largo);
    expect(todos).toEqual(expect.arrayContaining(['corta/Landing.astro', 'registro/Cabecera.astro', 'fuentes/inter.woff2']));
    expect(todos).not.toContain('registro/cuestionario.json');
  });
});
