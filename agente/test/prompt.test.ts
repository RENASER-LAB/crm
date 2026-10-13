import fs from 'node:fs';
import path from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import { prepararBrief } from '../src/brief.ts';
import { promptUsuario } from '../src/prompt.ts';
import { promptSistema } from '../src/disenar.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

beforeEach(() => { raizTemporal(); });

describe('prompts', () => {
  it('el prompt de sistema trae las reglas de la spec', () => {
    const s = promptSistema();
    for (const frase of ['390 px', 'Dato', 'No inventes', 'src/kit/', 'evento.json', 'tema.css', 'data-seccion', '1 ronda', 'npm run revisar', 'terceros', 'IA nunca van en la galería', 'Cuida los turnos', 'hoja de contactos', 'nadie'])
      expect(s).toContain(frase);
  });
  it('el prompt de sistema nombra todos los controles de la revisión', () => {
    const s = promptSistema();
    const codigo = fs.readFileSync(path.join(import.meta.dirname, '../src/revisar/revisar.ts'), 'utf8');
    const ids = [...new Set([...codigo.matchAll(/cs\.agregar\('([a-z_]+)'/g)].map(m => m[1]))];
    ids.push('cuestionario_calificado', 'cuestionario_no_calificado');
    expect(ids.length).toBeGreaterThan(15);
    for (const id of ids) expect(s, `falta el control ${id}`).toContain(`\`${id}\``);
  });
  it('el prompt de usuario lleva brief, medios y referencias, sin las rutas originales de las fotos', () => {
    const prep = prepararBrief(briefBase({ medios: { ponentes: { kelin: ['/home/persona/Escritorio/foto secreta.jpg'] } } }));
    const p = promptUsuario({
      prep, medios: [{ nombre: 'kelin-1.webp', tipo: 'imagen', grupo: 'ponente', ponente: 'kelin', ancho: 800, alto: 1000, orientacion: 'vertical' }],
      referencias: [{ url: 'https://ejemplo.com', propia: false, deMarca: false, carpeta: '/t/1', capturas: ['/t/1/mosaico-movil-1.jpg'], ficha: '/t/1/ficha.json' }],
      temaAnterior: '/repo/sitio/src/eventos/otro/tema.css', hayEjemplo: true,
    });
    expect(p).toContain('Alquimia para Crear Riqueza');
    expect(p).toContain('kelin-1.webp');
    expect(p).toContain('De un tercero: solo estilo');
    expect(p).toContain('/t/1/mosaico-movil-1.jpg');
    expect(p).toContain('no repetirlo');
    expect(p).toMatch(/con filtro/);
    expect(p).not.toContain('foto secreta');
    expect(p).not.toContain('/home/persona');
  });
  it('lleva la hoja de contactos, el punto de partida y el intento anterior', () => {
    const prep = prepararBrief(briefBase());
    const base = { prep, medios: [], referencias: [], temaAnterior: null, hayEjemplo: true };
    const copiado = promptUsuario({ ...base, hojaFotos: '/t/hoja-fotos.jpg', parecido: { evento: 'otro-oct', mismoMolde: true, comunes: ['portada'], puntaje: 110, copiados: ['landing/Landing.astro', 'tema.css'] } });
    expect(copiado).toContain('Hoja de contactos');
    expect(copiado).toContain('/t/hoja-fotos.jpg');
    expect(copiado).toContain('Punto de partida: el diseño de "otro-oct"');
    expect(copiado).toContain('Adáptalo, no lo rehagas');
    expect(copiado).not.toContain('Ejemplo del uso del kit');
    const parecido = promptUsuario({ ...base, parecido: { evento: 'otro-oct', mismoMolde: false, comunes: ['portada', 'registro'], puntaje: 8 } });
    expect(parecido).toMatch(/Evento anterior parecido, para ver cómo se usa el kit en Portada, Registro/);
    expect(parecido).not.toContain('Punto de partida');
    expect(parecido).not.toContain('Intento anterior');
    expect(promptUsuario(base)).toContain('Ejemplo del uso del kit');
    expect(promptUsuario({ ...base, retomando: true })).toContain('Intento anterior: sigue desde ahí');
  });
  it('con molde no pasa las referencias de la marca y pide mirar los montajes', () => {
    const raiz = process.env.RN_RAIZ!;
    const ficha = path.join(raiz, 'ficha-molde.json');
    fs.writeFileSync(ficha, JSON.stringify({ secciones: [] }));
    const prep = prepararBrief(briefBase());
    const marca = { url: 'https://www.escuelarenaser.com/x', propia: true, deMarca: true, carpeta: '/m', capturas: ['/m/mosaico-1.jpg'], ficha: null };
    const molde = { url: 'https://molde.com/', modo: 'modelo' as const, propia: false, deMarca: false, carpeta: '/t/1', capturas: ['/t/1/mosaico-movil-1.jpg'], ficha: null, fichaMolde: ficha };
    const con = promptUsuario({ prep, medios: [], referencias: [marca, molde], temaAnterior: null, hayEjemplo: false });
    expect(con).not.toContain('/m/mosaico-1.jpg');
    expect(con).toContain('resumidas en DESIGN.md');
    expect(con).toContain('comparacion-movil.jpg y comparacion-escritorio.jpg');
    const sin = promptUsuario({ prep, medios: [], referencias: [marca], temaAnterior: null, hayEjemplo: false });
    expect(sin).toContain('/m/mosaico-1.jpg');
    expect(sin).toContain('landing-movil-1.jpg y landing-escritorio-1.jpg');
  });
  it('el pedido de cambios va arriba, con la versión anterior', () => {
    const prep = prepararBrief(briefBase({ evento: 'prueba' }), { esCambio: true });
    const p = promptUsuario({ prep, medios: [], referencias: [], temaAnterior: null, hayEjemplo: false, cambios: 'Botón más grande', pagina: 'landing', versionAnterior: '/v/1' });
    expect(p.indexOf('Pedido de cambios')).toBeLessThan(p.indexOf('Datos del evento'));
    expect(p).toContain('Botón más grande');
    expect(p).toContain('/v/1');
  });
});
