import { Component, signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { FichaInstagram, Publicacion } from '../../core/redes/redes-api';
import { FichaPublicacion } from './ficha-publicacion';

const IG = '10000000000000001';

const POST: Publicacion = {
  id: 'uno-1',
  tipo: 'POST',
  texto: 'Un post',
  publicadaEn: '2026-10-01T12:30:00Z',
};
const REEL: Publicacion = {
  id: 'uno-3',
  tipo: 'REEL',
  texto: 'Un reel',
  publicadaEn: '2026-09-20T12:30:00Z',
};

function ficha(p: Publicacion, extra: Partial<FichaInstagram> = {}): FichaInstagram {
  return {
    red: 'INSTAGRAM',
    id: p.id,
    igId: IG,
    usuario: 'cuenta.prueba.uno',
    tipo: p.tipo,
    publicadaEn: p.publicadaEn,
    enlace: 'https://www.instagram.com/p/X/',
    texto: p.texto,
    medios: [],
    resumen: { alcance: { valor: p.tipo === 'REEL' ? 5000 : 1200 } },
    interacciones: {},
    perfil: {},
    reproduccion: null,
    avisos: [],
    generadoEn: '2026-10-12T15:00:00Z',
    copia: false,
    ...extra,
  };
}

@Component({
  imports: [FichaPublicacion],
  template: `<app-ficha-publicacion
    [igId]="igId"
    [publicacion]="publicacion()"
    usuario="cuenta.prueba.uno"
    (cerrar)="cierres = cierres + 1"
  />`,
})
class Anfitrion {
  readonly igId = IG;
  readonly publicacion = signal<Publicacion>(POST);
  cierres = 0;
}

/** El panel de la ficha (specs/008, T024). */
describe('FichaPublicacion', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const asentar = async () => {
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };
  const pedido = (id: string): TestRequest =>
    http.expectOne((r) => r.url === `/api/admin/redes/cuentas/${IG}/publicaciones/${id}`);
  const boton = (nombre: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === nombre)!;

  async function abrir(p: Publicacion = POST, extra: Partial<FichaInstagram> = {}) {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.publicacion.set(p);
    f.detectChanges();
    pedido(p.id).flush(ficha(p, extra));
    await asentar();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('es un <aside> no modal con su título: formato, cuenta y fecha de Lima', async () => {
    await abrir();
    const aside = el().querySelector('aside')!;
    expect(aside.getAttribute('aria-modal')).toBeNull();
    expect(aside.getAttribute('role')).toBeNull();
    const ids = aside.getAttribute('aria-labelledby')!.split(' ');
    expect(ids.map((id) => document.getElementById(id)?.textContent?.trim())).toEqual([
      'Ficha de la publicación',
      'Post de @cuenta.prueba.uno',
    ]);
    expect(texto()).toContain('Publicada el 1 de octubre de 2026');
    expect(texto()).toContain('Datos de Meta del 12/10/2026');
    expect(el().querySelector('app-ficha-instagram')).not.toBeNull();
  });

  it('al abrirse, el foco va al título', async () => {
    await abrir();
    expect(document.activeElement).toBe(el().querySelector('h2'));
    expect(el().querySelector('h2')?.getAttribute('tabindex')).toBe('-1');
  });

  it('mientras lee, el estado de carga; con la ficha, sus cifras', async () => {
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    expect(el().querySelector('aside')?.getAttribute('aria-busy')).toBe('true');
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'Leyendo la ficha en Meta',
    );
    expect(el().querySelector('.esqueleto')).not.toBeNull();
    // Antes de la ficha, el título sale de la fila.
    expect(el().querySelector('h2')?.textContent?.trim()).toBe('Post de @cuenta.prueba.uno');
    pedido('uno-1').flush(ficha(POST));
    await asentar();
    expect(el().querySelector('.esqueleto')).toBeNull();
    expect(el().querySelector('aside')?.getAttribute('aria-busy')).toBe('false');
  });

  it('otra publicación cambia la ficha sin cerrarse, y una respuesta vieja no la pisa', async () => {
    await abrir();
    f.componentInstance.publicacion.set(REEL);
    f.detectChanges();
    const reel = pedido('uno-3');
    f.componentInstance.publicacion.set(POST);
    f.detectChanges();
    const post = pedido('uno-1');
    post.flush(ficha(POST));
    await asentar();
    reel.flush(ficha(REEL));
    await asentar();
    expect(el().querySelector('h2')?.textContent?.trim()).toBe('Post de @cuenta.prueba.uno');
    expect(f.componentInstance.cierres).toBe(0);
  });

  it('«Actualizar» pide la ficha de nuevo a Meta y no pierde el foco mientras lee', async () => {
    await abrir();
    const actualizar = boton('Actualizar');
    actualizar.focus();
    actualizar.click();
    f.detectChanges();
    expect(actualizar.getAttribute('aria-disabled')).toBe('true');
    expect(actualizar.disabled).toBe(false);
    expect(actualizar.textContent?.trim()).toBe('Actualizando…');
    actualizar.click(); // mientras lee no pide otra vez
    const req = pedido('uno-1');
    expect(req.request.params.get('actualizar')).toBe('true');
    req.flush(ficha(POST, { generadoEn: '2026-10-12T16:30:00Z' }));
    await asentar();
    expect(texto()).toContain('Datos de Meta del 12/10/2026, 11:30');
    expect(actualizar.getAttribute('aria-disabled')).toBe('false');
  });

  it('Escape y «Cerrar» lo cierran', async () => {
    await abrir();
    el()
      .querySelector('h2')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(f.componentInstance.cierres).toBe(1);
    boton('Cerrar').click();
    expect(f.componentInstance.cierres).toBe(2);
  });

  it('avisa si se publicó hace menos de 48 horas (FR-008)', async () => {
    const reciente = { ...POST, publicadaEn: new Date(Date.now() - 3_600_000).toISOString() };
    await abrir(reciente);
    expect(texto()).toContain('Meta puede tardar hasta 48 horas');
  });

  it('una publicación de más de 48 horas no lleva ese aviso', async () => {
    await abrir();
    expect(texto()).not.toContain('48 horas');
  });

  it('la copia guardada lo dice, con su fecha y el motivo (FR-007)', async () => {
    await abrir(POST, { copia: true, copiaMotivo: 'Meta no respondió.' });
    expect(texto()).toContain(
      'Es la última copia guardada, del 12/10/2026, 10:00 a. m., porque Meta no respondió: Meta no respondió.',
    );
  });

  it('la publicación borrada: el aviso, sin cifras, y se puede cerrar', async () => {
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    pedido('uno-1').flush(
      { codigo: 'PUBLICACION_NO_EXISTE' },
      { status: 404, statusText: 'No existe' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'ya no existe en la red o la clave ya no puede leerla',
    );
    expect(el().querySelector('app-ficha-instagram')).toBeNull();
    boton('Cerrar').click();
    expect(f.componentInstance.cierres).toBe(1);
  });

  it('si «Actualizar» falla, la ficha que había se queda y el error se dice', async () => {
    await abrir();
    boton('Actualizar').click();
    pedido('uno-1').flush(
      { codigo: 'META_NO_DISPONIBLE' },
      { status: 502, statusText: 'Meta caída' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Meta no respondió');
    expect(el().querySelector('app-ficha-instagram')).not.toBeNull();
  });
});
