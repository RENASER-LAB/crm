import { describe, expect, it } from 'vitest';
import { Brief, referenciaModelo, Cuestionario, Evento, calificar, cuestionarioCorto, erroresBrief, eventoDesdeBrief, eventoPasado, normalizar, seccionesPosibles, sugerirSlug, telefonoE164, validarRespuesta, Marca } from './index.ts';

const marca = Marca.parse({ ponentes: [{ id: 'kelin', nombre: 'Kelin Merma' }], privacidad: { texto: 'x' } });
const sesion = { id: 'aqp', ciudad: 'Arequipa', lugar: 'Teatro Fénix', fecha: '2099-11-14', hora_inicio: '18:00', hora_fin: '21:00' };
const cuestionario = Cuestionario.parse({
  titulo: 'Solicita tu acceso',
  pasos: [
    { titulo: 'Tus datos', preguntas: [{ id: 'nombre', tipo: 'nombre', etiqueta: 'Nombre' }, { id: 'telefono', tipo: 'whatsapp', etiqueta: 'WhatsApp' }] },
    { titulo: 'Compromiso', preguntas: [
      { id: 'imagen', tipo: 'opcion_unica', etiqueta: 'Imagen', opciones: [{ texto: 'Sí, autorizo' }, { texto: 'No autorizo', descalifica: true }] },
      { id: 'inversion', tipo: 'opcion_unica', etiqueta: 'Inversión', opciones: [{ texto: 'Sí', puntos: 3 }, { texto: 'Depende', puntos: 1 }] },
      { id: 'clave', tipo: 'palabra_clave', etiqueta: 'Escribe CONTESTARÉ', palabra: 'CONTESTARÉ' },
    ] },
  ],
  puntaje_minimo: 2,
});

describe('cuestionario', () => {
  it('exige nombre y WhatsApp en el paso 1', () => {
    expect(() => Cuestionario.parse({ titulo: 't', pasos: [{ titulo: 'p', preguntas: [{ id: 'nombre', tipo: 'nombre', etiqueta: 'n' }] }] })).toThrow(/paso 1/);
  });
  it('exige 2 opciones y la palabra de confirmación', () => {
    expect(() => Cuestionario.parse({ titulo: 't', pasos: [{ titulo: 'p', preguntas: [{ id: 'nombre', tipo: 'nombre', etiqueta: 'n' }, { id: 'telefono', tipo: 'whatsapp', etiqueta: 'w' }, { id: 'x', tipo: 'opcion_unica', etiqueta: 'x', opciones: [{ texto: 'a' }] }] }] })).toThrow(/2 opciones/);
  });
  it('califica con filtro, puntos y descarte', () => {
    expect(calificar(cuestionario, { imagen: 'Sí, autorizo', inversion: 'Sí' }, true)).toEqual({ calificado: true, puntaje: 3, descalificado_por: null });
    expect(calificar(cuestionario, { imagen: 'No autorizo', inversion: 'Sí' }, true).calificado).toBe(false);
    expect(calificar(cuestionario, { imagen: 'Sí, autorizo', inversion: 'Depende' }, true).calificado).toBe(false);
  });
  it('sin filtro, todo registro completo califica', () => {
    expect(calificar(cuestionario, { imagen: 'No autorizo', inversion: 'Depende' }, false).calificado).toBe(true);
  });
  it('valida respuestas en palabras simples', () => {
    const [nombre, tel] = cuestionario.pasos[0].preguntas;
    const clave = cuestionario.pasos[1].preguntas[2];
    expect(validarRespuesta(nombre, '')).toMatch(/obligatorio/);
    expect(validarRespuesta(tel, '987 654 32')).toMatch(/9 dígitos/);
    expect(validarRespuesta(tel, '+51 987 654 321')).toBeNull();
    expect(validarRespuesta(clave, ' contestare ')).toBeNull();
  });
  it('arma el cuestionario corto con sesión solo si hay varias', () => {
    expect(cuestionarioCorto(false).pasos[0].preguntas.map(p => p.tipo)).toEqual(['nombre', 'whatsapp']);
    expect(cuestionarioCorto(true).pasos[0].preguntas.map(p => p.tipo)).toContain('sesion');
  });
});

describe('evento y brief', () => {
  const brief = Brief.parse({ evento: 'alquimia-aqp-nov-2099', campana: 'Alquimia para Crear Riqueza', sesiones: [sesion], acceso: { tipo: 'gratuito', cupos: 30 }, ponentes: ['kelin'], registro: { modo: 'cuestionario', cuestionario }, variantes: ['landing', 'corta'] });
  it('evento.json sale del brief y valida', () => {
    const e = eventoDesdeBrief(brief);
    expect(Evento.parse(e).seo.titulo).toBe('Alquimia para Crear Riqueza');
    expect(e.registro.filtro).toBe(true);
  });
  it('rechaza variantes reservadas y eventos de pago sin entradas', () => {
    const base = eventoDesdeBrief(brief);
    expect(() => Evento.parse({ ...base, variantes: ['landing', 'gracias'] })).toThrow(/reservada/);
    expect(() => Evento.parse({ ...base, acceso: { tipo: 'pagado' } })).toThrow(/entrada/);
  });
  it('quita secciones sin datos y avisa', () => {
    const { secciones, avisos } = seccionesPosibles(brief, marca);
    expect(secciones).toContain('portada');
    expect(secciones).not.toContain('cifras');
    expect(secciones).not.toContain('galeria');
    expect(avisos.join(' ')).toMatch(/cifras/);
  });
  it('detecta fechas pasadas', () => {
    expect(erroresBrief(Brief.parse({ ...brief, sesiones: [{ ...sesion, fecha: '2020-01-01' }] }))).toHaveLength(1);
    expect(eventoPasado(eventoDesdeBrief(brief), Date.parse('2099-11-15T03:00:00Z'))).toBe(true);
    expect(eventoPasado(eventoDesdeBrief(brief), Date.parse('2099-11-15T01:00:00Z'))).toBe(false);
  });
});

