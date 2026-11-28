# AGENTS2.md — Angular 22 E-commerce Frontend Engineering Rules

> **Purpose:** This file is the mandatory frontend implementation specification for the e-commerce platform.
>
> **Relationship to `AGENTS.md`:** The root `AGENTS.md` is the system-wide product, backend, infrastructure, and architecture specification. This file (`AGENTS2.md`) defines frontend-specific architecture and implementation rules. Read **both files** before making changes. If they conflict, do not guess: explain the conflict and ask for a decision. Do not silently change backend contracts or architecture.

---

## 1. Non-negotiable agent instructions

Before writing or modifying code:

1. Read the complete root `AGENTS.md` and this complete `AGENTS2.md`.
2. Inspect the existing repository, package manager, Angular version, routes, components, API contracts, and current implementation. Do not overwrite working code or regenerate the app without a reason.
3. Confirm the installed Angular CLI/framework version and supported Node.js, TypeScript, and RxJS versions from Angular's official compatibility documentation. Use the latest compatible **stable Angular 22.x** patch, not a prerelease.
4. Produce a short implementation plan with the files/features to be changed, dependencies required, and tests to run.
5. Implement in small, reviewable feature increments. Do not scaffold every screen with fake data and claim the application is complete.
6. If a backend endpoint, DTO, enum, validation rule, or workflow is missing, document the gap and use a typed API adapter/mock only for local development. Never invent a production API contract.
7. Run formatting, linting, type-check/build, unit tests, and relevant end-to-end tests after each meaningful phase. Report actual command results; never claim tests passed if they were not run.

**Authority:** `AGENTS.md` + `AGENTS2.md` are binding. A user-approved change is allowed, but record the decision and update the relevant instruction file.

## 2. Product scope and roles

Build a polished, responsive e-commerce web application for two primary roles:

### Buyer
- Register and sign in using username/password or Google OAuth 2.0.
- Browse, search, filter, sort, and view product details.
- View product images, price, availability, category, and seller information returned by the API.
- Add/update/remove cart items and view cart totals.
- Complete checkout and follow the payment workflow exposed by the backend.
- View order history, order details, seller fulfilment status, and current order status.
- Receive order-status updates through the backend-supported live update mechanism (SSE if specified by the API).

### Seller
- Register/sign in using username/password or Google OAuth 2.0 and the seller role selected during registration where required by backend policy.
- View a seller dashboard with meaningful product/order metrics only when supported by backend data.
- Create, edit, publish/unpublish, and manage their own products.
- Upload product images through the backend-authorized **Amazon S3 pre-signed URL** workflow.
- View orders/fulfilments relevant to that seller and update fulfilment status only where the backend authorizes it.

### Role and ownership rules
- UI navigation and route guards improve user experience; **the backend is the security authority**.
- Never rely on hidden buttons, route guards, or client-side role values to authorize a business operation.
- Never expose another seller's private product-management or fulfilment data.
- Do not add an admin role or admin workflows unless explicitly specified and supported by backend requirements.

## 3. Required technology baseline

Use the following baseline unless the existing repository or an explicitly approved decision requires otherwise:

| Area | Standard |
|---|---|
| Framework | Angular 22.x stable |
| Language | TypeScript with strict compiler settings |
| Runtime/tooling | Node.js version supported by the selected Angular 22 patch |
| Package manager | Preserve the repository's existing npm/pnpm/yarn choice; do not mix lockfiles |
| Styling | Tailwind CSS v4 |
| UI primitives/accessibility | Angular CDK where a headless overlay, dialog, menu, focus, or accessibility primitive is needed |
| Icons | `lucide-angular` or another single approved icon package |
| Forms | Angular Signal Forms for suitable new forms; Reactive Forms where integration or project constraints make them the better fit |
| HTTP | Angular `HttpClient` with typed API services and functional interceptors |
| Local state | Angular signals and `computed`; RxJS for asynchronous streams and event composition |
| Routing | Angular Router with lazy-loaded feature routes |
| Unit tests | Angular-supported test runner already configured by the project; keep one unit-test stack |
| E2E tests | Playwright |
| Accessibility tests | axe-core integration with Playwright or equivalent |
| Quality | ESLint, Prettier, strict TypeScript, Angular build budgets |

