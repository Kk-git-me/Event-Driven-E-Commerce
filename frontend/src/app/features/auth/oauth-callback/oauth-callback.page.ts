import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { LucideCircleAlert, LucideInfo, LucideShoppingBag, LucideStore } from '@lucide/angular';
import { UserType } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { FormFieldComponent } from '../../../shared/ui/form-field/form-field.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';

@Component({
  selector: 'app-oauth-callback-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    LucideCircleAlert,
    LucideInfo,
    LucideShoppingBag,
    LucideStore,
    AppButtonComponent,
    FormFieldComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div>
      <h1 class="text-2xl font-bold tracking-tight text-ink">Complete Google Onboarding</h1>
      <p class="mt-1.5 text-sm text-ink-muted">
        Select your account role to finish linking your Google identity via
        <code class="rounded bg-surface-subtle px-1 py-0.5 text-xs">
          POST /api/auth/oauth/google/onboard </code
        >.
      </p>

      @if (prefilledEmail()) {
        <div
          class="mt-4 flex items-start gap-2 rounded-xl border border-info-200 bg-info-50 p-3 text-xs text-info-700"
        >
          <svg lucideInfo class="mt-0.5 h-4 w-4 shrink-0"></svg>
          <span>Onboarding Google account for {{ prefilledEmail() }}.</span>
        </div>
      }

      @if (serverError()) {
        <div
          role="alert"
          class="mt-4 flex items-start gap-2.5 rounded-xl border border-danger-200 bg-danger-50 p-3.5 text-sm text-danger-700"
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
              class="flex cursor-pointer items-center gap-2 rounded-xl border p-3 text-sm font-semibold"
              [class]="
                form.controls.userType.value === 'BUYER'
                  ? 'border-brand-600 bg-brand-50 text-brand-900'
                  : 'border-border bg-surface text-ink-muted hover:bg-surface-subtle'
              "
            >
              <input type="radio" formControlName="userType" value="BUYER" class="sr-only" />
              <svg lucideShoppingBag class="h-4 w-4 text-brand-600"></svg>
              Buyer
            </label>

            <label
              class="flex cursor-pointer items-center gap-2 rounded-xl border p-3 text-sm font-semibold"
              [class]="
                form.controls.userType.value === 'SELLER'
                  ? 'border-brand-600 bg-brand-50 text-brand-900'
                  : 'border-border bg-surface text-ink-muted hover:bg-surface-subtle'
              "
            >
              <input type="radio" formControlName="userType" value="SELLER" class="sr-only" />
              <svg lucideStore class="h-4 w-4 text-brand-600"></svg>
              Seller
            </label>
          </div>
        </fieldset>

        <app-form-field
          label="Onboarding / ID Token"
          forId="oauth-id-token"
          [required]="true"
          hint="Signed onboarding JWT issued for the OAuth handoff."
          [error]="fieldError('idToken')"
        >
          <textarea
            id="oauth-id-token"
            formControlName="idToken"
            rows="3"
            placeholder="Paste onboarding token or receive from callback redirect"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 font-mono text-xs text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          ></textarea>
        </app-form-field>

        <app-form-field
          label="Preferred username (optional)"
          forId="oauth-username"
          [error]="fieldError('username')"
        >
          <input
            id="oauth-username"
            type="text"
            formControlName="username"
            placeholder="alex_google"
            class="w-full rounded-lg border border-border bg-surface px-3.5 py-2 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
          />
        </app-form-field>

        <app-button type="submit" [loading]="submitting()" [fullWidth]="true">
          Complete Onboarding
        </app-button>
      </form>

      <p class="mt-6 text-center text-sm text-ink-muted">
        <a routerLink="/login" class="font-medium text-brand-700 hover:underline">
          Back to standard sign in
        </a>
      </p>
    </div>
  `,
})
export class OAuthCallbackPageComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly authService = inject(AuthService);
  private readonly toast = inject(ToastService);

  protected readonly submitting = signal(false);
  protected readonly submitted = signal(false);
  protected readonly prefilledEmail = signal<string | null>(null);
  protected readonly serverError = signal<ApiError | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    idToken: ['', [Validators.required]],
    userType: ['BUYER' as UserType, [Validators.required]],
    username: ['', [Validators.minLength(3), Validators.maxLength(50)]],
  });

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const token = params.get('idToken') ?? params.get('onboardingToken');
    const email = params.get('email');
    const error = params.get('error');

    if (token) {
      this.form.controls.idToken.setValue(token);
    }
    if (email) {
      this.prefilledEmail.set(email);
    }
    if (error) {
      this.serverError.set({
        status: 400,
        errorCode: 'OAUTH_ERROR',
        message: 'Google sign-in did not complete. You can try again or sign in with password.',
        isNetworkError: false,
      });
    }
  }

  protected fieldError(controlName: 'idToken' | 'username'): string | undefined {
    const control = this.form.controls[controlName];
    if (!control.invalid || !(control.dirty || control.touched || this.submitted())) {
      return undefined;
    }
    if (control.hasError('required')) {
      return 'Onboarding token is required.';
    }
    return 'Username must be between 3 and 50 characters.';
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
    const username = raw.username.trim();

    this.authService
      .completeGoogleOnboarding({
        idToken: raw.idToken.trim(),
        userType: raw.userType,
        ...(username ? { username } : {}),
      })
      .subscribe({
        next: (auth) => {
          this.submitting.set(false);
          this.toast.success('Onboarding complete', `Welcome, ${auth.user.name}`);
          void this.router.navigateByUrl(this.authService.defaultHomeForUser(auth.user));
        },
        error: (err: unknown) => {
          this.submitting.set(false);
          if (err instanceof ApiErrorException) {
            this.serverError.set(err.apiError);
          } else {
            this.serverError.set({
              status: 400,
              errorCode: 'ONBOARDING_FAILED',
              message: 'Could not verify the onboarding token.',
              isNetworkError: false,
            });
          }
        },
      });
  }
}
