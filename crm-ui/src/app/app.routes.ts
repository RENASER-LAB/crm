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
    // Modo puerta: sin barra de navegación, pantalla completa.
    path: 'escaner',
    data: { fullscreen: true },
    loadComponent: () => import('./features/checkin/scanner').then((m) => m.Scanner),
  },
  { path: '**', redirectTo: 'asistentes' },
];