### Dependency discipline
- Prefer Angular platform APIs and small, maintained packages.
- Before adding a dependency, check maintenance activity, Angular 22 compatibility, bundle size, security advisories, license, and whether an existing dependency already solves the problem.
- Do not install multiple libraries for the same purpose.
- Do not add NgRx by default. Use signals for local and feature state. Propose NgRx only if cross-feature state complexity, team scale, or debugging requirements justify it.
- Do not add a large component library by default. The visual system is Tailwind CSS with accessible Angular CDK primitives. Angular Material may be used only when explicitly approved and consistently themed; do not mix Material defaults with a separately designed UI.
- Avoid direct DOM manipulation and third-party jQuery plugins.

## 4. Angular 22 implementation standards

- Use standalone components, directives, and pipes. Do not create NgModules for new features.
- Use Angular's current template control flow: `@if`, `@for`, and `@switch`.
- Use signals for local UI state; use `computed()` for derived values. Use `effect()` only for synchronization with an external side effect, not for ordinary derived state.
- Use `input()`, `output()`, and `model()` APIs where appropriate.
- Use `inject()` for dependency injection.
- Prefer `ChangeDetectionStrategy.OnPush` defaults in Angular 22; do not add redundant configuration unless a specific reason exists.
- Use `class` and `style` bindings; do not introduce `ngClass` or `ngStyle` in new code.
- Import only the directives and pipes a template uses. Do not import `CommonModule` by habit.
- Use `@for (...; track item.id)` with stable identity. Do not track large lists by `$index` when records have stable IDs.
- Keep templates declarative. Put business logic, mapping, and non-trivial calculations in typed functions/services/facades.
- Prefer `async` pipe or `toSignal()` for observable consumption. Clean up subscriptions; do not create unmanaged subscriptions in components.
- Avoid `any`. Use domain types, generics, discriminated unions, and `unknown` with validation where appropriate.
- Do not use `setTimeout` to paper over lifecycle, rendering, or race-condition problems.
- Do not use `innerHTML` with untrusted data or bypass Angular sanitization.
- Use `NgOptimizedImage` for local/static content images where appropriate. For remote product images, follow a controlled remote-image strategy and validate allowed sources; do not weaken image security globally.
- Keep components small and focused. Extract reusable UI only when there is a real shared use case.

## 5. Tailwind CSS v4 rules

Use Tailwind CSS **v4**, following the current Angular/Tailwind official integration guide.

- Prefer Angular CLI's supported setup (`ng add tailwindcss`) when initializing or integrating Tailwind into an Angular CLI project.
- The standard v4 stylesheet entry uses `@import "tailwindcss";`.
- If configuring manually, use the current `@tailwindcss/postcss` PostCSS plugin and the correct PostCSS configuration.
- Do not use Tailwind v3 setup instructions: no `@tailwind base/components/utilities` directives, no `npx tailwindcss init`, and no legacy config-first setup.
- Do not add a `tailwind.config.js` merely out of habit. Tailwind v4 uses CSS-first configuration; use `@theme` and documented v4 configuration mechanisms when customization is required.
- Define a coherent design token system for colors, typography, spacing, radii, shadows, breakpoints, and motion. Avoid arbitrary one-off values when a token exists.
- Use responsive utilities mobile-first. Test small mobile, tablet, laptop, and wide desktop layouts.
- Avoid giant duplicated class strings. Extract a component when it is a genuine reusable UI pattern; use CSS `@apply` sparingly for stable, repeated primitives only.
- Do not construct Tailwind class names dynamically in ways the scanner cannot detect. Use explicit class maps or complete static class strings.
- Do not use inline styles for ordinary layout/styling that Tailwind can express.
- Respect reduced-motion preferences and provide visible focus states.

## 6. Design system and visual quality

The result must look like a cohesive, production-ready commerce product—not a generic admin template or a collection of unstyled forms.

