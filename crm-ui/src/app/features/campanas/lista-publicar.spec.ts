import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Campana, Preparacion } from '../../core/campanas/campanas-api';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { ListaPublicar, esOpcional, hayEnCurso, landingDe, sinHacer, textoConfirmar } from './lista-publicar';

function lista(cambios: Partial<Preparacion> = {}): Preparacion {
  return {
    campanaId: 'c1', lista: true, publicada: false,
    piezas: [
      { clave: 'landing:v1', titulo: 'Landing 1', estado: 'LISTO' },
      { clave: 'flyer', titulo: 'Flyer', estado: 'LISTO' },
      { clave: 'enlace', titulo: 'Enlace de WhatsApp y QR', estado: 'LISTO' },
      { clave: 'evento', titulo: 'Evento publicado e inscripción por WhatsApp', estado: 'PENDIENTE', motivo: 'Se publica al pulsar «Aprobar y publicar».' },
      { clave: 'bot', titulo: 'El bot reconoce el evento', estado: 'PENDIENTE' },
    ],
    ...cambios,
  };
}

describe('ListaPublicar · utilidades', () => {
  it('saca la landing de su clave y sabe si algo se está preparando', () => {
    expect(landingDe({ clave: 'landing:v9' })).toBe('v9');
    expect(landingDe({ clave: 'flyer' })).toBeNull();
    expect(hayEnCurso(lista())).toBe(false);
    expect(hayEnCurso(lista({ piezas: [{ clave: 'flyer', titulo: 'Flyer', estado: 'EN_CURSO' }] }))).toBe(true);
  });

  it('la confirmación dice qué pasa según la entrada', () => {
    expect(textoConfirmar(false)).toContain('se encenderá la inscripción por WhatsApp');
    expect(textoConfirmar(true)).toContain('pagando por su enlace');
  });
});

