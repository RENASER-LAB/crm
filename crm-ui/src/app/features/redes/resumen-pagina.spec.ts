import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ResumenPagina } from '../../core/redes/redes-api';
import { ResumenPaginaVista } from './resumen-pagina';

function resumenDePagina(extra: Partial<ResumenPagina> = {}): ResumenPagina {
  return {
    generadoEn: '2026-10-13T15:00:00Z',
    copia: false,
    pagina: { paginaId: '20000000000000001', nombre: 'Página de prueba uno', seguidores: 2360 },
    periodo: { dias: 7, desde: '2026-10-06T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
    indicadores: {
      visualizaciones: { actual: { valor: 12000 }, anterior: { valor: 10000 } },
      espectadores: { actual: { valor: 4100 }, anterior: { valor: 3900 } },
      interacciones: { actual: { valor: 900 }, anterior: { valor: 1000 } },
      visitas: { actual: { valor: 300 }, anterior: { valor: 300 } },
      clicsAcciones: { actual: { valor: 25 }, anterior: { valor: 20 } },
      reproducciones3s: { actual: { valor: 1500 }, anterior: { valor: 1000 } },
      tiempoVideo: { actual: { valor: 90_000 }, anterior: { valor: 60_000 } },
      seguidoresGanados: { actual: { valor: 12 }, anterior: { valor: 8 } },
      seguidoresPerdidos: { actual: { valor: 4 }, anterior: { valor: 2 } },
      seguidoresNeto: { actual: { valor: 8 }, anterior: { valor: 6 } },
    },
    serieVisualizaciones: [
      { fecha: '2026-10-11', valor: 1800 },
      { fecha: '2026-10-12', valor: 2400 },
    ],
    serieSeguidores: [
      { fecha: '2026-10-11', ganados: 0, perdidos: 3 },
      { fecha: '2026-10-12', ganados: 4, perdidos: 1 },
    ],
    reacciones: {
      partes: [
        { clave: 'like', valor: 120 },
        { clave: 'love', valor: 30 },
      ],
    },
    publico: {
      seguidoresFrenteAOtros: {
        partes: [
          { clave: 'seguidores', valor: 3000 },
          { clave: 'otros', valor: 9000 },
        ],
      },
      organicoFrenteAAnuncios: { motivo: 'FALLO_META', detalle: 'límite de uso' },
    },
    seguidoresPorPais: { partes: [{ clave: 'PE', valor: 1800 }] },
    avisos: [],
    ...extra,
  };
}

@Component({
  imports: [ResumenPaginaVista],
  template: `<app-resumen-pagina
    [resumen]="resumen()"
    [cargando]="cargando()"
    (verContenido)="vistas = vistas + 1"
  />`,
})
class Anfitrion {
  readonly resumen = signal(resumenDePagina());
  readonly cargando = signal(false);
  vistas = 0;
}

function montar(r: ResumenPagina = resumenDePagina()) {
  const f = TestBed.createComponent(Anfitrion);
  f.componentInstance.resumen.set(r);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const texto = (en: Element | null = el) => (en?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const tarjeta = (clave: string) => el.querySelector(`.indicadores li[data-clave="${clave}"]`)!;
  const panel = (titulo: string) =>
    [...el.querySelectorAll('section.panel')].find(
      (s) => s.querySelector('h2')?.textContent?.trim() === titulo,
    )!;
  return { f, el, texto, tarjeta, panel };
}

/** La pestaña Resumen con una página de Facebook (specs/008, T047). */
describe('ResumenPaginaVista', () => {
  it('los diez indicadores con su variación, y los perdidos que suben van marcados en rojo (escenario 1)', () => {
    const { el, texto, tarjeta } = montar();
    expect(el.querySelectorAll('.indicadores app-indicador')).toHaveLength(10);
    expect(texto(tarjeta('visualizaciones'))).toContain('12,000');
    expect(texto(tarjeta('visualizaciones'))).toContain('Sube 20%');
    expect(texto(tarjeta('interacciones'))).toContain('Baja 10%');
    expect(texto(tarjeta('tiempoVideo'))).toContain('1 min 30 s');
    expect(texto(tarjeta('seguidoresNeto'))).toContain('+8');
    expect(texto(tarjeta('seguidoresNeto'))).toContain('Sube 2 frente al periodo ant.');
    const perdidos = tarjeta('seguidoresPerdidos').querySelector('.variacion')!;
    expect(perdidos.getAttribute('data-direccion')).toBe('sube');
    expect(perdidos.hasAttribute('data-mejor-si-baja')).toBe(true);
    expect(
      tarjeta('seguidoresGanados').querySelector('.variacion')?.hasAttribute('data-mejor-si-baja'),
    ).toBe(false);
  });

  it('con 30 días, espectadores dice «No disponible para este periodo» y por qué; el resto se ve (escenario 2)', () => {
    const r = resumenDePagina({
      periodo: { dias: 30, desde: '2026-09-13T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
    });
    r.indicadores.espectadores = {
      actual: { motivo: 'PERIODO' },
      anterior: { motivo: 'PERIODO' },
    };
    const { texto, tarjeta } = montar(r);
    const espectadores = texto(tarjeta('espectadores'));
    expect(espectadores).toContain('No disponible para este periodo');
    expect(espectadores).toContain(
      'Meta solo da las personas distintas por día, por semana o por 28 días',
    );
    expect(tarjeta('espectadores').querySelector('.variacion')).toBeNull();
    expect(texto(tarjeta('visualizaciones'))).toContain('12,000');
  });

  it('una métrica que Meta no dio dice «No disponible» con su motivo, nunca 0, y el resto se ve (escenario 5)', () => {
    const r = resumenDePagina();
    r.indicadores.visitas = {
      actual: { motivo: 'FALLO_META', detalle: 'error 2' },
      anterior: { motivo: 'FALLO_META' },
    };
    delete r.indicadores.clicsAcciones;
    const { texto, tarjeta } = montar(r);
    expect(texto(tarjeta('visitas').querySelector('.valor'))).toBe('No disponible');
    expect(texto(tarjeta('visitas').querySelector('.detalle'))).toBe('Meta no la dio (error 2)');
    expect(texto(tarjeta('clicsAcciones'))).toContain('No disponible');
    expect(texto(tarjeta('clicsAcciones'))).not.toMatch(/\b0\b/);
    expect(texto(tarjeta('interacciones'))).toContain('900');
  });

  it('la serie de visualizaciones y la de seguidores, con su texto alternativo y sin depender del color', () => {
    const { el, texto, panel } = montar();
    const vis = panel('Visualizaciones por día');
    expect(texto(vis.querySelector('.cifra'))).toBe('2,400pico diario');
    expect(vis.querySelector('svg[role="img"]')?.getAttribute('aria-label')).toContain(
      'Visualizaciones por día: 2 días',
    );

    const seg = panel('Seguidores por día');
    expect(texto(seg.querySelector('.cifra small'))).toBe('seguidores hoy');
    expect(texto(seg.querySelector('.cifra'))).toContain('2,360');
    const svg = seg.querySelector('svg.seguidores')!;
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toContain('+12 ganados y −4 perdidos');
    // El 0 de los ganados del primer día no tiene columna.
    expect(svg.querySelectorAll('rect.ganados')).toHaveLength(1);
    expect(svg.querySelectorAll('rect.perdidos')).toHaveLength(2);
    expect([...seg.querySelectorAll('.leyenda li')].map((li) => texto(li))).toEqual([
      'Ganados: hacia arriba del 0',
      'Perdidos: hacia abajo del 0',
    ]);
    const celdas = (tr: Element) => [...tr.querySelectorAll('td')].map((td) => texto(td));
    expect([...seg.querySelectorAll('table tbody tr')].map(celdas)).toEqual([
      ['2026-10-11', '0', '3'],
      ['2026-10-12', '4', '1'],
    ]);
    expect(seg.querySelector('.nota')).toBeNull();
    expect(el.querySelector('app-grafico-linea table')).not.toBeNull();
  });

  it('un día sin cifra de seguidores no es 0: sale «—» en la tabla y se dice', () => {
    const { texto, panel } = montar(
      resumenDePagina({
        serieSeguidores: [
          { fecha: '2026-10-11', ganados: null, perdidos: null },
          { fecha: '2026-10-12', ganados: 4, perdidos: 1 },
        ],
      }),
    );
    const seg = panel('Seguidores por día');
    expect([...seg.querySelectorAll('tbody tr td')].slice(0, 3).map((td) => texto(td))).toEqual([
      '2026-10-11',
      '—',
      '—',
    ]);
    expect(texto(seg.querySelector('.nota'))).toBe(
      'Meta no dio los seguidores de un día: no tienen columna, y no quiere decir que fueran 0.',
    );
  });

  it('las reacciones por tipo en un donut, y sin reacciones lo dice sin dibujar nada', () => {
    const { f, texto, panel } = montar();
    const reac = () => panel('Reacciones por tipo');
    expect(texto(reac().querySelector('.leyenda'))).toContain('Me gusta 120 · 80%');
    expect(reac().querySelector('svg')?.getAttribute('aria-label')).toContain('150 reacciones');

    f.componentInstance.resumen.set(resumenDePagina({ reacciones: { partes: [] } }));
    f.detectChanges();
    expect(reac().querySelector('svg')).toBeNull();
    expect(texto(reac())).toContain('Sin reacciones en el periodo.');
  });

  it('el público con su reparto, y el que Meta no dio con su motivo', () => {
    const { texto, panel } = montar();
    const pub = panel('Público');
    expect(texto(pub)).toContain('Seguidores · 25%');
    expect(texto(pub)).toContain('3,000');
    expect(texto(pub.querySelector('[data-desglose="anuncios"]'))).toBe(
      'Meta no la dio (límite de uso)',
    );
  });

  it('seguidores por país vacíos: «Meta no da este dato para esta página», sin ningún país (escenario 6)', () => {
    const { texto, panel } = montar(resumenDePagina({ seguidoresPorPais: { motivo: 'SIN_DATO' } }));
    const pais = panel('Seguidores por país');
    expect(pais.querySelector('app-grafico-barras')).toBeNull();
    expect(texto(pais.querySelector('.nota'))).toContain('Meta no da este dato para esta página');

    const { panel: otro, texto: t2 } = montar();
    expect(t2(otro('Seguidores por país'))).toContain('Perú');
  });

  it('dice una vez lo que Business Suite enseña y la API no da (FR-033)', () => {
    const { el } = montar();
    const lineas = el.querySelectorAll('.fuera');
    expect(lineas).toHaveLength(1);
    expect(lineas[0].textContent).toContain('Business Suite enseña además el alcance');
  });

  it('sin la tarea «Estadísticas»: el aviso, los seguidores de hoy, ninguna cifra y el camino a Contenido (escenario 3)', () => {
    const { f, el, texto } = montar(
      resumenDePagina({
        indicadores: {},
        serieVisualizaciones: [],
        serieSeguidores: [],
        reacciones: { motivo: 'PERMISO' },
        publico: {},
        seguidoresPorPais: { motivo: 'PERMISO' },
        avisos: ['SIN_PERMISO_ESTADISTICAS'],
      }),
    );
    expect(el.querySelector('.indicadores')).toBeNull();
    expect(el.querySelector('svg')).toBeNull();
    const aviso = el.querySelector('.aviso')!;
    expect(aviso.getAttribute('role')).toBe('note');
    expect(texto(aviso)).toContain('no tiene la tarea «Estadísticas» (ANALYZE)');
    expect(texto(aviso)).toContain('el dueño asigna esa tarea al usuario del sistema');
    expect(texto()).toContain('La página tiene 2,360 seguidores hoy.');
    el.querySelector<HTMLButtonElement>('.sin-permiso button')!.click();
    expect(f.componentInstance.vistas).toBe(1);
  });

  it('mientras carga, las tarjetas en esqueleto y aria-busy', () => {
    const { f, el } = montar();
    f.componentInstance.cargando.set(true);
    f.detectChanges();
    expect(el.querySelector('.resumen')?.getAttribute('aria-busy')).toBe('true');
    expect(el.querySelectorAll('.indicadores .esqueleto')).toHaveLength(10);
  });
});