### Visual direction
- Use a clean, modern commerce design with clear hierarchy, readable typography, consistent spacing, restrained color, and strong product imagery.
- Establish a shared brand palette and semantic colors for success, warning, danger, info, surfaces, borders, and text.
- Keep buyer storefront pages conversion-focused and seller workspace pages information-dense but calm.
- Use consistent page containers, responsive grids, cards, buttons, form controls, badges, breadcrumbs, tabs, tables, pagination, dialogs, drawers, toasts, and empty states.
- Use consistent radii, elevation, icon sizes, and interaction states.
- Avoid excessive gradients, decorative animation, glassmorphism, random colors, and inconsistent card styles.
- Do not use emoji as production interface icons. Use the selected icon library.
- Do not leave placeholder labels, lorem ipsum, dead buttons, `href="#"`, or fake functionality in completed features.

### Required reusable UI building blocks
Create a shared UI layer for the patterns that are actually used, including:
- Primary, secondary, tertiary, destructive, and icon buttons.
- Text, password, number, search, select, checkbox, radio, textarea, and file-upload fields.
- Form field labels, hints, validation messages, and error summaries.
- Product card, product image gallery, price display, stock/availability indicator.
- Loading skeletons, inline spinner, progress indicator, empty state, error state, retry action.
- Status badge with a centrally defined status-to-style mapping.
- Confirm dialog, accessible modal/drawer, dropdown/menu, tooltip, toast/notification.
- Responsive data table/list, pagination, sorting, and filter controls.
- Page header, breadcrumb, section heading, responsive navigation, footer.
- Cart line item, order summary, order timeline, seller fulfilment summary.

Shared components must be configurable through typed inputs/outputs. Do not build a giant component with dozens of boolean flags. Keep domain-specific components in their feature folders.

### Responsive requirements
- No horizontal page overflow at common mobile widths.
- Navigation must collapse to a usable mobile pattern.
- Product grids, checkout, tables, forms, and seller dashboard must adapt to narrow screens.
- Tables may become stacked cards or use an explicitly designed horizontal scroll region on mobile.
- Touch targets should be comfortable and focus indicators must remain visible.
- Test keyboard-only use and at least one screen reader/browser combination during accessibility review.

## 7. Recommended project structure

Use a feature-first structure. Adjust names to the existing repository, but preserve the separation of app shell, shared UI, core infrastructure, and business features.

```text
frontend/
├── AGENTS2.md
├── package.json
├── package-lock.json                 # or the repository's one chosen lockfile
├── angular.json
├── tsconfig.json
├── eslint.config.js
├── .postcssrc.json                   # if using manual Tailwind v4 setup
├── public/
│   ├── favicon.ico
│   └── assets/
│       ├── brand/
│       └── illustrations/
└── src/
    ├── index.html
    ├── main.ts
    ├── styles.css
    ├── environments/
    │   ├── environment.ts
    │   └── environment.development.ts
    └── app/
        ├── app.config.ts
        ├── app.routes.ts
        ├── app.html
        ├── app.ts
        ├── core/
        │   ├── auth/
        │   │   ├── auth.service.ts
        │   │   ├── auth.models.ts
        │   │   ├── auth.interceptor.ts
        │   │   ├── auth.guard.ts
        │   │   └── role.guard.ts
        │   ├── http/
        │   │   ├── api-url.token.ts
        │   │   ├── api-error.interceptor.ts
        │   │   └── correlation.interceptor.ts
        │   ├── config/
        │   ├── logging/
        │   └── monitoring/
        ├── layouts/
        │   ├── public-layout/
        │   ├── auth-layout/
        │   ├── buyer-layout/
        │   └── seller-layout/
        ├── shared/
        │   ├── ui/
        │   │   ├── button/
        │   │   ├── form-field/
        │   │   ├── dialog/
        │   │   ├── toast/
        │   │   ├── badge/
        │   │   ├── skeleton/
        │   │   ├── empty-state/
        │   │   └── pagination/
        │   ├── pipes/
        │   ├── directives/
        │   ├── models/
        │   └── utils/
        ├── features/
        │   ├── home/
        │   ├── auth/
        │   │   ├── login/
        │   │   ├── register/
        │   │   ├── oauth-callback/
        │   │   └── auth.routes.ts
        │   ├── catalog/
        │   │   ├── product-list/
        │   │   ├── product-detail/
        │   │   ├── components/
        │   │   ├── data-access/
        │   │   └── catalog.routes.ts
        │   ├── cart/
        │   ├── checkout/
        │   ├── orders/
        │   │   ├── order-list/
        │   │   ├── order-detail/
        │   │   ├── order-tracking/
        │   │   └── data-access/
        │   ├── buyer/
        │   │   └── dashboard/
        │   └── seller/
        │       ├── dashboard/
        │       ├── products/
        │       ├── product-editor/
        │       ├── image-upload/
        │       ├── orders/
        │       └── data-access/
        └── testing/
            ├── fixtures/
            ├── builders/
            └── test-helpers/
```

