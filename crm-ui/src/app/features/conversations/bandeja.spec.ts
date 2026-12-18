import { AparienciaStore } from '../../core/apariencia/apariencia';
import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { PaseApi, PaseHumano } from '../../core/conversaciones/pase-api';
import { BandejaConversaciones, CLAVE_NUMERO, ESPERA_BUSQUEDA_MS, mezclar } from './bandeja';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { lineasDe } from './linea-chat';
import { terminacionDeContacto } from './identidad';

export const ID = (n: number) => `0192a000-0000-7000-8000-${String(n).padStart(12, '0')}`;
const minutosAtras = (m: number) => new Date(Date.now() - m * 60_000).toISOString();
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();

export function conversacion(extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi {
  return {
    conversation_id: ID(1), interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true,
    window_until: enHoras(20), last_activity: minutosAtras(20.5), operador_id: null, responsable: null,
    contacto: { id: 'k1', nombre: 'Rosa Quispe' }, ...extra,
  };
}

export function mensaje(sequence: number, extra: Partial<MensajeBandeja> = {}): MensajeBandeja {
  return {
    message_id: ID(100 + sequence), sequence, direction: 'ENTRANTE', content: { type: 'text', text: { body: `mensaje ${sequence}` } },
    occurred_at: minutosAtras(30 - sequence), source: 'WHATSAPP', execution: null, delivery: null, ...extra,
  };
}

let paseDePrueba: PaseHumano | null = null;

describe('Los chats de Conversaciones (specs 011 y 052)', () => {
  let f: ComponentFixture<BandejaConversaciones>;
  let http: HttpTestingController;
  const consultar = vi.fn();

  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  /** Espera a que salga un pedido que cumpla `pred` y lo devuelve (exactamente uno). */
  async function pedido(pred: (r: HttpRequest<unknown>) => boolean): Promise<TestRequest> {
    for (let i = 0; i < 30; i++) {
      const r = http.match(pred);
      if (r.length === 1) return r[0];
      if (r.length > 1) throw new Error(`${r.length} pedidos iguales`);
      await new Promise((res) => setTimeout(res, 0));
    }
    throw new Error('No salió el pedido esperado');
  }
  const lista = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones';
  const marcas = (id = ID(1)) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/marcas`;
  const boton = (texto: string, dentro: ParentNode = el()) => [...dentro.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.replace(/\s+/g, ' ').trim().startsWith(texto))!;
  const pulsar = (b: HTMLElement) => {
    b.click();
    f.detectChanges();
  };
  const delMenu = (menu: string, opcion: string) => {
    pulsar(el().querySelector<HTMLButtonElement>(`[aria-label="${menu}"]`)!);
    pulsar([...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((b) => b.textContent?.includes(opcion))!);
  };
  /** «Red» y «Cuenta» están en «Más filtros», del menú de los chats. */
  const abrirMas = () => delMenu('Más opciones', 'Más filtros');
  const hilo = (id = ID(1)) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/mensajes` && r.method === 'GET';

  async function montar(query: Record<string, string> = {}): Promise<void> {
    f = TestBed.createComponent(BandejaConversaciones);
    f.componentRef.setInput('consulta', convertToParamMap(query));
    f.detectChanges();
    await paso();
  }

  async function abrirPrimera(mensajes: MensajeBandeja[] = [mensaje(5), mensaje(6)], cursor: string | null = null): Promise<void> {
    el().querySelector<HTMLButtonElement>('.cv-fila')!.click();
    f.detectChanges();
    (await pedido(hilo())).flush({ items: mensajes, next_cursor: cursor });
    await paso();
  }

  beforeEach(() => {
    consultar.mockClear();
    sessionStorage.clear();
    localStorage.removeItem(CLAVE_NUMERO);
    paseDePrueba = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: PaseApi, useValue: { leer: vi.fn(async () => paseDePrueba) } },
        { provide: AtencionPendiente, useValue: { total: signal(2), items: signal([]), sinConexion: signal(false), consultar } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    f?.destroy();
    // La lista de números (spec 025) la piden la bandeja y el panel de exportar; los tests que no la usan la dejan vacía.
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    // El puntaje del coach (spec 043) lo piden las filas; estos tests no lo usan.
    http.match((r) => r.url.endsWith('/scorecard')).forEach((r) => r.flush({}, { status: 404, statusText: 'sin calificar' }));
    http.verify();
  });

  it('las de redes llevan chip con icono y texto, se filtran por red, dicen de dónde vinieron y, con la ventana cerrada, no ofrecen escribir (spec 014)', async () => {
    await montar();
    (await pedido(lista)).flush({
      items: [
        conversacion(),
        {
          ...conversacion({ conversation_id: ID(2), interlocutor: 'ig-77', contacto: null, state: 'TOMADA', responsable: 'CONSOLA', window_until: enHoras(-3) }),
          canal: 'instagram',
          red: 'INSTAGRAM',
          origen: { red: 'INSTAGRAM', usuario: 'renaser', publicacionExterna: 'm1', reglaId: 'r1' },
        } as ConversacionBandejaApi,
      ],
      next_cursor: null,
    });
    await paso();

    const filas = [...el().querySelectorAll('.cv-fila')];
    expect(filas.length).toBe(2);
    expect(filas[0].textContent).not.toContain('Instagram');
    expect(filas[1].textContent).toContain('IG · @renaser');
    expect(filas[1].querySelector('app-icono')).toBeTruthy();

    abrirMas();
    // filtro «Red»: lo hace el servidor (el CRM lo pasa al bot), no solo lo ya cargado
    const red = el().querySelector<HTMLSelectElement>('select[aria-label="Red"]')!;
    red.value = 'instagram';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: [] });
    const soloIg = await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM');
    soloIg.flush({
      items: [
        {
          ...conversacion({ conversation_id: ID(2), interlocutor: 'instagram:77', contacto: null, state: 'TOMADA', responsable: 'CONSOLA', window_until: enHoras(-3) }),
          canal: 'instagram',
          red: 'INSTAGRAM',
          usuario: 'rosa_ig',
          cuenta_usuario: 'escuela_renaser',
        } as ConversacionBandejaApi,
      ],
      next_cursor: null,
    });
    await paso();
    expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    // sin «Vino de» (no hay vínculo), el chip dice de qué cuenta nuestra es (no el @ de la persona)
    expect(el().querySelector('.cv-fila')!.textContent).toContain('IG · @escuela_renaser');
    // el título es la persona (@usuario en Instagram); el chip, la cuenta nuestra
    expect(el().querySelector('.cv-fila-titulo')!.textContent).toContain('@rosa_ig');
    red.value = 'facebook';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => lista(r) && r.params.get('red') === 'FACEBOOK')).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().textContent).toContain('Todavía no hay conversaciones de Facebook.');
    red.value = '';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    const todas = await pedido((r) => lista(r) && !r.params.has('red'));
    todas.flush({
      items: [
        conversacion(),
        {
          ...conversacion({ conversation_id: ID(2), interlocutor: 'ig-77', contacto: null, state: 'TOMADA', responsable: 'CONSOLA', window_until: enHoras(-3) }),
          canal: 'instagram',
          red: 'INSTAGRAM',
          origen: { red: 'INSTAGRAM', usuario: 'renaser', publicacionExterna: 'm1', reglaId: 'r1' },
        } as ConversacionBandejaApi,
      ],
      next_cursor: null,
    });
    await paso();

    // abrir la de Instagram
    el().querySelectorAll<HTMLButtonElement>('.cv-fila')[1].click();
    f.detectChanges();
    (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    (await pedido((r) => r.url === '/api/admin/redes/automatizaciones/reglas')).flush([
      { id: 'r1', activa: true, version: 1, revision: 1, alcance: 'PUBLICACION', disparador: 'PALABRA_EN_COMENTARIO', publicacionTitulo: 'Reel del 12/10', palabras: ['catálogo'], acciones: [] },
    ]);
    await paso();
    const vino = el().querySelector('.vino-de')!;
    expect(vino.textContent).toContain('Vino de un comentario');
    expect(vino.textContent).toContain('@renaser');
    expect(vino.textContent).toContain('Reel del 12/10');
    expect(vino.textContent).toContain('«catálogo»');
    expect(el().querySelector('app-responder .cerrada')?.textContent).toContain('Instagram no permite escribirle');
    expect(el().querySelector('app-responder textarea')).toBeNull();
  });

  it('«Cuenta» aparece con Instagram o Facebook, filtra en el servidor y el vacío dice el porqué', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    pulsar(boton('Te esperan'));
    await paso();
    (await pedido((r) => lista(r) && r.params.get('pending') === 'true')).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    abrirMas();
    expect(el().querySelector('select[aria-label="Cuenta"]')).toBeNull(); // con «Todas las redes» no hay selector de cuenta

    const red = el().querySelector<HTMLSelectElement>('select[aria-label="Red"]')!;
    red.value = 'instagram';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({
      items: [
        { id: ID(51), red: 'FACEBOOK', usuario: 'escuela_renaser' },
        { id: ID(52), red: 'INSTAGRAM', usuario: 'escuela_renaser' },
        { id: ID(53), red: 'INSTAGRAM', usuario: 'kelin.merma' },
      ],
    });
    (await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM' && !r.params.has('cuenta'))).flush({ items: [], next_cursor: null, total: 0, total_en_todas: 8 });
    await paso();
    const cuenta = el().querySelector<HTMLSelectElement>('select[aria-label="Cuenta"]')!;
    const opciones = [...cuenta.options].map((o) => o.textContent!.trim());
    expect(opciones).toEqual(['Todas las cuentas de Instagram', '@escuela_renaser', '@kelin.merma']);
    expect(el().textContent).toContain('No hay conversaciones de Instagram en esta vista. Prueba con «Todos».');

    cuenta.value = ID(52);
    cuenta.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM' && r.params.get('cuenta') === ID(52))).flush({
      items: [],
      next_cursor: null,
      total: 0,
      total_en_todas: 3,
    });
    await paso();
    expect(el().textContent).toContain('No hay conversaciones de @escuela_renaser en esta vista. Prueba con «Todos».');

    // Cambiar de red vuelve a «Todas las cuentas» y el selector se ajusta a las cuentas de Facebook.
    red.value = 'facebook';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => lista(r) && r.params.get('red') === 'FACEBOOK' && !r.params.has('cuenta'))).flush({ items: [], next_cursor: null, total: 0, total_en_todas: 0 });
    await paso();
    expect([...el().querySelector<HTMLSelectElement>('select[aria-label="Cuenta"]')!.options].map((o) => o.textContent!.trim())).toEqual(['Todas las cuentas de Facebook', '@escuela_renaser']);
    // WhatsApp no tiene cuentas: el selector se va.
    red.value = 'whatsapp';
    red.dispatchEvent(new Event('change'));
    f.detectChanges();
    (await pedido((r) => lista(r) && r.params.get('red') === 'WHATSAPP')).flush({ items: [], next_cursor: null, total: 0, total_en_todas: 0 });
    await paso();
    expect(el().querySelector('select[aria-label="Cuenta"]')).toBeNull();
  });

  it('en las de redes muestra el nombre público o el @usuario, y la importada sin tráfico en vivo se ve «Importada»', async () => {
    await montar();
    const deRed = (n: number, extra: Partial<ConversacionBandejaApi>) =>
      ({
        ...conversacion({ conversation_id: ID(n), interlocutor: `messenger:${n}`, contacto: null, state: 'AUTOMATICA', pending: false, window_until: enHoras(23.7) }),
        canal: 'messenger',
        ...extra,
      }) as ConversacionBandejaApi;
    (await pedido(lista)).flush({
      items: [
        deRed(11, { nombre: 'Rosa Quispe', importada: true }),
        deRed(12, { canal: 'instagram', usuario: 'kelin.merma', importada: true }),
        deRed(13, { canal: 'instagram' }),
        deRed(14, { nombre: 'Luz Peña', importada: false }),
      ],
      next_cursor: null,
    });
    await paso();
    const filas = [...el().querySelectorAll('.cv-fila')].map((f) => f.textContent!.replace(/\s+/g, ' '));
    expect(filas[0]).toContain('Rosa Quispe');
    expect(filas[0]).toContain('Importada');
    expect(filas[0]).not.toContain('Bot');
    expect(filas[0]).not.toContain('Persona de Messenger');
    expect(filas[1]).toContain('@kelin.merma');
    expect(filas[2]).toContain('Persona de Instagram'); // sin nombre ni usuario: el genérico
    expect(filas[3]).toContain('Bot'); // con tráfico en vivo sí la atiende el bot
    expect(filas[3]).not.toContain('Importada');
  });

  it('abre en «Todos» y cada fila dice quién es, cuándo, lo último que se dijo y quién la lleva', async () => {
    await montar();
    const req = await pedido(lista);
    expect(req.request.params.has('pending')).toBe(false);
    expect(req.request.params.get('archivadas')).toBe('false');
    expect(req.request.params.get('limit')).toBe('30');
    req.flush({
      items: [
        conversacion({ no_leidos: 2, fijada: true, ultimo_mensaje: mensaje(9, { content: { type: 'text', body: '¿Me ayudan?' } }) }),
        conversacion({ conversation_id: ID(2), interlocutor: '51999888776', state: 'TOMADA', pending: false, responsable: 'OTRA_PERSONA', contacto: null }),
        conversacion({
          conversation_id: ID(3), state: 'AUTOMATICA', pending: false, contacto: { id: 'k3', nombre: 'Luis' },
          ultimo_mensaje: mensaje(9, { direction: 'SALIENTE', source: 'RESPUESTA', content: { type: 'text', body: 'Empieza a las 9' } }),
        }),
        conversacion({
          conversation_id: ID(4), state: 'TOMADA', responsable: 'CONSOLA', pending: false, window_until: new Date(Date.now() + 39.5 * 60_000).toISOString(),
          ultimo_mensaje: mensaje(9, { direction: 'SALIENTE', source: 'MANUAL', execution: 'ACEPTADO', delivery: 'read', content: { type: 'text', body: 'Va' } }),
        }),
      ],
      next_cursor: null,
    });
    await paso();

    const filas = [...el().querySelectorAll('.cv-fila')];
    const texto = filas.map((x) => x.textContent!.replace(/\s+/g, ' '));
    expect(filas.slice(0, 2).map((x) => x.querySelector('.cv-fila-titulo')?.textContent?.trim())).toEqual(['Rosa Quispe', '+51 999 888 776']);
    expect(texto[0]).toContain('¿Me ayudan?');
    expect(texto[0]).toContain('Espera 20 min');
    expect(texto[0]).toContain('Fijado');
    expect(filas[0].querySelector('app-contador')?.textContent).toContain('2');
    expect(texto[1]).toContain('Otra persona');
    expect(texto[2]).toContain('Bot: Empieza a las 9');
    expect(texto[3]).toContain('Leído: Va');
    expect(texto[3]).toContain('Quedan 39 min');
    // «Te esperan» lleva el mismo contador que el menú.
    expect(boton('Te esperan').textContent).toContain('2');
  });

  it('cada vista pide lo suyo y «Postulantes», en «Más filtros», viaja también en «Cargar más»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.nota')?.textContent).toContain('Todavía no hay chats');

    pulsar(boton('No leídos'));
    await paso();
    const sinLeer = await pedido(lista);
    expect(sinLeer.request.params.get('noLeidas')).toBe('true');
    sinLeer.flush({ items: [], next_cursor: null });

    abrirMas();
    pulsar(boton('Postulantes'));
    await paso();
    const postulantes = await pedido(lista);
    expect(postulantes.request.params.get('postulantes')).toBe('solo');
    postulantes.flush({ items: [conversacion({ state: 'AUTOMATICA', pending: false })], next_cursor: 'cursor-2' });
    await paso();
    expect(el().querySelector('.mas-filtros .filtro.activo')?.textContent).toContain('Postulantes');

    pulsar(el().querySelector<HTMLButtonElement>('.cargar-mas')!);
    const mas = await pedido(lista);
    expect(mas.request.params.get('postulantes')).toBe('solo');
    expect(mas.request.params.get('cursor')).toBe('cursor-2');
    mas.flush({ items: [conversacion({ conversation_id: ID(3), state: 'AUTOMATICA', pending: false })], next_cursor: null });
    await paso();
    expect(el().querySelectorAll('.cv-fila')).toHaveLength(2);
    expect(el().querySelector('.cargar-mas')).toBeNull();
  });

  it('buscar espera a que se termine de escribir, busca en todos los chats y enseña dónde aparece', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    const campo = el().querySelector<HTMLInputElement>('input[type="search"]')!;
    for (const q of ['vou', 'voucher']) {
      campo.value = q;
      campo.dispatchEvent(new Event('input'));
    }
    await paso();
    http.expectNone(lista);
    await new Promise((r) => setTimeout(r, ESPERA_BUSQUEDA_MS + 20));
    await paso();
    const req = await pedido(lista);
    expect(req.request.params.get('search')).toBe('voucher');
    expect(req.request.params.get('postulantes')).toBe('todos');
    expect(req.request.params.has('archivadas')).toBe(false);
    req.flush({ items: [conversacion({ archivada: true, coincidencia: '…te mandé el voucher ayer' })], next_cursor: null });
    await paso();
    const fila = el().querySelector('.cv-fila')!;
    expect(fila.textContent).toContain('te mandé el voucher ayer');
    expect(fila.textContent).toContain('Archivado');
  });

  it('«Archivados» dice cuántos hay, abre los archivados y vuelve', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null, archivadas_total: 4 });
    await paso();
    const fila = () => el().querySelector<HTMLButtonElement>('button.archivados')!;
    expect(fila().textContent).toContain('4');
    pulsar(fila());
    await paso();
    const req = await pedido(lista);
    expect(req.request.params.get('archivadas')).toBe('true');
    req.flush({ items: [], next_cursor: null, archivadas_total: 4 });
    await paso();
    expect(el().querySelector('.nota')?.textContent).toContain('No hay chats archivados');
    pulsar(fila());
    await paso();
    (await pedido((r) => lista(r) && r.params.get('archivadas') === 'false')).flush({ items: [], next_cursor: null });
  });

  it('abrir un chat marca dónde empieza lo no leído y lo da por leído hasta lo que se vio', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ no_leidos: 2 })], next_cursor: null });
    await paso();
    await abrirPrimera([mensaje(4), mensaje(5), mensaje(6)]);
    const req = await pedido(marcas());
    expect(req.request.body).toEqual({ leida: true, hasta: 6 });
    expect(el().querySelector('.cv-fila app-contador')?.textContent?.trim()).toBeFalsy();
    const renglones = [...el().querySelectorAll('.cv-mensajes > li')].map((x) => x.textContent!.replace(/\s+/g, ' ').trim());
    const i = renglones.indexOf('2 mensajes no leídos');
    expect(renglones[i + 1]).toContain('mensaje 5');
    req.flush({ conversation_id: ID(1), no_leidos: 0, marcada_no_leida: false, archivada: false, fijada: false });
    (await pedido(lista)).flush({ items: [conversacion({ no_leidos: 0 })], next_cursor: null });
    await paso();
    http.expectNone(marcas());
  });

  it('fijar y archivar salen del menú de la fila, se ven al instante y, si fallan, se deshacen', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    const delMenu = (texto: string) => {
      pulsar(el().querySelector<HTMLButtonElement>('[aria-label="Opciones de Rosa Quispe"]')!);
      pulsar([...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((b) => b.textContent?.includes(texto))!);
    };
    delMenu('Fijar arriba');
    expect(el().querySelector('.cv-fila')?.textContent).toContain('Fijado');
    const req = await pedido(marcas());
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ fijada: true });
    req.flush({}, { status: 503, statusText: 'x' });
    await paso();
    expect(el().querySelector('.cv-fila')?.textContent).not.toContain('Fijado');
    expect(el().querySelector('.nota.mala')?.textContent).toContain('El bot no responde');

    delMenu('Archivar');
    const archivar = await pedido(marcas());
    expect(archivar.request.body).toEqual({ archivada: true });
    archivar.flush({});
    (await pedido(lista)).flush({ items: [], next_cursor: null, archivadas_total: 1 });
    await paso();
    expect(el().querySelectorAll('.cv-fila')).toHaveLength(0);
  });

  it('lo importado de Meta se marca «importado», dice que escribió la cuenta y no muestra estado de envío', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(1, { content: { type: 'text', body: 'Hola, ¿tienen el catálogo?', importado: true, de: 'PERSONA' } }),
      mensaje(2, { direction: 'SALIENTE', source: 'WHATSAPP', content: { type: 'text', body: 'Claro, te lo enviamos', importado: true, de: 'CUENTA' } }),
      mensaje(3, { content: { type: 'text', text: { body: 'Gracias, ahora en vivo' } } }),
    ], 'antes');

    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas.map((b) => b.querySelector('.autor, .sr-only')?.textContent)).toEqual(['La persona:', 'La cuenta', 'La persona:']);
    expect(burbujas.map((b) => !!b.querySelector('.importado'))).toEqual([true, true, false]);
    expect(burbujas[1].querySelector('.importado')?.textContent).toBe('importado');
    expect(burbujas[1].querySelector('.entrega')).toBeNull();
    expect(burbujas[0].querySelector('.cv-texto')?.textContent).toBe('Hola, ¿tienen el catálogo?');
  });

  it('un archivo entrante se ve en el hilo con la URL del CRM, su leyenda debajo; el saliente no pinta archivo (spec 048)', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(1, { content: { type: 'image', image: { id: 'x', caption: 'Mi voucher' } } }),
      mensaje(2, { direction: 'SALIENTE', source: 'MANUAL', content: { type: 'image', image: { id: 'y' } } }),
    ]);
    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas[0].querySelector('img.miniatura')?.getAttribute('src')).toBe(`/api/bandeja/conversaciones/${ID(1)}/mensajes/${ID(101)}/medio`);
    expect(burbujas[0].querySelector('.cv-texto')?.textContent).toContain('Mi voucher');
    expect(burbujas[1].querySelector('img')).toBeNull();
  });

  it('al abrir una conversación enseña quién escribió, el estado de cada envío y los enlaces a la ficha', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(5, { content: { type: 'text', text: { body: 'Quiero hablar con alguien' } } }),
      mensaje(6, { direction: 'SALIENTE', source: 'RESPUESTA', content: { type: 'text', body: 'Te paso con el equipo' }, execution: 'ACEPTADO', delivery: 'read' }),
      mensaje(7, { direction: 'SALIENTE', source: 'MANUAL', content: { type: 'text', body: 'Hola Rosa' }, execution: 'INCIERTO' }),
    ], 'antes');

    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas.map((b) => b.querySelector('.autor, .sr-only')?.textContent)).toEqual(['La persona:', 'Bot', 'El equipo:']);
    expect(burbujas[0].querySelector('.entrega')).toBeNull();
    expect(burbujas[1].querySelector('.entrega')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Leído');
    expect(burbujas[2].querySelector('.entrega')?.textContent).toContain('Sin confirmar');
    expect(el().querySelector('.cv-fila.activa')).not.toBeNull();

    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    const enlaces = [...el().querySelectorAll<HTMLAnchorElement>('app-ficha-chat a')];
    expect(enlaces.map((a) => a.textContent?.trim())).toEqual(['Ver en Contactos', 'Programar seguimiento']);
    expect(enlaces[0].getAttribute('href')).toBe('/contactos/k1');
    expect(enlaces[1].getAttribute('href')).toBe(`/contactos/k1?seguimiento=nuevo&conversacion=${ID(1)}`);
    expect(el().querySelector('.cv-fila .estado')?.textContent).toContain('Espera 20 min');
    // Sin pase no hay nota interna.
    expect(el().querySelector('.nota-interna')).toBeNull();

    // «Ver mensajes anteriores» pide la página de antes y la pone arriba.
    el().querySelector<HTMLButtonElement>('.anteriores button')!.click();
    f.detectChanges();
    const anteriores = await pedido(hilo());
    expect(anteriores.request.params.get('cursor')).toBe('antes');
    anteriores.flush({ items: [mensaje(3), mensaje(4)], next_cursor: null });
    await paso();
    expect([...el().querySelectorAll('.cv-mensajes .cv-texto')].map((p) => p.textContent)).toEqual([
      'mensaje 3', 'mensaje 4', 'Quiero hablar con alguien', 'Te paso con el equipo', 'Hola Rosa',
    ]);
    expect(el().querySelector('.anteriores')).toBeNull();
  });

  it('avisa si la tiene otra persona, sin hablar de la ventana', async () => {
    await montar();
    (await pedido(lista)).flush({
      items: [conversacion({ state: 'TOMADA', pending: false, responsable: 'OTRA_PERSONA', window_until: minutosAtras(60), contacto: null })],
      next_cursor: null,
    });
    await paso();
    await abrirPrimera();
    expect(el().querySelector('app-responder .cerrada')?.textContent).toContain('Lo tiene otra persona');
    expect(el().querySelector('app-responder')?.textContent).not.toContain('plantilla');
    expect(el().querySelector('app-responder textarea')).toBeNull();
    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    expect(el().querySelector('app-ficha-chat')?.textContent).toContain('No está en Contactos');
  });

  it('con ?id= abre esa conversación aunque no esté en la lista: la busca en el bot', async () => {
    await montar({ id: ID(9) });
    (await pedido((r) => lista(r) && r.params.get('limit') === '30')).flush({ items: [], next_cursor: null });
    (await pedido((r) => lista(r) && r.params.get('limit') === '100' && r.params.get('pending') === 'true')).flush({ items: [] });
    (await pedido((r) => lista(r) && r.params.get('state') === 'TOMADA')).flush({
      items: [conversacion({ conversation_id: ID(9), state: 'TOMADA', pending: false, responsable: 'CONSOLA' })],
    });
    (await pedido(hilo(ID(9)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    expect(el().querySelector('.cv-hilo-titulo')?.textContent).toContain('Rosa Quispe');
  });

  it('si el bot no responde lo dice en llano, sin cerrar nada', async () => {
    await montar();
    (await pedido(lista)).flush({ code: 'bandeja_no_disponible', message: 'timeout 3000ms' }, { status: 503, statusText: 'No disponible' });
    await paso();
    const aviso = el().querySelector('.nota.mala')!.textContent!;
    expect(aviso).toContain('El bot no responde');
    expect(aviso).not.toContain('timeout');
  });

  it('los mensajes nuevos no mueven el hilo mientras se escribe: aparece «1 mensaje nuevo · Ver»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    f.debugElement.injector.get(ConversacionAbierta).escribir('Hola, ya te');

    // Alguien está leyendo más arriba.
    const caja = el().querySelector<HTMLElement>('.hilo')!;
    Object.defineProperties(caja, { scrollHeight: { value: 2000 }, clientHeight: { value: 500 } });
    caja.scrollTop = 1500;
    caja.dispatchEvent(new Event('scroll'));
    caja.scrollTop = 800;
    caja.dispatchEvent(new Event('scroll'));
    const sondeo = (f.componentInstance as unknown as { sondear(): Promise<void> }).sondear();
    (await pedido(lista)).flush({ items: [conversacion({ revision: 4, no_leidos: 1 })], next_cursor: null });
    (await pedido(hilo())).flush({ items: [mensaje(5), mensaje(6), mensaje(7)], next_cursor: null });
    await sondeo;
    await paso();

    const nuevos = el().querySelector<HTMLButtonElement>('button.nuevos')!;
    expect(nuevos.textContent).toContain('1 mensaje nuevo · Ver');
    // Todavía no lo vio: no queda leído para el equipo hasta que baja.
    http.expectNone(marcas());
    nuevos.click();
    f.detectChanges();
    const leido = await pedido(marcas());
    expect(leido.request.body).toEqual({ leida: true, hasta: 7 });
    leido.flush({});
    await paso();
    http.match(lista).forEach((r) => r.flush({ items: [conversacion({ revision: 4 })], next_cursor: null }));
    expect(el().querySelector('button.nuevos')).toBeNull();
  });
  describe('varios números de WhatsApp (spec 025, AC-09 y AC-15)', () => {
    const NUMEROS = [
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
      { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'ACTIVO' },
    ];
    const numeros = (r: HttpRequest<unknown>) => r.url === '/api/admin/numeros-whatsapp';
    const selector = () => el().querySelector<HTMLElement>('app-numeros-chat nav');

    it('con un solo número no hay filtro ni etiqueta en los chats', async () => {
      await montar();
      (await pedido(numeros)).flush([NUMEROS[0]]);
      (await pedido(lista)).flush({ items: [conversacion({ cuentaId: 'r1', numeroVisible: '51900000001' })], next_cursor: null });
      await paso();
      expect(selector()).toBeNull();
      expect(el().querySelector('.franja')).toBeNull();
      expect(el().querySelector('.cv-fila')?.textContent).not.toContain('Renaser');
      expect(el().querySelector('.cv-fila')?.textContent).not.toContain('900 000 001');
    });

    it('con más de uno están siempre a la vista con lo que falta leer, filtran en el servidor, y cada chat dice a cuál llegó', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({
        items: [
          conversacion({ cuentaId: 'k1', numeroVisible: '51969485100' }),
          conversacion({ conversation_id: ID(2), cuentaId: 'r1', numeroVisible: '51900000001', contacto: { id: 'k2', nombre: 'Luis' } }),
        ],
        next_cursor: null,
        no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 1 }, { cuentaId: 'r1', no_leidas: 0, esperan: 1 }],
      });
      await paso();
      const textos = [...selector()!.querySelectorAll('button')].map((b) => b.textContent!.replace(/\s+/g, ' ').trim());
      expect(textos[0]).toBe('Todas');
      expect(textos[1]).toContain('001');
      expect(textos[2]).toContain('100');
      expect(textos[1]).toContain('Renaser');
      expect(textos[2]).toContain('Kelin Merma');
      expect(textos[2]).toContain('3');
      expect(boton('No leídos').textContent).toContain('3');
      expect([...el().querySelectorAll('.cv-fila app-linea-chat')].map((x) => x.getAttribute('data-color'))).toEqual(['2', '1']);
      const filas = [...el().querySelectorAll('.cv-fila')];
      expect(filas[0].querySelector('.terminacion')?.textContent).toContain('· 777');
      expect(filas[0].querySelector('app-linea-chat')?.textContent).toContain('· 100');
      expect(filas[0].textContent).toContain('Kelin Merma');
      expect(filas[1].textContent).toContain('Renaser');

      pulsar(selector()!.querySelectorAll('button')[2]);
      const soloKelin = await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1');
      expect(soloKelin.request.params.has('red')).toBe(false);
      soloKelin.flush({ items: [conversacion({ cuentaId: 'k1', numeroVisible: '51969485100' })], next_cursor: null, no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 1 }] });
      await paso();
      expect(boton('Te esperan').textContent).toContain('1');
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
      expect(el().querySelector('h1')?.textContent).toBe('Conversaciones');
      expect(selector()!.querySelector('button[aria-pressed=true]')?.getAttribute('title')).toBe('Kelin Merma · +51 969 485 100');
    });

    it('alarga los finales repetidos y evita añadir dígitos a un teléfono o una cuenta de red', () => {
      const lineas = lineasDe([NUMEROS[0], { ...NUMEROS[1], numeroVisible: '51900001001' }]);
      expect(lineas.map((n) => n.terminacion)).toEqual(['0001', '1001']);
      expect(terminacionDeContacto(conversacion({ contacto: null }))).toBeNull();
      expect(terminacionDeContacto(conversacion({ contacto: null, nombre: '+51 999 888 777' }))).toBeNull();
      expect(terminacionDeContacto(conversacion({ canal: 'instagram' }))).toBeNull();
    });

    it('permite buscar la línea por su número completo y conserva la vista de no leídos', async () => {
      await montar({ vista: 'no-leidos' });
      (await pedido(numeros)).flush([{ ...NUMEROS[0], numeroVisible: null }, NUMEROS[1]]);
      (await pedido(lista)).flush({ items: [conversacion({ cuentaId: 'r1', numeroVisible: '51900000001' })] });
      await paso();
      pulsar(boton('Ver líneas'));
      const campo = el().querySelector<HTMLInputElement>('[aria-label="Buscar línea"]')!;
      campo.value = '900 000 001';
      campo.dispatchEvent(new Event('input'));
      f.detectChanges();
      const opciones = el().querySelectorAll<HTMLButtonElement>('app-dialogo .opciones button');
      expect(opciones.length).toBe(1);
      expect(opciones[0].textContent).toContain('+51 900 000 001');
      pulsar(opciones[0]);
      const soloR = await pedido((r) => lista(r) && r.params.get('cuenta') === 'r1');
      expect(soloR.request.params.get('noLeidas')).toBe('true');
      soloR.flush({ items: [] });
      await paso();
      expect(el().querySelector('app-dialogo')).toBeNull();
    });

    it('recupera el teléfono principal al entrar filtrando otra línea sin reemplazar sus chats', async () => {
      await montar({ numero: 'k1' });
      (await pedido(numeros)).flush([{ ...NUMEROS[0], numeroVisible: null }, NUMEROS[1]]);
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [conversacion({ cuentaId: 'k1' })] });
      await paso();
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'r1' && r.params.get('limit') === '1'))
        .flush({ items: [conversacion({ cuentaId: 'r1', numeroVisible: '51900000001' })] });
      await paso();
      expect(selector()!.querySelectorAll('button')[1].textContent).toContain('001');
      expect(selector()!.querySelector('button[aria-pressed=true]')?.textContent).toContain('Kelin Merma');
      expect(el().querySelector('.cv-fila app-linea-chat')?.textContent).toContain('· 100');
    });

    it('cambia al otro chat del mismo teléfono sin mezclar mensajes ni borradores, aun filtrando por línea', async () => {
      const primero = conversacion({ cuentaId: 'r1' });
      const segundo = conversacion({ conversation_id: ID(2), cuentaId: 'k1' });
      await montar({ numero: 'r1' });
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({ items: [primero] });
      await paso();
      await abrirPrimera();
      const busqueda = await pedido((r) => lista(r) && r.params.get('search') === primero.interlocutor);
      expect(busqueda.request.params.has('cuenta')).toBe(false);
      busqueda.flush({ items: [
        primero, { ...segundo, conversation_id: ID(3), interlocutor: '51900000777' },
        { ...segundo, conversation_id: ID(4), canal: 'instagram' }, segundo,
      ] });
      await paso();
      const abierta = f.debugElement.injector.get(ConversacionAbierta);
      abierta.escribir('Solo para Renaser');
      expect(el().querySelector('.origen-respuesta')?.textContent).toContain('Renaser · +51 900 000 001');
      expect(el().querySelectorAll('.otras-lineas button').length).toBe(1);
      pulsar(el().querySelector<HTMLButtonElement>('.otras-lineas button')!);
      expect(abierta.borrador()).toBe('');
      expect(abierta.mensajes()).toEqual([]);
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(20)] });
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [segundo] });
      await paso();
      expect(el().querySelector('.origen-respuesta')?.textContent).toContain('Kelin Merma · +51 969 485 100');
      expect(el().querySelector('.cv-mensajes')?.textContent).toContain('mensaje 20');
      expect(abierta.borradores()[ID(1)]).toBe('Solo para Renaser');
      abierta.envioEnCurso.set(true);
      pulsar(selector()!.querySelectorAll('button')[1]);
      expect(abierta.conversacion()?.conversation_id).toBe(ID(2));
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
      abierta.envioEnCurso.set(false);
      pulsar(selector()!.querySelectorAll('button')[1]);
      expect(abierta.conversacion()).toBeNull();
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'r1')).flush({ items: [primero] });
      await paso();
      expect(el().querySelector('.cv-fila')?.textContent).toContain('Solo para Renaser');
    });

    it('elegir Instagram suelta el filtro de número (la cuenta de una red es otra cosa)', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({ items: [], next_cursor: null });
      await paso();
      pulsar(selector()!.querySelectorAll('button')[2]);
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [], next_cursor: null });
      await paso();
      abrirMas();
      const red = el().querySelector<HTMLSelectElement>('select[aria-label="Red"]')!;
      red.value = 'instagram';
      red.dispatchEvent(new Event('change'));
      f.detectChanges();
      (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: [] });
      const ig = await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM');
      expect(ig.request.params.has('cuenta')).toBe(false);
      ig.flush({ items: [], next_cursor: null });
      await paso();
      expect(selector()!.querySelector('button')!.getAttribute('aria-pressed')).toBe('true');
    });

    it('el eco del celular se marca «desde el celular» y la conversación sale «Desde el celular» con el aviso de hasta cuándo', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({
        items: [conversacion({ cuentaId: 'k1', numeroVisible: '51969485100', state: 'AUTOMATICA', pending: false, celular_hasta: enHoras(11) })],
        next_cursor: null,
      });
      await paso();
      expect(el().querySelector('.cv-fila')?.textContent).toContain('Desde el celular');
      await abrirPrimera([
        mensaje(5),
        mensaje(6, { direction: 'SALIENTE', source: 'VIVO', content: { type: 'text', text: { body: 'Hola, soy Kelin' }, eco: true } }),
        mensaje(7, { direction: 'SALIENTE', source: 'BOT', content: { type: 'text', body: 'Respuesta del bot' } }),
      ]);
      (await pedido((r) => lista(r) && r.params.has('search'))).flush({ items: [] });
      const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
      expect(burbujas[1].textContent).toContain('desde el celular');
      expect(burbujas[1].textContent).toContain('Equipo del número');
      expect(burbujas[1].textContent).toContain('Hola, soy Kelin');
      expect(burbujas[0].textContent).not.toContain('desde el celular');
      expect(burbujas[2].textContent).not.toContain('desde el celular');
      expect(el().querySelector('app-responder .aviso')?.textContent).toContain('el bot no contesta hasta las');
      expect(el().querySelector('app-responder .aviso')?.textContent).toContain('Pulsa «Bot»');
    });

    it('vuelve al número de la última vez, salvo que el enlace diga qué ver', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'k1');
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [], next_cursor: null });
      await paso();
      expect(selector()!.querySelectorAll('button')[2].getAttribute('aria-pressed')).toBe('true');
      f.destroy();

      // La campana lleva a todos los que esperan, sean del número que sean.
      await montar({ vista: 'esperan' });
      (await pedido(numeros)).flush(NUMEROS);
      const esperan = await pedido(lista);
      expect(esperan.request.params.has('cuenta')).toBe(false);
      esperan.flush({ items: [], next_cursor: null });
    });

    it('buscar con un número elegido lo dice y ofrece buscar en todos', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'k1');
      await montar({ numero: 'k1', q: 'diego' });
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [], next_cursor: null });
      await paso();
      expect(el().querySelector('.desplaza .nota')?.textContent).toContain('Ningún chat de Kelin Merma coincide');
      pulsar(boton('Buscar en todos los números'));
      (await pedido((r) => lista(r) && !r.params.has('cuenta'))).flush({ items: [conversacion()], next_cursor: null });
      await paso();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
    });

    it('si el número de la última vez ya no está, enseña todos', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'borrado');
      await montar();
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'borrado')).flush({ items: [], next_cursor: null });
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido((r) => lista(r) && !r.params.has('cuenta'))).flush({ items: [conversacion()], next_cursor: null });
      await paso();
      expect(selector()!.querySelector('button')!.getAttribute('aria-pressed')).toBe('true');
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    });

    it('si la lista de números falla, la bandeja sigue igual sin filtro', async () => {
      await montar();
      (await pedido(numeros)).flush({}, { status: 503, statusText: 'x' });
      (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
      await paso();
      expect(selector()).toBeNull();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    });
  });
  it('el pase a humano (spec 042): el motivo es una nota interna en su momento del hilo, que abre la ficha con el resumen', async () => {
    paseDePrueba = {
      motivo: 'captura_pago', motivo_texto: null, resumen: ['Línea uno', 'Línea dos', 'Línea tres'],
      abierto_en: minutosAtras(4), estado: 'ABIERTO', alertas: [],
    };
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ pase: { motivo: 'captura_pago' } }), conversacion({ conversation_id: ID(2), pase: null })], next_cursor: null });
    await paso();
    await abrirPrimera();
    await paso();
    const nota = el().querySelector<HTMLButtonElement>('.cv-mensajes > li:last-child.nota-interna button')!;
    expect(nota.textContent).toBe('Nota interna: mandó una captura de pago.');
    pulsar(nota);
    await paso();
    expect(el().querySelectorAll('app-pase-humano .resumen li')).toHaveLength(3);
    expect(el().querySelector('app-pase-humano')?.textContent).toContain('Espera hace 4 min');
    // Lo que escribe después del pase va debajo de la nota.
    f.debugElement.injector.get(ConversacionAbierta).mensajes.update((m) => [...m, mensaje(7, { occurred_at: minutosAtras(1) })]);
    f.detectChanges();
    expect(el().querySelector('.nota-interna + li .cv-texto')?.textContent).toBe('mensaje 7');
  });

  it('un mensaje del equipo que no salió se puede reintentar; uno del bot, no', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false })], next_cursor: null });
    await paso();
    const fallo = { direction: 'SALIENTE', execution: 'ACEPTADO', delivery: 'failed' } as const;
    await abrirPrimera([mensaje(5, { ...fallo, source: 'BOT' }), mensaje(6, { ...fallo, source: 'MANUAL' })]);
    const botones = [...el().querySelectorAll<HTMLButtonElement>('.reintentar')];
    expect(botones).toHaveLength(1);
    expect(botones[0].closest('li')!.textContent).toContain('mensaje 6');
    const mandar = vi.spyOn(f.debugElement.injector.get(EnvioConversacion), 'mandar').mockResolvedValue();
    pulsar(botones[0]);
    expect(mandar).toHaveBeenCalledWith({ type: 'text', body: 'mensaje 6' }, 'mensaje 6');
    // Una segunda pulsación, con el primero todavía saliendo, no manda otro.
    f.debugElement.injector.get(EnvioConversacion).cola.set([{ contenido: { type: 'text', body: 'mensaje 6' }, texto: 'mensaje 6', desde: 6, estado: 'enviando' }]);
    botones[0].click();
    expect(mandar).toHaveBeenCalledOnce();
    // Con el reintento ya en el hilo, no se ofrece otra vez.
    f.debugElement.injector.get(ConversacionAbierta).mensajes.update((m) => [...m, mensaje(7, { direction: 'SALIENTE', source: 'MANUAL', execution: 'ACEPTADO', content: { type: 'text', text: { body: 'mensaje 6' } } })]);
    f.detectChanges();
    expect(el().querySelector('.reintentar')).toBeNull();
  });

  it('el aviso de un envío sin confirmar se quita en cuanto se verifica', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion(), conversacion({ conversation_id: ID(2) })], next_cursor: null });
    await paso();
    await abrirPrimera();
    const abierta = f.debugElement.injector.get(ConversacionAbierta);
    abierta.envioIncierto.set({} as never);
    f.detectChanges();
    pulsar(el().querySelectorAll<HTMLButtonElement>('.cv-fila')[1]);
    expect(el().querySelector('p.bloqueo')?.textContent).toContain('No sabemos si salió lo último');
    abierta.envioIncierto.set(null);
    await paso();
    expect(el().querySelector('p.bloqueo')).toBeNull();
  });

  describe('el hilo', () => {
    /** jsdom no mide nada: se le dice cuánto ocupa cada cosa. */
    async function conHilo(noLeidos: number, marcaEn = 0) {
      await montar();
      (await pedido(lista)).flush({ items: [conversacion({ no_leidos: noLeidos })], next_cursor: null });
      await paso();
      pulsar(el().querySelector<HTMLButtonElement>('.cv-fila')!);
      const caja = el().querySelector<HTMLElement>('.hilo')!;
      const medidas = { alto: 2000 };
      Object.defineProperties(caja, { scrollHeight: { get: () => medidas.alto }, clientHeight: { value: 500 } });
      (await pedido(hilo())).flush({ items: [mensaje(5), mensaje(6)], next_cursor: null });
      await paso();
      (await pedido(marcas())).flush({});
      await paso();
      http.match(lista).forEach((r) => r.flush({ items: [conversacion()], next_cursor: null }));
      const marca = el().querySelector<HTMLElement>('.sin-leer')!;
      marca.getBoundingClientRect = () => ({ top: marcaEn - caja.scrollTop }) as DOMRect;
      const hiloDe = f.componentInstance as unknown as { alFondo: boolean; irAlNoLeido(): void };
      return { caja, medidas, hiloDe };
    }

    it('abre en el primer mensaje no leído; si lo que falta leer cabe, abajo del todo', async () => {
      const { caja, hiloDe } = await conHilo(2, 900);
      hiloDe.irAlNoLeido();
      expect(caja.scrollTop).toBe(888);
      expect(hiloDe.alFondo).toBe(false);
      f.destroy();
      const corto = await conHilo(1, 1900);
      corto.hiloDe.irAlNoLeido();
      expect(corto.hiloDe.alFondo).toBe(true);
    });

    it('una foto que termina de cargar no lo suelta de abajo; subir, sí', async () => {
      const { caja, medidas, hiloDe } = await conHilo(1, 1900);
      caja.scrollTop = 1500;
      caja.dispatchEvent(new Event('scroll'));
      medidas.alto = 2113;
      caja.dispatchEvent(new Event('scroll'));
      expect(hiloDe.alFondo).toBe(true);
      caja.scrollTop = 1300;
      caja.dispatchEvent(new Event('scroll'));
      expect(hiloDe.alFondo).toBe(false);
    });
  });

  it('las opciones de un mensaje dejan copiar su texto', async () => {
    const copiado = vi.fn(() => Promise.resolve());
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: copiado } });
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    const texto = el().querySelector('.cv-mensajes .cv-texto')!.textContent;
    delMenu('Opciones del mensaje', 'Copiar');
    await paso();
    expect(copiado).toHaveBeenCalledWith(texto);
    expect(el().querySelector('.chat .aviso')?.textContent).toBe('Mensaje copiado.');
    vi.unstubAllGlobals();
  });

  it('el botón de la luna cambia entre claro y oscuro', async () => {
    const apariencia = TestBed.inject(AparienciaStore);
    apariencia.actualizar({ tema: 'claro' });
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    pulsar(el().querySelector<HTMLButtonElement>('[aria-label="Usar modo oscuro"]')!);
    expect(apariencia.apariencia().tema).toBe('oscuro');
    pulsar(el().querySelector<HTMLButtonElement>('[aria-label="Usar modo claro"]')!);
    expect(apariencia.apariencia().tema).toBe('claro');
  });

  it('«Quitar» cierra «Más filtros» y vuelve a «Todos»', async () => {
    await montar({ pestana: 'bandeja', vista: 'postulantes' });
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    pulsar(boton('Quitar'));
    const todos = await pedido(lista);
    expect(todos.request.params.has('postulantes')).toBe(false);
    todos.flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.mas-filtros')).toBeNull();
    expect(boton('Todos').getAttribute('aria-pressed')).toBe('true');
  });

  it('«Resolver» pide confirmación dentro de la página, nunca con el navegador', async () => {
    const confirmar = vi.spyOn(window, 'confirm');
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false })], next_cursor: null });
    await paso();
    await abrirPrimera();
    delMenu('Opciones del chat', 'Resolver');
    const atencion = (r: HttpRequest<unknown>) => r.url.endsWith('/atencion');
    http.expectNone(atencion);
    pulsar(boton('Sí, resuelta'));
    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 3, action: 'CERRAR' });
    req.flush({ conversation_id: ID(1), state: 'CERRADA', revision: 4 });
    await paso();
    http.match(lista).forEach((r) => r.flush({ items: [], next_cursor: null }));
    http.match(hilo()).forEach((r) => r.flush({ items: [], next_cursor: null }));
    expect(el().querySelector('app-cabecera-chat')?.textContent).toContain('Resuelta');
    expect(confirmar).not.toHaveBeenCalled();
    confirmar.mockRestore();
  });

  it('la flecha de volver cierra el chat y deja la lista', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    expect((f.nativeElement as HTMLElement).classList).toContain('con-chat');
    pulsar(el().querySelector<HTMLButtonElement>('.volver')!);
    await paso();
    expect((f.nativeElement as HTMLElement).classList).not.toContain('con-chat');
    expect(el().querySelector('app-cabecera-chat')).toBeNull();
  });
});

