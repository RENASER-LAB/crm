import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import type { RedRegla } from '../api/models/red-regla';
import { FalloRedesAuto, RedesAutoApi, cuentaDe, embudoDe, entradaDe, reglaDe, saludDe } from './redes-auto-api';
import { ReglaNueva, accionSugerida, estadoDeCuenta, estaEncendida, motivoLegible } from './tipos';

const BASE = '/api/admin/redes/automatizaciones';

const REGLA_API: RedRegla = {
  id: 'r1', activa: true, version: 2, revision: 4, alcance: 'PUBLICACION', cuentaId: 'c1', disparador: 'PALABRA_EN_COMENTARIO',
  palabras: ['catálogo'], modo: 'PALABRA_EXACTA', excluir: ['no quiero'], publicacionExterna: 'm1', publicacionTitulo: 'Reel', prioridad: 80,
  campanaId: 'camp1', etiqueta: 'reel', variaciones: ['Te escribimos'],
  acciones: [
    { tipo: 'RESPONDER_PUBLICO' },
    { tipo: 'ENVIAR_DM', texto: 'Hola, el catálogo' },
    { tipo: 'PASAR_A_WHATSAPP', texto: 'Ir a WhatsApp' },
    { tipo: 'ETIQUETAR', etiqueta: 'reel' },
  ],
};

describe('traducción del contrato generado', () => {
  it('cuenta: la red en minúsculas y el motivo en llano', () => {
    const c = cuentaDe({ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'REQUIERE_RECONEXION', revision: 1, motivoEstado: 'cambió la contraseña: reconecta' });
    expect(c).toMatchObject({ red: 'instagram', motivo: 'cambió la contraseña: reconecta', estado: 'REQUIERE_RECONEXION' });
  });

  it('salud: el permiso por vencer, el cupo usado y lo último que guardó el CRM', () => {
    const ahora = Date.parse('2026-10-15T12:00:00Z');
    const s = saludDe(
      { cuentaId: 'c1', estado: 'ACTIVA', tokenValido: true, tokenVenceEn: '2026-10-20T00:00:00Z', webhookSuscrito: true, cola: 4, cupo: { privada_h: 100, dm_h: 200 }, cupoUsado: { privada_h: 12 }, ultimoError: 'No salió', fuente: 'CRM' },
      ahora,
    );
    expect(s.token?.estado).toBe('POR_VENCER');
    expect(s.cupo?.privada).toEqual({ usados: 12, tope: 100 });
    expect(s.cupo?.dm).toEqual({ usados: 0, tope: 200 });
    expect(s.cupo?.publica).toBeUndefined();
    expect(s.cola?.pendientes).toBe(4);
    expect(s.ultimo_error?.texto).toBe('No salió');
    expect(s.desactualizada).toBe(true);
    expect(saludDe({ cuentaId: 'c', estado: 'ACTIVA', tokenValido: false }, ahora).token?.estado).toBe('INVALIDO');
    expect(saludDe({ cuentaId: 'c', estado: 'ACTIVA', tokenValido: true, tokenVenceEn: '2026-10-01T00:00:00Z' }, ahora).token?.estado).toBe('VENCIDO');
  });

  it('regla: ida y vuelta; el botón de WhatsApp es la acción PASAR_A_WHATSAPP', () => {
    const r = reglaDe(REGLA_API);
    expect(r.parametros).toEqual({ palabras: ['catálogo'], modo: 'PALABRA_EXACTA', excluir: ['no quiero'] });
    const dm = r.acciones.find((a) => a.tipo === 'ENVIAR_DM');
    expect(dm && dm.tipo === 'ENVIAR_DM' && dm.boton).toEqual({ titulo: 'Ir a WhatsApp', destino: 'WHATSAPP' });
    const { id: _id, campana_nombre: _n, ...nueva } = r as ReglaNueva & { id: string; campana_nombre?: string };
    const entrada = entradaDe(nueva);
    expect(entrada.acciones).toEqual([
      { tipo: 'RESPONDER_PUBLICO' },
      { tipo: 'ENVIAR_DM', texto: 'Hola, el catálogo' },
      { tipo: 'PASAR_A_WHATSAPP', texto: 'Ir a WhatsApp' },
      { tipo: 'ETIQUETAR', etiqueta: 'reel' },
    ]);
    expect(entrada).toMatchObject({ cuentaId: 'c1', publicacionExterna: 'm1', palabras: ['catálogo'], excluir: ['no quiero'], campanaId: 'camp1', prioridad: 80 });
  });

  it('embudo: suma las etapas de las publicaciones y conserva cada una', () => {
    const e = embudoDe({
      publicaciones: [
        { publicacionExterna: 'a', titulo: 'Reel', etapas: [{ etapa: 'COMENTARIO', personas: 10 }, { etapa: 'DM', personas: 8 }] },
        { publicacionExterna: 'b', etapas: [{ etapa: 'COMENTARIO', personas: 5 }] },
      ],
    });
    expect(e.etapas).toEqual([{ etapa: 'COMENTARIO', personas: 15 }, { etapa: 'DM', personas: 8 }]);
    expect(e.publicaciones.map((p) => p.id)).toEqual(['a', 'b']);
  });
});

