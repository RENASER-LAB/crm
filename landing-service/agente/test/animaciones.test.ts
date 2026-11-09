import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import sharp from 'sharp';
import { chromium, type Browser } from 'playwright';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { hayMarquesina, hayMovimiento, lineasAnimaciones, ms, resumirAnimaciones, type CrudoAnimaciones } from '../src/animaciones.ts';
import { capturarReferencias, type FichaMolde } from '../src/referencias.ts';
import { prepararBrief } from '../src/brief.ts';
import { promptUsuario } from '../src/prompt.ts';
import { promptSistema } from '../src/disenar.ts';
import { ocultoSinJs } from '../src/revisar/revisar.ts';
import { rutaChrome } from '../src/rutas.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

const secciones = [{ arriba: 0, alto: 900, tipo: 'portada', titulo: 'Hola' }, { arriba: 900, alto: 900, tipo: 'bloque de texto', titulo: 'Método' }];

describe('resumen del movimiento del molde', () => {
  it('agrupa por sección y disparo: bucles, entradas al cargar, aparecer al bajar y JS', () => {
    const crudo: Partial<CrudoAnimaciones> = {
      anim: [
        { nombre: 'girar', el: 'div.anillo', y: 100, w: 400, h: 400, t: 50, scroll: 0, duracion: '8s', curva: 'linear', veces: 'infinite', retraso: '0s' },
        { nombre: 'girar', el: 'div.anillo', y: 100, w: 400, h: 400, t: 60, scroll: 0, duracion: '8s', curva: 'linear', veces: 'infinite', retraso: '0s' },
        { nombre: 'girar', el: 'div.anillo2', y: 120, w: 300, h: 300, t: 60, scroll: 0, duracion: '8s', curva: 'linear', veces: 'infinite', retraso: '0s' },
        { nombre: 'subir', el: 'h1 «Hola»', y: 200, w: 600, h: 80, t: 100, scroll: 0, duracion: '0.6s', curva: 'ease-out', veces: '1', retraso: '0s' },
        { nombre: 'cursor', el: 'div.punto', y: 0, w: 4, h: 4, t: 100, scroll: 0, duracion: '1s', curva: 'linear', veces: 'infinite', retraso: '0s' },
      ],
      trans: [
        { prop: 'opacity', el: 'div.tarjeta', y: 1000, w: 300, h: 200, t: 6000, scroll: 700, duracion: '0.8s', curva: 'cubic-bezier(0.2, 0.8, 0.2, 1)' },
        { prop: 'opacity', el: 'div.tarjeta2', y: 1100, w: 300, h: 200, t: 6100, scroll: 700, duracion: '0.8s', curva: 'cubic-bezier(0.2, 0.8, 0.2, 1)' },
      ],
      estilos: [{ el: 'div.cinta', y: 1500, w: 1400, h: 60, n: 120, t: 10, scroll: 0, props: ['transform'] }],
      keyframes: [{ nombre: 'girar', props: ['transform'], texto: '0%{transform: rotate(0deg);} 100%{transform: rotate(360deg);}' }, { nombre: 'nousada', props: ['opacity'], texto: '' }],
      hover: [{ selector: '.boton:hover', props: ['transform', 'background-color'] }],
      transicionesEnlaces: ['transform 0.3s ease'], librerias: ['GSAP'], io: 2, clasesScroll: 5,
    };
    const a = resumirAnimaciones(crudo, secciones);
    expect(a.movimientos).toEqual([
      expect.objectContaining({ seccion: 0, disparo: 'al cargar', que: 'animación «subir»', duracion: '600 ms', via: 'css' }),
      expect.objectContaining({ seccion: 0, disparo: 'en bucle', que: 'animación «girar»', elementos: 2, duracion: '8000 ms', curva: 'linear' }),
      expect.objectContaining({ seccion: 1, disparo: 'al bajar', que: 'transición de opacity', elementos: 2, duracion: '800 ms' }),
      expect.objectContaining({ seccion: 1, disparo: 'sigue al scroll', que: 'transform', via: 'js' }),
    ]);
    // El punto de 4 px (un cursor) no cuenta; solo quedan los @keyframes que se usan.
    expect(a.keyframes.map(k => k.nombre)).toEqual(['girar']);
    expect(a.revelado).toEqual({ observadores: 2, clases_al_bajar: 5 });
    expect(ms('0.25s')).toBe('250 ms');
    expect(ms('0s')).toBeNull();

    const L = lineasAnimaciones(a, secciones).join('\n');
    expect(L).toContain('### Movimiento del molde');
    expect(L).toContain('El molde usa: GSAP. **No** las agregues');
    expect(L).toContain('sección 1 (portada «Hola») · **en bucle** · animación «girar» en 2 elementos · 8000 ms · linear');
    expect(L).toContain('sección 2 (bloque de texto «Método») · **al bajar** · transición de opacity en 2 elementos');
    expect(L).toContain('no los copies');
    expect(L).toContain('.boton:hover → transform, background-color');
    expect(hayMovimiento(resumirAnimaciones({}, []))).toBe(false);
    expect(lineasAnimaciones(resumirAnimaciones({}, []))).toEqual([]);
  });

  it('el prompt de sistema explica cómo animar sin esconder el contenido', () => {
    const s = promptSistema();
    for (const frase of ['Movimiento con molde', 'prefers-reduced-motion: reduce', "classList.add('rn-anim')", 'Todo se ve sin JS', '`sin_js`']) expect(s).toContain(frase);
  });
});

