import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ResumenTiktok } from '../../core/redes/tiktok-api';
import { ResumenTiktokVista } from './resumen-tiktok';
import {
  RAZON_NO_DISPONIBLE,
  cambioDeCifra,
  lineaDelCambio,
  notaDeEvolucion,
  serieTiktok,
  tarjetasTiktok,
} from './resumen-tiktok-datos';

const TODOS = ['ALCANCE', 'TIEMPO_DE_VISIONADO', 'FUENTES_DE_TRAFICO', 'AUDIENCIA'] as const;

function resumen(extra: Partial<ResumenTiktok> = {}): ResumenTiktok {
  return {
    periodo: { dias: 7, desde: '2026-10-06', hasta: '2026-10-13' },
    cuenta: { usuario: 'renaser_demo', nombre: 'Renaser demo' },
    ahora: { seguidores: 45210, seguidos: 120, meGusta: 1_250_000, videos: 811 },
    cambio: {
      desdeFecha: '2026-10-07',
      cifras: { seguidores: 85, seguidos: 0, meGusta: 3200, videos: -1 },
    },
    datosDesde: '2026-09-20',
    serieSeguidores: [
      { fecha: '2026-10-07', valor: 45125 },
      { fecha: '2026-10-08', valor: 45150 },
      { fecha: '2026-10-10', valor: 45190 },
      { fecha: '2026-10-13', valor: 45210 },
    ],
    noDisponibles: [...TODOS],
    generadoEn: '2026-10-13T15:00:00Z',
    copia: false,
    ...extra,
  };
}

/** Los cálculos del Resumen de TikTok (specs/007, T041). */
describe('resumen-tiktok-datos', () => {
  it('el cambio va en unidades, con la fecha de la primera foto; sin uno de los dos, nada', () => {
    expect(cambioDeCifra(45210, 85, '2026-10-07')).toEqual({
      direccion: 'sube',
      texto: '85 desde el 07/10',
    });
    expect(cambioDeCifra(811, -1, '2026-10-07')).toEqual({
      direccion: 'baja',
      texto: '1 desde el 07/10',
    });
    expect(cambioDeCifra(120, 0, '2026-10-07')?.texto).toBe('Sin cambios desde el 07/10');
    expect(cambioDeCifra(undefined, 85, '2026-10-07')).toBeNull();
    expect(cambioDeCifra(45210, undefined, '2026-10-07')).toBeNull();
    expect(cambioDeCifra(45210, 85, undefined)).toBeNull();
  });

  it('las cuatro cifras de ahora; una que TikTok no dio es «—» y sin cambio no hay flecha', () => {
    const t = tarjetasTiktok(resumen({ ahora: { seguidores: 45210 }, cambio: undefined }));
    expect(t.map((x) => [x.etiqueta, x.valor])).toEqual([
      ['Seguidores', '45,210'],
      ['Seguidos', '—'],
      ['«Me gusta» totales', '—'],
      ['Vídeos', '—'],
    ]);
    expect(t.every((x) => x.variacion === null)).toBe(true);
  });

  it('la serie solo trae los días con foto; con menos de dos, la nota en vez de la gráfica', () => {
    expect(serieTiktok(resumen()).puntos).toHaveLength(4);
    expect(serieTiktok(resumen()).nota).toBeNull();

    // Recién conectada: una foto, la de hoy.
    const hoy = resumen({
      cambio: undefined,
      datosDesde: '2026-10-13',
      serieSeguidores: [{ fecha: '2026-10-13', valor: 45210 }],
    });
    expect(serieTiktok(hoy).nota).toContain('La evolución se verá a partir de mañana');
    expect(lineaDelCambio(hoy)).toContain('La evolución se verá a partir de mañana');

    // Hay fotos de antes, pero no dos en el periodo: dice desde cuándo.
    const viejas = resumen({ cambio: undefined, serieSeguidores: [] });
    expect(notaDeEvolucion(viejas)).toBe(
      'Hay fotos diarias desde el 20/09/2026, pero en este periodo todavía no hay dos días con foto para comparar.',
    );
    expect(lineaDelCambio(resumen())).toBe(
      'El cambio se mide contra la primera foto del periodo, del 07/10/2026.',
    );
  });
});

@Component({
  imports: [ResumenTiktokVista],
  template: `<app-resumen-tiktok [resumen]="r()" />`,
})
class Anfitrion {
  readonly r = signal(resumen());
}

describe('ResumenTiktokVista', () => {
  function montar(r: ResumenTiktok = resumen()) {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.r.set(r);
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('enseña las cuatro cifras con su cambio y la gráfica de seguidores con el hueco', () => {
    const el = montar();
    const tarjeta = (clave: string) =>
      (el.querySelector(`[data-clave="${clave}"]`)?.textContent ?? '').replace(/\s+/g, ' ');
    expect(tarjeta('seguidores')).toContain('45,210');
    expect(tarjeta('seguidores')).toContain('Sube 85 desde el 07/10');
    expect(tarjeta('videos')).toContain('Baja 1 desde el 07/10');
    expect(tarjeta('seguidos')).toContain('Sin cambios desde el 07/10');
    expect(el.querySelector('[data-nota="cambio"]')?.textContent).toContain('del 07/10/2026');

    const svg = el.querySelector('app-grafico-linea svg')!;
    expect(svg.getAttribute('role')).toBe('img');
    // Del 07 al 13 son 7 días: 4 con foto y 3 huecos.
    expect(svg.getAttribute('aria-label')).toContain('4 días con datos de 7');
    expect(el.querySelector('.cifra')?.textContent).toContain('45,210');
  });

  it('lo que TikTok no da sale «No disponible» con la razón, nunca 0', () => {
    const el = montar();
    const tarjetas = [...el.querySelectorAll('.no-disponibles li')];
    expect(tarjetas.map((t) => t.getAttribute('data-clave'))).toEqual([...TODOS]);
    for (const t of tarjetas) {
      expect(t.textContent).toContain('No disponible');
      expect(t.textContent).toContain(RAZON_NO_DISPONIBLE);
      expect(t.textContent).not.toMatch(/\b0\b/);
    }
    expect(el.textContent).toContain('Tiempo de visionado');
    expect(el.textContent).toContain('Fuentes de tráfico');
  });

  it('con una sola foto no dibuja la gráfica: dice que la evolución se verá mañana', () => {
    const el = montar(
      resumen({
        cambio: undefined,
        datosDesde: '2026-10-13',
        serieSeguidores: [{ fecha: '2026-10-13', valor: 45210 }],
      }),
    );
    expect(el.querySelector('app-grafico-linea')).toBeNull();
    expect(el.querySelector('[data-vacio="evolucion"]')?.textContent).toContain(
      'La evolución se verá a partir de mañana',
    );
    expect(el.querySelector('.variacion')).toBeNull();
  });
});
