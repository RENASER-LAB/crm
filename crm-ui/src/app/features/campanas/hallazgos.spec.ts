import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Revision } from '../../core/campanas/campanas-api';
import { Hallazgos, SONDEO_MS } from './hallazgos';

const REVISION: Revision = {
  estado: 'CON_HALLAZGOS',
  version: 2,
  motor: 'DETERMINISTA+IA',
  error: null,
  hallazgos: [
    { id: 'h2', tipo: 'OFRECE_OTROS_DIAS', severidad: 'AVISO', origen: 'DETERMINISTA', fragmento: 'Jueves 17',
      esperado: 'La campaña es del miércoles 16', sugerencia: '', estado: 'ABIERTO', motivoDescarte: null },
    { id: 'h1', tipo: 'DIA_SEMANA_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Jueves 18',
      esperado: 'El 18/09/2026 es viernes', sugerencia: 'Viernes 18', estado: 'ABIERTO', motivoDescarte: null },
    { id: 'h0', tipo: 'ANIO_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'IA', fragmento: '2025',
      esperado: '2026', sugerencia: '2026', estado: 'DESCARTADO', motivoDescarte: 'Es el año de la edición anterior' },
  ],
};

describe('Hallazgos', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  function pintar(revision: Revision = REVISION) {
    const f = TestBed.createComponent(Hallazgos);
    f.componentRef.setInput('varianteId', 'v1');
    f.componentRef.setInput('revision', revision);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('muestra fragmento resaltado → lo que dice el CRM → sugerencia, y primero lo que bloquea', () => {
    const { el } = pintar();
    const tarjetas = [...el.querySelectorAll('.hallazgo')];
    expect(tarjetas.length).toBe(2);
    expect(tarjetas[0].textContent).toContain('Bloquea la entrega');
    expect(tarjetas[0].querySelector('mark')?.textContent).toBe('Jueves 18');
    expect(tarjetas[0].textContent).toContain('El 18/09/2026 es viernes');
    expect(tarjetas[0].textContent).toContain('Viernes 18');
    expect(tarjetas[1].textContent).toContain('Aviso');
    expect(el.querySelector('.estado')?.textContent).toContain('Con hallazgos');
    expect(el.querySelector('.historial')?.textContent).toContain('Es el año de la edición anterior');
  });

  it('no deja descartar sin un motivo de al menos 5 caracteres, y lo manda al servidor', async () => {
    const { f, el } = pintar();
    const cambio = vi.fn();
    f.componentInstance.cambio.subscribe(cambio);

    [...el.querySelectorAll<HTMLButtonElement>('.hallazgo button')].find((b) => b.textContent?.includes('Descartar'))!.click();
    f.detectChanges();
    const enviar = () => el.querySelector<HTMLButtonElement>('.descarte button[type=submit]')!;
    expect(enviar().disabled).toBe(true);

    const textarea = el.querySelector('textarea')!;
    textarea.value = 'ok';
    textarea.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(enviar().disabled).toBe(true);

    textarea.value = 'La fecha va así a propósito';
    textarea.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(enviar().disabled).toBe(false);

    enviar().click();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/hallazgos/h1/descartar' });
    expect(req.request.body).toEqual({ motivo: 'La fecha va así a propósito' });
    req.flush(null);
    await f.whenStable();
    expect(cambio).toHaveBeenCalled();
  });

  it('mientras la revisión está en curso pide el detalle cada 3 s, y deja de hacerlo al terminar', () => {
    vi.useFakeTimers();
    const { f } = pintar({ ...REVISION, estado: 'EN_CURSO', hallazgos: [] });
    const cambio = vi.fn();
    f.componentInstance.cambio.subscribe(cambio);

    vi.advanceTimersByTime(SONDEO_MS * 2);
    expect(cambio).toHaveBeenCalledTimes(2);

    f.componentRef.setInput('revision', { ...REVISION, estado: 'SIN_HALLAZGOS', hallazgos: [] });
    f.detectChanges();
    vi.advanceTimersByTime(SONDEO_MS * 3);
    expect(cambio).toHaveBeenCalledTimes(2);
  });

  it('«Relanzar revisión» llama al servidor', async () => {
    const { f, el } = pintar({ ...REVISION, estado: 'DESACTUALIZADA' });
    expect(el.textContent).toContain('El evento cambió');
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Relanzar'))!.click();
    http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/revisiones' }).flush(null, { status: 202, statusText: 'Accepted' });
    await f.whenStable();
  });

  describe('Arreglar', () => {
    const FECHAS: Revision = {
      ...REVISION,
      hallazgos: [
        { id: 'f1', tipo: 'FECHA_FUERA_DEL_EVENTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Vie. 18',
          esperado: 'Los días del evento son…', sugerencia: 'Usa uno de los días del evento', estado: 'ABIERTO',
          motivoDescarte: null, arreglable: true,
          propuestas: [{ texto: 'Mié. 30', etiqueta: 'Miércoles 30/09' }, { texto: 'Vie. 2', etiqueta: 'Viernes 02/10' }] },
        { id: 'f2', tipo: 'FECHA_FUERA_DEL_EVENTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Sáb. 19',
          esperado: 'Los días del evento son…', sugerencia: 'Usa uno de los días del evento', estado: 'ABIERTO',
          motivoDescarte: null, arreglable: true, propuestas: [{ texto: 'Mié. 30', etiqueta: 'Miércoles 30/09' }] },
        { id: 'fx', tipo: 'FORMULARIO_INCOMPLETO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA',
          fragmento: 'Formulario de registro', esperado: 'Faltan: teléfono / WhatsApp', sugerencia: '', estado: 'ABIERTO',
          motivoDescarte: null, arreglable: false, propuestas: [] },
      ],
    };
    const boton = (el: HTMLElement, texto: string) =>
      [...el.querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(texto));
    const listo = async (f: { whenStable(): Promise<unknown>; detectChanges(): void }) => {
      await new Promise((r) => setTimeout(r, 0));
      await f.whenStable();
      f.detectChanges();
    };

    it('propone un texto por día, deja elegir otro y crea la versión nueva con ese', async () => {
      const { f, el } = pintar(FECHAS);
      const cambio = vi.fn();
      f.componentInstance.cambio.subscribe(cambio);

      boton(el.querySelectorAll<HTMLElement>('.hallazgo')[0], 'Arreglar')!.click();
      f.detectChanges();
      expect(el.querySelector('.arreglo')?.textContent).toContain('Miércoles 30/09');
      expect(el.querySelector<HTMLInputElement>('.arreglo input:not([type=radio])')!.value).toBe('Mié. 30');

      el.querySelectorAll<HTMLInputElement>('.arreglo input[type=radio]')[1].click();
      f.detectChanges();
      expect(el.querySelector('.previa')?.textContent).toContain('Vie. 18 → Vie. 2');

      boton(el, 'Aplicar')!.click();
      const req = http.expectOne('/api/admin/variantes/v1/arreglos');
      expect(req.request.body).toEqual({ cambios: [{ hallazgoId: 'f1', por: 'Vie. 2' }] });
      req.flush({ resultado: { version: 3, sinCambios: false, aplicados: ['f1'], noEncontrados: [] } });
      await listo(f);

      expect(el.textContent).toContain('se creó la v3');
      expect(cambio).toHaveBeenCalled();
    });

    it('«Arreglar todo» enseña los cambios, pide confirmar y manda la primera propuesta de cada uno', async () => {
      const { f, el } = pintar(FECHAS);

      boton(el, 'Arreglar todo (2)')!.click();
      f.detectChanges();
      expect(el.querySelector('.arreglo-todo')?.textContent).toContain('Sáb. 19 → Mié. 30');
      http.expectNone('/api/admin/variantes/v1/arreglos');

      boton(el, 'Sí, arreglar')!.click();
      const req = http.expectOne('/api/admin/variantes/v1/arreglos');
      expect(req.request.body.cambios).toEqual([
        { hallazgoId: 'f1', por: 'Mié. 30' },
        { hallazgoId: 'f2', por: 'Mié. 30' },
      ]);
      req.flush({ resultado: { version: 2, sinCambios: false, aplicados: ['f1'], noEncontrados: ['f2'] } });
      await listo(f);

      expect(el.textContent).toContain('No se encontró tal cual en el HTML');
      expect(el.textContent).toContain('«Sáb. 19»');
    });

    it('el formulario sin conectar no tiene «Arreglar» ni «Descartar»', () => {
      const { el } = pintar(FECHAS);
      const formulario = el.querySelectorAll('.hallazgo')[2];
      expect(formulario.textContent).toContain('Se corrige en el HTML de diseño');
      expect([...formulario.querySelectorAll('button')].map((b) => b.textContent?.trim())).toEqual([]);
    });
  });
});