describe('RedesAutoApi', () => {
  let api: RedesAutoApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(RedesAutoApi);
    http = TestBed.inject(HttpTestingController);
  });

  it('lista las cuentas y pausa o reanuda por su id', async () => {
    const lista = api.cuentas();
    http.expectOne(`${BASE}/cuentas`).flush([{ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'ACTIVA', revision: 1 }]);
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/cuentas/c1/salud`).flush({ cuentaId: 'c1', estado: 'ACTIVA' });
    expect((await lista)[0]).toMatchObject({ usuario: 'renaser', red: 'instagram', historial: null });

    const p = api.pausar('c1');
    const r = http.expectOne(`${BASE}/cuentas/c1/pausar`);
    expect(r.request.method).toBe('POST');
    r.flush({ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'PAUSADA', revision: 2 });
    expect((await p).estado).toBe('PAUSADA');

    const q = api.reanudar('c1');
    http.expectOne(`${BASE}/cuentas/c1/reanudar`).flush({ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'ACTIVA', revision: 3 });
    await q;
  });

  it('cambia qué hace la cuenta (PUT) y trae su propósito', async () => {
    const p = api.cambiarProposito('c1', { tipo: 'EVENTO', campana_id: 'camp1' });
    const r = http.expectOne(`${BASE}/cuentas/c1/proposito`);
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ tipo: 'EVENTO', campanaId: 'camp1', texto: null, boton: null, guia: null, preguntas: [] });
    r.flush({ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'escuela', estado: 'PAUSADA', revision: 3, proposito: { tipo: 'EVENTO', campanaId: 'camp1', campanaNombre: 'Octubre', valido: true } });
    const c = await p;
    expect(c.proposito).toMatchObject({ tipo: 'EVENTO', campana_id: 'camp1', campana_nombre: 'Octubre', valido: true, preguntas: [] });
  });

  it('la campaña de la regla: sin modo, con campaña es «una en especial»; «la de cada cuenta» no manda campaña', () => {
    expect(reglaDe(REGLA_API).campana_modo).toBe('EXPLICITA');
    expect(reglaDe({ ...REGLA_API, campanaId: null }).campana_modo).toBe('NINGUNA');
    expect(reglaDe({ ...REGLA_API, campanaId: null, campanaModo: 'CUENTA' }).campana_modo).toBe('CUENTA');
    const { id: _id, campana_nombre: _n, ...nueva } = reglaDe(REGLA_API) as ReglaNueva & { id: string; campana_nombre?: string };
    expect(entradaDe({ ...nueva, campana_modo: 'CUENTA' })).toMatchObject({ campanaModo: 'CUENTA', campanaId: null });
    expect(entradaDe({ ...nueva, campana_modo: 'EXPLICITA' })).toMatchObject({ campanaModo: 'EXPLICITA', campanaId: 'camp1' });
  });

  it('el simulador completo trae lo de cada cuenta y qué pasa con un mensaje sin regla', async () => {
    const p = api.simularCompleto({ id: 'r1' }, { tipo: 'mensaje', texto: 'hola' });
    const r = http.expectOne(`${BASE}/reglas/simular`);
    expect(r.request.body.evento.tipo).toBe('DM');
    r.flush({
      decisiones: [],
      porCuenta: [{ cuentaId: 'c1', usuario: 'escuela', red: 'instagram', propositoTipo: 'EVENTO', ofrece: { codigo: 'k3m9x2ab', nombre: 'Octubre', origen: 'CUENTA' }, aviso: null }],
      mensajeDirecto: [{ cuentaId: 'c1', usuario: 'escuela', red: 'instagram', propositoTipo: 'EVENTO', queHace: 'Habla solo de «Octubre».', ofrece: null }],
    });
    const s = await p;
    expect(s.por_cuenta[0]).toMatchObject({ usuario: 'escuela', proposito: 'EVENTO', ofrece: { codigo: 'k3m9x2ab', origen: 'CUENTA' } });
    expect(s.mensaje_directo[0].que_hace).toBe('Habla solo de «Octubre».');
  });

  it('lista las cuentas del token: sin credencial usa el del servidor; con ella, la pegada', async () => {
    const p = api.opcionesDeConexion('instagram');
    const r = http.expectOne(`${BASE}/cuentas/opciones`);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ red: 'INSTAGRAM' });
    r.flush({ tokenDelServidor: true, usaTokenDelServidor: true, cuentas: [{ idExterno: '178', usuario: 'renaser', pagina: 'Renaser', conectada: false }] });
    const o = await p;
    expect(o.aviso).toBeNull();
    expect(o.cuentas[0].usuario).toBe('renaser');

    const q = api.opcionesDeConexion('facebook', 'EAAB...');
    const r2 = http.expectOne(`${BASE}/cuentas/opciones`);
    expect(r2.request.body).toEqual({ red: 'FACEBOOK', credencial: 'EAAB...' });
    r2.flush({ tokenDelServidor: false, usaTokenDelServidor: false, aviso: 'Pega el token.', cuentas: [] });
    expect((await q).aviso).toBe('Pega el token.');
  });

  it('conecta la cuenta elegida con Idempotency-Key; sin token pegado no manda credencial', async () => {
    const p = api.conectarCuenta('instagram', '178', undefined, 'clave-1');
    const r = http.expectOne(`${BASE}/cuentas`);
    expect(r.request.method).toBe('POST');
    expect(r.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(r.request.body).toEqual({ red: 'INSTAGRAM', idExterno: '178' });
    r.flush({ id: 'c9', idExterno: '178', red: 'INSTAGRAM', usuario: 'renaser', estado: 'PAUSADA', revision: 1 });
    expect((await p).id).toBe('c9');

    const q = api.conectarCuenta('facebook', '11', 'EAAB...', 'clave-2');
    const r2 = http.expectOne(`${BASE}/cuentas`);
    expect(r2.request.body).toEqual({ red: 'FACEBOOK', idExterno: '11', credencial: 'EAAB...' });
    r2.flush({ id: 'c10', idExterno: '11', red: 'FACEBOOK', usuario: 'Escuela', estado: 'PAUSADA', revision: 1 });
    await q;
  });

  it('simula con una regla guardada (reglaId) o con un borrador (regla)', async () => {
    const a = api.simular({ id: 'r1' }, { tipo: 'comentario', texto: 'precio!!' });
    const r1 = http.expectOne(`${BASE}/reglas/simular`);
    expect(r1.request.body).toEqual({ reglaId: 'r1', evento: { tipo: 'COMENTARIO', texto: 'precio!!', publicacionExterna: null } });
    r1.flush({ decisiones: [{ paso: 'PALABRAS', resultado: 'COINCIDE' }] });
    expect((await a)[0].resultado).toBe('COINCIDE');

    const { id: _i, ...borrador } = reglaDe(REGLA_API);
    const b = api.simular(borrador, { tipo: 'comentario', texto: 'hola' });
    const r2 = http.expectOne(`${BASE}/reglas/simular`);
    expect(r2.request.body.regla.palabras).toEqual(['catálogo']);
    r2.flush({ decisiones: [] });
    expect(await b).toEqual([]);
  });

  it('crea la regla con Idempotency-Key y la devuelve en la forma de la pantalla', async () => {
    const p = api.crearRegla(reglaDe(REGLA_API) as unknown as ReglaNueva, 'k1');
    const r = http.expectOne(`${BASE}/reglas`);
    expect(r.request.headers.get('Idempotency-Key')).toBe('k1');
    r.flush(REGLA_API);
    expect((await p).parametros.palabras).toEqual(['catálogo']);
  });

  it('manda los filtros del registro solo si tienen valor', async () => {
    const p = api.interacciones({ cuenta: 'c1', q: '  maria ', resultado: '' });
    const r = http.expectOne((x) => x.url === `${BASE}/interacciones`);
    expect(r.request.params.get('cuenta')).toBe('c1');
    expect(r.request.params.get('q')).toBe('maria');
    expect(r.request.params.has('resultado')).toBe(false);
    r.flush([{ id: 'i1', cuentaId: 'c1', ocurrioEn: '2026-10-15T10:00:00Z', resultado: 'IGNORADO', tipo: 'COMENTARIO', motivo: 'Tenía una palabra excluida' }]);
    expect((await p)[0]).toMatchObject({ cuenta_id: 'c1', resultado: 'IGNORADO' });
  });

  it('pide el embudo con cuenta, publicación y fechas', async () => {
    const p = api.embudo('c1', 'p1', '2026-10-01', '2026-10-15');
    const r = http.expectOne((x) => x.url === `${BASE}/embudo`);
    expect(r.request.params.get('cuenta')).toBe('c1');
    expect(r.request.params.get('publicacion')).toBe('p1');
    expect(r.request.params.get('desde')).toBe('2026-10-01');
    r.flush({ publicaciones: [] });
    expect((await p).etapas).toEqual([]);
  });

  it('el puente devuelve el enlace y el QR', async () => {
    const p = api.puente('camp1', 'tiktok');
    const r = http.expectOne((x) => x.url === `${BASE}/puente`);
    expect(r.request.params.get('red')).toBe('TIKTOK');
    r.flush({ enlace: 'https://wa.me/519?text=(c%3Aoct)', qrPng: 'iVBOR' });
    expect(await p).toEqual({ enlace: 'https://wa.me/519?text=(c%3Aoct)', qr_png: 'iVBOR', entradas: null });
  });

  it('el puente trae cuántas personas ya entraron por ese enlace', async () => {
    const p = api.puente('camp1', 'instagram');
    http.expectOne((x) => x.url === `${BASE}/puente`).flush({ enlace: 'https://wa.me/519', qrPng: 'iVBOR', entradas: 7 });
    expect((await p).entradas).toBe(7);
  });

  it('la interacción trae el usuario, la publicación y el estado de cada pierna', async () => {
    const p = api.interacciones({});
    http.expectOne((x) => x.url === `${BASE}/interacciones`).flush([
      {
        id: 'i1', cuentaId: 'c1', ocurrioEn: '2026-10-15T10:00:00Z', resultado: 'COINCIDIO', tipo: 'COMENTARIO', usuario: 'rosa_ig',
        publicacionExterna: '1800', publicacionTitulo: 'Reel del taller', piernaPublica: 'ENVIADA', piernaPrivada: 'INCIERTA',
      },
    ]);
    expect((await p)[0]).toMatchObject({
      usuario: 'rosa_ig', publicacion_titulo: 'Reel del taller', pierna_publica: 'ENVIADA', pierna_privada: 'INCIERTA',
    });
  });

  it('la regla trae el nombre de su campaña', () => {
    expect(reglaDe({ ...REGLA_API, campanaNombre: 'Octubre' }).campana_nombre).toBe('Octubre');
  });

  it('una cuenta que descansa dice a qué hora vuelve (lo sabe el portero)', async () => {
    const lista = api.cuentas();
    http.expectOne(`${BASE}/cuentas`).flush([{ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'LIMITADA', revision: 1 }]);
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/cuentas/c1/salud`).flush({ cuentaId: 'c1', estado: 'LIMITADA', reanudaEn: '2026-10-15T16:00:00Z' });
    expect((await lista)[0].reanuda_en).toBe('2026-10-15T16:00:00Z');
  });

  it('la lista trae cómo salió la última importación de conversaciones, y la que pide reconectar no pregunta', async () => {
    const lista = api.cuentas();
    http.expectOne(`${BASE}/cuentas`).flush([
      { id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'PAUSADA', revision: 1 },
      { id: 'c2', idExterno: '2', red: 'FACEBOOK', usuario: 'Escuela', estado: 'REQUIERE_RECONEXION', revision: 1 },
    ]);
    await new Promise((r) => setTimeout(r));
    http.expectNone(`${BASE}/cuentas/c2/salud`);
    http.expectOne(`${BASE}/cuentas/c1/salud`).flush({
      cuentaId: 'c1',
      estado: 'PAUSADA',
      historial: { estado: 'ERROR', en: '2026-10-16T10:00:00Z', conversaciones: 0, mensajes: 0, aviso: 'Activa «Permitir acceso a los mensajes».' },
    });
    const [ig, fb] = await lista;
    expect(ig.historial).toEqual({ estado: 'ERROR', en: '2026-10-16T10:00:00Z', conversaciones: 0, mensajes: 0, aviso: 'Activa «Permitir acceso a los mensajes».' });
    expect(fb.historial).toBeUndefined();
  });

  it('trae las conversaciones recientes: un POST al CRM, sin cuerpo ni token, y el resultado en la forma de la pantalla', async () => {
    const p = api.importarConversaciones('c1');
    const r = http.expectOne(`${BASE}/cuentas/c1/importar-conversaciones`);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toBeNull();
    r.flush({ estado: 'OK', conversaciones: 2, mensajesNuevos: 5, mensajesRepetidos: 1, aviso: null });
    expect(await p).toEqual({ estado: 'OK', conversaciones: 2, mensajesNuevos: 5, mensajesRepetidos: 1, aviso: null });
  });

  it('cambia los límites de una cuenta y deshace una unión de fichas', async () => {
    const a = api.cambiarLimites('c1', { privadaH: 300 });
    const r = http.expectOne(`${BASE}/cuentas/c1/limites`);
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ privadaH: 300 });
    r.flush({ id: 'c1', idExterno: '1', red: 'INSTAGRAM', usuario: 'renaser', estado: 'ACTIVA', revision: 2, limites: { privada_h: 300 } });
    expect((await a).limites?.privada_h).toBe(300);

    const b = api.deshacerUnion('k1');
    const u = http.expectOne(`${BASE}/contactos/k1/deshacer-union`);
    expect(u.request.method).toBe('POST');
    u.flush(null, { status: 204, statusText: 'No Content' });
    await b;
  });

  it('traduce los fallos a palabras de la consola, sin el mensaje del servidor', async () => {
    const p = api.reglas();
    http.expectOne(`${BASE}/reglas`).flush({ message: 'java.lang.NullPointerException at ...' }, { status: 503, statusText: 'x' });
    const e = await p.catch((x) => x);
    expect(e).toBeInstanceOf(FalloRedesAuto);
    expect(e.message).toContain('no responde');
    expect(e.message).not.toContain('Exception');

    const q = api.reglas();
    http.expectOne(`${BASE}/reglas`).error(new ProgressEvent('error'));
    expect((await q.catch((x) => x)).message).toContain('No hay conexión');

    const c = api.activarRegla('r1', true);
    http.expectOne(`${BASE}/reglas/r1/activar`).flush({ code: 'capacidad_ausente' }, { status: 422, statusText: 'x' });
    expect((await c.catch((x) => x)).message).toContain('no permite esa acción');
  });
});

