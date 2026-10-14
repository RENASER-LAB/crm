import { describe, expect, it } from 'vitest';
import { Brief, referenciaModelo, Cuestionario, Evento, calificar, cuestionarioCorto, erroresBrief, eventoDesdeBrief, eventoPasado, normalizar, seccionesPosibles, sugerirSlug, telefonoE164, validarRespuesta, Marca, Embudo, Disparador, claveEtapa, embudoDelEvento, validarContraMarca, disparadoresPosibles, etiquetaDisparador, faltaParaDisparar, type LandingParaEtapas } from './index.ts';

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

describe('etapas del embudo', () => {
  const pago = { acceso: { tipo: 'pagado' }, planes: [{ id: 'general', nombre: 'General', precio: 97, link_pago: 'https://pay.hotmart.com/X1' }] };
  const evento = (seguimiento: object, cambios: object = {}) => Evento.parse({ evento: 'sar-oct-2026', campana: 'Sistema de Alto Rendimiento', seo: { titulo: 't', descripcion: 'd' }, sesiones: [sesion], acceso: { tipo: 'gratuito' }, ponentes: ['kelin'], registro: { modo: 'corto' }, seguimiento, ...cambios });
  it('la marca trae las de siempre y cada una va al Pixel con la palabra Etapa, el prefijo y su nombre', () => {
    const e = embudoDelEvento(evento({ prefijo_eventos: 'Sistema_Alto' }, pago), marca);
    expect(e.map(x => x.evento)).toEqual(['Etapa_Sistema_Alto_Entro', 'Etapa_Sistema_Alto_Vio_Ponentes', 'Etapa_Sistema_Alto_Vio_Precios',
      'Etapa_Sistema_Alto_Empezo_Formulario', 'Etapa_Sistema_Alto_Se_Registro', 'Etapa_Sistema_Alto_Toco_Pagar']);
    expect(e.map(x => x.orden)).toEqual([1, 2, 3, 4, 5, 6]);
    expect(e.length).toBeLessThan(8);
  });
  it('en un evento gratis no van los precios ni el pago de la marca; las propias van todas', () => {
    expect(embudoDelEvento(evento({ prefijo_eventos: 'Sistema_Alto' }), marca).map(x => [x.nombre, x.orden]))
      .toEqual([['Entró', 1], ['Vio ponentes', 2], ['Empezó formulario', 3], ['Se registró', 4]]);
    const propias = [{ nombre: 'Tocó pagar', disparador: 'clic:pago' }];
    expect(embudoDelEvento(evento({ embudo: propias }), marca).map(x => x.evento)).toEqual(['Etapa_Toco_Pagar']);
  });
  it('un evento puede tener las suyas', () => {
    const propias = [{ nombre: 'Vio el video', disparador: 'seccion:video' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }];
    expect(embudoDelEvento(evento({ prefijo_eventos: 'Crea_Reino', embudo: propias }), marca).map(x => [x.evento, x.disparador]))
      .toEqual([['Etapa_Crea_Reino_Vio_El_Video', 'seccion:video'], ['Etapa_Crea_Reino_Bajo_A_La_Mitad', 'bajo:50']]);
  });
  it('rechaza más de 7, nombres o disparadores repetidos y disparadores que no existen', () => {
    const una = (n: number) => ({ nombre: `Etapa ${n}`, disparador: `paso:${n}` });
    expect(Embudo.safeParse([1, 2, 3, 4, 5, 6, 7].map(una)).success).toBe(true);
    expect(Embudo.safeParse([1, 2, 3, 4, 5, 6, 7, 8].map(una)).success).toBe(false);
    expect(Embudo.safeParse([{ nombre: 'Vio precios', disparador: 'entro' }, { nombre: 'Vió precios', disparador: 'registro' }]).success).toBe(false);
    expect(Embudo.safeParse([{ nombre: 'A', disparador: 'entro' }, { nombre: 'B', disparador: 'entro' }]).success).toBe(false);
    for (const d of ['seccion:', 'bajo:30', 'clic:otro', 'paso:0', 'salio']) expect(Disparador.safeParse(d).success).toBe(false);
  });
  it('avisa si el nombre en el Pixel pasa de 50 caracteres', () => {
    const e = evento({ prefijo_eventos: 'Sistema_De_Alto_Rendimiento_Arequipa', embudo: [{ nombre: 'Empezó el formulario largo', disparador: 'formulario' }] });
    expect(validarContraMarca(e, marca).join()).toMatch(/pasa de 50 caracteres/);
    expect(claveEtapa('  Tocó   pagar! ')).toBe('Toco_Pagar');
  });
  it('dice cada disparador en palabras y por qué no se contaría en una landing', () => {
    expect(['entro', 'seccion:planes', 'seccion:mi-bloque', 'bajo:50', 'bajo:100', 'paso:2', 'clic:pago'].map(etiquetaDisparador)).toEqual([
      'Entra a la página', 'Ve las entradas y precios', 'Ve la sección «mi-bloque»', 'Baja el 50 % de la página', 'Llega al final de la página',
      'Termina el paso 2 del cuestionario', 'Toca pagar una entrada']);
    const l: LandingParaEtapas = { secciones: ['portada', 'ponentes', 'registro'], pasos: 3, filtro: true, conPago: false, whatsapp: false };
    expect(faltaParaDisparar('seccion:ponentes', l)).toBeNull();
    expect(faltaParaDisparar('seccion:planes', l)).toBe('la landing no tiene las entradas y precios');
    expect(faltaParaDisparar('clic:pago', l)).toMatch(/link de pago/);
    expect(faltaParaDisparar('clic:whatsapp', l)).toMatch(/WhatsApp/);
    expect(faltaParaDisparar('paso:2', l)).toBeNull();
    expect(faltaParaDisparar('paso:3', l)).toMatch(/no tiene paso 3 antes del último/);
    expect(faltaParaDisparar('paso:1', { ...l, pasos: 0 })).toMatch(/corto/);
    // Sin saber qué tiene (todavía no se armó), no se avisa por secciones ni por WhatsApp.
    expect(faltaParaDisparar('seccion:planes', { ...l, secciones: null, whatsapp: null })).toBeNull();
    expect(faltaParaDisparar('clic:whatsapp', { ...l, secciones: null, whatsapp: null })).toBeNull();
  });
  it('lo que se puede elegir: con la landing, sus secciones y sus pasos; sin ella, todo el kit', () => {
    const valores = (l: LandingParaEtapas | null) => disparadoresPosibles(l).map(d => d.valor);
    const corto = valores({ secciones: ['portada', 'registro', 'whatsapp_flotante'], pasos: 0, filtro: false, conPago: false, whatsapp: true });
    expect(corto.filter(d => d.startsWith('seccion:'))).toEqual(['seccion:portada', 'seccion:registro']);
    expect(corto.some(d => d.startsWith('paso:') || d === 'califico')).toBe(false);
    expect(corto).toContain('clic:pago');
    expect(valores({ secciones: [], pasos: 3, filtro: true, conPago: true, whatsapp: true }).filter(d => /^paso:|califico/.test(d))).toEqual(['paso:1', 'paso:2', 'califico']);
    const kit = valores(null);
    expect(kit[0]).toBe('entro');
    expect(kit).toContain('seccion:testimonios');
    for (const d of kit) expect(Disparador.safeParse(d).success).toBe(true);
  });
});
