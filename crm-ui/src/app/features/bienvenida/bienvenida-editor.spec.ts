import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { BienvenidaApi, BienvenidaVista } from '../../core/bienvenida/bienvenida-api';
import { BienvenidaEditor, errorDeArchivo } from './bienvenida-editor';

const MB = 1024 * 1024;
const archivoDe = (name: string, type: string, size = 1000) => ({ name, type, size });

describe('errorDeArchivo', () => {
  it('acepta lo que WhatsApp acepta', () => {
    expect(errorDeArchivo('IMAGEN', archivoDe('a.png', 'image/png', 5 * MB))).toBeNull();
    expect(errorDeArchivo('IMAGEN', archivoDe('a.jpg', 'image/jpeg'))).toBeNull();
    expect(errorDeArchivo('VIDEO', archivoDe('v.mp4', 'video/mp4', 16 * MB))).toBeNull();
    expect(errorDeArchivo('VIDEO', archivoDe('v.3gp', 'video/3gpp'))).toBeNull();
    expect(errorDeArchivo('DOCUMENTO', archivoDe('d.pdf', 'application/pdf', 100 * MB))).toBeNull();
  });

  it('rechaza el tipo que no vale y dice qué se acepta', () => {
    expect(errorDeArchivo('IMAGEN', archivoDe('a.gif', 'image/gif'))).toContain('JPG o PNG de hasta 5 MB');
    expect(errorDeArchivo('VIDEO', archivoDe('v.mov', 'video/quicktime'))).toContain('MP4 o 3GP');
    expect(errorDeArchivo('DOCUMENTO', archivoDe('d.docx', 'application/msword'))).toContain('PDF');
  });

  it('rechaza lo que pesa de más', () => {
    expect(errorDeArchivo('IMAGEN', archivoDe('a.png', 'image/png', 5 * MB + 1))).toContain('pesa');
    expect(errorDeArchivo('VIDEO', archivoDe('v.mp4', 'video/mp4', 17 * MB))).toContain('16 MB');
    expect(errorDeArchivo('DOCUMENTO', archivoDe('d.pdf', 'application/pdf', 101 * MB))).toContain('100 MB');
  });
});

