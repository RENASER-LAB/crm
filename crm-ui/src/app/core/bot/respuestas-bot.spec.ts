import { describe, expect, it } from 'vitest';
import {
  BotonBot,
  RespuestaGuardar,
  agregarDisparadores,
  cuerpoRespuesta,
  largo,
  normalizar,
  respuestaVacia,
  saludoCon,
  validarMenu,
  validarRespuesta,
  vistaPrevia,
} from './respuestas-bot';

const boton = (titulo: string, extra: Partial<BotonBot> = {}): BotonBot => ({
  titulo,
  accion: 'MENU',
  destino: null,
  ...extra,
});

const respuesta = (extra: Partial<RespuestaGuardar> = {}): RespuestaGuardar => ({
  ...respuestaVacia(null),
  titulo: 'Precios',
  disparadores: ['precio'],
  texto: 'La entrada es libre.',
  ...extra,
});

describe('saludo con {nombre}', () => {
  it('con nombre pone un espacio y el primer nombre; sin nombre, nada', () => {
    const saludo = '¡Hola{nombre}! 👋 Soy el asistente de RENASER.';
    expect(saludoCon(saludo, 'Ana')).toBe('¡Hola Ana! 👋 Soy el asistente de RENASER.');
    expect(saludoCon(saludo, 'Ana María Pérez')).toBe('¡Hola Ana! 👋 Soy el asistente de RENASER.');
    expect(saludoCon(saludo, null)).toBe('¡Hola! 👋 Soy el asistente de RENASER.');
    expect(saludoCon(saludo, '  ')).toBe('¡Hola! 👋 Soy el asistente de RENASER.');
  });
});

describe('vista previa', () => {
  it('hasta 3 opciones son botones', () => {
    const v = vistaPrevia('Hola', [boton('A'), boton('B'), boton('C')]);
    expect(v.botones).toEqual(['A', 'B', 'C']);
    expect(v.lista).toEqual([]);
  });

  it('más de 3 van en la lista de «Ver opciones»', () => {
    const v = vistaPrevia('Hola', [boton('A'), boton('B'), boton('C'), boton('D')]);
    expect(v.botones).toEqual([]);
    expect(v.lista).toEqual(['A', 'B', 'C', 'D']);
  });
});

describe('palabras que activan', () => {
  it('separa por comas, sin vacíos ni repetidos por tildes o mayúsculas', () => {
    expect(agregarDisparadores(['Precio'], ' precio, ¿Cuánto cuesta? ,, cuanto  CUESTA, horario'))
      .toEqual(['Precio', '¿Cuánto cuesta?', 'horario']);
    expect(normalizar('¿Cuánto CUESTA?')).toBe('cuanto cuesta');
  });

  it('un emoji cuenta como un carácter, como en el backend', () => {
    expect(largo('📅 Próximos eventos')).toBe(18);
  });
});

describe('validar', () => {
  it('menú: saludo, entre 1 y 10 opciones, títulos de hasta 20 y sin repetir', () => {
    expect(validarMenu({ saludo: 'Hola', opciones: [boton('🙋 Hablar con alguien')] }, [])).toEqual([]);
    expect(validarMenu({ saludo: ' ', opciones: [] }, [])).toEqual([
      'Escribe el saludo.',
      'El menú necesita al menos una opción.',
    ]);
    const once = Array.from({ length: 11 }, (_, i) => boton(`Opción ${i}`));
    expect(validarMenu({ saludo: 'Hola', opciones: once }, [])).toContain('El menú lleva hasta 10 opciones.');
    expect(validarMenu({ saludo: 'Hola', opciones: [boton('Un texto demasiado largo')] }, [])[0]).toContain('hasta 20');
    expect(validarMenu({ saludo: 'Hola', opciones: [boton('Sí'), boton('si')] }, [])[0]).toContain('ya hay otro');
  });

  it('respuesta: título, al menos una palabra, mensaje de 1 a 1024 y hasta 3 botones', () => {
    expect(validarRespuesta(respuesta(), [], null)).toEqual([]);
    const errores = validarRespuesta(respuesta({ titulo: '', disparadores: [], texto: '' }), [], null);
    expect(errores).toEqual([
      'Ponle un título para reconocerla en la lista.',
      'Añade al menos una palabra que la active (ej.: precio).',
      'Escribe el mensaje que manda el bot.',
    ]);
    expect(validarRespuesta(respuesta({ texto: 'x'.repeat(1025) }), [], null)[0]).toContain('1024');
    expect(validarRespuesta(respuesta({ disparadores: ['x'.repeat(61)] }), [], null)[0]).toContain('hasta 60');
    const cuatro = [boton('A'), boton('B'), boton('C'), boton('D')];
    expect(validarRespuesta(respuesta({ botones: cuatro }), [], null)).toContain('Hasta 3 botones por respuesta.');
  });

  it('«Mostrar otra respuesta» necesita una que exista y que no sea ella misma', () => {
    const sinDestino = respuesta({ botones: [boton('Ver', { accion: 'RESPUESTA' })] });
    expect(validarRespuesta(sinDestino, [], null)).toEqual(['Botón 1: elige qué respuesta mostrar.']);
    const aSiMisma = respuesta({ botones: [boton('Ver', { accion: 'RESPUESTA', destino: 'r1' })] });
    expect(validarRespuesta(aSiMisma, [{ id: 'r1' }], 'r1')).toEqual(['Botón 1: no puede mostrar la misma respuesta.']);
    const aOtra = respuesta({ botones: [boton('Ver', { accion: 'RESPUESTA', destino: 'r2' })] });
    expect(validarRespuesta(aOtra, [{ id: 'r2' }], 'r1')).toEqual([]);
    expect(validarRespuesta(aOtra, [], 'r1')).toEqual(['Botón 1: la respuesta elegida ya no existe.']);
  });
});

describe('cuerpo para el servidor', () => {
  it('recorta, suma la palabra que quedó escrita y quita destinos que no valen', () => {
    const cuerpo = cuerpoRespuesta(
      respuesta({
        titulo: '  Precios ',
        texto: ' Libre \n',
        botones: [boton(' Menú ', { destino: 'r9' }), boton('Ver', { accion: 'RESPUESTA', destino: 'r2' })],
      }),
      'cuánto cuesta',
    );
    expect(cuerpo).toEqual({
      eventoId: null,
      titulo: 'Precios',
      disparadores: ['precio', 'cuánto cuesta'],
      texto: 'Libre',
      botones: [
        { titulo: 'Menú', accion: 'MENU', destino: null },
        { titulo: 'Ver', accion: 'RESPUESTA', destino: 'r2' },
      ],
      activo: true,
    });
  });
});

describe('entrada de flujo', () => {
  it('solo viaja en las de un evento y solo si el formulario la conoce', () => {
    const general = cuerpoRespuesta({ ...respuestaVacia(null), titulo: 'a', inicio: true });
    expect('inicio' in general).toBe(false);
    expect('inicio' in cuerpoRespuesta({ ...respuestaVacia('e1'), titulo: 'a' })).toBe(false);
    expect(cuerpoRespuesta({ ...respuestaVacia('e1'), titulo: 'a', inicio: true }).inicio).toBe(true);
    expect(cuerpoRespuesta({ ...respuestaVacia('e1'), titulo: 'a', inicio: false }).inicio).toBe(false);
  });
});
