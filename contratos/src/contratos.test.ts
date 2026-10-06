import { describe, expect, it } from 'vitest';
import { Brief, Cuestionario, Evento, calificar, cuestionarioCorto, erroresBrief, eventoDesdeBrief, eventoPasado, normalizar, seccionesPosibles, sugerirSlug, telefonoE164, validarRespuesta, Marca } from './index.ts';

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

describe('utilidades', () => {
  it('slug, normalizar y teléfono', () => {
    expect(sugerirSlug('Alquimia para Crear Riqueza', '2026-11-14')).toBe('alquimia-para-crear-riqueza-nov-2026');
    expect(normalizar('Contestaré ')).toBe('CONTESTARE');
    expect(telefonoE164('987 654 321')).toBe('51987654321');
  });
});
