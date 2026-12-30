import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    title: 'AI Document Assistant',
    loadComponent: () => import('@features/chat/chat-page/chat-page').then((m) => m.ChatPage),
  },
  { path: '**', redirectTo: '' },
];
