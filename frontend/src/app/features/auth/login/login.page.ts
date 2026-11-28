import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { LucideCircleAlert, LucideEye, LucideEyeOff, LucideLogIn } from '@lucide/angular';
import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { FormFieldComponent } from '../../../shared/ui/form-field/form-field.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';

@Component({
  selector: 'app-login-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    LucideLogIn,
    LucideEye,
    LucideEyeOff,
    LucideCircleAlert,
    AppButtonComponent,
    FormFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div>
      <h1 class="text-2xl font-bold tracking-tight text-ink">Sign in to your account</h1>
      <p class="mt-1.5 text-sm text-ink-muted">
        Access your cart, live order tracking, or seller workspace.
      </p>

      @if (serverError()) {
        <div
          role="alert"
          class="mt-5 flex items-start gap-2.5 rounded-xl border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-700"
        >
          <svg lucideCircleAlert class="mt-0.5 h-4 w-4 shrink-0 text-danger-600"></svg>
          <span>{{ serverError()?.message }}</span>
        </div>
      }

      <form [formGroup]="form" (ngSubmit)="onSubmit()" class="mt-6 space-y-4" novalidate>
        <app-form-field
          label="Username"
          forId="login-username"
          [required]="true"
          [error]="fieldError('username')"
        >
          <input
            id="login-username"
            type="text"
            formControlName="username"
            autocomplete="username"
            placeholder="alex123"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          />
        </app-form-field>

        <app-form-field
          label="Password"
          forId="login-password"
          [required]="true"
          [error]="fieldError('password')"
        >
          <div class="relative">
            <input
              id="login-password"
              [type]="showPassword() ? 'text' : 'password'"
              formControlName="password"
              autocomplete="current-password"
              placeholder="Enter your password"
              class="w-full rounded-lg border border-border bg-surface py-2 pr-10 pl-3.5 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
            />
            <button
              type="button"
              (click)="showPassword.set(!showPassword())"
              [attr.aria-label]="showPassword() ? 'Hide password' : 'Show password'"
              class="absolute top-1/2 right-1.5 flex h-8 w-8 -translate-y-1/2 items-center justify-center rounded-md text-ink-muted hover:text-ink"
            >
              @if (showPassword()) {
                <svg lucideEyeOff class="h-4 w-4"></svg>
              } @else {
                <svg lucideEye class="h-4 w-4"></svg>
              }
            </button>
          </div>
        </app-form-field>

        <div class="pt-1">
          <app-button type="submit" [loading]="submitting()" [fullWidth]="true">
            <svg lucideLogIn class="h-4 w-4"></svg>
            Sign in
          </app-button>
        </div>
      </form>

      <div class="mt-6 border-t border-border pt-5">
        <a
          routerLink="/auth/callback"
          class="flex w-full items-center justify-center gap-2 rounded-lg border border-border bg-surface px-4 py-2.5 text-sm font-medium text-ink transition-colors hover:bg-surface-subtle"
        >
          Continue with Google OAuth onboarding
        </a>
        <p class="mt-2 text-center text-xs text-ink-subtle">
          Google browser redirect requires backend OAuth2 login configuration; local onboarding
          token handoff is supported on the callback route.
        </p>
      </div>

      <p class="mt-6 text-center text-sm text-ink-muted">
        New to Aurelia Commerce?
        <a routerLink="/register" class="font-semibold text-brand-700 hover:underline">
          Create an account
        </a>
      </p>
    </div>
  `,
})
export class LoginPageComponent {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);

  protected readonly submitting = signal(false);
  protected readonly submitted = signal(false);
  protected readonly showPassword = signal(false);
  protected readonly serverError = signal<ApiError | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required]],
    password: ['', [Validators.required]],
  });

  protected fieldError(controlName: 'username' | 'password'): string | undefined {
    const serverField = this.serverError()?.fieldErrors?.[controlName];
    if (serverField) {
      return serverField;
    }
    const control = this.form.controls[controlName];
    if (control.invalid && (control.dirty || control.touched || this.submitted())) {
      return controlName === 'username' ? 'Username is required.' : 'Password is required.';
    }
    return undefined;
  }

  protected onSubmit(): void {
    this.submitted.set(true);
    this.serverError.set(null);

    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    const { username, password } = this.form.getRawValue();

    this.authService.login({ username: username.trim(), password }).subscribe({
      next: (auth) => {
        this.submitting.set(false);
        this.toast.success(`Welcome back, ${auth.user.name}`);
        const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
        const target = returnUrl
          ? this.authService.sanitizeReturnUrl(returnUrl)
          : this.authService.defaultHomeForUser(auth.user);
        void this.router.navigateByUrl(target);
      },
      error: (err: unknown) => {
        this.submitting.set(false);
        // Never retain or repopulate entered password after auth failure
        this.form.controls.password.reset('');
        if (err instanceof ApiErrorException) {
          this.serverError.set(err.apiError);
        } else {
          this.serverError.set({
            status: 500,
            errorCode: 'LOGIN_FAILED',
            message: 'Unable to sign in right now. Please try again.',
            isNetworkError: false,
          });
        }
      },
    });
  }
}
