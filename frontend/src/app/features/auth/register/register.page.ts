import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import {
  LucideCircleAlert,
  LucideEye,
  LucideEyeOff,
  LucideShoppingBag,
  LucideStore,
  LucideUserPlus,
} from '@lucide/angular';
import { UserType } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { FormFieldComponent } from '../../../shared/ui/form-field/form-field.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';

@Component({
  selector: 'app-register-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    LucideUserPlus,
    LucideEye,
    LucideEyeOff,
    LucideCircleAlert,
    LucideShoppingBag,
    LucideStore,
    AppButtonComponent,
    FormFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div>
      <h1 class="text-2xl font-bold tracking-tight text-ink">Create your account</h1>
      <p class="mt-1.5 text-sm text-ink-muted">
        Choose whether you want to shop as a buyer or sell products on the platform.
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
        <fieldset>
          <legend class="mb-2 block text-sm font-medium text-ink">Account role</legend>
          <div class="grid grid-cols-2 gap-3">
            <label
              class="flex cursor-pointer flex-col gap-1 rounded-xl border p-3.5 transition-colors"
              [class]="
                form.controls.userType.value === 'BUYER'
                  ? 'border-brand-600 bg-brand-50 text-brand-900'
                  : 'border-border bg-surface text-ink-muted hover:bg-surface-subtle'
              "
            >
              <input type="radio" formControlName="userType" value="BUYER" class="sr-only" />
              <span class="flex items-center gap-2 text-sm font-semibold">
                <svg lucideShoppingBag class="h-4 w-4 text-brand-600"></svg>
                Buyer
              </span>
              <span class="text-xs">Browse, cart &amp; track orders</span>
            </label>

            <label
              class="flex cursor-pointer flex-col gap-1 rounded-xl border p-3.5 transition-colors"
              [class]="
                form.controls.userType.value === 'SELLER'
                  ? 'border-brand-600 bg-brand-50 text-brand-900'
                  : 'border-border bg-surface text-ink-muted hover:bg-surface-subtle'
              "
            >
              <input type="radio" formControlName="userType" value="SELLER" class="sr-only" />
              <span class="flex items-center gap-2 text-sm font-semibold">
                <svg lucideStore class="h-4 w-4 text-brand-600"></svg>
                Seller
              </span>
              <span class="text-xs">List products &amp; S3 images</span>
            </label>
          </div>
        </fieldset>

        <app-form-field
          label="Full name"
          forId="reg-name"
          [required]="true"
          [error]="fieldError('name')"
        >
          <input
            id="reg-name"
            type="text"
            formControlName="name"
            autocomplete="name"
            placeholder="Alex Rivera"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          />
        </app-form-field>

        <app-form-field
          label="Username"
          forId="reg-username"
          [required]="true"
          hint="3–50 characters; letters, numbers, dots, underscores, or hyphens."
          [error]="fieldError('username')"
        >
          <input
            id="reg-username"
            type="text"
            formControlName="username"
            autocomplete="username"
            placeholder="alex123"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          />
        </app-form-field>

        <app-form-field label="Email (optional)" forId="reg-email" [error]="fieldError('email')">
          <input
            id="reg-email"
            type="email"
            formControlName="email"
            autocomplete="email"
            placeholder="alex@example.com"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          />
        </app-form-field>

        <app-form-field
          label="Password"
          forId="reg-password"
          [required]="true"
          hint="Minimum 8 characters."
          [error]="fieldError('password')"
        >
          <div class="relative">
            <input
              id="reg-password"
              [type]="showPassword() ? 'text' : 'password'"
              formControlName="password"
              autocomplete="new-password"
              placeholder="At least 8 characters"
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
            <svg lucideUserPlus class="h-4 w-4"></svg>
            Create account
          </app-button>
        </div>
      </form>

      <p class="mt-6 text-center text-sm text-ink-muted">
        Already have an account?
        <a routerLink="/login" class="font-semibold text-brand-700 hover:underline">Sign in</a>
      </p>
    </div>
  `,
})
export class RegisterPageComponent {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  protected readonly submitting = signal(false);
  protected readonly submitted = signal(false);
  protected readonly showPassword = signal(false);
  protected readonly serverError = signal<ApiError | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    userType: ['BUYER' as UserType, [Validators.required]],
    name: ['', [Validators.required, Validators.maxLength(100)]],
    username: [
      '',
      [
        Validators.required,
        Validators.minLength(3),
        Validators.maxLength(50),
        Validators.pattern(/^[a-zA-Z0-9_.-]+$/),
      ],
    ],
    email: ['', [Validators.email]],
    password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(100)]],
  });

  protected fieldError(
    controlName: 'name' | 'username' | 'email' | 'password',
  ): string | undefined {
    const serverField = this.serverError()?.fieldErrors?.[controlName];
    if (serverField) {
      return serverField;
    }
    const control = this.form.controls[controlName];
    if (!control.invalid || !(control.dirty || control.touched || this.submitted())) {
      return undefined;
    }

    if (control.hasError('required')) {
      return 'This field is required.';
    }
    if (control.hasError('minlength')) {
      return controlName === 'password'
        ? 'Password must be at least 8 characters.'
        : 'Must be at least 3 characters.';
    }
    if (control.hasError('maxlength')) {
      return 'Value exceeds maximum allowed length.';
    }
    if (control.hasError('pattern')) {
      return 'Use only letters, numbers, underscores, hyphens, and dots.';
    }
    if (control.hasError('email')) {
      return 'Enter a valid email address.';
    }
    return 'Invalid value.';
  }

  protected onSubmit(): void {
    this.submitted.set(true);
    this.serverError.set(null);

    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    const raw = this.form.getRawValue();
    const email = raw.email.trim();

    this.authService
      .register({
        userType: raw.userType,
        name: raw.name.trim(),
        username: raw.username.trim(),
        ...(email ? { email } : {}),
        password: raw.password,
      })
      .subscribe({
        next: (auth) => {
          this.submitting.set(false);
          this.toast.success('Account created', `Signed in as ${auth.user.username}`);
          void this.router.navigateByUrl(this.authService.defaultHomeForUser(auth.user));
        },
        error: (err: unknown) => {
          this.submitting.set(false);
          this.form.controls.password.reset('');
          if (err instanceof ApiErrorException) {
            this.serverError.set(err.apiError);
          } else {
            this.serverError.set({
              status: 500,
              errorCode: 'REGISTER_FAILED',
              message: 'Unable to create account right now. Please try again.',
              isNetworkError: false,
            });
          }
        },
      });
  }
}
