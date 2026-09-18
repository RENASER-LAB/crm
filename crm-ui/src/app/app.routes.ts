import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'asistentes' },
  {
    path: 'asistentes',
    loadComponent: () => import('./features/attendees/attendee-list').then((m) => m.AttendeeList),
  },
  {
    path: 'asistentes/:id',
    loadComponent: () => import('./features/attendees/attendee-detail').then((m) => m.AttendeeDetail),
  },
  {
    path: 'metricas',
    loadComponent: () => import('./features/metrics/metrics-panel').then((m) => m.MetricsPanel),
  },
  {
    path: 'ajustes',
    loadComponent: () => import('./features/settings/settings-page').then((m) => m.SettingsPage),
  },
  {
    // Modo puerta: sin barra de navegación, pantalla completa.
    path: 'escaner',
    data: { fullscreen: true },
    loadComponent: () => import('./features/checkin/scanner').then((m) => m.Scanner),
  },
  {
    // La entrada del asistente. Pública, sin barra de navegación: la abre alguien
    // de fuera del equipo desde el móvil. El pase viaja en el fragmento.
    path: 'entrada',
    data: { fullscreen: true },
    loadComponent: () => import('./features/entrada/entrada-page').then((m) => m.EntradaPage),
  },
  {
    // Saca tu entrada. El enlace que se reparte por WhatsApp: publica, sin barra
    // de navegacion y con paleta clara fijada, porque la abre gente de fuera
    // desde el movil y el QR necesita contraste.
    path: 'pase',
    data: { fullscreen: true },
    loadComponent: () => import('./features/pase/pase-page').then((m) => m.PasePage),
  },
  { path: '**', redirectTo: 'asistentes' },
];