// Página molde de prueba: anillos que giran en la portada, una foto, tarjetas que aparecen al bajar y botones con hover.
const HTML = `<!doctype html><html><head><meta name="viewport" content="width=device-width"><style>
  body{margin:0;font-family:sans-serif;background:#070707;color:#fff}
  section{min-height:900px;position:relative}
  @keyframes girar{from{transform:rotate(0deg)}to{transform:rotate(360deg)}}
  .anillo{position:absolute;left:40px;top:40px;width:420px;height:420px;border:2px solid #f60;border-radius:50%;animation:girar 8s linear infinite}
  .foto{position:absolute;right:80px;top:80px;width:480px;height:640px}
  .tarjeta{opacity:0;transform:translateY(30px);transition:opacity .4s ease-out,transform .4s ease-out;height:200px;margin:40px;background:#222}
  .tarjeta.visto{opacity:1;transform:none}
  .boton{display:inline-block;padding:12px 24px;background:#f60;color:#000;transition:transform .3s ease}
  .boton:hover{transform:scale(1.05)}
</style></head><body>
  <section><h1>Portada</h1><div class="anillo"></div><img class="foto" src="/foto.png" alt="retrato"><a class="boton" href="#">Quiero ir</a></section>
  <section><h2>Método</h2><div class="tarjeta">Uno</div><div class="tarjeta">Dos</div></section>
  <section><h2>Cierre</h2></section>
  <script>const io=new IntersectionObserver(es=>es.forEach(e=>e.isIntersecting&&e.target.classList.add('visto')));document.querySelectorAll('.tarjeta').forEach(t=>io.observe(t));</script>
</body></html>`;

const SIN_JS_MAL = `<!doctype html><html><body><section data-seccion="portada"><h1>Hola</h1><p class="x" style="opacity:0">Escondido para siempre</p></section></body></html>`;
const SIN_JS_BIEN = `<!doctype html><html><head><style>.rn-anim [data-revelar]:not(.visto){opacity:0}</style></head><body>
  <section data-seccion="portada"><h1>Hola</h1><p data-revelar>Aparece al bajar</p></section>
  <script>document.documentElement.classList.add('rn-anim')</script></body></html>`;

