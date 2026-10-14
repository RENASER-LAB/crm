import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { cookieGenerador } from '../generador/generador';

/** El usuario del `basic_auth` de Caddy (deploy/Caddyfile). Solo se pide la clave. */
export const USUARIO_PANEL = 'puerta';

const CLAVE_ALMACEN = 'renaser.sesion';

/** `Basic <base64(usuario:clave)>`, con la clave en UTF-8 (puede llevar tildes o ñ). */
export function cabeceraBasica(clave: string, usuario = USUARIO_PANEL): string {
  const bytes = new TextEncoder().encode(`${usuario}:${clave}`);
  let binario = '';
  bytes.forEach((b) => (binario += String.fromCharCode(b)));
  return `Basic ${btoa(binario)}`;
}

function leer(almacen: () => Storage): string | null {
  try {
    return almacen().getItem(CLAVE_ALMACEN);
  } catch {
    return null; // modo privado, almacenamiento bloqueado
  }
}

function escribir(almacen: () => Storage, valor: string | null): void {
  try {
    if (valor === null) almacen().removeItem(CLAVE_ALMACEN);
    else almacen().setItem(CLAVE_ALMACEN, valor);
  } catch {
    /* sin almacenamiento: la sesión dura lo que la página abierta */
  }
}

/**
 * La sesión del panel interno.
 *
 * Los datos siguen protegidos por el `basic_auth` de Caddy, como siempre: esto solo cambia
 * QUIÉN pide la clave. Antes la pedía el navegador con su ventana nativa, pero la consola es una
 * PWA y el service worker abre la página desde caché, sin pasar por Caddy: la ventana no salía y
 * todo daba 401. Ahora la pide esta pantalla y la manda en cada llamada a /api.
 *
 * Se guarda la cabecera lista para enviar, que es la clave en base64: codificada, NO cifrada.
 * Por eso, por defecto, solo mientras la pestaña esté abierta; «Recordar en este equipo» la deja
 * en el navegador hasta pulsar Salir y es solo para equipos del equipo, nunca compartidos.
 */
@Injectable({ providedIn: 'root' })
export class Sesion {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  private readonly cabeceraActual = signal<string | null>(
    leer(() => sessionStorage) ?? leer(() => localStorage),
  );

  readonly activa = computed(() => this.cabeceraActual() !== null);

  constructor() {
    // Una sesión que viene de antes (otra pestaña, «Recordar») también abre el generador de landings.
    if (this.cabeceraActual()) cookieGenerador(this.cabeceraActual());
  }

  cabecera(): string | null {
    return this.cabeceraActual();
  }

  /** Comprueba la clave contra Caddy con una lectura mínima. `false` si no vale. */
  async entrar(clave: string, recordar: boolean): Promise<boolean> {
    const cabecera = cabeceraBasica(clave);
    try {
      await firstValueFrom(
        this.http.get('/api/asistentes', {
          params: { page: 0, size: 1 },
          headers: new HttpHeaders({ Authorization: cabecera }),
        }),
      );
    } catch (e) {
      if ((e as { status?: number }).status === 401) return false;
      throw e;
    }
    escribir(() => sessionStorage, cabecera);
    escribir(() => localStorage, recordar ? cabecera : null);
    this.cabeceraActual.set(cabecera);
    cookieGenerador(cabecera);
    return true;
  }

  salir(): void {
    this.olvidar();
    void this.router.navigateByUrl('/login');
  }

  /** La clave dejó de valer (se cambió en el servidor): de vuelta al login, sin errores rojos. */
  expirada(): void {
    if (!this.activa()) return;
    this.olvidar();
    void this.router.navigate(['/login'], { queryParams: { volver: this.router.url, vencida: 1 } });
  }

  private olvidar(): void {
    escribir(() => sessionStorage, null);
    escribir(() => localStorage, null);
    this.cabeceraActual.set(null);
    cookieGenerador(null);
  }
}
