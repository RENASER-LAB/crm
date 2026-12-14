import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { DetalleFormato, Publicacion } from '../../core/analisis-contenido/modelos';
import { MejoresPeores } from './mejores-peores';
import { detalleFormato, publicacion, reel } from './prueba-datos';

@Component({
  imports: [MejoresPeores],
  template: `<app-mejores-peores [detalle]="d()" red="INSTAGRAM" (abrir)="abiertas.push($event)" />`,
})
class Anfitrion {
  readonly d = signal<DetalleFormato>(detalleFormato());
  readonly abiertas: Publicacion[] = [];
}

describe('MejoresPeores', () => {
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const titulos = () => [...el().querySelectorAll('tbody .enlace')].map((b) => b.textContent!.replace(/^\s*Entre las \w+:\s*/, '').trim());
  const montar = (d: DetalleFormato = detalleFormato()) => {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.d.set(d);
    f.detectChanges();
  };
  const boton = (t: string) => [...el().querySelectorAll('button')].find((b) => b.textContent?.includes(t)) as HTMLButtonElement;

  it('muestra las mejores y luego las peores, con los textos de la maqueta', () => {
    montar();
    expect(titulos()).toEqual([
      '5 señales de que necesitas un descanso',
      'Lo que nadie dice de la ansiedad',
      '3 preguntas antes de renunciar',
      'Últimos cupos para el taller',
      '¡Feliz día del psicólogo!',
      'Inscríbete hoy',
    ]);
    const primera = el().querySelector('tbody tr')!.textContent!.replace(/\s+/g, ' ');
    expect(primera).toContain('Carrusel, 12/11/2026');
    expect(primera).toContain('5.0');
    expect(primera).toContain('2.5 veces');
    expect(primera).toContain('200');
    const cabeceras = [...el().querySelectorAll('thead th')].map((t) => t.textContent!.trim());
    expect(cabeceras).toEqual(['Flyer', 'Interés', 'Comparado con lo normal', 'Alcance', 'Guardados', 'Compartidos', 'Comentarios']);
  });

  it('colorea «veces lo normal»: 1 o más bien, menos de 1 mal', () => {
    montar();
    const tonos = [...el().querySelectorAll('tbody tr')].map((tr) => tr.querySelector('td:nth-child(3) app-etiqueta')!.className);
    expect(tonos[0]).toContain('ok');
    expect(tonos[3]).toContain('mal');
  });

  it('el título de una publicación abre su ficha, y es un botón de verdad', () => {
    montar();
    const b = el().querySelector('tbody .enlace') as HTMLButtonElement;
    expect(b.type).toBe('button');
    b.click();
    expect(f.componentInstance.abiertas.map((p) => p.id)).toEqual(['p-1']);
  });

  it('en los reels suma múltiplo de vistas, salida a 3 s con su referencia y segundos vistos', () => {
    montar(detalleFormato({ formato: 'VIDEO', mejores: [reel()], peores: [reel({ id: 'r-2', salida3s: 80, multiploVistas: 0.4, segundosVistos: null })], todas: [reel()] }));
    const cabeceras = [...el().querySelectorAll('thead th')].map((t) => t.textContent!.trim());
    expect(cabeceras.slice(-3)).toEqual(['Múltiplo de vistas', 'Salida a 3 s', 'Segundos vistos']);
    const [mejor, peor] = [...el().querySelectorAll('tbody tr')].map((t) => t.textContent!.replace(/\s+/g, ' '));
    expect(mejor).toContain('2.0×');
    expect(mejor).toContain('45 %');
    expect(mejor).toContain('Bien');
    expect(mejor).toContain('5.2 s');
    expect(peor).toContain('80 %');
    expect(peor).toContain('Mal');
    expect(peor).toContain('No disponible');
    expect(texto()).toContain('Referencia gruesa');
    expect(texto()).toContain('menos del 50 %');
  });

  it('un flyer no muestra la referencia de los reels', () => {
    montar();
    expect(texto()).not.toContain('Referencia gruesa');
  });

  it('lo que Meta no dio se ve «No disponible», nunca 0', () => {
    const sin = publicacion({ id: 'x', interes: null, vecesLoNormal: null, alcance: null, guardados: null, compartidos: null, comentarios: null });
    montar(detalleFormato({ mejores: [sin], peores: [], todas: [sin] }));
    const celdas = [...el().querySelectorAll('tbody td')].map((c) => c.textContent!.trim());
    expect(celdas).toEqual(Array(6).fill('No disponible'));
  });

  it('marca «reciente», «pocas personas» y «ya no está en la red»', () => {
    const p = publicacion({ id: 'y', reciente: true, pocaGente: true, yaNoEsta: true });
    montar(detalleFormato({ mejores: [p], peores: [], todas: [p] }));
    expect(texto()).toContain('reciente');
    expect(texto()).toContain('pocas personas');
    expect(texto()).toContain('ya no está en la red');
  });

  it('si la imagen no carga, vuelve al cuadro con el nombre del formato', () => {
    montar();
    const img = el().querySelector('img.mini') as HTMLImageElement;
    expect(img.getAttribute('alt')).toBe('');
    img.dispatchEvent(new Event('error'));
    f.detectChanges();
    expect(el().querySelectorAll('img.mini').length).toBe(6 - 1);
    expect(el().querySelector('.sin-imagen')?.textContent).toContain('Flyer');
  });

  it('la lista completa se ordena por otra columna y deja lo vacío al final', () => {
    montar();
    expect(el().querySelector('thead button')).toBeNull();
    boton('Ver la lista completa (7)').click();
    f.detectChanges();
    expect(titulos().length).toBe(7);
    expect(titulos().at(-1)).toBe('Sin cifra');
    const th = (t: string) => [...el().querySelectorAll('thead th')].find((x) => x.textContent!.includes(t))!;
    expect(th('Interés').getAttribute('aria-sort')).toBe('descending');
    (th('Alcance').querySelector('button') as HTMLButtonElement).click();
    f.detectChanges();
    expect(th('Alcance').getAttribute('aria-sort')).toBe('descending');
    expect(titulos()[0]).toBe('Inscríbete hoy');
    expect(titulos().at(-1)).toBe('Sin cifra');
    (th('Alcance').querySelector('button') as HTMLButtonElement).click();
    f.detectChanges();
    expect(titulos()[0]).toBe('5 señales de que necesitas un descanso');
    expect(titulos().at(-1)).toBe('Sin cifra');
    expect(boton('Ver solo las mejores').getAttribute('aria-expanded')).toBe('true');
  });

  it('al cambiar de formato vuelve a la vista corta', () => {
    montar();
    boton('Ver la lista completa').click();
    f.detectChanges();
    f.componentInstance.d.set(detalleFormato({ formato: 'VIDEO', mejores: [reel()], peores: [], todas: [reel()] }));
    f.detectChanges();
    expect(boton('Ver la lista completa')).toBeUndefined();
    expect(el().querySelector('thead button')).toBeNull();
  });

  it('sin publicaciones, o sin ninguna que cumpla, lo dice y no dibuja una tabla vacía', () => {
    montar(detalleFormato({ publicaciones: 0, mejores: [], peores: [], todas: [] }));
    expect(el().querySelector('table')).toBeNull();
    expect(texto()).toContain('No hay flyers en este periodo.');
  });

  it('con publicaciones pero ninguna con 3 días y 100 personas, explica por qué no hay ranking', () => {
    montar(detalleFormato({ publicaciones: 4, mejores: [], peores: [], todas: [] }));
    expect(texto()).toContain('Todavía no hay flyers con 3 días y 100 personas alcanzadas');
  });
});
