import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Pasos } from '../../core/campanas/campanas-api';
import { PIXELES, campanaDePrueba, medicionDePrueba, pasosDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { VarianteDetallePage } from './variante-detalle';

describe('VarianteDetallePage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: 'v1' })) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // La medición de una landing pide los Pixeles de Meta; aquí no importa.
    http.match('/api/admin/meta/pixeles').forEach((r) => r.flush(PIXELES));
    http.verify({ ignoreCancelled: true });
  });

  /** Sin `pasos`, el backend no los tiene (404) y la pantalla es la de siempre. */
  async function pintar(variante = varianteDePrueba(), pasos: Pasos | null = null) {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(variante);
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    const peticionPasos = http.expectOne('/api/admin/variantes/v1/pasos');
    if (pasos) peticionPasos.flush(pasos);
    else peticionPasos.flush(null, { status: 404, statusText: 'Not Found' });
    await vi.waitFor(() => {
      const [r] = http.match('/api/admin/eventos');
      if (!r) throw new Error('Todavía no se pidieron los eventos');
      r.flush([]);
    });
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await f.whenStable();
    f.detectChanges();
    http.match('/api/admin/variantes/v1/versiones/1/vista-previa').forEach((r) => r.flush('<html><body></body></html>'));
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  /** Subir lee el archivo antes de mandarlo (por si es la página final del CRM): la petición sale un poco después. */
  async function subida(): Promise<TestRequest> {
    let peticion: TestRequest | undefined;
    await vi.waitFor(() => {
      [peticion] = http.match({ method: 'POST', url: '/api/admin/variantes/v1/versiones' });
      if (!peticion) throw new Error('Todavía no se subió nada');
    });
    return peticion!;
  }

  /** Responde la subida, la recarga del detalle y la vista previa de la v2, y espera el aviso. */
  async function terminarSubida(f: { detectChanges(): void }, el: HTMLElement, peticion: TestRequest, aviso: string) {
    peticion.flush(varianteDePrueba(), { status: 201, statusText: 'Created' });
    await vi.waitFor(() => {
      const [detalle] = http.match('/api/admin/variantes/v1');
      if (!detalle) throw new Error('Todavía no se recargó');
      detalle.flush(varianteDePrueba({ versionVigente: 2 }));
      http.match('/api/admin/variantes/v1/pasos').forEach((r) => r.flush(null, { status: 404, statusText: 'Not Found' }));
    });
    await vi.waitFor(() => {
      f.detectChanges();
      http.match('/api/admin/variantes/v1/versiones/2/vista-previa').forEach((r) => r.flush('<html></html>'));
      expect(el.textContent).toContain(aviso);
    });
  }

  const boton = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texto))!;

  it('reúne subir, vista previa, revisión, aprobar, enlace de WhatsApp y versiones', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Hero negro');
    expect(texto).toContain('Lista para aprobar');
    expect(texto).toContain('Subir una versión nueva');
    expect(el.querySelectorAll('iframe').length).toBeGreaterThan(0);
    expect(el.querySelector('app-hallazgos')).not.toBeNull();
    expect(el.querySelector('app-aprobar')).not.toBeNull();
    expect(el.querySelector('app-enlace-whatsapp')?.textContent).toContain('Frase de entrada');
    expect(texto).toContain('879 kB');
    // Fechas, lugar y entrada son datos fijos de la campaña: se ven, pero se cambian en la campaña (FR-021).
    expect(el.querySelector('.datos-fijos')?.textContent).toContain('Hotel Libertador · Calle Bolívar 105 · Gratis');
    expect(el.querySelector('.datos-fijos a')?.textContent).toContain('Se cambian en la campaña');
  });

  it('la página final se copia al final: en el Paso 4, después de aprobar y de la medición', async () => {
    const { el } = await pintar(varianteDePrueba({ versionAprobada: 1 }));
    const final = el.querySelector('#paso-compartir app-pagina-final');
    expect(final).not.toBeNull();
    expect(el.querySelector('#paso-compartir .paso-num')?.textContent).toContain('Paso 4 · Compartir y copiar la página final');
    expect(el.querySelector('#paso-aprobar')?.textContent).not.toContain('Copiar la página final');
    expect(el.querySelector('#paso-aprobar .paso-num')?.textContent?.trim()).toBe('Paso 3');
    // En la pantalla va después del Paso 3 y de la medición (y de todo lo demás del Paso 4).
    const despues = (a: Element, b: Element) => !!(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    expect(despues(el.querySelector('#paso-aprobar')!, final!)).toBe(true);
    expect(despues(el.querySelector('#paso-compartir app-enlace-whatsapp')!, final!)).toBe(true);
  });

  it('un sitio del generador no tiene página final: se publica al aprobar', async () => {
    const sitio = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: '/l/7k2m9qxa/v1/?rn_vista=1' };
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba({ versiones: [sitio], versionAprobada: 1, opciones: [], mapeo: [] }));
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    http.expectOne('/api/admin/variantes/v1/pasos').flush(null, { status: 404, statusText: 'Not Found' });
    await vi.waitFor(() => {
      const [r] = http.match('/api/admin/eventos');
      if (!r) throw new Error('Todavía no se pidieron los eventos');
      r.flush([]);
    });
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await f.whenStable();
    f.detectChanges();
    http.match('/api/admin/variantes/v1/versiones/1/vista-previa').forEach((r) => r.flush('<html></html>'));
    await f.whenStable();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('app-pagina-final')).toBeNull();
    expect(el.querySelector('#paso-compartir .paso-num')?.textContent?.trim()).toBe('Paso 4 · Compartir');
    expect(el.querySelector('#paso-aprobar')?.textContent).toContain('Publicada');
  });

  it('rechaza antes de subir un archivo que no es HTML', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [new File(['%PDF'], 'landing.pdf')], configurable: true });
    input.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el.textContent).toContain('no es una página web');
  });

  it('sube el HTML y avisa si era el mismo que el vigente', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [new File(['<html></html>'], 'landing.html')], configurable: true });
    input.dispatchEvent(new Event('change'));
    (await subida()).flush(varianteDePrueba({ sinCambios: true }), { status: 200, statusText: 'OK' });
    await vi.waitFor(() => {
      const [detalle] = http.match('/api/admin/variantes/v1');
      if (!detalle) throw new Error('Todavía no se recargó');
      detalle.flush(varianteDePrueba());
      http.match('/api/admin/variantes/v1/pasos').forEach((r) => r.flush(null, { status: 404, statusText: 'Not Found' }));
    });
    await vi.waitFor(() => {
      f.detectChanges();
      expect(el.textContent).toContain('Esa página ya es la vigente');
    });
  });

  it('sube el código pegado del bloque de Systeme.io como si fuera un archivo', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    expect(boton(el, 'Subir el código').disabled).toBe(true);

    const codigo = '<style>#renaser-week{color:#fff}</style>\n<div id="renaser-week"><form id="rwForm"></form></div>';
    area.value = codigo;
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();

    const peticion = await subida();
    const archivo = (peticion.request.body as FormData).get('archivo') as File;
    expect(archivo.name).toBe('7k2m9qxa-pegado.html');
    expect(await archivo.text()).toBe(codigo);
    await terminarSubida(f, el, peticion, 'Subida la v2');
    // Subido, la caja se cierra y queda el enlace para pegar otra versión.
    expect(el.querySelector('.pegar')).toBeNull();
  });

  it('no sube un texto que no es código de una página', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    area.value = 'Hola, te paso la landing';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();
    f.detectChanges();
    expect(el.textContent).toContain('no parece el código de una página');
    expect(http.match({ method: 'POST', url: '/api/admin/variantes/v1/versiones' })).toEqual([]);
  });

  it('la página final del CRM pegada de vuelta se sube sin el registro ni la medición del CRM', async () => {
    const { f, el } = await pintar();
    boton(el, 'Pega el código').click();
    f.detectChanges();
    const diseno = '<div id="renaser-week"><form id="rwForm"></form></div>\n';
    const area = el.querySelector<HTMLTextAreaElement>('.pegar textarea')!;
    area.value =
      diseno +
      '<script src="https://crm.renaser.pe/l/K7Q2/medicion.js?v=1" async></script>\n' +
      '<style>.renaser-consentimiento{display:flex}</style>\n' +
      '<script>var RenaserRegistro=(()=>({iniciarRegistro(){}}))();\nRenaserRegistro.iniciarRegistro({});</script>\n';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(el, 'Subir el código').click();

    const peticion = await subida();
    expect(await ((peticion.request.body as FormData).get('archivo') as File).text()).toBe(diseno);
    await terminarSubida(f, el, peticion, 'Traía el registro y la medición del CRM: se quitaron');
  });

  // ------------------------------------------------------------------ los seis pasos (spec 033)

  describe('por pasos (spec 033)', () => {
    const pasoEn = (el: HTMLElement) => el.querySelector('section.paso') as HTMLElement;
    const elegirPaso = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }, el: HTMLElement, n: number) => {
      el.querySelectorAll<HTMLButtonElement>('app-pasos-landing .escritorio button')[n - 1].click();
      f.detectChanges();
      await f.whenStable();
      f.detectChanges();
    };

    it('AC-01: sin código, está en el paso 1 y los demás dicen «Después del paso N»', async () => {
      const { el } = await pintar(varianteDePrueba({ versionVigente: null, versiones: [], revision: null }), pasosDePrueba(1));
      expect(el.querySelector('app-guia-variante')).toBeNull();
      expect(el.querySelectorAll('app-pasos-landing .escritorio li').length).toBe(6);
      expect(el.querySelector('app-pasos-landing .escritorio [aria-current="step"]')?.textContent).toContain('Página');
      const notas = [...el.querySelectorAll('app-pasos-landing .escritorio .nota')].map((n) => n.textContent?.trim());
      expect(notas.slice(1)).toEqual([2, 3, 4, 5, 6].map((n) => `🔒 Después del paso ${n - 1}`));
      expect(pasoEn(el).textContent).toContain('Paso 1 de 6');
      expect(pasoEn(el).querySelector('.zona')).not.toBeNull();
      expect(el.querySelector('.estado')?.textContent).toBe('Paso 1 de 6');
      // Las versiones y «Renombrar, duplicar o archivar» siguen fuera de la tarjeta; WhatsApp solo en el modo normal.
      expect(el.querySelector('details.mas')).not.toBeNull();
      expect(el.querySelector('app-enlace-whatsapp')).toBeNull();
    });

    it('AC-02: un paso bloqueado dice cuál terminar primero y no tiene botón para seguir', async () => {
      const { f, el } = await pintar(varianteDePrueba({ medicion: medicionDePrueba() }), pasosDePrueba(3));
      await elegirPaso(f, el, 5);
      const tarjeta = pasoEn(el);
      expect(tarjeta.textContent).toContain('Primero termina el paso 3: «Medición». Los pasos van en orden para que nada salga a medias.');
      expect(tarjeta.querySelector('app-aprobar')).toBeNull();
      expect(tarjeta.querySelector('.pie .primary')).toBeNull();
      expect(boton(tarjeta, 'Anterior')).toBeTruthy();
    });

    it('AC-04: dominio sin habilitar → no se avanza; «Ya lo habilitaron · comprobar» vuelve a mirar', async () => {
      const sinHabilitar = pasosDePrueba(4, {
        direccion: { modo: 'OTRA_WEB', direccion: 'https://renaser.systeme.io/arequipa-ig', dominio: 'renaser.systeme.io', habilitado: false, link: null },
      });
      const { f, el } = await pintar(varianteDePrueba(), sinHabilitar);
      const tarjeta = pasoEn(el);
      expect(tarjeta.textContent).toContain('Dirección en Systeme.io');
      expect(tarjeta.querySelector<HTMLInputElement>('.direccion input')!.placeholder).toBe('https://renaser.systeme.io/mi-landing');
      expect(tarjeta.textContent).toContain('renaser.systeme.io todavía no puede inscribir.');
      const seguir = tarjeta.querySelector<HTMLButtonElement>('.pie .primary')!;
      expect(seguir.textContent?.trim()).toBe('Falta que el dominio esté habilitado');
      expect(seguir.disabled).toBe(true);

      boton(tarjeta, 'Ya lo habilitaron').click();
      const conDominio = pasosDePrueba(5);
      http.expectOne('/api/admin/variantes/v1/pasos').flush({
        ...conDominio, estado: 'PREPARANDO', pasoActual: 5,
      });
      await vi.waitFor(() => {
        f.detectChanges();
        expect(pasoEn(el).textContent).toContain('✓ renaser.systeme.io puede inscribir. Las inscripciones de ese dominio entran al CRM.');
      });
      const ahora = pasoEn(el).querySelector<HTMLButtonElement>('.pie .primary')!;
      expect(ahora.textContent?.trim()).toBe('Seguir al paso 5');
      expect(ahora.disabled).toBe(false);
    });

    it('paso 4: guarda la dirección con PUT /direccion y enseña el error del servidor', async () => {
      const { f, el } = await pintar(varianteDePrueba(), pasosDePrueba(4));
      const input = pasoEn(el).querySelector<HTMLInputElement>('.direccion input')!;
      input.value = 'renaser.systeme.io/x';
      input.dispatchEvent(new Event('input'));
      f.detectChanges();
      boton(pasoEn(el), 'Guardar dirección').click();
      const put = http.expectOne({ method: 'PUT', url: '/api/admin/variantes/v1/direccion' });
      expect(put.request.body).toEqual({ direccion: 'renaser.systeme.io/x' });
      put.flush({ detail: 'La dirección tiene que empezar por https://' }, { status: 422, statusText: 'Unprocessable' });
      await vi.waitFor(() => {
        f.detectChanges();
        expect(pasoEn(el).textContent).toContain('La dirección tiene que empezar por https://');
      });
    });

    it('paso 5 antes de aprobar: resumen de los pasos 1–4 y el botón «Aprobar»', async () => {
      const { el } = await pintar(varianteDePrueba(), pasosDePrueba(5));
      const tarjeta = pasoEn(el);
      const filas = [...tarjeta.querySelectorAll('.resumen li')].map((li) =>
        [...li.querySelectorAll('span')].map((x) => x.textContent?.trim()).join(' | '));
      expect(filas).toEqual([
        '✓ Página | Código pegado',
        '✓ Revisión | Todo coincide',
        '✓ Medición | Landings Renaser · 4 etapas',
        '✓ Dirección | renaser.systeme.io/arequipa-ig',
      ]);
      expect(tarjeta.querySelector('app-aprobar h2')).toBeNull();
      expect(boton(tarjeta, 'Aprobar')).toBeTruthy();
      expect(tarjeta.querySelector('.pie .primary')).toBeNull();
    });

    it('AC-05: aprobada una subida, «Copiar código final» y el estado «Aprobada · falta comprobar»', async () => {
      const { f, el } = await pintar(varianteDePrueba({ versionAprobada: 1 }), pasosDePrueba(6));
      await elegirPaso(f, el, 5);
      const tarjeta = pasoEn(el);
      expect(tarjeta.textContent).toContain('Aprobada. Ahora pégala en Systeme.io');
      expect(boton(tarjeta, 'Copiar código final')).toBeTruthy();
      expect(el.querySelector('.estado')?.textContent).toBe('Aprobada · falta comprobar');
      expect(el.querySelector('.estado')?.getAttribute('data-tono')).toBe('info');
      expect(tarjeta.querySelector<HTMLButtonElement>('.pie .primary')?.textContent?.trim()).toBe('Seguir al paso 6');
    });

    it('paso 6: abre la página con la marca de prueba y marca «Ya lo vi en Meta»', async () => {
      const abrir = vi.spyOn(window, 'open').mockReturnValue(null);
      const { f, el } = await pintar(varianteDePrueba({ versionAprobada: 1 }), pasosDePrueba(6));
      const tarjeta = pasoEn(el);
      expect(tarjeta.textContent).toContain('Comprobar que funciona');
      expect(tarjeta.textContent).toContain('El enlace de prueba vale 24 horas');
      expect(tarjeta.textContent).toContain('Falta: una inscripción de prueba · Llena el formulario de la página que abriste');
      expect(tarjeta.querySelectorAll('.comprobaciones li').length).toBe(3);

      boton(tarjeta, 'Abrir la página para probar').click();
      http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/pasos/enlace-prueba' })
        .flush({ url: 'https://renaser.systeme.io/arequipa-ig?renaser_prueba=abc', venceEn: '2026-11-12T15:00:00Z' });
      await vi.waitFor(() => expect(abrir).toHaveBeenCalledWith('https://renaser.systeme.io/arequipa-ig?renaser_prueba=abc', '_blank', 'noopener'));

      boton(pasoEn(el), 'Ya lo vi en Meta').click();
      const dos = pasosDePrueba(6);
      dos.comprobaciones = dos.comprobaciones.map((c) => (c.clave === 'META' ? { ...c, ok: true, detalle: 'Lo marcó una persona' } : c));
      http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/pasos/meta-visto' }).flush(dos);
      await vi.waitFor(() => {
        f.detectChanges();
        expect(boton(pasoEn(el), 'Ya lo vi en Meta')).toBeUndefined();
      });
      abrir.mockRestore();
    });

    it('paso 6: mientras faltan comprobaciones vuelve a mirar cada 5 s; al publicarse dice «Publicada…»', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        const { f, el } = await pintar(varianteDePrueba({ versionAprobada: 1 }), pasosDePrueba(6));
        vi.advanceTimersByTime(5000);
        http.expectOne('/api/admin/variantes/v1/pasos').flush(pasosDePrueba(7, { direccion: pasosDePrueba(6).direccion }));
        await vi.waitFor(() => {
          f.detectChanges();
          expect(pasoEn(el)?.textContent).toContain('Publicada. Ya puedes ponerla en tus anuncios.');
        });
        expect(el.querySelector('.publicada a')?.getAttribute('href')).toBe('https://renaser.systeme.io/arequipa-ig');
        expect(el.querySelector('.estado')?.textContent).toBe('Publicada');
        // Publicada, ya no se vuelve a mirar.
        vi.advanceTimersByTime(15000);
        expect(http.match('/api/admin/variantes/v1/pasos')).toEqual([]);
      } finally {
        vi.useRealTimers();
      }
    });

    it('paso 6 de un link del CRM: lo comprueba solo al entrar y, si falla, ofrece «Reintentar»', async () => {
      const link = pasosDePrueba(6, {
        origen: 'GENERADOR',
        direccion: { modo: 'LINK_DEL_CRM', direccion: null, dominio: null, habilitado: null, link: 'https://eventos.escuelarenaser.com/arequipa-nov-fb' },
      });
      const { f, el } = await pintar(varianteDePrueba({ versionAprobada: 1 }), link);
      http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/pasos/comprobar-link' })
        .flush({ detail: 'No pudimos abrir el link · Reintentar' }, { status: 409, statusText: 'Conflict' });
      await vi.waitFor(() => {
        f.detectChanges();
        expect(boton(pasoEn(el), 'Reintentar')).toBeTruthy();
      });
      expect(pasoEn(el).textContent).toContain('No pudimos abrir el link');
      boton(pasoEn(el), 'Reintentar').click();
      const ok = { ...link, comprobaciones: link.comprobaciones.map((c) => (c.clave === 'ABRIO' ? { ...c, ok: true } : c)) };
      http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/pasos/comprobar-link' }).flush(ok);
      await vi.waitFor(() => {
        f.detectChanges();
        expect(boton(pasoEn(el), 'Reintentar')).toBeUndefined();
      });
    });

    it('paso 4 de un generador: el link con la «Ruta URL»', async () => {
      const { el } = await pintar(varianteDePrueba(), pasosDePrueba(4, { origen: 'GENERADOR' }));
      expect(pasoEn(el).textContent).toContain('El link');
      expect(pasoEn(el).querySelector('app-ruta-url')).not.toBeNull();
      expect(pasoEn(el).querySelector('.direccion')).toBeNull();
    });

    it('AC-12: Publicada al abrir → la pantalla de siempre, sin guía, con el estado «Publicada»', async () => {
      const { el } = await pintar(varianteDePrueba({ versionAprobada: 1, etiqueta: 'Aprobada v1' }), pasosDePrueba(7, { publicadaAntes: true }));
      expect(el.querySelector('app-pasos-landing')).toBeNull();
      expect(el.querySelector('app-guia-variante')).toBeNull();
      expect(el.querySelector('#paso-subir')).not.toBeNull();
      expect(el.querySelector('app-enlace-whatsapp')).not.toBeNull();
      expect(el.querySelector('.estado')?.textContent).toBe('Publicada');
      expect(el.querySelector('.estado')?.getAttribute('data-tono')).toBe('ok');
    });
  });
});