### Folder ownership
- `core/`: singleton infrastructure and app-wide security/network concerns only.
- `shared/ui/`: reusable presentational components with no direct backend calls.
- `features/<feature>/`: feature pages, feature-specific components, models, facades, and API services.
- `layouts/`: shells and navigation for public, authentication, buyer, and seller areas.
- Avoid dumping all services, models, components, or interfaces into one global folder.
- Do not create abstractions for hypothetical future requirements.

## 8. Routes and navigation

Use lazy-loaded route configuration. Keep public, authentication, buyer, and seller route groups separate.

Suggested route map (adapt only to actual product requirements):

```text
/                         Public storefront/home
/products                 Product catalogue
/products/:productId      Product details
/login                    Login
/register                 Registration
/auth/callback            OAuth callback
/cart                     Buyer cart
/checkout                 Checkout
/account                  Buyer account/dashboard
/account/orders           Buyer order history
/account/orders/:orderId  Buyer order detail/tracking
/seller                   Seller dashboard
/seller/products          Seller product management
/seller/products/new      Create product
/seller/products/:id      Edit product
/seller/orders            Seller order/fulfilment list
```

- Use route-level lazy loading and route-level data/resolvers only when they improve the user experience.
- Use `CanActivate`/`CanMatch` guards for navigation UX, not as backend authorization.
- Preserve a safe return URL after login; validate it to prevent open redirects.
- Do not put secrets, access tokens, personal data, or sensitive state in query parameters.
- Use meaningful page titles and update document titles on navigation.
- Navigation must reflect the authenticated role and permissions returned by the backend.
- Handle unknown routes with a branded 404 page and unauthorized routes with a clear access-denied page.

## 9. API integration and frontend data boundaries

- All backend communication must go through typed feature data-access services. Components must not call `HttpClient` directly.
- Use a single configured API base URL per environment; do not hardcode service URLs throughout the codebase.
- Follow the API Gateway and endpoint contracts documented by `AGENTS.md` and backend OpenAPI specifications.
- Define request/response DTOs separately from view models where mapping is needed.
- Treat API responses as untrusted input. Validate critical runtime boundaries when appropriate; do not assume TypeScript types validate network payloads.
- Normalize errors in one place and map known backend error codes to user-safe messages.
- Handle loading, success, empty, validation, unauthorized, forbidden, not-found, conflict, rate-limit, offline, and server-error states.
- Do not expose stack traces, internal service names, database details, provider messages, or secrets to users.
- Use server pagination/filtering/sorting for large catalog, order, and seller-product datasets.
- Debounce search input, cancel stale requests, and avoid duplicate requests.
- Do not calculate authoritative prices, tax, discounts, inventory availability, payment status, or order totals on the client. Display backend-calculated values. Any client-side estimate must be clearly non-authoritative.
- Cart state may be cached for UX, but the backend must revalidate price, stock, discounts, and eligibility during checkout.
- Never assume that a successful browser redirect means payment succeeded. Confirm status through the backend.
- Do not let the browser publish directly to Kafka or access internal microservices.

## 10. Authentication and session security

Follow the authentication contract in `AGENTS.md` and backend APIs.

