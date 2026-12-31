import { Routes } from '@angular/router';

import { signedInGuard, signedOutGuard } from '@core/auth/auth-guard';

export const routes: Routes = [
  {
    path: '',
    pathMatch: 'full',
    title: 'AI Document Assistant',
    canActivate: [signedInGuard],
    loadComponent: () => import('@features/chat/chat-page/chat-page').then((m) => m.ChatPage),
  },
  {
    path: 'welcome',
    title: 'Welcome · AI Document Assistant',
    canActivate: [signedOutGuard],
    loadComponent: () => import('@features/welcome/welcome-page/welcome-page').then((m) => m.WelcomePage),
  },
  { path: '**', redirectTo: '' },
];
