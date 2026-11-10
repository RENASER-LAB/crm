import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  BorradorPlantilla,
  PRESETS,
  PlantillaWa,
  PlantillasApi,
  VARIABLES_POR_PASO,
  conEjemplos,
  cuantasVariables,
  cuerpoParaMandar,
  ejemplosPara,
  hayEnRevision,
  insertarVariable,
  nombreDesdeTitulo,
  ordenarCatalogo,
  plantillasParaPaso,
  validarPlantilla,
  variablesDe,
} from './plantillas-api';

function plantilla(p: Partial<PlantillaWa>): PlantillaWa {
  return {
    nombre: 'x', idioma: 'es', categoria: 'UTILIDAD', estado: 'APROBADA', motivoRechazo: null,
    cuerpo: 'Hola {{1}}, gracias.', variables: 1, botones: [], actualizadoEn: '2026-10-01T10:00:00Z', origen: 'CRM',
    ...p,
  };
}

const BUENA: BorradorPlantilla = {
  nombre: 'recordatorio_corto',
  categoria: 'UTILIDAD',
  cuerpo: 'Hola {{1}}, {{2}} empieza pronto. Te esperamos.',
  ejemplos: ['María', 'Dirige tu Vida'],
  botones: [],
};

describe('Plantillas · nombre', () => {
  it('sale del título en snake_case, sin tildes ni eñes', () => {
    expect(nombreDesdeTitulo('Recordatorio 2 h · Año Nuevo')).toBe('recordatorio_2_h_ano_nuevo');
    expect(nombreDesdeTitulo('  ¡Confirmación!  ')).toBe('confirmacion');
    expect(nombreDesdeTitulo('')).toBe('');
  });

  it('valida como Meta: minúsculas, números y guiones bajos', () => {
    expect(validarPlantilla(BUENA)).toEqual([]);
    expect(validarPlantilla({ ...BUENA, nombre: 'Recordatorio-Corto' }).join()).toContain('minúsculas');
    expect(validarPlantilla({ ...BUENA, nombre: '' }).join()).toContain('nombre');
    expect(validarPlantilla(BUENA, ['recordatorio_corto']).join()).toContain('Ya hay');
  });
});

describe('Plantillas · variables', () => {
  it('detecta las variables sin repetir y en orden', () => {
    expect(variablesDe('{{2}} y {{1}} y otra vez {{2}}')).toEqual([1, 2]);
    expect(cuantasVariables('Hola {{1}}, ve a {{3}}.')).toBe(3);
    expect(cuantasVariables('Sin variables')).toBe(0);
  });

  it('«Insertar variable» pone la siguiente donde está el cursor', () => {
    expect(insertarVariable('Hola , gracias', 5)).toEqual({ cuerpo: 'Hola {{1}}, gracias', cursor: 10 });
    expect(insertarVariable('Hola {{1}}, ve a ', 17).cuerpo).toBe('Hola {{1}}, ve a {{2}}');
    // Con texto seleccionado, lo reemplaza.
    expect(insertarVariable('Hola NOMBRE.', 5, 11).cuerpo).toBe('Hola {{1}}.');
  });

  it('los ejemplos siguen al número de variables y se ven en la vista previa', () => {
    expect(ejemplosPara('Hola {{1}}, {{2}}', ['María'])).toEqual(['María', '']);
    expect(ejemplosPara('Hola', ['María'])).toEqual([]);
    expect(conEjemplos('Hola {{1}}, {{2}}.', ['María', ''])).toBe('Hola María, {{2}}.');
  });

  it('exige variables seguidas, ni al principio ni al final, y con ejemplo', () => {
    expect(validarPlantilla({ ...BUENA, cuerpo: 'Hola {{1}}, ve a {{3}} ya.', ejemplos: ['a', 'b', 'c'] }).join()).toContain('falta {{2}}');
    expect(validarPlantilla({ ...BUENA, cuerpo: '{{1}}, te esperamos en {{2}} hoy.' }).join()).toContain('empezar');
    expect(validarPlantilla({ ...BUENA, cuerpo: 'Hola {{1}}, te esperamos en {{2}}' }).join()).toContain('terminar');
    expect(validarPlantilla({ ...BUENA, ejemplos: ['María', ' '] }).join()).toContain('ejemplo de {{2}}');
    expect(validarPlantilla({ ...BUENA, cuerpo: 'Hola {{ 1 }}, gracias.' }).join()).toContain('{{1}}, {{2}}');
  });

  it('respeta los límites de texto y botones', () => {
    expect(validarPlantilla({ ...BUENA, cuerpo: 'Hola {{1}} ' + 'a'.repeat(1100), ejemplos: ['x'] }).join()).toContain('1024');
    expect(validarPlantilla({ ...BUENA, botones: ['Un botón con muchísimo texto'] }).join()).toContain('25');
    expect(validarPlantilla({ ...BUENA, botones: ['Sí', 'Sí'] }).join()).toContain('lo mismo');
    expect(validarPlantilla({ ...BUENA, botones: ['a', 'b', 'c', 'd'] }).join()).toContain('Hasta 3');
    expect(validarPlantilla({ ...BUENA, botones: ['Confirmo', 'No podré'] })).toEqual([]);
  });

  it('lo que se manda: sin botones vacíos y con un ejemplo por variable', () => {
    expect(cuerpoParaMandar({ ...BUENA, ejemplos: ['María', 'Dirige', 'sobra'], botones: [' Sí ', ''] })).toEqual({
      nombre: 'recordatorio_corto', categoria: 'UTILIDAD', idioma: 'es', cuerpo: BUENA.cuerpo,
      ejemplos: ['María', 'Dirige'], botones: ['Sí'],
    });
    expect(cuerpoParaMandar(BUENA).botones).toBeUndefined();
  });
});