- Support username/password and Google OAuth only through backend-supported flows.
- Use OAuth Authorization Code flow with the backend-managed callback/session strategy. Do not implement an insecure implicit flow.
- Do not trust a role supplied by a registration form or local storage as proof of authorization. The backend validates and assigns roles.
- Prefer secure, HttpOnly, SameSite cookies for refresh/session credentials when supported by the backend. If the backend contract uses bearer access tokens, keep short-lived access tokens in memory where feasible.
- Never persist refresh tokens or long-lived credentials in `localStorage` or `sessionStorage`.
- Never log passwords, authorization headers, tokens, OAuth codes, payment details, or personal data.
- Implement logout and session-expiry handling consistently. Clear in-memory user state and return the user to a safe public route.
- Handle 401 with a controlled refresh/re-authentication flow; prevent concurrent refresh storms and infinite retry loops.
- Handle 403 distinctly from 401. Do not redirect every authorization failure to login.
- Configure CSRF protections when cookie-based authentication is used; coordinate cookie and CSRF contracts with the backend.
- Avoid open redirects and unsafe URL navigation.
- Route guards are UX controls only; every protected backend endpoint must independently enforce authorization.

## 11. Product image upload — actual Amazon S3 only

The platform uses **real Amazon S3**. Never use MinIO, LocalStack, an S3 emulator, or a fake S3-compatible service.

Expected browser workflow, subject to the backend API contract:

1. Seller selects an image. Validate file extension, MIME type, and size for user feedback; do not treat client validation as a security boundary.
2. Call the backend to request an upload authorization/pre-signed URL for the authenticated seller and intended product/image.
3. Upload the file directly to the exact pre-signed S3 URL using the required HTTP method and headers returned by the backend.
4. Do not append query parameters, rewrite the URL, change signed headers, or expose AWS credentials.
5. Notify the backend that upload completed, or follow its documented completion workflow. The backend must verify the object and ownership before associating it with a product.
6. Display the final approved image URL/key returned by the backend.

Additional rules:
- Do not call S3 using permanent AWS access keys from the browser.
- Do not hardcode bucket names, AWS credentials, or signing logic in Angular.
- Do not assume an upload succeeded until the backend confirms it.
- Show progress, cancel/retry where supported, and accessible upload errors.
- Prevent users from linking arbitrary object keys or another seller's objects.
- Support image preview safely; revoke temporary object URLs when no longer needed.
- Backend validation, scanning, size limits, allowed content types, and ownership checks remain mandatory.

## 12. Commerce workflows and UI behavior

### Catalogue and product details
- Provide search, category filters, sorting, pagination, and clear filter reset.
- Product cards must have consistent image ratios, accessible names, price formatting, and availability labels.
- Product details must handle missing images, unavailable products, stale inventory, and API errors.
- Do not show seller-only controls to buyers.

### Cart and checkout
- Display quantity controls, item availability, subtotal, delivery/tax/discount lines only when provided by the backend, and a server-authoritative total.
- Clearly communicate when an item becomes unavailable or its price changes.
- Prevent accidental duplicate checkout submissions in the UI, but rely on backend idempotency for correctness.
- Provide clear pending, success, failure, cancelled, and unknown payment states as defined by backend contracts.
- Never ask for or store raw card data unless the platform's approved payment provider integration explicitly requires a compliant hosted/tokenized flow. Prefer provider-hosted checkout/tokenization.

### Orders and tracking
- Render order status from backend enums through one centralized mapping.
- Do not invent status transitions or let a buyer update seller/admin-controlled states.
- Show timestamps with an explicit locale/time-zone strategy.
- For SSE/live updates, handle reconnects, stale connections, duplicate events, and fallback refresh. The backend remains authoritative.
- Support multiple seller fulfilments within an order if the backend domain model supports it.

### Seller product management
- Provide create/edit forms with field-level validation and clear unsaved-change handling.
- Make publish/unpublish and destructive actions explicit and confirm irreversible operations.
- Display only the authenticated seller's own products and orders as authorized by the backend.
- Handle concurrent edits and conflict responses without silently overwriting server data.

## 13. Forms, validation, and user feedback

- Prefer Signal Forms for new Angular 22 forms where the feature and ecosystem support them. Use Reactive Forms when required by an integration or when they are materially better suited. Do not mix form paradigms within one form.
- Keep validation rules aligned with backend constraints. Backend validation is authoritative.
- Validate on appropriate events; do not show every error before the user has interacted with a field.
- Every input needs a programmatic label, help text where useful, and an accessible error association.
- Preserve entered non-sensitive values after recoverable server errors.
- Never repopulate passwords or sensitive payment values after an error.
- Prevent accidental double submissions and expose pending state.
- Use consistent inline errors, form summaries for complex forms, and non-blocking toast notifications for transient feedback.
- Confirm destructive actions and provide undo only when the backend supports it.

