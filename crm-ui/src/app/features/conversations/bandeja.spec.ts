import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { PaseApi, PaseHumano } from '../../core/conversaciones/pase-api';
import { BandejaConversaciones } from './bandeja';
import { ConversacionAbierta } from './conversacion-abierta';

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

describe('Bandeja de Conversaciones (spec 011)', () => {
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
    expect(el().textContent).toContain('No hay conversaciones de Facebook en esta vista. Prueba con «Todas».');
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
    (await pedido((r) => r.url === '/api/admin/redes/automatizaciones/reglas')).flush([
      { id: 'r1', activa: true, version: 1, revision: 1, alcance: 'PUBLICACION', disparador: 'PALABRA_EN_COMENTARIO', publicacionTitulo: 'Reel del 12/10', palabras: ['catálogo'], acciones: [] },
    ]);
    await paso();
    const vino = el().querySelector('.vino-de')!;
    expect(vino.textContent).toContain('Vino de un comentario');
    expect(vino.textContent).toContain('@renaser');
    expect(vino.textContent).toContain('Reel del 12/10');
    expect(vino.textContent).toContain('«catálogo»');
    expect(el().querySelector('.sin-responder')?.textContent).toContain('Instagram no permite escribirle');
    expect(el().querySelector('app-responder')).toBeNull();
  });

  it('«Cuenta» aparece con Instagram o Facebook, filtra en el servidor y el vacío y el aviso dicen el porqué', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null, total: 1, total_en_todas: 1 });
    await paso();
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
    // El vacío dice de qué red y qué probar; el aviso cuenta lo que esconde la vista.
    expect(el().textContent).toContain('No hay conversaciones de Instagram en esta vista. Prueba con «Todas».');
    expect(el().querySelector('.escondidas')!.textContent).toContain('Esta vista no muestra 8 conversaciones de Instagram: hay 8 en «Todas».');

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
    expect(el().textContent).toContain('No hay conversaciones de @escuela_renaser en esta vista. Prueba con «Todas».');
    expect(el().querySelector('.escondidas')!.textContent).toContain('hay 3 en «Todas»');

    // «Ver todas» cambia a la vista «Todas» y el aviso se va.
    el().querySelector<HTMLButtonElement>('.ver-todas')!.click();
    f.detectChanges();
    (await pedido((r) => lista(r) && r.params.get('cuenta') === ID(52) && !r.params.has('pending'))).flush({
      items: [{ ...conversacion({ conversation_id: ID(7), contacto: null }), canal: 'instagram', cuenta_usuario: 'escuela_renaser' } as ConversacionBandejaApi],
      next_cursor: null,
      total: 3,
      total_en_todas: 3,
    });
    await paso();
    expect(el().querySelector('.escondidas')).toBeNull();
    expect(el().querySelector('.cv-fila')!.textContent).toContain('IG · @escuela_renaser');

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
    expect(filas[0]).not.toContain('La atiende el bot');
    expect(filas[0]).not.toContain('Persona de Messenger');
    expect(filas[1]).toContain('@kelin.merma');
    expect(filas[2]).toContain('Persona de Instagram'); // sin nombre ni usuario: el genérico
    expect(filas[3]).toContain('La atiende el bot'); // con tráfico en vivo sí la atiende el bot
    expect(filas[3]).not.toContain('Importada');
  });

  it('abre en «Esperan a una persona» y pinta cada fila con nombre, estado, quién la tiene y la demora', async () => {
    await montar();
    const req = await pedido(lista);
    expect(req.request.params.get('pending')).toBe('true');
    expect(req.request.params.get('limit')).toBe('30');
    req.flush({
      items: [
        conversacion(),
        conversacion({ conversation_id: ID(2), interlocutor: '51999888776', state: 'TOMADA', pending: false, responsable: 'OTRA_PERSONA', contacto: null, last_activity: minutosAtras(2) }),
      ],
      next_cursor: null,
    });
    await paso();

    const filas = [...el().querySelectorAll('.cv-fila')];
    expect(filas.map((x) => x.querySelector('.cv-fila-titulo')?.textContent?.trim())).toEqual(['Rosa Quispe', '+51 999 888 776']);
    expect(filas[0].textContent).toContain('Espera a una persona');
    expect(filas[0].querySelector('.demorada')?.textContent).toContain('Espera hace 20 min');
    expect(filas[1].textContent).toContain('Tomada');
    expect(filas[1].textContent).toContain('Otra persona');
    const activo = el().querySelector('.cv-chips .chip.activo');
    expect(activo?.textContent).toContain('Esperan a una persona');
    expect(activo?.textContent).toContain('2');
  });

  it('cada chip pide lo suyo y «Postulantes» viaja también en «Cargar más»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.cv-nota')?.textContent).toContain('Nadie espera a una persona');

    const chip = (texto: string) => [...el().querySelectorAll<HTMLButtonElement>('.cv-chips .chip')].find((c) => c.textContent?.includes(texto))!;
    chip('Tomadas').click();
    f.detectChanges();
    await paso();
    const tomadas = await pedido(lista);
    expect(tomadas.request.params.get('state')).toBe('TOMADA');
    expect(tomadas.request.params.has('pending')).toBe(false);
    tomadas.flush({ items: [], next_cursor: null });

    chip('Postulantes').click();
    f.detectChanges();
    await paso();
    const postulantes = await pedido(lista);
    expect(postulantes.request.params.get('postulantes')).toBe('solo');
    postulantes.flush({ items: [conversacion({ state: 'AUTOMATICA', pending: false })], next_cursor: 'cursor-2' });
    await paso();

    el().querySelector<HTMLButtonElement>('.cargar-mas')!.click();
    f.detectChanges();
    const mas = await pedido(lista);
    expect(mas.request.params.get('postulantes')).toBe('solo');
    expect(mas.request.params.get('cursor')).toBe('cursor-2');
    mas.flush({ items: [conversacion({ conversation_id: ID(3), state: 'AUTOMATICA', pending: false })], next_cursor: null });
    await paso();
    expect(el().querySelectorAll('.cv-fila')).toHaveLength(2);
    expect(el().querySelector('.cargar-mas')).toBeNull();
  });

  it('buscar un teléfono busca en todas, con solo sus dígitos, y lo dice', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    const campo = el().querySelector<HTMLInputElement>('input.cv-buscar')!;
    campo.value = '+51 999';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    await paso();
    const req = await pedido(lista);
    expect(req.request.params.get('search')).toBe('51999');
    expect(req.request.params.has('pending')).toBe(false);
    req.flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.buscando')?.textContent).toContain('«51999» en todas');
    expect(el().querySelector('.cv-nota')?.textContent).toContain('Ninguna conversación con ese teléfono');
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
    expect(burbujas.map((b) => b.querySelector('.autor')?.textContent)).toEqual(['La persona', 'La cuenta', 'La persona']);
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
    expect(burbujas.map((b) => b.querySelector('.autor')?.textContent)).toEqual(['La persona', 'El bot', 'Consola del equipo']);
    expect(burbujas[0].querySelector('.entrega')).toBeNull();
    expect(burbujas[1].querySelector('.entrega')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('✓✓ Leído');
    expect(burbujas[2].querySelector('.entrega')?.textContent).toContain('Sin confirmar');
    expect(el().querySelector('.cv-fila.activa')).not.toBeNull();

    const enlaces = [...el().querySelectorAll<HTMLAnchorElement>('.cv-meta a')];
    expect(enlaces.map((a) => a.textContent?.trim())).toEqual(['Ver ficha', 'Programar seguimiento']);
    expect(enlaces[0].getAttribute('href')).toBe('/contactos/k1');
    expect(enlaces[1].getAttribute('href')).toBe(`/contactos/k1?seguimiento=nuevo&conversacion=${ID(1)}`);
    expect(el().querySelector('.avisos-hilo')?.textContent).toContain('Lleva 20 min esperando');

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
    const avisos = el().querySelector('.avisos-hilo')!.textContent!;
    expect(avisos).toContain('La tiene otra persona');
    // De la ventana no se habla: aquí no se le puede escribir de todos modos.
    expect(avisos).not.toContain('plantilla aprobada');
    expect(el().querySelector('.cv-meta')?.textContent).toContain('No está en Contactos');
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
    const aviso = el().querySelector('.cv-nota.mala')!.textContent!;
    expect(aviso).toContain('El bot no responde');
    expect(aviso).not.toContain('timeout');
  });

  it('los mensajes nuevos no mueven el hilo mientras se escribe: aparece «1 mensaje nuevo · Ver»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    f.debugElement.injector.get(ConversacionAbierta).borrador.set('Hola, ya te');

    const sondeo = (f.componentInstance as unknown as { sondear(): Promise<void> }).sondear();
    (await pedido(lista)).flush({ items: [conversacion({ revision: 4 })], next_cursor: null });
    (await pedido(hilo())).flush({ items: [mensaje(5), mensaje(6), mensaje(7)], next_cursor: null });
    await sondeo;
    await paso();

    const nuevos = el().querySelector<HTMLButtonElement>('button.nuevos')!;
    expect(nuevos.textContent).toContain('1 mensaje nuevo · Ver');
    nuevos.click();
    f.detectChanges();
    expect(el().querySelector('button.nuevos')).toBeNull();
  });
  describe('varios números de WhatsApp (spec 025, AC-09 y AC-15)', () => {
    const NUMEROS = [
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
      { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'ACTIVO' },
    ];
    const numeros = (r: HttpRequest<unknown>) => r.url === '/api/admin/numeros-whatsapp';
    const filtro = () => el().querySelector<HTMLSelectElement>('select[aria-label="Número de WhatsApp"]');

    it('con un solo número no hay filtro ni etiqueta en los chats', async () => {
      await montar();
      (await pedido(numeros)).flush([NUMEROS[0]]);
      (await pedido(lista)).flush({ items: [conversacion({ cuentaId: 'r1', numeroVisible: '51900000001' })], next_cursor: null });
      await paso();
      expect(filtro()).toBeNull();
      expect(el().querySelector('.cv-fila')?.textContent).not.toContain('Renaser');
      expect(el().querySelector('.cv-fila')?.textContent).not.toContain('900 000 001');
    });

    it('con más de uno hay filtro «Número de WhatsApp» que pide solo ese número al servidor, y cada chat dice a cuál llegó', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({
        items: [
          conversacion({ cuentaId: 'k1', numeroVisible: '51969485100' }),
          conversacion({ conversation_id: ID(2), cuentaId: 'r1', numeroVisible: '51900000001', contacto: { id: 'k2', nombre: 'Luis' } }),
        ],
        next_cursor: null,
      });
      await paso();
      expect([...filtro()!.options].map((o) => o.textContent?.trim())).toEqual([
        'Todos los números', 'Renaser · +51 900 000 001', 'Kelin Merma · +51 969 485 100',
      ]);
      const filas = [...el().querySelectorAll('.cv-fila')];
      expect(filas[0].textContent).toContain('Kelin Merma');
      expect(filas[1].textContent).toContain('Renaser');

      filtro()!.value = 'k1';
      filtro()!.dispatchEvent(new Event('change'));
      f.detectChanges();
      const soloKelin = await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1');
      expect(soloKelin.request.params.has('red')).toBe(false);
      soloKelin.flush({ items: [conversacion({ cuentaId: 'k1', numeroVisible: '51969485100' })], next_cursor: null });
      await paso();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    });

    it('elegir Instagram suelta el filtro de número (la cuenta de una red es otra cosa)', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({ items: [], next_cursor: null });
      await paso();
      filtro()!.value = 'k1';
      filtro()!.dispatchEvent(new Event('change'));
      f.detectChanges();
      (await pedido((r) => lista(r) && r.params.get('cuenta') === 'k1')).flush({ items: [], next_cursor: null });
      await paso();
      const red = el().querySelector<HTMLSelectElement>('select[aria-label="Red"]')!;
      red.value = 'instagram';
      red.dispatchEvent(new Event('change'));
      f.detectChanges();
      (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: [] });
      const ig = await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM');
      expect(ig.request.params.has('cuenta')).toBe(false);
      ig.flush({ items: [], next_cursor: null });
      await paso();
      expect(filtro()).toBeNull();
    });

    it('el eco del celular se marca «desde el celular» y la conversación sale «Atendida desde el celular» con el aviso de hasta cuándo', async () => {
      await montar();
      (await pedido(numeros)).flush(NUMEROS);
      (await pedido(lista)).flush({
        items: [conversacion({ cuentaId: 'k1', numeroVisible: '51969485100', state: 'AUTOMATICA', pending: false, celular_hasta: enHoras(11) })],
        next_cursor: null,
      });
      await paso();
      expect(el().querySelector('.cv-fila')?.textContent).toContain('Atendida desde el celular');
      await abrirPrimera([
        mensaje(5),
        mensaje(6, { direction: 'SALIENTE', source: 'VIVO', content: { type: 'text', text: { body: 'Hola, soy Kelin' }, eco: true } }),
        mensaje(7, { direction: 'SALIENTE', source: 'BOT', content: { type: 'text', body: 'Respuesta del bot' } }),
      ]);
      const burbujas = [...el().querySelectorAll('.cv-mensajes li')];
      expect(burbujas[1].textContent).toContain('desde el celular');
      expect(burbujas[1].textContent).toContain('Equipo del número');
      expect(burbujas[1].textContent).toContain('Hola, soy Kelin');
      expect(burbujas[0].textContent).not.toContain('desde el celular');
      expect(burbujas[2].textContent).not.toContain('desde el celular');
      expect(el().querySelector('.avisos-hilo')?.textContent).toContain('el bot no contesta hasta las');
      expect(el().querySelector('.avisos-hilo')?.textContent).toContain('Devolver al bot');
      expect([...el().querySelectorAll('.acciones button')].map((b) => b.textContent?.trim())).toContain('Devolver al bot');
    });

    it('si la lista de números falla, la bandeja sigue igual sin filtro', async () => {
      await montar();
      (await pedido(numeros)).flush({}, { status: 503, statusText: 'x' });
      (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
      await paso();
      expect(filtro()).toBeNull();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    });
  });
  it('el pase a humano (spec 042): chip con el motivo en la lista y la tarjeta con el resumen al abrir', async () => {
    paseDePrueba = {
      motivo: 'captura_pago', motivo_texto: null, resumen: ['Línea uno', 'Línea dos', 'Línea tres'],
      abierto_en: minutosAtras(4), estado: 'ABIERTO', alertas: [],
    };
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ pase: { motivo: 'captura_pago' } }), conversacion({ conversation_id: ID(2), pase: null })], next_cursor: null });
    await paso();
    const chips = el().querySelectorAll('.cv-fila .motivo-pase');
    expect(chips).toHaveLength(1);
    expect(chips[0].textContent).toContain('Mandó una captura de pago');
    await abrirPrimera();
    await paso();
    expect(el().querySelectorAll('app-pase-humano .resumen li')).toHaveLength(3);
    expect(el().querySelector('app-pase-humano')?.textContent).toContain('Espera hace 4 min');
  });
});
