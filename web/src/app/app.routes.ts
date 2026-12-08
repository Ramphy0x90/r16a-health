import { Routes } from '@angular/router';

import { authGuard, guestGuard } from './core/session/auth.guard';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/login').then((m) => m.LoginPage),
  },
  {
    path: '',
    canActivate: [authGuard],
    children: [
      {
        path: '',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.DashboardPage),
      },
      {
        path: 'folders/:id',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.DashboardPage),
      },
      {
        path: 'monitors/new',
        loadComponent: () =>
          import('./features/monitors/monitor-form').then((m) => m.MonitorFormPage),
      },
      {
        path: 'monitors/:id/edit',
        loadComponent: () =>
          import('./features/monitors/monitor-form').then((m) => m.MonitorFormPage),
      },
      {
        path: 'monitors/:id',
        loadComponent: () =>
          import('./features/monitors/monitor-detail').then((m) => m.MonitorDetailPage),
      },
      {
        path: 'incidents',
        loadComponent: () => import('./features/incidents/incidents').then((m) => m.IncidentsPage),
      },
      {
        path: 'maintenance',
        loadComponent: () =>
          import('./features/maintenance/maintenance').then((m) => m.MaintenancePage),
      },
      {
        path: 'channels',
        loadComponent: () => import('./features/channels/channels').then((m) => m.ChannelsPage),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
