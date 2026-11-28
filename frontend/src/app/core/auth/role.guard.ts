import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { UserType } from './auth.models';
import { AuthService } from './auth.service';

export function roleGuard(allowedRoles: UserType[]): CanActivateFn {
  return (_route, state) => {
    const authService = inject(AuthService);
    const router = inject(Router);

    if (!authService.isAuthenticated()) {
      return router.createUrlTree(['/login'], {
        queryParams: {
          returnUrl: authService.sanitizeReturnUrl(state.url),
        },
      });
    }

    const role = authService.userType();
    if (role && allowedRoles.includes(role)) {
      return true;
    }

    return router.createUrlTree(['/access-denied']);
  };
}
