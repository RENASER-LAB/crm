import { beforeEach, describe, expect, it } from 'vitest';
import { prepararBrief } from '../src/brief.ts';
import { promptUsuario } from '../src/prompt.ts';
import { promptSistema } from '../src/disenar.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

beforeEach(() => { raizTemporal(); });

describe('prompts', () => {
  it('el prompt de sistema trae las reglas de la spec', () => {
    const s = promptSistema();
    for (const frase of ['390 px', 'Dato', 'No inventes', 'src/kit/', 'evento.json', 'tema.css', 'data-seccion', '2 rondas', 'npm run revisar', 'terceros', 'IA nunca van en la galería'])
      expect(s).toContain(frase);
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
  it('el pedido de cambios va arriba, con la versión anterior', () => {
    const prep = prepararBrief(briefBase({ evento: 'prueba' }), { esCambio: true });
    const p = promptUsuario({ prep, medios: [], referencias: [], temaAnterior: null, hayEjemplo: false, cambios: 'Botón más grande', pagina: 'landing', versionAnterior: '/v/1' });
    expect(p.indexOf('Pedido de cambios')).toBeLessThan(p.indexOf('Datos del evento'));
    expect(p).toContain('Botón más grande');
    expect(p).toContain('/v/1');
  });
});
