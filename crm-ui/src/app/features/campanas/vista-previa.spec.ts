import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SANDBOX, VistaPrevia } from './vista-previa';

const HTML = '<html><body><form></form><script>window.parent.localStorage</script></body></html>';

describe('VistaPrevia', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar() {
    const f = TestBed.createComponent(VistaPrevia);
    f.componentRef.setInput('varianteId', 'v1');
    f.componentRef.setInput('version', 3);
    f.detectChanges();
    const req = http.expectOne('/api/admin/variantes/v1/versiones/3/vista-previa');
    expect(req.request.responseType).toBe('text');
    req.flush(HTML);
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  function elegir(el: HTMLElement, texto: string) {
    [...el.querySelectorAll<HTMLButtonElement>('.conmutador button')].find((b) => b.textContent?.trim() === texto)!.click();
  }

  it('el sandbox NO incluye allow-same-origin: el HTML no puede leer la sesión ni la clave del panel', async () => {
    const { f, el } = await pintar();
    elegir(el, 'Ambos');
    f.detectChanges();

    const iframes = [...el.querySelectorAll('iframe')];
    expect(iframes.length).toBe(2);
    for (const iframe of iframes) {
      const sandbox = iframe.getAttribute('sandbox') ?? '';
      expect(sandbox).toBe(SANDBOX);
      expect(sandbox.split(/\s+/)).not.toContain('allow-same-origin');
      expect(sandbox.split(/\s+/)).not.toContain('allow-top-navigation');
      expect(sandbox.split(/\s+/)).not.toContain('allow-popups-to-escape-sandbox');
    }
  });

  it('pinta el HTML en srcdoc sin recortarle los scripts (la landing se ve viva, aislada)', async () => {
    const { f, el } = await pintar();
    elegir(el, 'Ambos');
    f.detectChanges();
    const srcdoc = el.querySelector('iframe')?.getAttribute('srcdoc') ?? '';
    expect(srcdoc).toContain('<script>');
    expect(el.querySelector('iframe')?.hasAttribute('src')).toBe(false);
  });

  it('muestra escritorio a 1280 px y móvil a 390 px, y el conmutador elige cuál', async () => {
    const { f, el } = await pintar();
    elegir(el, 'Escritorio');
    f.detectChanges();
    expect([...el.querySelectorAll('iframe')].map((i) => i.getAttribute('width'))).toEqual(['1280']);

    elegir(el, 'Móvil');
    f.detectChanges();
    expect([...el.querySelectorAll('iframe')].map((i) => i.getAttribute('width'))).toEqual(['390']);

    elegir(el, 'Ambos');
    f.detectChanges();
    expect([...el.querySelectorAll('iframe')].map((i) => i.getAttribute('width'))).toEqual(['1280', '390']);
  });
});
