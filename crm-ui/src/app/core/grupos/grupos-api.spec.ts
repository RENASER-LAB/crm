import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { GrupoWhatsapp, GruposApi, ciudadesDesde, leerErrorGrupo, normalizar, resumen, usoEnLlano } from './grupos-api';

const GRUPO: GrupoWhatsapp = {
  id: '0199a5c4-1234-7abc-8def-0123456789ab', nombre: 'Cusco', enlace: 'https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7',
  ciudades: ['Cusco', 'Cuzco'], fueraDelPeru: false, activo: true, revision: 1, enUso: { campanas: 0, eventos: 0 },
};

describe('ciudades del grupo', () => {
  it('separa por comas, punto y coma o renglones, y no repite aunque cambie la tilde o la mayúscula', () => {
    expect(ciudadesDesde(' Cusco,  cusco ;Junín\nJUNIN , , ')).toEqual(['Cusco', 'Junín']);
    expect(ciudadesDesde('')).toEqual([]);
    expect(ciudadesDesde('San   Martín')).toEqual(['San Martín']);
  });

  it('normaliza igual que el CRM y el bot', () => {
    expect(normalizar('  CUSCO ')).toBe('cusco');
    expect(normalizar('Junín')).toBe('junin');
    expect(normalizar('San  Martín de Porres')).toBe('san martin de porres');
    expect(normalizar('Nueva-York!')).toBe('nueva york');
  });
});

describe('textos de la lista', () => {
  it('dice a quiénes les toca y quién lo usa', () => {
    expect(resumen(GRUPO)).toBe('Ciudades: Cusco, Cuzco');
    expect(resumen({ ciudades: [], fueraDelPeru: true })).toBe('Fuera del Perú');
    expect(resumen({ ciudades: [], fueraDelPeru: false })).toContain('solo por campaña o evento');
    expect(usoEnLlano(GRUPO)).toBe('Nadie lo usa todavía');
    expect(usoEnLlano({ enUso: { campanas: 2, eventos: 1 } })).toBe('Lo usan 2 campañas y 1 evento');
  });
});

describe('errores al guardar', () => {
  const error = (status: number, error: unknown = null) => new HttpErrorResponse({ status, error });

  it('pone cada mensaje junto a su campo', () => {
    const e = leerErrorGrupo(error(422, { detail: 'Revisa lo marcado', campos: { enlace: 'Pega el enlace', otro: 'x' } }));
    expect(e.campos).toEqual({ enlace: 'Pega el enlace' });
    expect(e.incierto).toBe(false);
  });

  it('un 409 trae su código y el grupo de la otra persona; sin respuesta es incierto', () => {
    const e = leerErrorGrupo(error(409, { code: 'revision_obsoleta', actual: { ...GRUPO, revision: 2 } }));
    expect(e.codigo).toBe('revision_obsoleta');
    expect(e.actual?.revision).toBe(2);
    expect(leerErrorGrupo(error(0)).incierto).toBe(true);
    expect(leerErrorGrupo(error(404)).codigo).toBe('no_existe');
  });
});

describe('GruposApi', () => {
  let http: HttpTestingController;
  let api: GruposApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(GruposApi);
  });

  afterEach(() => http.verify());

  it('lista, crea con la clave, cambia con la revisión, quita y asigna a campaña y evento', async () => {
    const lista = api.listar();
    http.expectOne({ method: 'GET', url: '/api/admin/grupos-whatsapp' }).flush([GRUPO]);
    expect(await lista).toEqual([GRUPO]);

    const cuerpo = { nombre: 'Cusco', enlace: GRUPO.enlace, ciudades: ['Cusco'], fueraDelPeru: false };
    const creado = api.crear(cuerpo, 'clave-1');
    const post = http.expectOne({ method: 'POST', url: '/api/admin/grupos-whatsapp' });
    expect(post.request.headers.get('Idempotency-Key')).toBe('clave-1');
    post.flush(GRUPO, { status: 201, statusText: 'Created' });
    expect((await creado).id).toBe(GRUPO.id);

    const cambiado = api.cambiar(GRUPO.id, cuerpo, 1, false);
    const put = http.expectOne({ method: 'PUT', url: `/api/admin/grupos-whatsapp/${GRUPO.id}` });
    expect(put.request.body).toEqual({ ...cuerpo, activo: false, expectedRevision: 1 });
    put.flush({ ...GRUPO, revision: 2, activo: false });
    expect((await cambiado).revision).toBe(2);

    const quitado = api.quitar(GRUPO.id);
    http.expectOne({ method: 'DELETE', url: `/api/admin/grupos-whatsapp/${GRUPO.id}` }).flush({ resultado: 'DESACTIVADO' });
    expect(await quitado).toBe('DESACTIVADO');

    const deCampana = api.asignarACampana('c1', GRUPO.id);
    const pc = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/grupo-whatsapp' });
    expect(pc.request.body).toEqual({ grupoWhatsappId: GRUPO.id });
    pc.flush({ propioId: GRUPO.id, efectivo: { grupoId: GRUPO.id, nombre: 'Cusco', origen: 'CAMPANA' } });
    expect((await deCampana).efectivo?.origen).toBe('CAMPANA');

    const deEvento = api.asignarAEvento('e1', null);
    const pe = http.expectOne({ method: 'PUT', url: '/api/admin/eventos/e1/grupo-whatsapp' });
    expect(pe.request.body).toEqual({ grupoWhatsappId: null });
    pe.flush({ propioId: null, efectivo: null });
    expect((await deEvento).efectivo).toBeNull();
  });
});
