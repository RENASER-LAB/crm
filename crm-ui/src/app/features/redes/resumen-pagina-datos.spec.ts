import { describe, expect, it } from 'vitest';
import { ResumenPagina } from '../../core/redes/redes-api';
import {
  ESPECTADORES_SOLO_7_DIAS,
  conSigno,
  geometriaSeguidores,
  paisesDePagina,
  publicoDePagina,
  reaccionesDePagina,
  seguidoresHoy,
  serieDeSeguidores,
  serieDeVisualizaciones,
  sinEstadisticas,
  tarjetasDePagina,
  variacionAbsoluta,
} from './resumen-pagina-datos';

/** Un resumen de 7 días con todo, como el de «Página de prueba uno» del falso. */
function resumenDePagina(extra: Partial<ResumenPagina> = {}): ResumenPagina {
  return {
    generadoEn: '2026-10-13T15:00:00Z',
    copia: false,
    pagina: { paginaId: '20000000000000001', nombre: 'Página de prueba uno', seguidores: 2360 },
    periodo: { dias: 7, desde: '2026-10-06T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
    indicadores: {
      visualizaciones: { actual: { valor: 12000 }, anterior: { valor: 10000 } },
      espectadores: { actual: { valor: 4100 }, anterior: { valor: 4100 } },
      interacciones: { actual: { valor: 900 }, anterior: { valor: 0 } },
      visitas: { actual: { valor: 300 }, anterior: { valor: 400 } },
      clicsAcciones: { actual: { valor: 25 }, anterior: { motivo: 'FALLO_META' } },
      reproducciones3s: { actual: { valor: 1500 }, anterior: { valor: 1000 } },
      tiempoVideo: { actual: { valor: 7_500_000 }, anterior: { valor: 6_000_000 } },
      seguidoresGanados: { actual: { valor: 12 }, anterior: { valor: 8 } },
      seguidoresPerdidos: { actual: { valor: 4 }, anterior: { valor: 2 } },
      seguidoresNeto: { actual: { valor: 8 }, anterior: { valor: 6 } },
    },
    serieVisualizaciones: [
      { fecha: '2026-10-12', valor: 2400 },
      { fecha: '2026-10-11', valor: 1800 },
    ],
    serieSeguidores: [
      { fecha: '2026-10-12', ganados: 4, perdidos: 1 },
      { fecha: '2026-10-11', ganados: 0, perdidos: 3 },
    ],
    reacciones: {
      partes: [
        { clave: 'love', valor: 30 },
        { clave: 'like', valor: 120 },
      ],
    },
    publico: {
      seguidoresFrenteAOtros: {
        partes: [
          { clave: 'otros', valor: 9000 },
          { clave: 'seguidores', valor: 3000 },
        ],
      },
      organicoFrenteAAnuncios: {
        partes: [
          { clave: 'organico', valor: 12000 },
          { clave: 'anuncios', valor: 0 },
        ],
      },
    },
    seguidoresPorPais: {
      partes: [
        { clave: 'PE', valor: 1800 },
        { clave: 'MX', valor: 90 },
      ],
    },
    avisos: [],
    ...extra,
  };
}

const porClave = (r: ResumenPagina) =>
  Object.fromEntries(tarjetasDePagina(r).map((t) => [t.clave, t]));

/** Los cálculos del Resumen de una página (specs/008, T046). */
describe('tarjetasDePagina', () => {
  it('los diez indicadores de FR-028, en dos filas de cinco', () => {
    expect(tarjetasDePagina(resumenDePagina()).map((t) => t.etiqueta)).toEqual([
      'Visualizaciones',
      'Espectadores',
      'Interacciones',
      'Visitas a la página',
      'Clics en botones y contacto',
      'Reproducciones de 3 s',
      'Tiempo de video visto',
      'Seguidores ganados',
      'Seguidores perdidos',
      'Neto de seguidores',
    ]);
  });

  it('cada uno con su valor y su variación frente al periodo anterior (FR-027)', () => {
    const t = porClave(resumenDePagina());
    expect(t['visualizaciones']).toMatchObject({
      valor: '12,000',
      variacion: { direccion: 'sube', texto: '20%' },
      noDisponible: false,
    });
    expect(t['espectadores'].variacion).toEqual({ direccion: 'igual', texto: '= periodo ant.' });
    expect(t['interacciones'].variacion).toEqual({ direccion: 'sube', texto: 'nuevo' });
    expect(t['visitas'].variacion).toEqual({ direccion: 'baja', texto: '25%' });
    expect(t['tiempoVideo'].valor).toBe('2 h 5 min');
    expect(t['tiempoVideo'].variacion).toEqual({ direccion: 'sube', texto: '25%' });
  });

  it('sin la cifra del periodo anterior, sin variación, y se dice (nunca una inventada)', () => {
    const clics = porClave(resumenDePagina())['clicsAcciones'];
    expect(clics.valor).toBe('25');
    expect(clics.variacion).toBeNull();
    expect(clics.detalle).toContain('sin el periodo anterior para comparar');
  });

  it('los perdidos: que suban es malo; el neto lleva signo y su variación va en seguidores', () => {
    const t = porClave(resumenDePagina());
    expect(t['seguidoresPerdidos'].mejorSiBaja).toBe(true);
    expect(t['seguidoresGanados'].mejorSiBaja).toBe(false);
    expect(t['seguidoresNeto']).toMatchObject({
      valor: '+8',
      variacion: { direccion: 'sube', texto: '2 frente al periodo ant.' },
      detalle: 'Ganados menos perdidos · periodo anterior: +6',
      tono: 2,
    });

    const negativo = porClave(
      resumenDePagina({
        indicadores: {
          seguidoresNeto: { actual: { valor: -3 }, anterior: { valor: -5 } },
        },
      }),
    )['seguidoresNeto'];
    expect(negativo.valor).toBe('−3');
    expect(negativo.tono).toBe(5);
    // De −5 a −3 el neto mejora: sube 2, no «baja 40 %».
    expect(negativo.variacion).toEqual({ direccion: 'sube', texto: '2 frente al periodo ant.' });
  });

  it('espectadores con 14 o 30 días: «No disponible para este periodo», con la explicación (FR-029)', () => {
    const t = porClave(
      resumenDePagina({
        periodo: { dias: 30, desde: '2026-09-13T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
        indicadores: {
          espectadores: { actual: { motivo: 'PERIODO' }, anterior: { motivo: 'PERIODO' } },
        },
      }),
    )['espectadores'];
    expect(t.noDisponible).toBe(true);
    expect(t.variacion).toBeNull();
    expect(t.detalle).toBe(ESPECTADORES_SOLO_7_DIAS);
    expect(t.detalle).toContain('No disponible para este periodo');
    expect(t.detalle).toContain('por día, por semana o por 28 días');
  });

  it('una cifra que Meta no dio dice su motivo, y una que no llegó, «Meta no la dio»; nunca 0', () => {
    const t = porClave(
      resumenDePagina({
        indicadores: {
          visualizaciones: {
            actual: { motivo: 'FALLO_META', detalle: 'límite de uso' },
            anterior: { valor: 10 },
          },
        },
      }),
    );
    expect(t['visualizaciones']).toMatchObject({
      noDisponible: true,
      detalle: 'Meta no la dio (límite de uso)',
      variacion: null,
    });
    expect(t['visitas']).toMatchObject({ noDisponible: true, detalle: 'Meta no la dio' });
    expect(Object.values(t).some((x) => x.noDisponible && x.valor === '0')).toBe(false);
  });
});

describe('las ayudas del resumen de una página', () => {
  it('el signo del neto y su variación en seguidores', () => {
    expect([conSigno(5), conSigno(-1200), conSigno(0), conSigno(null)]).toEqual([
      '+5',
      '−1,200',
      '0',
      '—',
    ]);
    expect(variacionAbsoluta(3, 3)).toEqual({ direccion: 'igual', texto: '= periodo ant.' });
    expect(variacionAbsoluta(-2, 4)).toEqual({
      direccion: 'baja',
      texto: '6 frente al periodo ant.',
    });
    expect(variacionAbsoluta(3, null)).toBeNull();
  });

  it('los seguidores de hoy, sin variación, y el aviso sin «Estadísticas»', () => {
    expect(seguidoresHoy(resumenDePagina())).toBe('2,360 seguidores hoy');
    expect(seguidoresHoy(resumenDePagina({ pagina: { paginaId: '1', seguidores: 1 } }))).toBe(
      '1 seguidor hoy',
    );
    expect(seguidoresHoy(resumenDePagina({ pagina: { paginaId: '1', seguidores: null } }))).toBe(
      null,
    );
    expect(sinEstadisticas(resumenDePagina())).toBe(false);
    expect(sinEstadisticas(resumenDePagina({ avisos: ['SIN_PERMISO_ESTADISTICAS'] }))).toBe(true);
  });
});

describe('serieDeVisualizaciones', () => {
  it('los días en orden y el pico diario', () => {
    const s = serieDeVisualizaciones(resumenDePagina());
    expect(s.puntos.map((p) => p.fecha)).toEqual(['2026-10-11', '2026-10-12']);
    expect(s.cifra).toBe('2,400');
  });

  it('sin días, el motivo del indicador; nunca una línea en cero', () => {
    const s = serieDeVisualizaciones(
      resumenDePagina({
        serieVisualizaciones: [],
        indicadores: {
          visualizaciones: { actual: { motivo: 'FALLO_META' }, anterior: { motivo: 'FALLO_META' } },
        },
      }),
    );
    expect(s.puntos).toEqual([]);
    expect(s.cifra).toBe('—');
    expect(s.vacio).toBe('Meta no la dio');
    expect(serieDeVisualizaciones(resumenDePagina({ serieVisualizaciones: [] })).vacio).toBe(
      'Meta no dio los días de este periodo.',
    );
  });
});

describe('serieDeSeguidores', () => {
  it('con cifras pequeñas el eje va de 1 en 1, sin repetir marcas', () => {
    const g = geometriaSeguidores([
      { fecha: '2026-10-11', ganados: 1, perdidos: 0 },
      { fecha: '2026-10-12', ganados: 0, perdidos: 1 },
    ])!;
    // Una marca por valor y lado: «0», «1» arriba y «1» abajo; nunca «1, 1» del mismo lado.
    const arriba = g.lineas.filter((l) => l.y < g.eje).map((l) => l.texto);
    const abajo = g.lineas.filter((l) => l.y > g.eje).map((l) => l.texto);
    expect(arriba).toEqual(['1']);
    expect(abajo).toEqual(['1']);
  });

  it('ganados hacia arriba y perdidos hacia abajo del mismo cero, con la misma escala', () => {
    const g = geometriaSeguidores([
      { fecha: '2026-10-11', ganados: 4, perdidos: 2 },
      { fecha: '2026-10-12', ganados: 0, perdidos: null },
    ])!;
    const [uno, dos] = g.columnas;
    expect(uno.ganados!.y + uno.ganados!.alto).toBeCloseTo(g.eje);
    expect(uno.perdidos!.y).toBe(g.eje);
    expect(uno.ganados!.alto).toBeCloseTo(uno.perdidos!.alto * 2);
    // Un 0 no tiene columna; un día que Meta no dio, tampoco (y se dice aparte).
    expect(dos.ganados).toBeNull();
    expect(dos.perdidos).toBeNull();
    expect(g.lineas[0]).toEqual({ y: g.eje, texto: '0' });
    expect(g.marcas.map((m) => [m.texto, m.ancla])).toEqual([
      ['11/10', 'start'],
      ['12/10', 'end'],
    ]);
    expect(geometriaSeguidores([])).toBeNull();
    expect(
      geometriaSeguidores([{ fecha: '2026-10-11', ganados: null, perdidos: null }]),
    ).toBeNull();
  });

  it('la tabla para el lector de pantalla, el resumen y los días sin dato', () => {
    const s = serieDeSeguidores(
      resumenDePagina({
        serieSeguidores: [
          { fecha: '2026-10-12', ganados: 4, perdidos: null },
          { fecha: '2026-10-11', ganados: 0, perdidos: 3 },
        ],
      }),
    );
    expect(s.filas).toEqual([
      { fecha: '2026-10-11', dia: '11/10', ganados: '0', perdidos: '3' },
      { fecha: '2026-10-12', dia: '12/10', ganados: '4', perdidos: '—' },
    ]);
    expect(s.diasSinDato).toBe(1);
    expect(s.resumen).toContain('2 días: +12 ganados y −4 perdidos');
    expect(s.resumen).toContain('hacia arriba');
  });

  it('sin días, el motivo de los ganados', () => {
    const s = serieDeSeguidores(
      resumenDePagina({
        serieSeguidores: [],
        indicadores: {
          seguidoresGanados: {
            actual: { motivo: 'FALLO_META', detalle: 'error 2' },
            anterior: { motivo: 'FALLO_META' },
          },
        },
      }),
    );
    expect(s.geometria).toBeNull();
    expect(s.vacio).toBe('Meta no la dio (error 2)');
    expect(s.resumen).toContain('sin dato ganados');
  });
});

describe('reaccionesDePagina', () => {
  it('por tipo, de mayor a menor, con su nombre en español (FR-031)', () => {
    expect(reaccionesDePagina(resumenDePagina())).toEqual({
      partes: [
        { etiqueta: 'Me gusta', valor: 120 },
        { etiqueta: 'Me encanta', valor: 30 },
      ],
      nota: null,
    });
  });

  it('`{}` todo el periodo es que no hubo reacciones: sin nota, y el donut lo dice', () => {
    expect(reaccionesDePagina(resumenDePagina({ reacciones: { partes: [] } }))).toEqual({
      partes: [],
      nota: null,
    });
  });

  it('con motivo, la nota y ninguna parte', () => {
    expect(
      reaccionesDePagina(resumenDePagina({ reacciones: { motivo: 'FALLO_META', detalle: 'x' } })),
    ).toEqual({ partes: [], nota: 'Meta no la dio (x)' });
  });
});

describe('publicoDePagina', () => {
  it('las dos partes en su orden, con el porcentaje en la etiqueta', () => {
    const [seguidores, anuncios] = publicoDePagina(resumenDePagina());
    expect(seguidores.filas).toEqual([
      { etiqueta: 'Seguidores · 25%', valor: 3000, tono: 1 },
      { etiqueta: 'Otras personas · 75%', valor: 9000, tono: 2 },
    ]);
    expect(seguidores.nota).toBeNull();
    expect(anuncios.filas.map((f) => f.etiqueta)).toEqual(['Orgánicas · 100%', 'Anuncios · 0%']);
  });

  it('una parte que falta no es 0: sin barra ni porcentajes, y se dice', () => {
    const [, anuncios] = publicoDePagina(
      resumenDePagina({
        publico: { organicoFrenteAAnuncios: { partes: [{ clave: 'organico', valor: 500 }] } },
      }),
    );
    expect(anuncios.filas).toEqual([{ etiqueta: 'Orgánicas', valor: 500, tono: 1 }]);
    expect(anuncios.nota).toBe('Meta no dio «Anuncios»: no se calcula el reparto.');
  });

  it('sin partes, el motivo; sin el desglose, «Meta no la dio»', () => {
    const [seguidores, anuncios] = publicoDePagina(
      resumenDePagina({ publico: { seguidoresFrenteAOtros: { motivo: 'PERMISO' } } }),
    );
    expect(seguidores).toMatchObject({ filas: [], nota: 'Falta un permiso' });
    expect(anuncios).toMatchObject({ filas: [], nota: 'Meta no la dio' });
  });
});

describe('paisesDePagina', () => {
  it('los primeros, con el nombre del país en español', () => {
    const p = paisesDePagina(resumenDePagina());
    expect(p.filas).toEqual([
      { etiqueta: 'Perú', valor: 1800, tono: 1 },
      { etiqueta: 'México', valor: 90, tono: 1 },
    ]);
    expect(p.nota).toBeNull();
  });

  it('como mucho diez', () => {
    const partes = Array.from({ length: 12 }, (_, i) => ({ clave: `X${i}`, valor: 100 - i }));
    expect(paisesDePagina(resumenDePagina({ seguidoresPorPais: { partes } })).filas).toHaveLength(
      10,
    );
  });

  it('vacío en Meta: «Meta no da este dato para esta página», sin inventar ningún país (FR-032)', () => {
    const p = paisesDePagina(resumenDePagina({ seguidoresPorPais: { motivo: 'SIN_DATO' } }));
    expect(p.filas).toEqual([]);
    expect(p.nota).toBe(
      'Meta no da este dato para esta página. Meta lo da a partir de 100 seguidores.',
    );
    expect(
      paisesDePagina(resumenDePagina({ seguidoresPorPais: { motivo: 'FALLO_META' } })).nota,
    ).toBe('Meta no la dio');
  });
});