describe('mezclar la lista que llega con la que ya se ve', () => {
  const c = (n: number, minutos: number, extra: Partial<ConversacionBandejaApi> = {}) => conversacion({ conversation_id: ID(n), last_activity: minutosAtras(minutos), ...extra });
  const ids = (l: ConversacionBandejaApi[]) => l.map((x) => Number(x.conversation_id.slice(-3)));

  it('conserva lo de «Cargar más» y quita lo que ya no es de la vista', () => {
    const viejos = [c(1, 1), c(2, 2), c(3, 30), c(4, 40)];
    const r = mezclar([c(5, 0), c(1, 1), c(6, 10)], viejos, null, true);
    expect(ids(r.lista)).toEqual([5, 1, 6, 3, 4]); // el 2 iba dentro de la página y no vino
    expect(r.deAbajo).toBe(true);
  });

  it('una sola página: lo que no vino ya no está, salvo el chat abierto, que se queda en su sitio', () => {
    const viejos = [c(1, 1), c(2, 2), c(3, 3)];
    expect(ids(mezclar([c(1, 1), c(3, 3)], viejos, null, false).lista)).toEqual([1, 3]);
    expect(ids(mezclar([c(1, 1), c(3, 3)], viejos, ID(2), false).lista)).toEqual([1, 2, 3]);
  });

  it('un chat que sube no aparece dos veces y las fijadas no cuentan como «más abajo»', () => {
    const viejos = [c(9, 500, { fijada: true }), c(1, 1), c(2, 60)];
    expect(ids(mezclar([c(2, 0), c(1, 1)], viejos, null, true).lista)).toEqual([2, 1]);
  });
});
