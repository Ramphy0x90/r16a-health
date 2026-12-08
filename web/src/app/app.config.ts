import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import {
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZonelessChangeDetection,
  inject,
  type ApplicationConfig,
} from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';

import { routes } from './app.routes';
import { sessionExpiryInterceptor } from './core/api/interceptors';
import { SessionService } from './core/session/session.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZonelessChangeDetection(),
    provideRouter(routes, withComponentInputBinding()),
    // Angular's built in XSRF interceptor sends X-XSRF-TOKEN from the XSRF-TOKEN cookie, which
    // matches the backend's cookie token repository.
    provideHttpClient(withFetch(), withInterceptors([sessionExpiryInterceptor])),
    provideAppInitializer(() => inject(SessionService).load()),
  ],
};
