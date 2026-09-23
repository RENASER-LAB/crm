import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Sesion } from './sesion';

/** Las pantallas del panel piden la clave antes de cargar, no después de fallar. */
export const conSesion: CanActivateFn = (_ruta, estado) => {
  const sesion = inject(Sesion);
  return sesion.activa()
    ? true
    : inject(Router).createUrlTree(['/login'], { queryParams: { volver: estado.url } });
};
