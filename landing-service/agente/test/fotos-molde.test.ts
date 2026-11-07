import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { prepararBrief } from '../src/brief.ts';
import { promptUsuario } from '../src/prompt.ts';
import { ErrorImagen, type PedidoImagen } from '../src/imagenes.ts';
import type { PedidoJson } from '../src/texto.ts';
import type { Referencia } from '../src/referencias.ts';
import {
  elegirParaRecrear, fotosDelMolde, interpretarDeteccion, promptFotoMolde, tamanoPara,
  type DeteccionImagen, type MotorFotosMolde,
} from '../src/fotos-molde.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

const det = (x: Partial<DeteccionImagen>): DeteccionImagen => ({
  indice: 1, persona: true, personas: 1, rol: 'portada', encuadre: 'de cintura para arriba', pose: 'brazos cruzados, una mano en el mentón',
  iluminacion: 'luz de estudio suave desde la izquierda', fondo: 'recortado', color_fondo: 'negro', vestuario: 'camiseta blanca lisa', estilo: 'retrato de estudio en alto contraste', ...x,
});
const img = (indice: number, ancho = 600, alto = 800) => ({ indice, archivo: `/x/${indice}.jpg`, x: 0, y: indice * 1000, ancho, alto, seccion: 0, tipo: 'img' as const, alt: '', ajuste: 'cover' });

describe('detección de personas en el molde', () => {
  it('lee la respuesta, descarta índices que no existen y corrige valores raros', () => {
    const r = interpretarDeteccion(JSON.stringify({ imagenes: [
      { ...det({ indice: 2 }), pose: 'de pie\n  mirando a cámara' },
      { ...det({ indice: 9 }) },
      { ...det({ indice: 1 }), rol: 'héroe', fondo: 'raro', personas: 0 },
      { ...det({ indice: 2 }), rol: 'galeria' },
    ] }), [img(1), img(2)]);
    expect(r.map(x => x.indice)).toEqual([1, 2]);
    expect(r[0]).toMatchObject({ rol: 'otra', fondo: 'otro', persona: false });
    expect(r[1]).toMatchObject({ rol: 'portada', pose: 'de pie mirando a cámara' });
    expect(() => interpretarDeteccion('no es json', [img(1)])).toThrow();
  });

  it('recrea solo retratos de una persona en la portada o en quien dirige, primero la portada y hasta el tope', () => {
    const c = [img(1, 300, 300), img(2, 900, 900), img(3), img(4), img(5), img(6)];
    const d = [
      det({ indice: 1, rol: 'quien_dirige' }), det({ indice: 2, rol: 'quien_dirige' }), det({ indice: 3, rol: 'portada' }),
      det({ indice: 4, rol: 'testimonio' }), det({ indice: 5, rol: 'portada', personas: 3 }), det({ indice: 6, persona: false, personas: 0 }),
    ];
    expect(elegirParaRecrear(d, c, 3).map(x => x.indice)).toEqual([1, 2, 3]);
    // Con tope 2: la portada y la de quien dirige más grande.
    expect(elegirParaRecrear(d, c, 2).map(x => x.indice)).toEqual([2, 3]);
  });

  it('el tamaño sigue la proporción del molde, con lado largo 1536', () => {
    expect(tamanoPara(600, 900)).toEqual({ ancho: 1024, alto: 1536 });
    expect(tamanoPara(1440, 900)).toEqual({ ancho: 1536, alto: 960 });
    expect(tamanoPara(100, 1000)).toEqual({ ancho: 768, alto: 1536 });
    expect(tamanoPara(500, 500)).toEqual({ ancho: 1536, alto: 1536 });
  });

  it('el prompt cuida la identidad y usa el molde solo como composición', () => {
    const p = promptFotoMolde(det({}), 3);
    expect(p.startsWith('Retrato fotográfico de la misma persona de las fotos de referencia 1 a 3. Mantén exactamente su cara')).toBe(true);
    expect(p).toContain('La referencia 4 (la última) es de otra persona y es solo una guía de composición');
    expect(p).toContain('Nunca copies su cara');
    expect(p).toContain('Pose: brazos cruzados, una mano en el mentón.');
    expect(p).toContain('Fondo: transparente');
    expect(promptFotoMolde(det({ fondo: 'estudio_liso', color_fondo: 'gris claro' }), 2)).toContain('Fondo: liso de estudio, gris claro');
  });
});

