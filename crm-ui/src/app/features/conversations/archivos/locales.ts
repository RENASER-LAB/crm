import { Injectable, signal } from '@angular/core';

/** Cuántos se recuerdan: los últimos que se mandaron. */
const MAXIMO = 20;

/**
 * Los archivos que se acaban de mandar desde esta página (spec 053): se ven y se oyen con lo que ya hay aquí, sin volver a bajarlos, y la burbuja no
 * parpadea al cambiar por la del hilo. Al recargar se piden al CRM.
 */
@Injectable({ providedIn: 'root' })
export class ArchivosLocales {
  private readonly urls = signal<ReadonlyMap<string, string>>(new Map());

  url(id: string): string | null {
    return this.urls().get(id) ?? null;
  }

  poner(id: string, contenido: Blob): void {
    if (!this.urls().has(id)) this.apuntar(id, URL.createObjectURL(contenido));
  }

  /** Lo que ya tiene una dirección donde verse: un sticker del equipo. */
  apuntar(id: string, url: string): void {
    const todas = [...this.urls(), [id, url] as [string, string]];
    this.soltar(todas.slice(0, -MAXIMO));
    this.urls.set(new Map(todas.slice(-MAXIMO)));
  }

  quitar(id: string): void {
    this.soltar([...this.urls()].filter(([k]) => k === id));
    this.urls.set(new Map([...this.urls()].filter(([k]) => k !== id)));
  }

  /** Se cerró la sesión: no queda nada de los clientes. */
  olvidar(): void {
    this.soltar([...this.urls()]);
    this.urls.set(new Map());
  }

  private soltar(cuales: [string, string][]): void {
    for (const [, url] of cuales) URL.revokeObjectURL(url);
  }
}
