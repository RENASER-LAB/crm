import { describe, expect, it } from 'vitest';
import {
  Kpis,
  atendidoPorElBot,
  duracion,
  etiquetaEstado,
  etiquetaMotivo,
  grafico,
  hoyEnLima,
  pasosDelEmbudo,
  porcentaje,
  rangoUltimos,
  restarDias,
  textoPorcentaje,
  tonoEstado,
} from './kpis';

describe('porcentajes', () => {
  it('redondea y no inventa un 0 % cuando no hay base', () => {
    expect(porcentaje(1, 3)).toBe(33);
    expect(porcentaje(2, 3)).toBe(67);
    expect(porcentaje(5, 0)).toBeNull();
    expect(textoPorcentaje(null)).toBe('—');
    expect(textoPorcentaje(40)).toBe('40 %');
  });

  it('resuelto por el bot es lo que no terminó pasando al equipo', () => {
    expect(atendidoPorElBot(2, 6)).toBe(67);
    expect(atendidoPorElBot(0, 6)).toBe(100);
    expect(atendidoPorElBot(9, 6)).toBe(0); // más fallbacks que textos: no baja de cero
    expect(atendidoPorElBot(0, 0)).toBeNull();
  });
});

describe('duracion', () => {
  it('se lee como lo diría una persona', () => {
    expect(duracion(null)).toBe('—');
    expect(duracion(42)).toBe('42 s');
    expect(duracion(90)).toBe('1 min 30 s');
    expect(duracion(120)).toBe('2 min');
    expect(duracion(3700)).toBe('1 h 1 min');
    expect(duracion(7200)).toBe('2 h');
  });
});

describe('fechas de Lima', () => {
  it('hoy es el de Lima aunque en UTC ya sea mañana', () => {
    // 02:00 UTC del 11 = 21:00 del 10 en Lima
    expect(hoyEnLima(new Date('2026-09-11T02:00:00Z'))).toBe('2026-09-10');
  });

  it('resta días cruzando meses y arma el rango con hoy incluido', () => {
    expect(restarDias('2026-03-01', 1)).toBe('2026-02-28');
    expect(rangoUltimos(30, '2026-09-24')).toEqual({ desde: '2026-08-26', hasta: '2026-09-24' });
    expect(rangoUltimos(1, '2026-09-24')).toEqual({ desde: '2026-09-24', hasta: '2026-09-24' });
  });
});

describe('pasosDelEmbudo', () => {
  const embudo: Kpis['embudo'] = {
    conversacionesIniciadas: 50,
    interesados: 20,
    inscritos: 25,
    inscritosPorCanal: [{ clave: 'LANDING', cantidad: 20 }, { clave: 'WHATSAPP', cantidad: 5 }],
    confirmados: 15,
    asistieron: 12,
  };

  it('convierte cada paso desde el anterior; inscritos, solo lo que vino por el chat', () => {
    const pasos = pasosDelEmbudo(embudo);
    expect(pasos.map((p) => p.valor)).toEqual([50, 20, 25, 15, 12]);
    expect(pasos.map((p) => p.conversion)).toEqual([null, 40, 25, 60, 80]);
    expect(pasos.map((p) => p.ancho)).toEqual([100, 40, 50, 30, 24]);
  });

  it('sin datos: barras vacías y sin porcentajes', () => {
    const pasos = pasosDelEmbudo({
      conversacionesIniciadas: 0, interesados: 0, inscritos: 0, inscritosPorCanal: [], confirmados: 0, asistieron: 0,
    });
    expect(pasos.every((p) => p.ancho === 0 && p.conversion === null)).toBe(true);
  });
});

describe('grafico', () => {
  it('barras de inscritos y línea de conversaciones en la misma escala', () => {
    const g = grafico(
      [
        { fecha: '2026-09-01', inscritos: 2, conversaciones: 4 },
        { fecha: '2026-09-02', inscritos: 0, conversaciones: 1 },
      ],
      200,
      100,
    );
    expect(g.max).toBe(4);
    expect(g.barras).toHaveLength(2);
    expect(g.barras[0]).toMatchObject({ x: 10, y: 50, ancho: 80, alto: 50, valor: 2 });
    expect(g.barras[1]).toMatchObject({ x: 110, alto: 0 });
    expect(g.linea).toBe('50,0 150,75');
  });

  it('una serie vacía o en cero no divide entre cero', () => {
    expect(grafico([]).linea).toBe('');
    const g = grafico([{ fecha: '2026-09-01', inscritos: 0, conversaciones: 0 }], 100, 100);
    expect(g.max).toBe(1);
    expect(g.barras[0].alto).toBe(0);
  });
});

describe('etiquetas', () => {
  it('traduce lo conocido y deja legible lo nuevo', () => {
    expect(etiquetaEstado('RECHAZADO')).toBe('Frenado por nuestras reglas');
    expect(etiquetaEstado('ALGO_NUEVO')).toBe('Algo nuevo');
    expect(etiquetaMotivo('TOPE_DIARIO')).toBe('Ya recibió los mensajes del día');
    expect(etiquetaMotivo('131049')).toBe('131049');
    expect(tonoEstado('READ')).toBe('ok');
    expect(tonoEstado('FAILED')).toBe('mal');
    expect(tonoEstado('PENDIENTE')).toBe('neutro');
  });
});
