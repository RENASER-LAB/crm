import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { Sesion } from './sesion';

/**
 * Cada llamada a /api lleva la clave del panel. A las públicas (/api/eventos, /api/intake,
 * /api/checkin) no les estorba: Caddy solo la mira en las rutas protegidas.
 *
 * Un 401 con sesión abierta quiere decir que la clave cambió: se cierra y se vuelve al login.
 */
export const sesionInterceptor: HttpInterceptorFn = (req, next) => {
  const sesion = inject(Sesion);
  const esApi = req.url.startsWith('/api/');
  const cabecera = sesion.cabecera();
  const peticion =
    esApi && cabecera && !req.headers.has('Authorization')
      ? req.clone({ setHeaders: { Authorization: cabecera } })
      : req;

  return next(peticion).pipe(
    catchError((error: unknown) => {
      if (esApi && error instanceof HttpErrorResponse && error.status === 401 && peticion !== req) {
        sesion.expirada();
      }
      return throwError(() => error);
    }),
  );
};
