import { describe, expect, it } from 'vitest';
import {
  FILTRO_BANDEJA_VACIO,
  FILTRO_VACIO,
  VISTAS_A_LA_VISTA,
  VISTAS_BANDEJA,
  VISTAS_EN_MAS,
  nombreDelAlcance,
  textoVacioDeAlcance,
  consultaBandeja,
  filtroBandejaDesdeQuery,
  pestanaDesdeQuery,
  queryDesdeFiltroBandeja,
  textoVacioBandeja,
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

describe('filtros de Conversaciones · pestañas', () => {
  it('?pestana= manda; sin ella, los filtros del chat viejo abren «Historial» y lo demás «Bandeja»', () => {
    expect(pestanaDesdeQuery(query('pestana=historial'))).toBe('historial');
    expect(pestanaDesdeQuery(query('pestana=bandeja&evento=e1'))).toBe('bandeja');
    expect(pestanaDesdeQuery(query(''))).toBe('bandeja');
    expect(pestanaDesdeQuery(query('id=c1'))).toBe('bandeja');
    expect(pestanaDesdeQuery(query('vista=tomadas'))).toBe('bandeja');
    expect(pestanaDesdeQuery(query('vista=pendientes'))).toBe('bandeja');
    expect(pestanaDesdeQuery(query('evento=e1'))).toBe('historial');
    expect(pestanaDesdeQuery(query('vista=sin-leer'))).toBe('historial');
    expect(pestanaDesdeQuery(query('etiqueta=vip'))).toBe('historial');
  });
});

describe('filtros de Conversaciones · Bandeja del bot nuevo', () => {
  it('abre en «Todos»; las demás vistas están a la vista o en «Más», y ninguna se queda fuera', () => {
    expect(FILTRO_BANDEJA_VACIO.vista).toBe('todas');
    expect(VISTAS_A_LA_VISTA).toEqual(['todas', 'no-leidos', 'esperan']);
    expect(VISTAS_EN_MAS).toEqual(['bot', 'tomadas', 'resueltas', 'postulantes', 'archivadas']);
    expect([...VISTAS_A_LA_VISTA, ...VISTAS_EN_MAS].sort()).toEqual(VISTAS_BANDEJA.map((v) => v.id).sort());
  });

  it('cada vista pide al bot lo suyo, y solo «Archivados» enseña los archivados', () => {
    const consulta = (vista: string) => consultaBandeja({ ...FILTRO_BANDEJA_VACIO, vista: vista as never });
    expect(consulta('todas')).toEqual({ archivadas: false });
    expect(consulta('no-leidos')).toEqual({ noLeidas: true, archivadas: false });
    expect(consulta('esperan')).toEqual({ pending: true, archivadas: false });
    expect(consulta('bot')).toEqual({ state: 'AUTOMATICA', archivadas: false });
    expect(consulta('tomadas')).toEqual({ state: 'TOMADA', archivadas: false });
    expect(consulta('resueltas')).toEqual({ state: 'CERRADA', archivadas: false });
    expect(consulta('postulantes')).toEqual({ postulantes: 'solo', archivadas: false });
    expect(consulta('archivadas')).toEqual({ archivadas: true });
  });

  it('buscar busca en todos los chats, también archivados y postulantes; en «Postulantes», solo entre ellos', () => {
    expect(consultaBandeja({ vista: 'esperan', q: ' Rosa ' })).toEqual({ search: 'Rosa', postulantes: 'todos' });
    expect(consultaBandeja({ vista: 'postulantes', q: '999' })).toEqual({ search: '999', postulantes: 'solo' });
  });

  it('vive en la URL: ida y vuelta, y los enlaces viejos a «Por atender» abren «Por responder»', () => {
    expect(queryDesdeFiltroBandeja(FILTRO_BANDEJA_VACIO)).toEqual({});
    const f = { vista: 'postulantes' as const, q: ' 999 ' };
    expect(queryDesdeFiltroBandeja(f)).toEqual({ vista: 'postulantes', q: '999' });
    expect(filtroBandejaDesdeQuery(new URLSearchParams(queryDesdeFiltroBandeja(f)))).toEqual({ vista: 'postulantes', q: '999' });
    expect(filtroBandejaDesdeQuery(query('vista=pendientes')).vista).toBe('esperan');
    expect(filtroBandejaDesdeQuery(query('pendientes=true')).vista).toBe('esperan');
    expect(filtroBandejaDesdeQuery(query('vista=inventada')).vista).toBe('todas');
  });

  it('dice algo útil con la lista vacía', () => {
    expect(textoVacioBandeja(FILTRO_BANDEJA_VACIO)).toBe('Todavía no hay chats.');
    expect(textoVacioBandeja({ vista: 'esperan', q: '' })).toBe('Nadie espera tu respuesta ahora.');
    expect(textoVacioBandeja({ vista: 'esperan', q: 'Rosa' })).toBe('No encontramos ningún chat con «Rosa».');
  });
});

describe('filtro por red y cuenta: el vacío, dicho en simple', () => {
  const esperan = { ...FILTRO_BANDEJA_VACIO, vista: 'esperan' as const };
  const todas = { ...FILTRO_BANDEJA_VACIO, vista: 'todas' as const };
  const x = { red: 'instagram', usuario: 'escuela_renaser' };

  it('nombra la cuenta, o la red, o nada', () => {
    expect(nombreDelAlcance(x)).toBe('@escuela_renaser');
    expect(nombreDelAlcance({ red: 'messenger', usuario: null })).toBe('Facebook');
    expect(nombreDelAlcance({ red: '', usuario: null })).toBeNull();
  });

  it('el vacío dice de quién y qué probar', () => {
    expect(textoVacioDeAlcance(esperan, x)).toBe('No hay chats de @escuela_renaser en esta vista. Prueba con «Todos».');
    expect(textoVacioDeAlcance(todas, x)).toBe('Todavía no hay chats de @escuela_renaser.');
    expect(textoVacioDeAlcance(esperan, { red: 'instagram', usuario: null })).toContain('de Instagram en esta vista');
    expect(textoVacioDeAlcance({ ...esperan, q: '999111' }, x)).toBe('No encontramos ningún chat de @escuela_renaser con «999111».');
    expect(textoVacioDeAlcance(esperan, { red: '', usuario: null })).toBeNull();
  });
});
