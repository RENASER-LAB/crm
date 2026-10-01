import { describe, expect, it } from 'vitest';
import {
  AJUSTES,
  RUTAS_TABBAR,
  SECCIONES,
  TODOS,
  esActiva,
  itemActivo,
  itemsTabbar,
  masActivo,
  migasDe,
  rutaDe,
  seccionActiva,
} from './navegacion';

describe('navegación agrupada', () => {
  it('agrupa las pantallas de siempre como en un CRM de agencia, sin perder ninguna URL', () => {
    expect(SECCIONES.map((s) => s.titulo)).toEqual([null, 'Contactos', 'Ventas', 'Eventos', 'Automatización', 'Reportes']);
    const porSeccion = Object.fromEntries(SECCIONES.map((s) => [s.id, s.items.map((i) => i.ruta)]));
    expect(porSeccion['principal']).toEqual(['/inicio', '/conversaciones']);
    expect(porSeccion['contactos']).toEqual(['/contactos', '/asistentes', '/interesados']);
    expect(porSeccion['ventas']).toEqual(['/oportunidades']);
    expect(porSeccion['eventos']).toEqual(['/eventos', '/escaner']);
    expect(porSeccion['automatizacion']).toEqual(['/bot', '/plantillas']);
    expect(porSeccion['reportes']).toEqual(['/kpis', '/metricas']);
    expect(AJUSTES.ruta).toBe('/ajustes');

    const rutas = TODOS.map((i) => i.ruta);
    for (const r of ['/eventos', '/asistentes', '/conversaciones', '/interesados', '/bot', '/metricas', '/kpis', '/escaner', '/ajustes']) {
      expect(rutas).toContain(r);
    }
    expect(new Set(rutas).size).toBe(rutas.length);
  });

  it('solo Conversaciones lleva el globo de pendientes y solo el Escáner va marcado como puerta', () => {
    expect(TODOS.filter((i) => i.aviso === 'atencion').map((i) => i.ruta)).toEqual(['/conversaciones']);
    expect(TODOS.filter((i) => i.puerta).map((i) => i.ruta)).toEqual(['/escaner']);
  });

  it('limpia la URL de consulta, fragmento y barra final', () => {
    expect(rutaDe('/eventos/12/tablero?x=1#y')).toBe('/eventos/12/tablero');
    expect(rutaDe('/conversaciones?id=c1')).toBe('/conversaciones');
    expect(rutaDe('/kpis/')).toBe('/kpis');
    expect(rutaDe('')).toBe('/');
  });

  it('marca activo el item de la ruta y de sus subrutas, pero no el de un prefijo parecido', () => {
    expect(esActiva('/eventos', '/eventos')).toBe(true);
    expect(esActiva('/eventos/nuevo', '/eventos')).toBe(true);
    expect(esActiva('/eventos/e1/tablero', '/eventos')).toBe(true);
    expect(esActiva('/eventosx', '/eventos')).toBe(false);
    expect(esActiva('/escaner', '/eventos')).toBe(false);

    expect(itemActivo('/asistentes/42')?.etiqueta).toBe('Asistentes');
    expect(itemActivo('/conversaciones?id=c1')?.etiqueta).toBe('Conversaciones');
    expect(itemActivo('/ajustes')?.etiqueta).toBe('Ajustes');
    expect(itemActivo('/login')).toBeNull();

    expect(seccionActiva('/interesados')?.id).toBe('contactos');
    expect(seccionActiva('/metricas')?.id).toBe('reportes');
    expect(seccionActiva('/ajustes')).toBeNull();
  });

  it('el celular tiene Inicio, Conversaciones, Eventos y Escáner; lo demás marca «Más»', () => {
    expect(itemsTabbar().map((i) => i.etiqueta)).toEqual(['Inicio', 'Conversaciones', 'Eventos', 'Escáner']);
    expect(RUTAS_TABBAR).toHaveLength(4);
    expect(masActivo('/eventos/e1')).toBe(false);
    expect(masActivo('/inicio')).toBe(false);
    expect(masActivo('/kpis')).toBe(true);
    expect(masActivo('/asistentes/7')).toBe(true);
    expect(masActivo('/ajustes')).toBe(true);
    expect(masActivo('/ruta-rara')).toBe(false);
  });

  it('arma las migas con el grupo y la pantalla', () => {
    expect(migasDe('/asistentes/3')).toEqual(['Contactos', 'Asistentes']);
    expect(migasDe('/kpis?desde=2026-09-01')).toEqual(['Reportes', 'KPIs']);
    expect(migasDe('/eventos/nuevo')).toEqual(['Eventos']);
    expect(migasDe('/inicio')).toEqual(['Inicio']);
    expect(migasDe('/contactos/abc')).toEqual(['Contactos']);
    expect(migasDe('/oportunidades?evento=e1')).toEqual(['Ventas', 'Oportunidades']);
    expect(migasDe('/nada')).toEqual([]);
  });
});