describe('ListaPublicar', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // La lista para publicar pide las cuentas desde las que se puede anunciar (spec 029, fase 2); aquí no importa.
    http.match('/api/admin/cuentas-meta').forEach((r) => r.flush({ cuentas: [], permisosFaltantes: [] }));
    http.verify();
    vi.useRealTimers();
  });

  async function asentar(f: { detectChanges(): void }) {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  async function pintar(p: Preparacion, campana: Campana = campanaDePrueba(), bot: object = { lista: true, faltas: [], conConversacionPropia: false }) {
    const f = TestBed.createComponent(ListaPublicar);
    f.componentRef.setInput('campana', campana);
    f.detectChanges();
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(p);
    http.expectOne('/api/admin/campanas/c1/recorrido/validacion').flush(bot);
    // Las cuentas desde las que se puede anunciar (spec 029, fase 2): una de Instagram de otra marca y una página.
    http.expectOne('/api/admin/cuentas-meta').flush({
      sincronizacionHabilitada: false, whatsappDisponible: false, permisosFaltantes: [],
      cuentas: [
        { tipo: 'instagram', id: 'r1', nombre: 'Escuela', usuario: 'escuelarenaser', marcaId: 'm2', marcaNombre: 'Escuela Renaser', sinAsignar: false, estado: 'ACTIVA', compartida: false },
        { tipo: 'anuncios', id: 'a1', nombre: 'Cuenta de anuncios', sinAsignar: true, estado: 'ACTIVA', compartida: false },
      ],
    });
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement };
  }

  function boton(el: HTMLElement, texto: string): HTMLButtonElement {
    return [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  }

  it('cada pieza dice su estado con texto y el motivo de lo que falta', async () => {
    const { el } = await pintar(lista({
      lista: false,
      piezas: [
        { clave: 'landing:v1', titulo: 'Landing 1', estado: 'EN_CURSO', motivo: 'Diseñando las páginas', accion: 'ESPERAR',
          borrador: { id: 'b1', tipo: 'LANDING', estado: 'PREPARANDO', etapa: 'Diseñando las páginas' } },
        { clave: 'flyer', titulo: 'Flyer', estado: 'FALLIDO', motivo: 'La IA no pudo escribir el flyer ahora.', accion: 'REINTENTAR',
          borrador: { id: 'b2', tipo: 'FLYER', estado: 'FALLIDO' } },
      ],
    }));
    const texto = el.textContent ?? '';
    expect(texto).toContain('Preparándose');
    expect(texto).toContain('La IA va en: Diseñando las páginas');
    expect(texto).toContain('Opcional');
    expect(texto).toContain('La IA no pudo escribir el flyer ahora.');
    expect(boton(el, 'Reintentar con IA')).toBeTruthy();
    // Sin todo listo, publicar no se activa.
    expect(boton(el, 'Aprobar y publicar').getAttribute('aria-disabled')).toBe('true');
    // Algo se prepara: se vuelve a preguntar al rato (aquí se deja pendiente y se descarta).
    TestBed.resetTestingModule();
  });

  it('landing y flyer sin hacer salen como «Opcional», no cuentan como falta y publicar se activa', async () => {
    const { f, el } = await pintar(lista({
      lista: true,
      piezas: [
        { clave: 'landing:v1', titulo: 'Landing 1', estado: 'FALLIDO', motivo: 'El diseñador de landings no está encendido.',
          accion: 'REINTENTAR', borrador: { id: 'b1', tipo: 'LANDING', estado: 'FALLIDO' } },
        { clave: 'flyer', titulo: 'Flyer', estado: 'PENDIENTE', accion: 'ARREGLAR' },
        { clave: 'enlace', titulo: 'Enlace de WhatsApp y QR', estado: 'LISTO' },
        { clave: 'evento', titulo: 'Evento publicado', estado: 'PENDIENTE' },
      ],
    }));
    const texto = el.textContent ?? '';
    expect(texto).toContain('Opcional');
    expect(texto).not.toContain('No salió');
    expect(texto).not.toContain('Faltan');
    expect(texto).toContain('Sin landing: la gente entrará por el enlace de WhatsApp');
    expect(texto).toContain('Sin flyer');
    expect(el.querySelector('.subir')!.classList.contains('primary')).toBe(true);
    expect(boton(el, 'Aprobar y publicar').getAttribute('aria-disabled')).toBe('false');
    boton(el, 'Aprobar y publicar').click();
    f.detectChanges();
    expect(el.querySelector('.confirmar')?.textContent).toContain('Sin landing ni flyer: la gente entrará por el enlace de WhatsApp');
    TestBed.resetTestingModule();
  });

  it('esOpcional y sinHacer', () => {
    expect(esOpcional({ clave: 'landing:v1' })).toBe(true);
    expect(esOpcional({ clave: 'enlace' })).toBe(false);
    expect(sinHacer({ clave: 'flyer', estado: 'PENDIENTE' })).toBe(true);
    expect(sinHacer({ clave: 'flyer', estado: 'LISTO' })).toBe(false);
    expect(sinHacer({ clave: 'flyer', estado: 'EN_CURSO' })).toBe(false);
    expect(textoConfirmar(false, true, false)).toContain('Sin landing:');
  });

  it('«Aprobar y publicar» pide confirmación en la página y publica con su clave', async () => {
    const { f, el } = await pintar(lista());
    boton(el, 'Aprobar y publicar').click();
    f.detectChanges();
    expect(el.querySelector('.confirmar')?.textContent).toContain('se encenderá la inscripción por WhatsApp');
    http.expectNone('/api/admin/campanas/c1/publicar');

    boton(el, 'Sí, publicar ahora').click();
    f.detectChanges();
    expect(boton(el, 'Publicando…')).toBeTruthy();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/publicar' });
    expect(req.request.body).toEqual({ publicarAhora: true });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/);
    req.flush(lista({ publicada: true }));
    await asentar(f);
    expect(el.textContent).toContain('Publicada. El enlace de WhatsApp ya inscribe.');
  });

  it('si faltan piezas, el 409 se explica y la lista se vuelve a leer', async () => {
    const { f, el } = await pintar(lista());
    boton(el, 'Aprobar y publicar').click();
    f.detectChanges();
    boton(el, 'Sí, publicar ahora').click();
    http.expectOne('/api/admin/campanas/c1/publicar').flush(
      { detail: 'Todavía falta: Flyer.', codigo: 'faltan_piezas', pendientes: ['flyer'] },
      { status: 409, statusText: 'Conflict' },
    );
    await asentar(f);
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(lista({ lista: false }));
    await asentar(f);
    expect(el.textContent).toContain('Todavía falta: Flyer.');
  });

  it('«Pegar código» sube lo copiado de Systeme.io como la página de esa landing', async () => {
    const { f, el } = await pintar(lista({
      piezas: [
        { clave: 'landing:v1', titulo: 'Landing 1', estado: 'FALLIDO', motivo: 'El diseñador de landings no está encendido.',
          accion: 'REINTENTAR', borrador: { id: 'b1', tipo: 'LANDING', estado: 'FALLIDO' } },
      ],
    }));
    boton(el, 'Pegar código').click();
    f.detectChanges();
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    expect(boton(el, 'Subir el código').disabled).toBe(true);

    area.value = 'solo texto';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();
    f.detectChanges();
    expect(el.querySelector('.pegar .aviso-pegar')?.textContent).toContain('Eso no parece el código de una página');

    area.value = '<style>.a{}</style><div class="a">Hola</div>';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();
    await vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/versiones' }), { timeout: 2000 })
      .then(async (req) => {
        const archivo = (req.request.body as FormData).get('archivo') as File;
        expect(archivo.name).toBe('v1-pegado.html');
        expect(await archivo.text()).toContain('<div class="a">Hola</div>');
        req.flush({ id: 'v1' }, { status: 201, statusText: 'Created' });
      });
    await asentar(f);
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(lista());
    await asentar(f);
    expect(el.textContent).toContain('Landing subida: se está revisando.');
    expect(el.querySelector('.pegar')).toBeNull();
  });

  it('«Otra landing para otro anuncio» la crea con su nombre y la IA, y la fila aparece al instante', async () => {
    const { f, el } = await pintar(lista());
    const entrada = el.querySelector<HTMLInputElement>('.otra input:not([type])')!;
    entrada.value = 'Anuncio TikTok';
    entrada.dispatchEvent(new Event('input'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('.otra button[type=submit]')!.click();
    f.detectChanges();
    expect(el.textContent).toContain('Creando…');

    const req = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/variantes' });
    expect(req.request.body).toEqual({ prepararConIA: true, nombre: 'Anuncio TikTok' });
    expect(req.request.headers.has('Idempotency-Key')).toBe(true);
    req.flush({ id: 'v2', nombre: 'Anuncio TikTok', codigo: 'zz', enlace: '/l/zz/' });
    await asentar(f);
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(lista());
    await asentar(f);
    expect(el.textContent).toContain('«Anuncio TikTok» creada. La IA la está preparando.');
  });

  it('«Para la cuenta» crea la landing desde una cuenta de otra marca (spec 029) y solo ofrece páginas e Instagram', async () => {
    const { f, el } = await pintar(lista());
    const cuenta = el.querySelector<HTMLSelectElement>('#otra-cuenta')!;
    expect([...cuenta.options].map((o) => o.textContent?.trim())).toEqual(['Sin cuenta', 'escuelarenaser · Escuela Renaser']);
    cuenta.value = 'r1';
    cuenta.dispatchEvent(new Event('change'));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('.otra button[type=submit]')!.click();

    const req = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/variantes' });
    expect(req.request.body).toEqual({ prepararConIA: true, nombre: null, redCuentaId: 'r1' });
    req.flush({ id: 'v3', nombre: 'Landing 2', codigo: 'yy', enlace: '/l/yy/' });
    await asentar(f);
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(lista());
    await asentar(f);
  });

  it('en una campaña de pago, publicada dice que se inscriben pagando', async () => {
    const { el } = await pintar(lista({ publicada: true }), campanaDePrueba({ acceso: 'PAGO' }));
    expect(el.textContent).toContain('pagando por su enlace');
  });
  describe('renglón «Conversación del bot»', () => {
    it('sin conversación propia dice que el bot responde como siempre y no bloquea', async () => {
      const { el } = await pintar(lista({ lista: true }));
      const r = el.querySelector('[data-pieza="conversacion-bot"]')!;
      expect(r.textContent).toContain('El bot responde como siempre');
      expect(r.textContent).toContain('Como siempre');
      expect(boton(el, 'Aprobar y publicar').getAttribute('aria-disabled')).toBe('false');
    });

    it('con la conversación lista dice «Lista»; si falta algo, qué falta y cómo seguir', async () => {
      const lista1 = await pintar(lista(), campanaDePrueba(), { lista: true, faltas: [], conConversacionPropia: true });
      expect(lista1.el.querySelector('[data-pieza="conversacion-bot"]')!.textContent).toContain('Lista');
      TestBed.resetTestingModule();
    });

    it('lo que falta se dice en palabras y el botón lleva a la conversación', async () => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
      http = TestBed.inject(HttpTestingController);
      const { f, el } = await pintar(lista(), campanaDePrueba(), {
        lista: false, conConversacionPropia: true,
        faltas: [{ campo: 'mensaje', paso: 'detalles', mensaje: 'Escribe el mensaje de «Detalles».' }],
      });
      const r = el.querySelector('[data-pieza="conversacion-bot"]')!;
      expect(r.textContent).toContain('Falta');
      expect(r.textContent).toContain('Escribe el mensaje de «Detalles».');
      let pedido = 0;
      f.componentInstance.irAConversacion.subscribe(() => pedido++);
      boton(r as HTMLElement, 'Completar la conversación').click();
      expect(pedido).toBe(1);
    });

    it('si no se puede leer, el renglón no aparece y la lista sigue igual', async () => {
      const f = TestBed.createComponent(ListaPublicar);
      f.componentRef.setInput('campana', campanaDePrueba());
      f.detectChanges();
      http.expectOne('/api/admin/campanas/c1/preparacion').flush(lista());
      http.expectOne('/api/admin/campanas/c1/recorrido/validacion').flush({}, { status: 404, statusText: 'x' });
      await asentar(f);
      expect((f.nativeElement as HTMLElement).querySelector('[data-pieza="conversacion-bot"]')).toBeNull();
    });
  });
});