describe('palabras llanas', () => {
  it('estados de cuenta', () => {
    expect(estadoDeCuenta('ACTIVA').texto).toBe('Funciona');
    expect(estadoDeCuenta('REQUIERE_RECONEXION').texto).toBe('Pide volver a conectarla');
    expect(estaEncendida('LIMITADA')).toBe(true);
    expect(estaEncendida('PAUSADA')).toBe(false);
    expect(estaEncendida('REQUIERE_RECONEXION')).toBe(false);
  });

  it('el motivo no enseña códigos crudos', () => {
    expect(motivoLegible('EXCLUIDO')).toContain('no atender');
    expect(motivoLegible('CODIGO_RARO_NUEVO')).toBe('Sin más detalle.');
    expect(motivoLegible('Ya tenía una respuesta de hoy')).toBe('Ya tenía una respuesta de hoy');
    expect(motivoLegible(null)).toBe('Sin más detalle.');
  });

  it('nunca ofrece reenviar a ciegas lo que salió o quizá salió', () => {
    const t = accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'INCIERTA', motivo: 'INCIERTO' });
    expect(t).toContain('No lo reenviamos');
    expect(accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'ENVIADA' })).toBeNull();
    expect(accionSugerida({ resultado: 'COINCIDIO', pierna_privada: 'FALLIDA' })).toContain('Escríbele tú');
  });
});