describe('referencias', () => {
  const base = { evento: 'alquimia-aqp-nov-2099', campana: 'Alquimia', sesiones: [sesion], acceso: { tipo: 'gratuito' }, ponentes: ['kelin'], registro: { modo: 'corto' } };
  it('un string es inspiración y se normaliza a objeto', () => {
    const b = Brief.parse({ ...base, referencias: ['https://a.com', { url: 'https://b.com', modo: 'modelo' }] });
    expect(b.referencias).toEqual([{ url: 'https://a.com', modo: 'inspiracion' }, { url: 'https://b.com', modo: 'modelo' }]);
    expect(referenciaModelo(b.referencias)?.url).toBe('https://b.com');
  });
  it('sin modo es inspiración y sin molde no hay modelo', () => {
    const b = Brief.parse({ ...base, referencias: [{ url: 'https://a.com' }] });
    expect(b.referencias[0].modo).toBe('inspiracion');
    expect(referenciaModelo(b.referencias)).toBeNull();
  });
  it('rechaza más de un molde y links repetidos', () => {
    expect(() => Brief.parse({ ...base, referencias: [{ url: 'https://a.com', modo: 'modelo' }, { url: 'https://b.com', modo: 'modelo' }] })).toThrow(/Solo una referencia/);
    expect(() => Brief.parse({ ...base, referencias: ['https://a.com', { url: 'https://a.com', modo: 'modelo' }] })).toThrow(/repetida/);
  });
  it('un brief ya parseado vuelve a validar igual', () => {
    const b = Brief.parse({ ...base, referencias: ['https://a.com', { url: 'https://b.com', modo: 'modelo' }] });
    expect(Brief.parse(b).referencias).toEqual(b.referencias);
  });
});

describe('utilidades', () => {
  it('slug, normalizar y teléfono', () => {
    expect(sugerirSlug('Alquimia para Crear Riqueza', '2026-11-14')).toBe('alquimia-para-crear-riqueza-nov-2026');
    expect(normalizar('Contestaré ')).toBe('CONTESTARE');
    expect(telefonoE164('987 654 321')).toBe('51987654321');
  });
});

describe('ajustes del editor', () => {
  it('pinta CSS por página y dispositivo, con el tema para todas', async () => {
    const { Ajustes, ajustesCss } = await import('./index.ts');
    const a = Ajustes.parse({
      tema: { '--rn-primario': '#ff6a00' },
      reglas: [
        { id: 'a1', pagina: 'landing', selector: '[data-seccion="portada"] .titulo', propiedades: { 'font-size': '64px' } },
        { id: 'a2', pagina: 'landing', dispositivo: 'escritorio', selector: '[data-seccion="portada"] .titulo', propiedades: { 'font-size': '120px', color: '#fff' } },
        { id: 'a3', pagina: 'corta', dispositivo: 'celular', selector: '[data-seccion="metodo"]', propiedades: { display: 'none' } },
      ],
    });
    const css = ajustesCss(a, 'landing');
    expect(css).toContain(':root:root{--rn-primario:#ff6a00}');
    expect(css).toContain('[data-seccion="portada"] .titulo{font-size:64px !important}');
    expect(css).toContain('@media (min-width: 900px){');
    expect(css).not.toContain('metodo');
    expect(ajustesCss(a, 'corta')).toContain('@media (max-width: 899.98px){\n[data-seccion="metodo"]{display:none !important}');
  });

  it('no deja meter CSS peligroso ni propiedades fuera de la lista', async () => {
    const { Ajustes } = await import('./index.ts');
    const base = { id: 'x', pagina: 'landing', selector: '.a' };
    expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: { 'background-color': 'url(https://x.y/a.png)' } }] }).success).toBe(false);
    expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: { color: 'red;}body{display:none' } }] }).success).toBe(false);
    expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: { position: 'fixed' } }] }).success).toBe(false);
    expect(Ajustes.safeParse({ reglas: [{ ...base, selector: '.a{}</style>', propiedades: { color: 'red' } }] }).success).toBe(false);
    expect(Ajustes.safeParse({ reglas: [{ ...base, propiedades: {} }] }).success).toBe(false);
    expect(Ajustes.safeParse({ tema: { 'rn-primario': 'red' } }).success).toBe(false);
  });
});