describe('captura del movimiento y de las imágenes del molde', () => {
  let servidor: http.Server, url = '';
  let foto: Buffer;
  beforeAll(async () => {
    foto = await sharp({ create: { width: 480, height: 640, channels: 4, background: { r: 200, g: 140, b: 90, alpha: 1 } } }).png().toBuffer();
    servidor = http.createServer((q, r) => {
      if (q.url === '/foto.png') { r.setHeader('content-type', 'image/png'); r.end(foto); return; }
      r.setHeader('content-type', 'text/html');
      r.end(q.url === '/sin-js-mal' ? SIN_JS_MAL : q.url === '/sin-js-bien' ? SIN_JS_BIEN : HTML);
    });
    await new Promise<void>(ok => servidor.listen(0, '127.0.0.1', ok));
    url = `http://127.0.0.1:${(servidor.address() as { port: number }).port}/`;
  });
  afterAll(() => servidor.close());

  it('la ficha del molde trae el movimiento y los recortes de las imágenes grandes, y el prompt los pasa', async () => {
    raizTemporal();
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-anim-'));
    const avisos: string[] = [];
    const [ref] = await capturarReferencias([{ url, modo: 'modelo' }], dir, [], avisos);
    expect(avisos).toEqual([]);
    const ficha = JSON.parse(fs.readFileSync(ref.fichaMolde!, 'utf8')) as FichaMolde;
    const a = ficha.animaciones!;
    expect(a.movimientos).toContainEqual(expect.objectContaining({ disparo: 'en bucle', que: 'animación «girar»', seccion: 0, duracion: '8000 ms', via: 'css' }));
    expect(a.movimientos).toContainEqual(expect.objectContaining({ disparo: 'al bajar', seccion: 1, via: 'css' }));
    expect(a.keyframes.map(k => k.nombre)).toContain('girar');
    expect(a.hover).toContainEqual({ selector: '.boton:hover', props: ['transform'] });
    expect(a.revelado.observadores).toBeGreaterThanOrEqual(1);
    expect(a.revelado.clases_al_bajar).toBeGreaterThanOrEqual(1);
    // La foto (480×640) se recortó; el anillo es un div sin imagen y no cuenta.
    expect(ficha.imagenes).toHaveLength(1);
    expect(ficha.imagenes![0]).toMatchObject({ indice: 1, ancho: 480, alto: 640, seccion: 0, tipo: 'img', alt: 'retrato' });
    expect(fs.existsSync(ficha.imagenes![0].archivo)).toBe(true);

    const prep = prepararBrief(briefBase({ referencias: [{ url, modo: 'modelo' }] }));
    const p = promptUsuario({ prep, medios: [], referencias: [ref], temaAnterior: null, hayEjemplo: false });
    expect(p).toContain('### Movimiento del molde');
    expect(p).toMatch(/sección 1 \(portada «Portada»\) · \*\*en bucle\*\* · animación «girar»/);
  }, 120_000);

  it('la revisión encuentra el texto que no se ve sin JavaScript', async () => {
    let browser: Browser | null = null;
    try {
      browser = await chromium.launch({ executablePath: rutaChrome() });
      expect(await ocultoSinJs(browser, `${url}sin-js-mal`)).toEqual(['Escondido para siempre']);
      expect(await ocultoSinJs(browser, `${url}sin-js-bien`)).toEqual([]);
    } finally { await browser?.close(); }
  }, 60_000);
});

describe('marquesinas del molde', () => {
  it('reconoce un bucle que mueve en horizontal y pide hacerla de verdad o quitarla', () => {
    const a = resumirAnimaciones({
      activas: [{ tipo: 'CSSAnimation', nombre: 'cinta', el: 'div.track «DA EL PRIMER PASO»', y: 3000, w: 2800, h: 160, duracion: '20000ms', curva: 'linear', veces: 'Infinity', props: ['transform'] }],
      keyframes: [{ nombre: 'cinta', props: ['transform'], texto: '0%{transform: translateX(0%);} 100%{transform: translateX(-50%);}' }],
    }, []);
    expect(hayMarquesina(a)).toBe(true);
    const L = lineasAnimaciones(a).join('\n');
    expect(L).toContain('**Marquesina:**');
    expect(L).toContain('Si no te sale, quítala');
  });

  it('un anillo que gira no es marquesina', () => {
    const a = resumirAnimaciones({
      activas: [{ tipo: 'CSSAnimation', nombre: 'girar', el: 'div.anillo', y: 100, w: 300, h: 300, duracion: '8000ms', curva: 'linear', veces: 'Infinity', props: ['transform'] }],
      keyframes: [{ nombre: 'girar', props: ['transform'], texto: '100%{transform: rotate(360deg);}' }],
    }, []);
    expect(hayMarquesina(a)).toBe(false);
    expect(hayMarquesina(resumirAnimaciones({ librerias: ['marquesina'] }, []))).toBe(true);
  });
});