describe('fotos del ponente al estilo del molde (motor simulado, sin modelos)', () => {
  let raiz = '';
  let molde: Referencia;
  const ENTORNO = ['RN_FOTOS_MOLDE', 'RN_FOTOS_MOLDE_MAX'] as const;
  let antes: Record<string, string | undefined> = {};

  beforeEach(async () => {
    antes = Object.fromEntries(ENTORNO.map(k => [k, process.env[k]]));
    for (const k of ENTORNO) delete process.env[k];
    raiz = raizTemporal();
    // Kelin autorizó la IA y tiene una foto en Marca.
    const fMarca = path.join(raiz, 'marca/marca.json');
    const marca = JSON.parse(fs.readFileSync(fMarca, 'utf8'));
    marca.ponentes[0].ia_autorizada = true;
    marca.ponentes[0].fotos = ['marca/fotos/kelin/1.png'];
    fs.writeFileSync(fMarca, JSON.stringify(marca));
    fs.mkdirSync(path.join(raiz, 'marca/fotos/kelin'), { recursive: true });
    await sharp({ create: { width: 400, height: 600, channels: 3, background: '#a07050' } }).png().toFile(path.join(raiz, 'marca/fotos/kelin/1.png'));
    // El molde: un retrato en la portada, un logo chico (no cuenta) y un testimonio.
    const dir = path.join(raiz, 'trabajo/prueba-dos/referencias/1');
    fs.mkdirSync(dir, { recursive: true });
    const recorte = async (n: number, w: number, h: number) => { const f = path.join(dir, `imagen-molde-${n}.jpg`); await sharp({ create: { width: w, height: h, channels: 3, background: '#111' } }).jpeg().toFile(f); return f; };
    const ficha = {
      alto_total: 4000, secciones: [{ tipo: 'portada', alto: 900, titulo: 'Hola', fondo: 'rgb(0, 0, 0)', columnas: 2, imagenes: 1, palabras: 10, alineacion: 'left', arriba: 0 }],
      imagenes: [
        { indice: 1, archivo: await recorte(1, 600, 800), x: 800, y: 80, ancho: 600, alto: 800, seccion: 0, tipo: 'img', alt: '', ajuste: 'contain' },
        { indice: 2, archivo: await recorte(2, 120, 40), x: 0, y: 0, ancho: 120, alto: 40, seccion: 0, tipo: 'img', alt: 'logo', ajuste: 'fill' },
        { indice: 3, archivo: await recorte(3, 300, 300), x: 0, y: 2000, ancho: 300, alto: 300, seccion: null, tipo: 'img', alt: '', ajuste: 'cover' },
      ],
    };
    fs.writeFileSync(path.join(dir, 'ficha-molde.json'), JSON.stringify(ficha));
    await sharp({ create: { width: 720, height: 450, channels: 3, background: '#000' } }).jpeg().toFile(path.join(dir, 'pantalla-escritorio-01.jpg'));
    molde = { url: 'https://molde.example/', modo: 'modelo', propia: false, deMarca: false, carpeta: dir, capturas: [], ficha: null, fichaMolde: path.join(dir, 'ficha-molde.json'), pantallas: { movil: [], escritorio: [path.join(dir, 'pantalla-escritorio-01.jpg')] } };
  });
  afterEach(() => { for (const k of ENTORNO) { if (antes[k] === undefined) delete process.env[k]; else process.env[k] = antes[k]; } });

  /** Motor falso: la detección dice que la 1 es la portada y la 3 un testimonio; crear devuelve un PNG con transparencia. */
  function motorFalso(op: { disponible?: string | null; fallaCrear?: (n: number) => Error | null; deteccion?: string } = {}) {
    const visto = { detectar: [] as PedidoJson[], crear: [] as PedidoImagen[] };
    const motor: MotorFotosMolde = {
      disponible: () => op.disponible ?? null,
      async detectar(p) { visto.detectar.push(p); return op.deteccion ?? JSON.stringify({ imagenes: [det({ indice: 1 }), det({ indice: 3, rol: 'testimonio', fondo: 'escena' })] }); },
      async crear(p) {
        visto.crear.push(p);
        const e = op.fallaCrear?.(visto.crear.length);
        if (e) throw e;
        const png = await sharp({ create: { width: p.ancho, height: p.alto, channels: 4, background: { r: 0, g: 0, b: 0, alpha: 0 } } })
          .composite([{ input: { create: { width: Math.round(p.ancho / 2), height: Math.round(p.alto / 2), channels: 4, background: '#c08040' } }, left: Math.round(p.ancho / 4), top: Math.round(p.alto / 4) }]).png().toBuffer();
        return { png };
      },
    };
    return { motor, visto };
  }

  it('crea la foto de la portada con las fotos de Kelin y el recorte del molde, la deja en medios y la reutiliza', async () => {
    const prep = prepararBrief(briefBase());
    const { motor, visto } = motorFalso();
    const avisos: string[] = [];
    const progreso: string[] = [];
    const r = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos, motor, alProgreso: t => progreso.push(t) });
    expect(avisos).toEqual([]);
    // La detección mira la primera pantalla y las dos imágenes grandes (el logo no).
    expect(visto.detectar).toHaveLength(1);
    expect(visto.detectar[0].imagenes).toHaveLength(3);
    expect(visto.detectar[0].imagenes!.some(f => f.endsWith('imagen-molde-2.jpg'))).toBe(false);
    expect(visto.detectar[0].esquema).toBeTruthy();
    // Solo se recrea la portada (el testimonio sería una persona inventada).
    expect(visto.crear).toHaveLength(1);
    const pedido = visto.crear[0];
    expect(pedido).toMatchObject({ ancho: 1152, alto: 1536, transparente: true });
    expect(pedido.referencias.map(x => x.nombre)).toEqual(['identidad-1.jpg', 'composicion.jpg']);
    expect(pedido.prompt).toMatch(/^Retrato fotográfico de la misma persona de las fotos de referencia 1 a 1\./);
    expect(r.medios).toEqual([expect.objectContaining({ nombre: 'molde-kelin-1.webp', grupo: 'ia', ponente: 'kelin', molde: { indice: 1, rol: 'portada', seccion: 0, transparente: true } })]);
    expect(fs.existsSync(path.join(raiz, 'sitio/src/eventos/prueba-dos/medios/molde-kelin-1.webp'))).toBe(true);
    expect(r.informe).toMatchObject({ via: 'chatgpt', ponente: 'kelin', candidatas: 2, con_personas: 1, creadas: 1, reutilizadas: 0, fallidas: 0 });
    expect(progreso.some(t => /Creando la foto 1 de 1 de Kelin/.test(t))).toBe(true);

    // «Intentar de nuevo»: no vuelve a detectar ni a crear.
    fs.rmSync(path.join(raiz, 'sitio/src/eventos/prueba-dos/medios/molde-kelin-1.webp'));
    const otra = motorFalso();
    const r2 = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos, motor: otra.motor });
    expect(otra.visto.detectar).toHaveLength(0);
    expect(otra.visto.crear).toHaveLength(0);
    expect(r2.informe).toMatchObject({ via: null, creadas: 0, reutilizadas: 1 });
    expect(r2.medios[0].nombre).toBe('molde-kelin-1.webp');
    expect(fs.existsSync(path.join(raiz, 'sitio/src/eventos/prueba-dos/medios/molde-kelin-1.webp'))).toBe(true);

    // El prompt del diseño dice dónde va.
    const p = promptUsuario({ prep, medios: r2.medios, referencias: [molde], temaAnterior: null, hayEjemplo: false });
    expect(p).toContain('## Fotos del ponente al estilo del molde');
    expect(p).toContain('`molde-kelin-1.webp` → la portada: la imagen 1 del molde, en su sección 1 (portada «Hola»)');
    expect(p).toContain('**fondo transparente**');
    expect(p).toContain('foto de kelin creada con IA al estilo del molde (imagen 1 del molde, fondo transparente; nunca en la galería)');
  });

  it('en el límite del plan avisa, sigue con las fotos reales y el reintento crea solo la que falta', async () => {
    const prep = prepararBrief(briefBase());
    const deteccion = JSON.stringify({ imagenes: [det({ indice: 1 }), det({ indice: 3, rol: 'quien_dirige', fondo: 'estudio_liso' })] });
    const { motor, visto } = motorFalso({ deteccion, fallaCrear: n => (n === 2 ? new ErrorImagen('Se llegó al límite de uso de la suscripción de ChatGPT.', 'saturado', true) : null) });
    const avisos: string[] = [];
    const r = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos, motor });
    expect(visto.crear).toHaveLength(2);
    expect(r.informe).toMatchObject({ creadas: 1, fallidas: 1, via: 'chatgpt' });
    expect(avisos.join(' ')).toMatch(/No se pudieron crear la foto de Kelin al estilo del molde: Se llegó al límite de uso/);
    const otra = motorFalso({ deteccion });
    const r2 = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos: [], motor: otra.motor, soloReutilizar: false });
    expect(otra.visto.detectar).toHaveLength(0);
    expect(otra.visto.crear).toHaveLength(1);
    expect(otra.visto.crear[0]).toMatchObject({ transparente: false, ancho: 1536, alto: 1536 });
    expect(r2.medios.map(m => m.nombre)).toEqual(['molde-kelin-1.webp', 'molde-kelin-3.webp']);
    expect(r2.informe).toMatchObject({ creadas: 1, reutilizadas: 1 });
  });

  it('en un pedido de cambios no crea nada nuevo', async () => {
    const { motor, visto } = motorFalso();
    const r = await fotosDelMolde({ id: 'prueba-dos', prep: prepararBrief(briefBase()), molde, medios: [], avisos: [], motor, soloReutilizar: true });
    expect(visto.detectar.length + visto.crear.length).toBe(0);
    expect(r.medios).toEqual([]);
    expect(r.informe.omitido).toMatch(/pedido de cambios/);
  });

  it('sin sesión, sin autorización, apagado o si falla la detección: avisa y el diseño sigue con las fotos reales', async () => {
    const prep = prepararBrief(briefBase());
    const sinSesion = motorFalso({ disponible: 'falta iniciar sesión con ChatGPT en el generador' });
    const avisos: string[] = [];
    const r = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos, motor: sinSesion.motor });
    expect(sinSesion.visto.detectar).toHaveLength(0);
    expect(r.medios).toEqual([]);
    expect(avisos[0]).toBe('No se crearon fotos de Kelin al estilo del molde: falta iniciar sesión con ChatGPT en el generador. El diseño usa sus fotos reales.');

    const falla = motorFalso();
    falla.motor.detectar = async () => { throw new Error('OpenAI está saturado.'); };
    const a2: string[] = [];
    expect((await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos: a2, motor: falla.motor })).medios).toEqual([]);
    expect(a2[0]).toMatch(/No se pudo ver si el molde tiene fotos de personas \(OpenAI está saturado\)/);

    process.env.RN_FOTOS_MOLDE = '0';
    const apagado = motorFalso();
    const r3 = await fotosDelMolde({ id: 'prueba-dos', prep, molde, medios: [], avisos: [], motor: apagado.motor });
    expect(r3.informe.omitido).toMatch(/RN_FOTOS_MOLDE=0/);
    expect(apagado.visto.detectar).toHaveLength(0);
    delete process.env.RN_FOTOS_MOLDE;

    const fMarca = path.join(raiz, 'marca/marca.json');
    const marca = JSON.parse(fs.readFileSync(fMarca, 'utf8'));
    marca.ponentes[0].ia_autorizada = false;
    fs.writeFileSync(fMarca, JSON.stringify(marca));
    const sinPermiso = motorFalso();
    const a4: string[] = [];
    await fotosDelMolde({ id: 'prueba-dos', prep: prepararBrief(briefBase(), { retomar: true }), molde, medios: [], avisos: a4, motor: sinPermiso.motor });
    expect(sinPermiso.visto.detectar.length + sinPermiso.visto.crear.length).toBe(0);
    expect(a4[0]).toMatch(/Kelin Merma no autorizó fotos con IA/);
  });

  it('sin fotos del ponente para tomar su cara, no crea nada', async () => {
    fs.rmSync(path.join(raiz, 'marca/fotos/kelin/1.png'));
    const { motor, visto } = motorFalso();
    const avisos: string[] = [];
    await fotosDelMolde({ id: 'prueba-dos', prep: prepararBrief(briefBase()), molde, medios: [], avisos, motor });
    expect(visto.crear).toHaveLength(0);
    expect(avisos[0]).toMatch(/no hay fotos suyas en Marca ni en el evento/);
  });
});