describe('Plantillas · puntos de partida', () => {
  it('cada uno tiene justo las variables de su paso, con ejemplo y explicación, y pasa la validación', () => {
    for (const p of Object.values(PRESETS)) {
      expect(cuantasVariables(p.cuerpo)).toBe(VARIABLES_POR_PASO[p.paso]);
      expect(p.ejemplos).toHaveLength(VARIABLES_POR_PASO[p.paso]);
      expect(p.significado).toHaveLength(VARIABLES_POR_PASO[p.paso]);
      expect(validarPlantilla({ nombre: nombreDesdeTitulo(p.titulo), categoria: 'UTILIDAD', cuerpo: p.cuerpo, ejemplos: p.ejemplos, botones: p.botones })).toEqual([]);
    }
  });
});

describe('Plantillas · catálogo', () => {
  const catalogo = [
    plantilla({ nombre: 'recordatorio_b', variables: 4 }),
    plantilla({ nombre: 'recordatorio_a', variables: 4 }),
    plantilla({ nombre: 'recordatorio_revision', variables: 4, estado: 'EN_REVISION' }),
    plantilla({ nombre: 'ubicacion_a', variables: 2 }),
    plantilla({ nombre: 'rechazada', variables: 2, estado: 'RECHAZADA' }),
  ];

  it('para un paso solo valen las aprobadas con su número de variables', () => {
    expect(plantillasParaPaso(catalogo, 'recordatorio').map((p) => p.nombre)).toEqual(['recordatorio_a', 'recordatorio_b']);
    expect(plantillasParaPaso(catalogo, 'ubicacion').map((p) => p.nombre)).toEqual(['ubicacion_a']);
    expect(plantillasParaPaso(catalogo, 'confirmacion')).toEqual([]);
  });

  it('se vigila mientras haya alguna en revisión; se ordena por lo que pide atención', () => {
    expect(hayEnRevision(catalogo)).toBe(true);
    expect(hayEnRevision(catalogo.filter((p) => p.estado !== 'EN_REVISION'))).toBe(false);
    expect(ordenarCatalogo(catalogo).map((p) => p.estado).slice(0, 2)).toEqual(['RECHAZADA', 'EN_REVISION']);
  });
});

describe('PlantillasApi', () => {
  let http: HttpTestingController;
  let api: PlantillasApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(PlantillasApi);
  });

  afterEach(() => http.verify());

  it('lista, crea y sincroniza contra /api/admin/plantillas', async () => {
    const lista = api.listar();
    http.expectOne({ method: 'GET', url: '/api/admin/plantillas' }).flush([]);
    expect(await lista).toEqual([]);

    const creada = api.crear(cuerpoParaMandar(BUENA));
    const req = http.expectOne({ method: 'POST', url: '/api/admin/plantillas' });
    expect(req.request.body.nombre).toBe('recordatorio_corto');
    req.flush(plantilla({ nombre: 'recordatorio_corto', estado: 'EN_REVISION' }), { status: 201, statusText: 'Created' });
    expect((await creada).estado).toBe('EN_REVISION');

    const sinc = api.sincronizar();
    http.expectOne({ method: 'POST', url: '/api/admin/plantillas/sincronizar' }).flush([]);
    await sinc;
  });

  it('con cuentaId (spec 032) lista, crea y sincroniza en la cuenta de otro número; sin él, nada cambia', async () => {
    const lista = api.listar('kelin');
    http.expectOne({ method: 'GET', url: '/api/admin/plantillas?cuentaId=kelin' }).flush([]);
    await lista;

    const creada = api.crear(cuerpoParaMandar(BUENA), 'kelin');
    const req = http.expectOne({ method: 'POST', url: '/api/admin/plantillas' });
    expect(req.request.body.cuentaId).toBe('kelin');
    req.flush(plantilla({ nombre: 'recordatorio_corto', estado: 'EN_REVISION' }), { status: 201, statusText: 'Created' });
    await creada;

    const sinc = api.sincronizar('kelin');
    http.expectOne({ method: 'POST', url: '/api/admin/plantillas/sincronizar?cuentaId=kelin' }).flush([]);
    await sinc;

    const sin = api.crear(cuerpoParaMandar(BUENA), null);
    const r2 = http.expectOne({ method: 'POST', url: '/api/admin/plantillas' });
    expect('cuentaId' in r2.request.body).toBe(false);
    r2.flush(plantilla({ nombre: 'recordatorio_corto' }), { status: 201, statusText: 'Created' });
    await sin;
  });
});
