import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ResumenCuenta } from '../../core/redes/redes-api';
import { ResumenRedes } from './resumen-redes';
import {
  embudoDelResumen,
  formatosDelResumen,
  interaccionesDelResumen,
  reelsDelResumen,
  serieDelResumen,
  tarjetasDelResumen,
} from './resumen-redes-datos';

const BASE: ResumenCuenta = {
  generadoEn: '2026-10-10T15:00:00Z',
  copia: false,
  periodo: { dias: 30, desde: '2026-09-10T15:00:00Z', hasta: '2026-10-10T15:00:00Z' },
  cuenta: { igId: '1', usuario: 'cuenta.prueba.uno', seguidores: 2360, publicaciones: 148 },
  totales: {
    alcance: 10000,
    visualizaciones: 30000,
    cuentasQueInteractuaron: 680,
    interacciones: 2400,
    visitasPerfil: 500,
    clicsSitio: 40,
    meGusta: 1500,
    comentarios: 300,
    guardados: 200,
    compartidos: 100,
  },
  anterior: {
    alcance: 8000,
    visualizaciones: 30100,
    cuentasQueInteractuaron: 448,
    interacciones: 0,
    visitasPerfil: 500,
    clicsSitio: 40,
    guardados: 150,
    compartidos: 50,
  },
  crecimientoSeguidores: {
    nuevos: 48,
    seFueron: 12,
    neto: 36,
    nuevosPorDia: [
      { fecha: '2026-10-09', valor: 3 },
      { fecha: '2026-10-10', valor: 5 },
    ],
  },
  serieAlcance: [{ fecha: '2026-10-10', valor: 410 }],
  alcancePorFormato: [
    { tipo: 'REEL', valor: 6000 },
    { tipo: 'POST', valor: 4000 },
  ],
  publicaciones: [
    {
      id: 'a',
      tipo: 'REEL',
      texto: 'Reel nuevo',
      publicadaEn: '2026-10-08T15:00:00Z',
      segundosMedios: 9.1,
      enlace: 'https://i/a',
    },
    { id: 'b', tipo: 'POST', texto: 'Post', publicadaEn: '2026-10-07T15:00:00Z' },
    {
      id: 'c',
      tipo: 'REEL',
      texto: 'Reel viejo',
      publicadaEn: '2026-10-01T04:30:00Z',
      segundosMedios: 6.4,
    },
  ],
  conversaciones: { cantidad: 23 },
};

/** Los cálculos del Resumen (specs/006, T018), con las cuentas del tablero de partida. */
describe('tarjetasDelResumen', () => {
  const porClave = (r: ResumenCuenta) =>
    Object.fromEntries(tarjetasDelResumen(r).map((t) => [t.clave, t]));

  it('son diez, en el orden del tablero, con su variación frente al periodo anterior', () => {
    const t = tarjetasDelResumen(BASE);
    expect(t.map((x) => x.etiqueta)).toEqual([
      'Alcance',
      'Visualizaciones',
      'Interacción',
      'Interacciones',
      'Seguidores',
      'Visitas al perfil',
      'Clics al enlace',
      'CTR de la bio',
      'Conversaciones por DM',
      'Guardados y compartidos',
    ]);
    const k = porClave(BASE);
    expect(k['alcance']).toMatchObject({
      valor: '10,000',
      variacion: { direccion: 'sube', texto: '25%' },
    });
    expect(k['visualizaciones'].variacion).toEqual({ direccion: 'igual', texto: '= periodo ant.' });
    expect(k['interacciones'].variacion).toEqual({ direccion: 'sube', texto: 'nuevo' });
    expect(k['guardados']).toMatchObject({
      valor: '300',
      variacion: { direccion: 'sube', texto: '50%' },
    });
  });

  it('interacción y CTR son proporciones, con su variación en puntos', () => {
    const k = porClave(BASE);
    expect(k['interaccion']).toMatchObject({
      valor: '6.8%',
      detalle: '680 cuentas interactuaron',
      variacion: { direccion: 'sube', texto: '1.2 pp' },
    });
    expect(k['ctr']).toMatchObject({ valor: '8%', variacion: { direccion: 'igual' } });
  });

  it('seguidores: el neto con nuevos y los que se fueron; sin crecimiento, los seguidores y por qué', () => {
    expect(porClave(BASE)['seguidores']).toMatchObject({
      valor: '+36',
      detalle: '+48 nuevos · −12 se fueron',
    });
    const pequena = porClave({
      ...BASE,
      crecimientoSeguidores: undefined,
      cuenta: { igId: '2', seguidores: 74 },
    });
    expect(pequena['seguidores']).toMatchObject({
      valor: '74',
      detalle: 'Crecimiento disponible desde 100 seguidores',
    });
  });

  it('nada se inventa: sin el dato, «—», «No disponible» y sin variación (FR-012)', () => {
    const k = porClave({
      ...BASE,
      totales: {},
      anterior: undefined,
      conversaciones: { motivo: 'Meta no respondió.' },
    });
    expect(k['alcance']).toMatchObject({ valor: '—', variacion: null });
    expect(k['interaccion'].valor).toBe('—');
    expect(k['ctr'].valor).toBe('—');
    expect(k['dm']).toMatchObject({ noDisponible: true, detalle: 'Meta no respondió.' });
    expect(k['guardados'].noDisponible).toBe(true);
  });
});

