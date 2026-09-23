import { ApplicationConfig, isDevMode, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { provideServiceWorker } from '@angular/service-worker';
import { routes } from './app.routes';
import { provideApiConfiguration } from './core/api/api-configuration';
import { sesionInterceptor } from './core/auth/sesion.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch(), withInterceptors([sesionInterceptor])),
    // Rutas relativas (/api/...): en dev pasan por proxy.conf.json, en prod por el mismo origen.
    provideApiConfiguration(''),
    provideServiceWorker('ngsw-worker.js', {
      enabled: !isDevMode(),
      // En la puerta la app tiene que quedar utilizable sin red cuanto antes.
      // Esperar a que la aplicación se estabilice, o hasta 30 s, deja una
      // ventana en la que abrirla y perder la señal significa no poder reabrirla.
      registrationStrategy: 'registerImmediately',
    }),
  ],
};
