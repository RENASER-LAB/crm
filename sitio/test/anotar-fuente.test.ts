import { describe, expect, it } from 'vitest';
import { anotar } from '../plugins/anotar-fuente.mjs';

const fuente = `---
import Comp from './Comp.astro';
const canción = 'ñandú 🎉';
---
<section data-seccion="x" class="a">
  <h2 class="t">Canción ñ 🎉</h2><p>Hola {canción}</p>
  <Comp x="1"><span>dentro</span></Comp>
  {[1, 2].map(i => <li data-i={i}>{i}</li>)}
  <style>.a { color: red }</style>
  <script>console.log('<b>no</b>')</script>
</section>`;

describe('marcas de origen para el editor', () => {
  const marcada: string = anotar(fuente, 'secciones/Portada.astro');

  it('marca cada elemento HTML con su línea y columna', () => {
    expect(marcada).toContain('<section data-rn-src="secciones/Portada.astro:5:1" data-seccion="x"');
    expect(marcada).toContain('<h2 data-rn-src="secciones/Portada.astro:6:3" class="t">Canción ñ 🎉</h2>');
    // Columnas en unidades de string de JS: el emoji cuenta 2, igual que en fuente.indexOf().
    expect(marcada).toContain('<p data-rn-src="secciones/Portada.astro:6:34">');
    expect(marcada).toContain('<span data-rn-src="secciones/Portada.astro:7:15">dentro</span>');
    expect(marcada).toContain('<li data-rn-src="secciones/Portada.astro:8:20" data-i={i}>');
  });

  it('no toca componentes, style, script ni el frontmatter', () => {
    expect(marcada).toContain('<Comp x="1">');
    expect(marcada).toContain('<style>.a');
    expect(marcada).toContain("<script>console.log('<b>no</b>')</script>");
    expect(marcada.split('---')[1]).toBe(fuente.split('---')[1]);
  });

  it('las líneas no cambian: solo se agregan atributos', () => {
    expect(marcada.split('\n').length).toBe(fuente.split('\n').length);
    expect(marcada.replace(/ data-rn-src="[^"]*"/g, '')).toBe(fuente);
  });

  it('si no puede leer el archivo o no hay elementos, no cambia nada', () => {
    expect(anotar('---\nconst a = 1;\n---\n<Comp />', 'a.astro')).toBeNull();
    expect(anotar('<div data-rn-src="ya:1:1">x</div>', 'a.astro')).toBeNull();
  });
});

describe('salida limpia', () => {
  it('exportar quita las marcas del editor y deja todo lo demás', async () => {
    const { quitarMarcas } = await import('../scripts/argumentos.ts');
    const html = '<section data-rn-src="secciones/A.astro:3:1" data-seccion="x"><img src="/_astro/a.webp" data-rn-medio="kelin/a.png" alt="data-rn-src"><p data-rn-src="landing/Landing.astro:9:5">data-rn-medio="no"</p></section>';
    expect(quitarMarcas(html)).toBe('<section data-seccion="x"><img src="/_astro/a.webp" alt="data-rn-src"><p>data-rn-medio="no"</p></section>');
  });
});