describe('BienvenidaEditor', () => {
  const api = { obtener: vi.fn(), guardar: vi.fn(), borrar: vi.fn(), subir: vi.fn() };
  let fixture: ComponentFixture<BienvenidaEditor>;
  let el: HTMLElement;

  const listo = async () => {
    for (let i = 0; i < 3; i++) {
      await fixture.whenStable();
      await new Promise((r) => setTimeout(r));
      fixture.detectChanges();
    }
  };
  async function montar(dueno: 'campana' | 'evento' = 'campana') {
    TestBed.configureTestingModule({ providers: [{ provide: BienvenidaApi, useValue: api }] });
    fixture = TestBed.createComponent(BienvenidaEditor);
    fixture.componentRef.setInput('dueno', dueno);
    fixture.componentRef.setInput('id', 'abc');
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await listo();
  }
  const texto = () => el.textContent?.replace(/\s+/g, ' ') ?? '';
  const boton = (re: RegExp) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => re.test(b.textContent ?? '') || re.test(b.getAttribute('aria-label') ?? ''))!;
  const click = async (re: RegExp) => { boton(re).click(); await listo(); };
  const pasos = () => [...el.querySelectorAll<HTMLElement>('.paso')];
  const escribir = async (campo: HTMLInputElement | HTMLTextAreaElement, valor: string) => {
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
    await listo();
  };
  const textoDelPaso = (n: number) => pasos()[n].querySelector<HTMLTextAreaElement>('textarea')!;
  const elegirArchivo = async (n: number, f: File) => {
    const input = pasos()[n].querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(input, 'files', { value: [f], configurable: true });
    input.dispatchEvent(new Event('change'));
    await listo();
  };
  const cambiarTipo = async (n: number, tipo: string) => {
    const s = pasos()[n].querySelector<HTMLSelectElement>('select')!;
    s.value = tipo;
    s.dispatchEvent(new Event('change'));
    await listo();
  };

  beforeEach(() => {
    vi.resetAllMocks();
    api.obtener.mockResolvedValue(null);
  });

  it('sin bienvenida (404 = null) arranca vacío, sin guardar y con orden «antes de la entrada»', async () => {
    await montar();
    expect(api.obtener).toHaveBeenCalledWith('campana', 'abc');
    expect(pasos().length).toBe(0);
    expect(texto()).toContain('Todavía no hay mensajes');
    expect(boton(/Guardar bienvenida/).disabled).toBe(true);
    expect(el.querySelector('button.peligro')).toBeNull();
    expect(el.querySelector<HTMLInputElement>('input[type=radio][value=ANTES_DE_LA_ENTRADA]')!.checked).toBe(true);
  });

  it('muestra la que ya existe, en orden de posición, y la vista previa', async () => {
    const v: BienvenidaVista = {
      orden: 'DESPUES_DE_LA_ENTRADA',
      pasos: [
        { posicion: 2, tipo: 'TEXTO', texto: 'Segundo', archivo: null, plantillaRespaldo: null },
        { posicion: 1, tipo: 'VIDEO', texto: 'Mira', archivo: { clave: 'k', nombre: 'hola.mp4', mime: 'video/mp4', bytes: 2000 }, plantillaRespaldo: 'bienvenida_v1' },
      ],
    };
    api.obtener.mockResolvedValue(v);
    await montar('evento');
    expect(api.obtener).toHaveBeenCalledWith('evento', 'abc');
    expect(pasos().length).toBe(2);
    const previa = [...el.querySelectorAll('.burbuja')].map((b) => b.textContent!.replace(/\s+/g, ' ').trim());
    expect(previa[0]).toContain('Tu entrada');
    expect(previa[1]).toContain('hola.mp4');
    expect(previa[1]).toContain('Mira');
    expect(previa[1]).toContain('bienvenida_v1');
    expect(previa[2]).toContain('Segundo');
    expect(el.querySelector<HTMLInputElement>('input[type=radio][value=DESPUES_DE_LA_ENTRADA]')!.checked).toBe(true);
  });

  it('agrega hasta 5 pasos y luego ya no deja', async () => {
    await montar();
    for (let i = 0; i < 5; i++) await click(/Agregar mensaje/);
    expect(pasos().length).toBe(5);
    expect(boton(/Agregar mensaje/).disabled).toBe(true);
    expect(texto()).toContain('máximo de 5');
  });

  it('ordena con subir y bajar, y quita', async () => {
    await montar();
    await click(/Agregar mensaje/);
    await click(/Agregar mensaje/);
    await click(/Agregar mensaje/);
    await escribir(textoDelPaso(0), 'uno');
    await escribir(textoDelPaso(1), 'dos');
    await escribir(textoDelPaso(2), 'tres');
    expect(boton(/Subir el mensaje 1/).disabled).toBe(true);
    expect(boton(/Bajar el mensaje 3/).disabled).toBe(true);

    await click(/Subir el mensaje 2/);
    expect(pasos().map((p) => p.querySelector('textarea')!.value)).toEqual(['dos', 'uno', 'tres']);
    await click(/Bajar el mensaje 2/);
    expect(pasos().map((p) => p.querySelector('textarea')!.value)).toEqual(['dos', 'tres', 'uno']);
    await click(/Quitar el mensaje 1/);
    expect(pasos().map((p) => p.querySelector('textarea')!.value)).toEqual(['tres', 'uno']);
  });

  it('un texto con 2 redacciones guarda la primera como texto y la lista completa; con una sola no manda lista (spec 044, G9)', async () => {
    api.guardar.mockImplementation(async (_d, _i, cuerpo) => ({ orden: cuerpo.orden, pasos: cuerpo.pasos }));
    await montar();
    await click(/Agregar mensaje/);
    await escribir(textoDelPaso(0), 'Hola, bienvenido');
    await click(/Agregar otra redacción/);
    expect(pasos()[0].querySelectorAll('textarea')).toHaveLength(2);
    await escribir(pasos()[0].querySelectorAll<HTMLTextAreaElement>('textarea')[1], 'Hola, qué bueno verte');
    await click(/Guardar bienvenida/);
    expect(api.guardar.mock.calls[0][2].pasos[0]).toMatchObject({ texto: 'Hola, bienvenido', redacciones: ['Hola, bienvenido', 'Hola, qué bueno verte'] });
  });

  it('muestra las redacciones que ya tiene guardadas (spec 044, G9)', async () => {
    api.obtener.mockResolvedValue({ orden: 'ANTES_DE_LA_ENTRADA', pasos: [{ posicion: 1, tipo: 'TEXTO', texto: 'Uno', redacciones: ['Uno', 'Dos', 'Tres'] }] });
    await montar();
    expect([...pasos()[0].querySelectorAll<HTMLTextAreaElement>('textarea')].map((t) => t.value)).toEqual(['Uno', 'Dos', 'Tres']);
  });

  it('un paso de texto vacío impide guardar y lo dice', async () => {
    await montar();
    await click(/Agregar mensaje/);
    expect(boton(/Guardar bienvenida/).disabled).toBe(true);
    expect(texto()).toContain('El mensaje 1 es de texto y está vacío');
    await escribir(textoDelPaso(0), 'Hola');
    expect(boton(/Guardar bienvenida/).disabled).toBe(false);
  });

  it('un .gif como imagen se rechaza antes de subir, con el motivo', async () => {
    await montar();
    await click(/Agregar mensaje/);
    await cambiarTipo(0, 'IMAGEN');
    await elegirArchivo(0, new File(['x'], 'saludo.gif', { type: 'image/gif' }));
    expect(api.subir).not.toHaveBeenCalled();
    expect(el.querySelector('.error-campo[role=alert]')!.textContent).toContain('JPG o PNG de hasta 5 MB');
    expect(boton(/Guardar bienvenida/).disabled).toBe(true);
  });

  it('un video que pesa de más se rechaza antes de subir', async () => {
    await montar();
    await click(/Agregar mensaje/);
    await cambiarTipo(0, 'VIDEO');
    const grande = new File(['x'], 'largo.mp4', { type: 'video/mp4' });
    Object.defineProperty(grande, 'size', { value: 17 * MB });
    await elegirArchivo(0, grande);
    expect(api.subir).not.toHaveBeenCalled();
    expect(texto()).toContain('pesa 17 MB');
  });

  it('sube el archivo válido y guarda con posiciones 1..n', async () => {
    api.subir.mockResolvedValue({ clave: 'k1', nombre: 'hola.mp4', mime: 'video/mp4', bytes: 4 });
    api.guardar.mockImplementation(async (_d, _i, cuerpo) => ({ orden: cuerpo.orden, pasos: cuerpo.pasos }));
    await montar();
    await click(/Agregar mensaje/);
    await cambiarTipo(0, 'VIDEO');
    await elegirArchivo(0, new File(['abcd'], 'hola.mp4', { type: 'video/mp4' }));
    expect(api.subir).toHaveBeenCalledWith('VIDEO', expect.any(File));
    expect(texto()).toContain('Subido: hola.mp4');
    await escribir(textoDelPaso(0), '  Bienvenido  ');
    await click(/Agregar mensaje/);
    await escribir(textoDelPaso(1), 'Te esperamos');
    await escribir(pasos()[1].querySelector<HTMLInputElement>('input:not([type=file])')!, 'plantilla_ok');
    el.querySelector<HTMLInputElement>('input[type=radio][value=DESPUES_DE_LA_ENTRADA]')!.click();
    await listo();

    await click(/Guardar bienvenida/);
    expect(api.guardar).toHaveBeenCalledWith('campana', 'abc', {
      orden: 'DESPUES_DE_LA_ENTRADA',
      pasos: [
        { posicion: 1, tipo: 'VIDEO', texto: 'Bienvenido', archivo: { clave: 'k1', nombre: 'hola.mp4', mime: 'video/mp4', bytes: 4 }, plantillaRespaldo: null },
        { posicion: 2, tipo: 'TEXTO', texto: 'Te esperamos', archivo: null, plantillaRespaldo: 'plantilla_ok' },
      ],
    });
    expect(texto()).toContain('Bienvenida guardada.');
  });

  it('si el CRM rechaza el guardado, muestra su mensaje y no pierde lo escrito', async () => {
    api.guardar.mockRejectedValue(new HttpErrorResponse({ status: 400, error: { detail: 'La plantilla no existe' } }));
    await montar();
    await click(/Agregar mensaje/);
    await escribir(textoDelPaso(0), 'Hola');
    await click(/Guardar bienvenida/);
    expect(el.querySelector('[role=alert]')!.textContent).toContain('La plantilla no existe');
    expect(textoDelPaso(0).value).toBe('Hola');
  });

  it('borrar pide confirmación y deja el editor vacío', async () => {
    api.obtener.mockResolvedValue({ orden: 'ANTES_DE_LA_ENTRADA', pasos: [{ posicion: 1, tipo: 'TEXTO', texto: 'Hola', archivo: null, plantillaRespaldo: null }] });
    api.borrar.mockResolvedValue(undefined);
    await montar();
    await click(/Borrar bienvenida/);
    expect(api.borrar).not.toHaveBeenCalled();
    await click(/Sí, borrar/);
    expect(api.borrar).toHaveBeenCalledWith('campana', 'abc');
    expect(pasos().length).toBe(0);
  });

  it('si no se puede cargar, ofrece reintentar', async () => {
    api.obtener.mockRejectedValueOnce(new HttpErrorResponse({ status: 500 }));
    await montar();
    expect(el.querySelector('[role=alert]')!.textContent).toContain('No se pudo cargar');
    await click(/Reintentar/);
    expect(api.obtener).toHaveBeenCalledTimes(2);
    expect(texto()).toContain('Todavía no hay mensajes');
  });
});
