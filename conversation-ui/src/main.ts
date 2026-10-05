import { provideHttpClient } from '@angular/common/http';
import { bootstrapApplication } from '@angular/platform-browser';
import { App } from './app/app';

bootstrapApplication(App, { providers: [provideHttpClient()] }).catch(() => {
  document.body.textContent = 'No se pudo abrir la bandeja. Recarga la página.';
});
