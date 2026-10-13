import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Medio } from '../../core/redes/redes-api';
import { Red } from '../../core/redes/ficha';
import { VistaPreviaPublicacion } from './vista-previa-publicacion';

const CARRUSEL: Medio[] = [
  { tipo: 'IMAGEN', url: 'https://cdn.prueba/1.jpg' },
  { tipo: 'IMAGEN', url: 'https://cdn.prueba/2.jpg' },
  { tipo: 'VIDEO', url: 'https://cdn.prueba/3.mp4', miniatura: 'https://cdn.prueba/3.jpg' },
];

@Component({
  imports: [VistaPreviaPublicacion],
  template: `<app-vista-previa-publicacion
    [red]="red()"
    [medios]="medios()"
    [texto]="texto()"
    [enlace]="enlace()"
  />`,
})
class Anfitrion {
  readonly red = signal<Red>('INSTAGRAM');
  readonly medios = signal<Medio[]>([{ tipo: 'IMAGEN', url: 'https://cdn.prueba/foto.jpg' }]);
  readonly texto = signal<string | undefined>('<b>Hola</b> & bienvenidos\nSegunda línea');
  readonly enlace = signal<string | undefined>('https://www.instagram.com/p/X/');
}

/** La vista previa de la ficha (specs/008, T022). */
describe('VistaPreviaPublicacion', () => {
  function montar(cambios: (a: Anfitrion) => void = () => {}) {
    const f = TestBed.createComponent(Anfitrion);
    cambios(f.componentInstance);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const botones = () => [...el.querySelectorAll<HTMLButtonElement>('.carrusel button')];
    return { f, el, botones };
  }

  it('la imagen va sin referrer, y el texto completo se ve como texto, nunca como HTML', () => {
    const { el } = montar();
    const img = el.querySelector('img')!;
    expect(img.getAttribute('src')).toBe('https://cdn.prueba/foto.jpg');
    expect(img.getAttribute('referrerpolicy')).toBe('no-referrer');
    expect(img.getAttribute('alt')).toBe('Imagen de la publicación');
    expect(el.querySelector('.texto b')).toBeNull();
    expect(el.querySelector('.texto')?.textContent).toBe(
      '<b>Hola</b> & bienvenidos\nSegunda línea',
    );
    expect(el.querySelector('.carrusel')).toBeNull();
  });

  it('el enlace abre la publicación en su red, en otra pestaña (FR-004)', () => {
    const { f, el } = montar();
    const a = el.querySelector('a')!;
    expect(a.getAttribute('href')).toBe('https://www.instagram.com/p/X/');
    expect(a.getAttribute('target')).toBe('_blank');
    expect(a.getAttribute('rel')).toContain('noopener');
    expect(a.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Ver publicación en Instagram (se abre en otra pestaña)',
    );

    f.componentInstance.red.set('FACEBOOK');
    f.detectChanges();
    expect(a.textContent).toContain('Ver publicación en Facebook');

    f.componentInstance.enlace.set(undefined);
    f.detectChanges();
    expect(el.querySelector('a')).toBeNull();
  });

  it('el carrusel pasa una a una con «Anterior» y «Siguiente», y dice cuál se ve', () => {
    const { f, el, botones } = montar((a) => a.medios.set(CARRUSEL));
    const posicion = () => el.querySelector('.posicion')?.textContent?.trim();
    expect(el.querySelector('figure')?.getAttribute('aria-roledescription')).toBe('carrusel');
    expect(posicion()).toBe('Imagen 1 de 3');
    expect(el.querySelector('.posicion')?.getAttribute('aria-live')).toBe('polite');
    const [anterior, siguiente] = botones();
    expect(anterior.textContent?.trim()).toBe('Anterior');
    expect(anterior.getAttribute('aria-disabled')).toBe('true');

    anterior.click(); // en el extremo no hace nada
    f.detectChanges();
    expect(posicion()).toBe('Imagen 1 de 3');

    siguiente.click();
    f.detectChanges();
    expect(posicion()).toBe('Imagen 2 de 3');
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/2.jpg');
    expect(el.querySelector('img')?.getAttribute('alt')).toBe('Imagen 2 de 3 de la publicación');

    siguiente.click();
    f.detectChanges();
    expect(posicion()).toBe('Imagen 3 de 3');
    // Un video del carrusel enseña su miniatura, no el archivo del video.
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/3.jpg');
    expect(el.querySelector('img')?.getAttribute('alt')).toBe(
      'Miniatura del video 3 de 3 de la publicación',
    );
    expect(siguiente.getAttribute('aria-disabled')).toBe('true');
    // El botón sigue pudiendo tener el foco: no es `disabled`.
    expect(siguiente.disabled).toBe(false);
  });

  it('si la imagen no carga (la URL caduca) o Meta no la da, «Imagen no disponible»', () => {
    const { f, el } = montar();
    el.querySelector('img')!.dispatchEvent(new Event('error'));
    f.detectChanges();
    expect(el.querySelector('img')).toBeNull();
    expect(el.querySelector('.sin-imagen')?.textContent).toBe('Imagen no disponible');
    expect(el.querySelector('a')).not.toBeNull();

    f.componentInstance.medios.set([{ tipo: 'IMAGEN' }]);
    f.detectChanges();
    expect(el.querySelector('.sin-imagen')).not.toBeNull();

    f.componentInstance.medios.set([]);
    f.detectChanges();
    expect(el.querySelector('.sin-imagen')).not.toBeNull();
  });

  it('otra publicación vuelve a la primera imagen y olvida las que fallaron', () => {
    const { f, el, botones } = montar((a) => a.medios.set(CARRUSEL));
    botones()[1].click();
    f.detectChanges();
    el.querySelector('img')!.dispatchEvent(new Event('error'));
    f.detectChanges();
    expect(el.querySelector('img')).toBeNull();

    f.componentInstance.medios.set([...CARRUSEL]);
    f.detectChanges();
    expect(el.querySelector('.posicion')?.textContent?.trim()).toBe('Imagen 1 de 3');
    f.componentInstance.medios.set(CARRUSEL.slice(1));
    f.detectChanges();
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/2.jpg');
  });

  it('sin texto lo dice', () => {
    const { el } = montar((a) => a.texto.set(undefined));
    expect(el.querySelector('.sin-texto')?.textContent).toBe('Publicación sin texto.');
  });
});
