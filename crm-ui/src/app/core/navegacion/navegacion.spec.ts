import { describe, expect, it } from 'vitest';
import {
  AJUSTES,
  PROXIMAMENTE,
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
  seccionesVisibles,
} from './navegacion';

describe('navegación agrupada', () => {
  it('«Análisis de contenido» va junto a «Redes sociales» y solo se ve con el módulo encendido (spec 050)', () => {
    const rutas = (apagado: boolean) =>
      seccionesVisibles({ analisisContenido: !apagado })
        .find((s) => s.id === 'resultados')!
        .items.map((i) => i.ruta);
    const encendido = rutas(false);
    expect(encendido[encendido.indexOf('/redes') + 1]).toBe('/analisis-contenido');
    expect(rutas(true)).not.toContain('/analisis-contenido');
    expect(rutas(true)).toContain('/redes');
    // Apagado solo se esconde la entrada: la ruta sigue marcándose si alguien entra por un enlace.
    expect(itemActivo('/analisis-contenido/instagram/1')?.etiqueta).toBe('Análisis de contenido');
  });

  it('agrupa las pantallas en el orden del trabajo de una campaña, sin perder ninguna URL', () => {
    expect(SECCIONES.map((s) => s.titulo)).toEqual([null, 'Campaña', 'Personas', 'Puerta', 'Resultados']);
    const porSeccion = Object.fromEntries(SECCIONES.map((s) => [s.id, s.items.map((i) => i.ruta)]));
    expect(porSeccion['principal']).toEqual(['/inicio', '/conversaciones', '/pagos']);
    expect(porSeccion['campana']).toEqual(['/marcas', '/cuentas-meta', '/landings', '/plantillas', '/difusiones', '/playbooks']);
    expect(porSeccion['personas']).toEqual(['/contactos', '/interesados', '/seguimiento', '/asistentes', '/oportunidades', '/testimonios']);
    expect(porSeccion['puerta']).toEqual(['/escaner']);
    expect(porSeccion['resultados']).toEqual(['/kpis', '/tablero', '/experimentos', '/coach', '/reportes-ia', '/propuestas-ia', '/metricas', '/redes', '/analisis-contenido']);
    // El informe del coach se avisa solo en la consola (spec 043, A-08): la insignia cuenta los informes sin abrir.
    expect(TODOS.find((i) => i.ruta === '/coach')?.aviso).toBe('coach');
    expect(AJUSTES.ruta).toBe('/ajustes');
    // Las etiquetas que buscan los flujos de Maestro no cambian.
    expect(TODOS.map((i) => i.etiqueta)).toEqual(expect.arrayContaining(['Marcas', 'Plantillas']));

    const rutas = TODOS.map((i) => i.ruta);
    for (const r of ['/marcas', '/asistentes', '/conversaciones', '/interesados', '/metricas', '/kpis', '/redes', '/escaner', '/ajustes']) {
      expect(rutas).toContain(r);
    }
    expect(new Set(rutas).size).toBe(rutas.length);
  });

  it('los módulos que el CRM no tiene van aparte, sin ruta, y nunca se marcan activos', () => {
    expect(PROXIMAMENTE.map((i) => i.etiqueta)).toEqual([
      'Llamadas',
      'Tickets',
      'Gestión de equipo',
    ]);
    for (const i of PROXIMAMENTE) expect(i).not.toHaveProperty('ruta');
    expect(TODOS.map((i) => i.etiqueta)).not.toContain('Llamadas');
    expect(itemActivo('/llamadas')).toBeNull();
  });

  it('Conversaciones y Pagos por validar llevan su globo y solo el Escáner va marcado como puerta', () => {
    expect(TODOS.filter((i) => i.aviso === 'atencion').map((i) => i.ruta)).toEqual(['/conversaciones']);
    expect(TODOS.filter((i) => i.aviso === 'pagos').map((i) => i.ruta)).toEqual(['/pagos']);
    expect(itemActivo('/pagos')?.etiqueta).toBe('Pagos por validar');
    expect(TODOS.filter((i) => i.puerta).map((i) => i.ruta)).toEqual(['/escaner']);
  });

  it('limpia la URL de consulta, fragmento y barra final', () => {
    expect(rutaDe('/eventos/12/tablero?x=1#y')).toBe('/eventos/12/tablero');
    expect(rutaDe('/conversaciones?id=c1')).toBe('/conversaciones');
    expect(rutaDe('/kpis/')).toBe('/kpis');
    expect(rutaDe('')).toBe('/');
  });

  it('marca activo el item de la ruta y de sus subrutas, pero no el de un prefijo parecido', () => {
    // Los eventos viven bajo «Marcas» (spec 029, fase 2): sus URLs de siempre dejan marcado ese item.
    expect(itemActivo('/eventos/e1/tablero')?.etiqueta).toBe('Marcas');
    expect(itemActivo('/marcas/m1')?.etiqueta).toBe('Marcas');
    expect(itemActivo('/variantes/v1')?.etiqueta).toBe('Marcas');
    expect(itemActivo('/cuentas-meta')?.etiqueta).toBe('Cuentas de Meta');
    expect(esActiva('/eventos', '/eventos')).toBe(true);
    expect(esActiva('/eventos/nuevo', '/eventos')).toBe(true);
    expect(esActiva('/eventos/e1/tablero', '/eventos')).toBe(true);
    expect(esActiva('/eventosx', '/eventos')).toBe(false);
    expect(esActiva('/escaner', '/eventos')).toBe(false);

    expect(itemActivo('/asistentes/42')?.etiqueta).toBe('Asistentes');
    expect(itemActivo('/conversaciones?id=c1')?.etiqueta).toBe('Conversaciones');
    expect(itemActivo('/ajustes')?.etiqueta).toBe('Ajustes');
    expect(itemActivo('/login')).toBeNull();

    expect(seccionActiva('/interesados')?.id).toBe('personas');
    expect(seccionActiva('/metricas')?.id).toBe('resultados');
    expect(seccionActiva('/plantillas')?.id).toBe('campana');
    expect(seccionActiva('/ajustes')).toBeNull();
  });

  it('el celular tiene Inicio, Conversaciones, Marcas y Escáner; lo demás marca «Más»', () => {
    expect(itemsTabbar().map((i) => i.etiqueta)).toEqual(['Inicio', 'Conversaciones', 'Marcas', 'Escáner']);
    expect(RUTAS_TABBAR).toHaveLength(4);
    expect(masActivo('/eventos/e1')).toBe(false);
    expect(masActivo('/inicio')).toBe(false);
    expect(masActivo('/kpis')).toBe(true);
    expect(masActivo('/asistentes/7')).toBe(true);
    expect(masActivo('/ajustes')).toBe(true);
    expect(masActivo('/ruta-rara')).toBe(false);
  });

  it('arma las migas con el grupo y la pantalla', () => {
    expect(migasDe('/asistentes/3')).toEqual(['Personas', 'Asistentes']);
    expect(migasDe('/kpis?desde=2026-09-01')).toEqual(['Resultados', 'KPIs']);
    expect(migasDe('/eventos/nuevo')).toEqual(['Campaña', 'Marcas']);
    expect(migasDe('/plantillas')).toEqual(['Campaña', 'Plantillas']);
    expect(migasDe('/inicio')).toEqual(['Inicio']);
    expect(migasDe('/contactos/abc')).toEqual(['Personas', 'Contactos']);
    expect(migasDe('/oportunidades?evento=e1')).toEqual(['Personas', 'Oportunidades']);
    expect(migasDe('/nada')).toEqual([]);
  });
});
