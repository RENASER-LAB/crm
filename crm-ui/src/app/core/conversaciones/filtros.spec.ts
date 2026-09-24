import { describe, expect, it } from 'vitest';
import {
  FILTRO_VACIO,
  conteo,
  etiquetaUltimo,
  filtroDesdeQuery,
  filtrosExtra,
  queryDesdeFiltro,
  textoVacio,
  urlConversaciones,
} from './filtros';

const query = (q: string) => new URLSearchParams(q);

describe('filtros de Conversaciones', () => {
  it('lee de la URL la vista y los demás filtros, e ignora lo que no entiende', () => {
    expect(filtroDesdeQuery(query('vista=pendientes&evento=e1&ultimo=bot&ventana=ABIERTA&temperatura=caliente&etiqueta=VIP&q=ana')))
      .toEqual({ vista: 'pendientes', q: 'ana', evento: 'e1', ultimo: 'BOT', ventana: 'ABIERTA', temperatura: 'CALIENTE', etiqueta: 'VIP' });
    expect(filtroDesdeQuery(query('vista=inventada&ultimo=ROBOT&ventana=')).vista).toBe('todas');
    expect(filtroDesdeQuery(query('ultimo=ROBOT')).ultimo).toBeNull();
    expect(filtroDesdeQuery(query(''))).toEqual(FILTRO_VACIO);
  });

  it('?pendientes=true, el enlace de antes, abre la vista «Por atender»', () => {
    expect(filtroDesdeQuery(query('pendientes=true')).vista).toBe('pendientes');
    // Una vista explícita manda sobre el parámetro viejo.
    expect(filtroDesdeQuery(query('pendientes=true&vista=sin-leer')).vista).toBe('sin-leer');
  });

  it('escribe en la URL solo lo que no es por defecto, y vuelve igual (ida y vuelta)', () => {
    expect(queryDesdeFiltro(FILTRO_VACIO)).toEqual({});
    const f = { ...FILTRO_VACIO, vista: 'equipo' as const, evento: 'e1', etiqueta: 'vip', q: '  rosa ' };
    const q = queryDesdeFiltro(f);
    expect(q).toEqual({ vista: 'equipo', evento: 'e1', etiqueta: 'vip', q: 'rosa' });
    expect(filtroDesdeQuery(new URLSearchParams(q))).toEqual({ ...f, q: 'rosa' });
  });

  it('traduce la vista y los filtros a la API', () => {
    expect(urlConversaciones(FILTRO_VACIO)).toBe('/api/conversaciones');
    expect(urlConversaciones({ ...FILTRO_VACIO, vista: 'pendientes' })).toBe('/api/conversaciones?atencion=CUALQUIERA');
    expect(urlConversaciones({ ...FILTRO_VACIO, vista: 'sin-leer', evento: 'e1' })).toBe(
      '/api/conversaciones?sinLeer=true&eventoId=e1',
    );
    expect(
      urlConversaciones({ ...FILTRO_VACIO, vista: 'responder', q: ' ana ', ultimo: 'PERSONA', ventana: 'CERRADA', temperatura: 'TIBIO', etiqueta: 'vip' }),
    ).toBe('/api/conversaciones?q=ana&atencion=RESPONDER&ultimo=PERSONA&ventana=CERRADA&temperatura=TIBIO&etiqueta=vip');
  });

  it('cuenta los filtros extra, lee conteos y dice algo útil cuando no hay nada', () => {
    expect(filtrosExtra(FILTRO_VACIO)).toBe(0);
    expect(filtrosExtra({ ...FILTRO_VACIO, evento: 'e1', etiqueta: 'vip', vista: 'pendientes' })).toBe(2);
    expect(conteo({ 'atencion.RESPONDER': 3 }, 'atencion.RESPONDER')).toBe(3);
    expect(conteo({}, 'sinLeer')).toBeNull();
    expect(conteo(undefined, 'todas')).toBeNull();
    expect(textoVacio({ ...FILTRO_VACIO, vista: 'pendientes' })).toBe('Nadie espera respuesta ahora mismo.');
    expect(textoVacio({ ...FILTRO_VACIO, etiqueta: 'vip' })).toBe('Ninguna conversación coincide con estos filtros.');
    expect(textoVacio(FILTRO_VACIO)).toBe('No hay conversaciones todavía.');
    expect(etiquetaUltimo('EQUIPO')).toBe('Respondió el equipo');
    expect(etiquetaUltimo(null)).toBeNull();
  });
});
