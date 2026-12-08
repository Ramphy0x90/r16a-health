import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { SessionService } from './session.service';

/** Signed in users only. Everyone else goes to the sign in page. */
export const authGuard: CanActivateFn = () => {
  const session = inject(SessionService);
  const router = inject(Router);
  return session.authenticated() ? true : router.createUrlTree(['/login']);
};

/** Signed out users only, so the sign in page is not shown to someone already signed in. */
export const guestGuard: CanActivateFn = () => {
  const session = inject(SessionService);
  const router = inject(Router);
  return session.authenticated() ? router.createUrlTree(['/']) : true;
};