## 14. Accessibility and internationalization

Accessibility is a release requirement, not a later enhancement.

- Target WCAG 2.2 AA.
- All interactive functionality must be keyboard accessible.
- Use semantic HTML before ARIA. Add ARIA only when native semantics are insufficient.
- Ensure visible focus, logical focus order, correct focus trapping/restoration for dialogs, and no keyboard traps.
- Meet text and UI contrast requirements; never rely on color alone to communicate status.
- Provide accessible names for icon-only buttons and meaningful alt text for informative images. Use empty alt text for decorative images.
- Respect `prefers-reduced-motion`.
- Announce important async status changes with appropriate live regions without overwhelming screen readers.
- Run automated axe checks and manually test critical flows with keyboard navigation.
- Keep user-facing strings centralized and prepare for localization. Do not concatenate translated sentence fragments.
- Format currency, dates, numbers, and time zones using locale-aware APIs and the platform's supported currency configuration; do not hardcode currency assumptions across the UI.

## 15. Performance, SEO, and resilience

- Lazy-load feature routes and defer non-critical UI.
- Use responsive images, appropriate image sizing, and lazy loading for below-the-fold media.
- Avoid unnecessary subscriptions, repeated change-triggered API calls, and large dependencies.
- Use route-level loading states and avoid layout shifts.
- Configure production build budgets and investigate regressions rather than casually increasing budgets.
- Consider Angular SSR/prerendering for public, indexable storefront and product pages when SEO is a requirement and the backend data/rendering strategy supports it. Keep authenticated buyer/seller experiences appropriately protected; do not leak private data into HTML or transfer state.
- Ensure errors in one widget do not crash an entire page.
- Provide offline/network failure messaging. Do not imply that an offline cart or order action has been persisted remotely.
- Add production monitoring/error reporting only through approved providers and scrub sensitive data before reporting.

## 16. Security and privacy checklist

- Keep secrets out of source code, environment files committed to Git, build artifacts, and browser bundles.
- Anything shipped to the browser is public. Angular environment files are configuration, not secret storage.
- Enforce HTTPS in production and coordinate CSP, CORS, cookie, and security-header policy with backend/infrastructure.
- Do not weaken CSP or Angular sanitization to make a widget work.
- Avoid unsafe DOM APIs, `eval`, dynamic script injection, and untrusted HTML.
- Do not store unnecessary personal data in browser storage, analytics, logs, or URLs.
- Do not put payment card data, passwords, OAuth tokens, or session secrets in telemetry.
- Use dependency scanning and keep packages patched.
- Do not add client-side AWS credentials or direct Kafka access.

## 17. Testing strategy and definition of done

### Unit/component tests
Test:
- Formatting and mapping utilities.
- Form validation and error states.
- Auth state transitions and role-aware navigation.
- Cart quantity/total display behavior (without treating client totals as authoritative).
- Product and order status mappings.
- Upload workflow states and failure handling.
- Components' keyboard and accessibility behavior.

### Integration tests
Test:
- HTTP services with mocked backend responses matching documented DTOs.
- Interceptor behavior for 401/403, refresh, and API errors.
- Route guards and lazy-loaded routes.
- SSE connection lifecycle and fallback behavior where implemented.
- Seller ownership and role-based UI behavior.

### End-to-end tests (Playwright)
Cover at minimum:
1. Buyer registration/login and Google OAuth handoff/callback using a safe test environment.
2. Catalogue search/filter/product detail.
3. Add/update/remove cart items.
4. Checkout submission and payment pending/success/failure/unknown states using provider/backend test mode.
5. Buyer order history and order tracking.
6. Seller login, create/edit product, image upload through the backend-issued real-S3 pre-signed URL in a dedicated test bucket, and product management.
7. Seller order/fulfilment views.
8. Unauthorized navigation and session expiry.
9. Mobile navigation and key responsive screens.