describe('gráficos del Resumen', () => {
  it('la serie son los seguidores nuevos si los hay; si no, el alcance con su pico', () => {
    expect(serieDelResumen(BASE)).toMatchObject({
      titulo: 'Seguidores nuevos por día',
      cifra: '+8',
    });
    const sin = serieDelResumen({ ...BASE, crecimientoSeguidores: undefined });
    expect(sin).toMatchObject({ titulo: 'Alcance diario', cifra: '410', pie: 'pico diario' });
  });

  it('el embudo llega a las conversaciones y deja Agendas y Ventas pendientes', () => {
    const e = embudoDelResumen(BASE);
    expect(e.map((f) => f.etiqueta)).toEqual([
      'Alcance',
      'Visitas al perfil',
      'Clics al enlace',
      'Conversaciones por DM',
      'Agendas',
      'Ventas',
    ]);
    expect(e.filter((f) => f.pendiente).map((f) => f.etiqueta)).toEqual(['Agendas', 'Ventas']);
  });

  it('interacciones con su nombre; formatos traducidos y el aviso de anuncios solo por encima del 60 %', () => {
    expect(interaccionesDelResumen(BASE.totales)[0]).toEqual({ etiqueta: 'Me gusta', valor: 1500 });
    expect(formatosDelResumen(BASE)).toEqual({
      filas: [
        { etiqueta: 'Reels', valor: 6000 },
        { etiqueta: 'Posts', valor: 4000 },
      ],
      aviso: null,
    });
    const conAnuncios = formatosDelResumen({
      ...BASE,
      alcancePorFormato: [
        { tipo: 'AD', valor: 7000 },
        { tipo: 'REEL', valor: 3000 },
      ],
    });
    expect(conAnuncios.aviso).toBe(
      'El 70% del alcance vino de anuncios. El alcance orgánico del periodo fue de 3,000 cuentas.',
    );
  });

  it('los reels con tiempo, del más viejo al más nuevo, con el día de Lima', () => {
    expect(reelsDelResumen(BASE)).toEqual([
      { etiqueta: '30/09', valor: 6.4, titulo: 'Reel viejo', enlace: undefined },
      { etiqueta: '08/10', valor: 9.1, titulo: 'Reel nuevo', enlace: 'https://i/a' },
    ]);
  });
});

@Component({
  imports: [ResumenRedes],
  template: `<app-resumen-redes [resumen]="resumen()" />`,
})
class Anfitrion {
  readonly resumen = signal<ResumenCuenta>(BASE);
}

describe('ResumenRedes', () => {
  it('pinta los diez indicadores, los cuatro gráficos y los datos de venta pendientes', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelectorAll('app-indicador')).toHaveLength(10);
    expect(el.querySelector('app-grafico-linea svg')).not.toBeNull();
    expect(el.querySelectorAll('app-grafico-barras')).toHaveLength(2);
    expect(el.querySelector('app-grafico-donut svg')).not.toBeNull();
    expect(el.querySelector('app-grafico-columnas svg')).not.toBeNull();
    expect(el.querySelector('#t-serie')?.textContent).toBe('Seguidores nuevos por día');
    expect(el.textContent).toContain('Instagram no los entrega');
  });
});