### Required quality gates
Before marking a feature complete:
- [ ] Angular production build succeeds.
- [ ] TypeScript strict checks succeed.
- [ ] Lint and formatting checks succeed.
- [ ] Relevant unit and integration tests pass.
- [ ] Relevant Playwright E2E tests pass or documented environment limitations are recorded.
- [ ] Critical flows pass axe accessibility checks and keyboard review.
- [ ] No console errors, dead buttons, placeholder content, or broken routes remain.
- [ ] Loading, empty, error, and success states are implemented.
- [ ] No secrets or sensitive data are exposed.
- [ ] Responsive layouts are checked at mobile, tablet, and desktop widths.
- [ ] No backend contract or `AGENTS.md` rule was silently changed.

## 18. Implementation phases

Build incrementally in this order. Reorder only when dependencies or an approved project plan require it.

### Phase 0 — Repository assessment and foundation
- Read both instruction files and inspect the backend API/OpenAPI contracts.
- Verify Angular 22 compatibility and repository tooling.
- Establish strict TypeScript, lint, formatting, Tailwind v4, design tokens, test setup, and app configuration.
- Add a minimal CI workflow if the repository requires it.
- Deliver a working app shell, not a pile of placeholder pages.

### Phase 1 — Design system and application shells
- Build public, auth, buyer, and seller layouts.
- Implement typography, colors, spacing, navigation, buttons, fields, cards, badges, dialogs, toast, skeleton, empty/error states.
- Verify responsive behavior and accessibility.

### Phase 2 — Authentication and authorization UX
- Login, registration, role selection where required, Google OAuth handoff/callback, logout, session expiry, guards, and role-aware navigation.
- Integrate only documented backend contracts.

### Phase 3 — Buyer storefront
- Home, catalogue, search/filter/sort, product detail, responsive product cards, and loading/error states.

### Phase 4 — Cart and checkout
- Cart management, server revalidation, checkout submission, payment-provider handoff, and payment status screens.

### Phase 5 — Buyer orders
- Order history, order details, seller fulfilments, live status updates, reconnect/fallback handling.

### Phase 6 — Seller workspace
- Seller dashboard, product listing, product editor, real Amazon S3 upload flow, seller order/fulfilment screens.

### Phase 7 — Production hardening
- E2E coverage, accessibility, performance, SEO/SSR where required, security review, monitoring, responsive QA, and release documentation.

For each phase, report:
- Features delivered.
- Important files/components created or changed.
- API contracts used and any missing contracts.
- Dependencies added and why.
- Tests and commands executed, with real results.
- Known gaps and the next phase.

## 19. Commands and version discipline

- Use the package manager and scripts already established by the repository.
- Do not guess package versions or copy old Angular/Tailwind setup from outdated tutorials.
- Use Angular CLI and official Angular/Tailwind documentation for the exact Angular 22 patch and Tailwind v4 integration.
- Commit the lockfile and use reproducible installs in CI (`npm ci` for npm, or the equivalent frozen-lockfile command for the chosen manager).
- Do not run automatic major upgrades or broad dependency updates without approval.
- Document required local environment variables in `.env.example` with safe placeholders only. Never commit real credentials.

## 20. Agent response and change-management protocol

At the beginning of a task:
1. State which feature/phase is being worked on.
2. Identify relevant requirements from `AGENTS.md` and `AGENTS2.md`.
3. Inspect existing code before proposing changes.

At the end of a task:
1. Summarize the implemented behavior, not just the files.
2. List changed files and any new dependencies.
3. List exact verification commands and their actual outcomes.
4. Identify unimplemented work, assumptions, backend dependencies, and risks.
5. State whether either instruction file needs an approved update.

**Never:** silently invent backend endpoints; replace real S3 with an emulator; store long-lived tokens in browser storage; trust client-side authorization; hardcode production secrets; fabricate test results; or mark incomplete screens as production-ready.

---

## Official documentation to consult

Always verify current details against official documentation rather than relying on remembered version-specific commands:

- Angular releases and support: https://angular.dev/reference/releases
- Angular version compatibility: https://angular.dev/reference/versions
- Angular best practices: https://angular.dev/best-practices
- Angular Tailwind integration: https://angular.dev/guide/tailwind
- Tailwind CSS v4 Angular guide: https://tailwindcss.com/docs/installation/framework-guides/angular
- Angular accessibility: https://angular.dev/best-practices/a11y
- Angular security: https://angular.dev/best-practices/security
- Playwright: https://playwright.dev/docs/intro
