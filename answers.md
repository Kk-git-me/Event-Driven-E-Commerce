# E-Commerce Frontend Architecture, API Analysis & Implementation Plan

> Approved on 2026-11-27. Backend services remain untouched (`AGENTS.md`). Frontend follows [`AGENTS2.md`](AGENTS2.md) using Angular 22 (`22.3.0`), Tailwind CSS v4, Signals, Angular CDK, Lucide icons, and Playwright.

---

## 1. Backend API Inventory (Verified Against Source Code)

- **API Gateway Base URL & Routing**: `api-gateway/src/main/resources/application.yml` runs on port `8080` (`Spring Cloud Gateway Server WebMVC 5.1.0`) and proxies routes to downstream services.
- **Gateway Auth & Header Propagation**: `JwtAuthFilter.java`
  - Blocks any path containing `/internal` with `403 {"errorCode":"FORBIDDEN","message":"Access denied to internal endpoint"}`.
  - Allows unauthenticated access **only** to `/api/auth/**`, `/actuator/**`, `/error`, and `/api/products/**` (excluding `/api/seller/**`).
  - Validates `Authorization: Bearer <token>` JWT, enforces `SELLER` role on `/api/seller/**`, and injects `X-User-Id`, `X-User-Role` (`ROLE_BUYER` / `ROLE_SELLER`), and `X-User-Name` downstream.

### 1.1 Identity Service (`identity-service`, port `8081`)
- `POST /api/auth/register` (Public) — `{ username, name, email?, password, userType: "BUYER" | "SELLER" }` → `201` `AuthResponse` (`{ accessToken, refreshToken, tokenType, expiresInMs, user: { id, username, name, email, userType } }`)
- `POST /api/auth/login` (Public) — `{ username, password }` → `200` `AuthResponse`
- `POST /api/auth/refresh` (Public) — `{ refreshToken }` → `200` `AuthResponse`
- `POST /api/auth/logout` (Public) — `{ refreshToken }` → `200` empty
- `POST /api/auth/oauth/google/onboard` (Public) — `{ idToken, userType, username? }` → `200` `AuthResponse`
- `GET /api/users/me` (Bearer JWT) — `200` `UserResponse`

### 1.2 Product Service (`product-service`, port `8082`)
- `GET /api/products` (Public, `Pageable`: `page`, `size`, `sort`) → `200` `Page<ProductResponse>` (`ACTIVE` only)
- `GET /api/products/{productId}` (Public) → `200` `ProductResponse`: `{ id, sellerId, categoryId, categoryName, name, description, price, status, imageKeys, createdAt }`
- `GET /api/products/category/{categoryId}` (Public, `Pageable`) → `200` `Page<ProductResponse>`
- `GET /api/products/categories` (Public) → `200` `List<CategoryEntity>`
- `POST /api/products/categories` (Public path) — `{ name, slug?, description? }` → `201` `CategoryEntity`
- `GET /api/seller/products` (`SELLER`) → `200` `List<ProductResponse>`
- `POST /api/seller/products` (`SELLER`) — `{ categoryId, name, description?, price }` → `201` `ProductResponse`
- `PUT /api/seller/products/{productId}` (`SELLER`) — `{ categoryId, name, description?, price }` → `200` `ProductResponse`
- `DELETE /api/seller/products/{productId}` (`SELLER`) → `204` (archives product to `ARCHIVED`)
- `POST /api/seller/products/{productId}/images/upload-url` (`SELLER`) — `{ contentType }` (`image/jpeg`, `image/png`, `image/webp`; max 10MB) → `200` `{ uploadUrl, s3Key, expiresInSeconds }`
- `POST /api/seller/products/{productId}/images/confirm` (`SELLER`) — `{ s3Key }` → `201` empty

### 1.3 Cart Service (`cart-service`, port `8084`)
- `GET /api/cart` (Bearer JWT) → `200` `Cart`: `{ buyerId, items: Record<productId, { productId, quantity, addedAt }>, updatedAt }`
- `POST /api/cart/items` (Bearer JWT) — `{ productId, quantity >= 1 }` → `200` `Cart`
- `PUT /api/cart/items/{productId}` (Bearer JWT) — `{ quantity >= 1 }` → `200` `Cart`
- `DELETE /api/cart/items/{productId}` (Bearer JWT) → `200` `Cart`
- `DELETE /api/cart` (Bearer JWT) → `204` empty

### 1.4 Order Service (`order-service`, port `8085`)
- `POST /api/orders` (Bearer JWT, `Idempotency-Key`) — `{ items: [{ productId, sellerId, productName, unitPrice, quantity }] }` → `201` `OrderResponse`: `{ id, buyerId, totalAmount, status, idempotencyKey, items, fulfillments, createdAt }`
- `GET /api/orders` (Bearer JWT) → `200` `List<OrderResponse>`
- `GET /api/orders/{orderId}` (Bearer JWT) → `200` `OrderResponse`
- `GET /api/orders/{orderId}/tracking` (Bearer JWT) → `200` `OrderTrackingResponse`: `{ orderId, currentStatus, timeline: [{ fromStatus, toStatus, reason, timestamp }] }`
- `GET /api/orders/{orderId}/events` (Bearer JWT, `text/event-stream`) → SSE `CONNECTED` & `ORDER_STATUS_CHANGED`
- `GET /api/seller/orders` (`SELLER`) → `200` `List<SellerFulfillmentEntity>`
- `GET /api/seller/fulfillments/{fulfillmentId}` (`SELLER`) → `200` `SellerFulfillmentEntity` / `404`

### 1.5 Inventory, Payment & Notification Services (`8086`, `8087`, `8088`)
- `POST /api/inventory/stock` (Bearer JWT) — `{ productId, quantity }` → `200` `InventoryResponse`
- `GET /api/inventory/{productId}` (Bearer JWT) → `200` `InventoryResponse`
- `POST /api/payments/charge`, `/webhook`, `/order/{orderId}/refund` (Bearer JWT)
- `GET /api/notifications/recipient/{recipient}` (Bearer JWT)

### 1.6 Error Formats
- Gateway: `{ errorCode: "UNAUTHORIZED" | "FORBIDDEN", message }`
- Identity Service: `{ errorCode, message, fieldErrors?, timestamp }`
- Other Services: Spring Boot default `{ timestamp, status, error, path }`

---

## 2. Frontend-to-Backend API Mapping

- `core/auth`: `POST /api/auth/login`, `/register`, `/refresh`, `/logout`, `/oauth/google/onboard`, `GET /api/users/me`
- `features/catalog`: `GET /api/products`, `/category/{categoryId}`, `/{productId}`, `/categories`, `GET /api/inventory/{productId}` (authenticated only)
- `features/cart`: `GET /api/cart`, `POST /api/cart/items`, `PUT/DELETE /api/cart/items/{productId}`, `DELETE /api/cart` + product hydration via `GET /api/products/{productId}`
- `features/checkout`: `POST /api/orders` (`Idempotency-Key`) + `DELETE /api/cart`
- `features/orders`: `GET /api/orders`, `/{orderId}`, `/{orderId}/tracking`, `/{orderId}/events` (authenticated `fetch` SSE + polling fallback)
- `features/seller`: `GET/POST/PUT/DELETE /api/seller/products`, `POST /api/seller/products/{id}/images/upload-url` → direct S3 `PUT` → `POST .../images/confirm`, `POST /api/inventory/stock`, `POST /api/products/categories`, `GET /api/seller/orders`, `GET /api/seller/fulfillments/{id}`

---

## 3. Angular Project Structure (`frontend/`)

Feature-first standalone architecture under `frontend/src/app/`: `core/` (`auth`, `http`, `config`), `layouts/` (`public-layout`, `auth-layout`, `buyer-layout`, `seller-layout`), `shared/` (`ui`, `pipes`, `models`), `features/` (`home`, `auth`, `catalog`, `cart`, `checkout`, `orders`, `buyer`, `seller`), `testing/`.

---

## 4. Required Frontend Dependencies

- `@angular/*` `^22.3.0`, `@angular/cdk` `^22.3.0`, `rxjs` `^7.8.1`, `lucide-angular` `1.0.0` (with npm `overrides` for Angular 22 peer range)
- `@angular/cli` & `@angular/compiler-cli` `^22.3.0`, `typescript` `~6.0.x`
- `tailwindcss` & `@tailwindcss/postcss` `^4.3.5`, `postcss`
- `eslint`, `angular-eslint` `^22.8.0`, `typescript-eslint`, `prettier`, `eslint-config-prettier`
- `@playwright/test` `^1.65.1`, `@axe-core/playwright` `^4.14.1`

---

## 5. Implementation Plan (Phases 0–8)

- **Phase 0**: Inspect backend contracts and establish Angular `22.3.0` foundation (strict TS, Tailwind v4, ESLint/Prettier, Playwright, proxy, environment, core error/correlation interceptors, working shell).
- **Phase 1**: Tailwind design system tokens, shared UI components (`button`, `form-field`, `badge`, CDK `dialog`, `toast`, `skeleton`, `empty-state`, `error-state`, `pagination`, `confirm-dialog`), and responsive layouts.
- **Phase 2**: Authentication & role-based navigation (login, register, Google onboarding callback, in-memory tokens, single-flight refresh, guards, 401/403).
- **Phase 3**: Public storefront & product catalogue (home, catalogue, category filter, sort, pagination, page search, product detail).
- **Phase 4**: Buyer cart & checkout (Redis cart CRUD, product hydration/revalidation, idempotent checkout).
- **Phase 5**: Buyer dashboard, order history, order detail, timeline, and authenticated SSE live tracking + polling fallback.
- **Phase 6**: Seller dashboard, product management (create/edit/archive), category creation, and inventory stock adjustment.
- **Phase 7**: Real Amazon S3 pre-signed PUT upload workflow and seller order/fulfilment views.
- **Phase 8**: Production hardening, Playwright E2E suite, `@axe-core/playwright` WCAG 2.2 AA audit, performance budgets, security review, and docs.

---

## 6. Known Backend Gaps & Constraints

1. No `.oauth2Login` redirect / `/oauth2/**` gateway route in backend (only `POST /api/auth/oauth/google/onboard`).
2. `ProductResponse` returns `imageKeys` rather than pre-signed `GET` URLs (use `environment.imageBaseUrl` + graceful fallback).
3. `GET /api/inventory/{productId}` requires authentication; `GET /api/products` has `Pageable` + category endpoint without `?q=` keyword search.
4. `OrderController.createOrder` trusts client item prices in `CreateOrderRequest` (frontend fetches fresh `ProductResponse` right before checkout).
5. `SellerFulfillmentController` returns raw `SellerFulfillmentEntity` and has no status-update mutation endpoint; no product `ACTIVE`/`DRAFT` toggle endpoint.
6. No gateway CORS config (dev uses `proxy.conf.json`).
7. `lucide-angular@1.0.0` peer dependency widened via `package.json` `overrides`.

---

## Execution & Terminal Output Log
ng new [name]

Creates a new Angular workspace.

Arguments:
  name  The name for the new workspace and the initial project. This name will be used for the root directory and various identifiers throughout the project.  [string]

Options:
      --help                   Shows a help message for this command in the console.  [boolean]
      --interactive            Enable interactive input prompts.  [boolean] [default: true]
  -d, --dry-run                Run through and reports activity without writing out results.  [boolean] [default: false]
      --defaults               Disable interactive input prompts for options with a default.  [boolean] [default: false]
      --force                  Force overwriting of existing files.  [boolean] [default: false]
  -c, --collection             A collection of schematics to use in generating the initial application.  [string]
      --ai-config              Specifies which AI tools to generate configuration files for. These files are used to improve the outputs of AI tools by following the best practices.  [array] [choices: "claude-code", "cursor", "gemini-cli", "none", "open-ai-codex", "vscode"]
      --commit                 Configure the initial Git commit for the new repository.  [boolean] [default: true]
      --create-application     Create a new initial application project in the new workspace. When false, creates an empty workspace with no initial application. You can then use the `ng generate application` command to create applications in the `projects` directory.  [boolean] [default: true]
      --directory              The directory where the new workspace and project should be created. If not specified, the workspace will be created in a subfolder within the current directory, using the workspace's name.  [string]
      --file-name-style-guide  The file naming convention to use for generated files. The '2025' style guide (default) uses a concise format (e.g., `app.ts` for the root component), while the '2016' style guide includes the type in the file name (e.g., `app.component.ts`). For more information, see the Angular Style Guide (https://angular.dev/style-guide).  [string] [choices: "2016", "2025"] [default: "2025"]
  -s, --inline-style           Include the styles for the initial application's root component directly within the `app.ts` file. By default, a separate stylesheet file (e.g., `app.css`) is created.  [boolean]
  -t, --inline-template        Include the HTML template for the initial application's root component directly within the `app.ts` file. By default, a separate template file (e.g., `app.html`) is created.  [boolean]
      --minimal                Generate a minimal Angular workspace without any testing frameworks. This is intended for learning purposes and simple experimentation, not for production applications.  [boolean] [default: false]
      --new-project-root       The path where new projects will be created within the workspace, relative to the workspace root. By default, new projects are created in the `projects` directory.  [string] [default: "projects"]
      --package-manager        The package manager used to install dependencies.  [string] [choices: "bun", "npm", "pnpm", "yarn"]
  -p, --prefix                 The prefix to apply to generated selectors for the initial project. For example, if the prefix is `my-app` and you generate a component named `my-component`, the selector will be `my-app-my-component`.  [string] [default: "app"]
      --routing                Enable routing in the initial application project. This sets up the necessary files and modules for managing navigation between different views in your application.  [boolean]
  -g, --skip-git               Do not initialize a Git repository in the new workspace. By default, a Git repository is initialized to help you track changes to your project.  [boolean] [default: false]
      --skip-install           Skip the automatic installation of packages. You will need to manually install the dependencies later.  [boolean] [default: false]
  -S, --skip-tests             Skip the generation of unit test files `spec.ts`.  [boolean] [default: false]
      --ssr                    Configure the initial application for Server-Side Rendering (SSR) and Static Site Generation (SSG/Prerendering).  [boolean]
      --standalone             Creates an application based upon the standalone API, without NgModules.  [boolean] [default: true]
      --strict                 Enable stricter type checking and stricter bundle budgets settings. This setting helps improve maintainability and catch bugs ahead of time. For more information, see https://angular.dev/tools/cli/template-typecheck#strict-mode  [boolean] [default: true]
      --style                  The type of stylesheet files to be created for components in the initial project.  [string] [choices: "css", "less", "sass", "scss", "tailwind"]
      --test-runner            The unit testing runner to use.  [deprecated: New projects will only be configured with Vitest in a future version.] [string] [choices: "karma", "vitest"] [default: "vitest"]
      --view-encapsulation     Sets the view encapsulation mode for components in the initial project. This determines how component styles are scoped and applied. Options include: `Emulated` (default, styles are scoped to the component), `None` (styles are global), and `ShadowDom` (styles are encapsulated using Shadow DOM).  [string] [choices: "Emulated", "None", "ShadowDom"]
      --zoneless               Create an initial application that does not utilize `zone.js`.  [boolean]
```text
Option "testRunner" is deprecated: New projects will only be configured with Vitest in a future version.
CREATE frontend/.prettierrc (161 bytes)
CREATE frontend/README.md (1461 bytes)
CREATE frontend/.editorconfig (314 bytes)
CREATE frontend/.gitignore (622 bytes)
CREATE frontend/angular.json (1909 bytes)
CREATE frontend/package.json (878 bytes)
CREATE frontend/tsconfig.json (908 bytes)
CREATE frontend/tsconfig.app.json (398 bytes)
CREATE frontend/tsconfig.spec.json (409 bytes)
CREATE frontend/.postcssrc.json (53 bytes)
CREATE frontend/.vscode/extensions.json (130 bytes)
CREATE frontend/.vscode/launch.json (470 bytes)
CREATE frontend/.vscode/tasks.json (978 bytes)
CREATE frontend/src/main.ts (222 bytes)
CREATE frontend/src/index.html (294 bytes)
CREATE frontend/src/styles.css (104 bytes)
CREATE frontend/src/app/app.css (0 bytes)
CREATE frontend/src/app/app.spec.ts (682 bytes)
CREATE frontend/src/app/app.ts (291 bytes)
CREATE frontend/src/app/app.html (20144 bytes)
CREATE frontend/src/app/app.config.ts (312 bytes)
CREATE frontend/src/app/app.routes.ts (77 bytes)
CREATE frontend/public/favicon.ico (15086 bytes)
- Installing packages (npm)...
✔ Packages installed successfully.
```
### Phase 0: npm install dependencies
```text
npm warn deprecated lucide-angular@1.0.0: Package deprecated. Please use @lucide/angular instead.

added 2 packages, and audited 314 packages in 4s

94 packages are looking for funding
  run `npm fund` for details

found 0 vulnerabilities
npm warn install-scripts 4 packages have install scripts not yet covered by allowScripts:
npm warn install-scripts   @parcel/watcher@2.6.0 (install: node-gyp rebuild)
npm warn install-scripts   esbuild@0.28.2 (postinstall: node install.js)
npm warn install-scripts   lmdb@3.5.9 (install: node-gyp rebuild)
npm warn install-scripts   msgpackr-extract@3.0.7 (install: node-gyp rebuild)
npm warn install-scripts
npm warn install-scripts Run `npm install-scripts ls` to review, or `npm install-scripts approve <pkg>` to allow.

added 103 packages, and audited 417 packages in 12s

123 packages are looking for funding
  run `npm fund` for details

found 0 vulnerabilities
npm warn install-scripts 4 packages have install scripts not yet covered by allowScripts:
npm warn install-scripts   @parcel/watcher@2.6.0 (install: node-gyp rebuild)
npm warn install-scripts   esbuild@0.28.2 (postinstall: node install.js)
npm warn install-scripts   lmdb@3.5.9 (install: node-gyp rebuild)
npm warn install-scripts   msgpackr-extract@3.0.7 (install: node-gyp rebuild)
npm warn install-scripts
npm warn install-scripts Run `npm install-scripts ls` to review, or `npm install-scripts approve <pkg>` to allow.
```
### Phase 0: Switch lucide-angular to @lucide/angular
```text
npm warn ERESOLVE overriding peer dependency
npm warn While resolving: lucide-angular@1.0.0
npm warn Found: @angular/common@22.3.0
npm warn node_modules/@angular/common
npm warn   peer @angular/common@"^22.0.0 || ^23.0.0" from @angular/cdk@22.3.0
npm warn   node_modules/@angular/cdk
npm warn     @angular/cdk@"^22.3.0" from the root project
npm warn   4 more (@angular/forms, @angular/platform-browser, ...)
npm warn
npm warn Could not resolve dependency:
npm warn peer @angular/common@"13.x - 21.x" from lucide-angular@1.0.0
npm warn node_modules/lucide-angular
npm warn
npm warn Conflicting peer dependency: @angular/common@21.2.26
npm warn node_modules/@angular/common
npm warn   peer @angular/common@"13.x - 21.x" from lucide-angular@1.0.0
npm warn   node_modules/lucide-angular
npm warn ERESOLVE overriding peer dependency
npm warn While resolving: lucide-angular@1.0.0
npm warn Found: @angular/core@22.3.0
npm warn node_modules/@angular/core
npm warn   peerOptional @angular/core@"^22.0.0" from @angular/build@22.3.0
npm warn   node_modules/@angular/build
npm warn     dev @angular/build@"^22.3.0" from the root project
npm warn   6 more (@angular/cdk, @angular/common, @angular/forms, ...)
npm warn
npm warn Could not resolve dependency:
npm warn peer @angular/core@"13.x - 21.x" from lucide-angular@1.0.0
npm warn node_modules/lucide-angular
npm warn
npm warn Conflicting peer dependency: @angular/core@21.2.26
npm warn node_modules/@angular/core
npm warn   peer @angular/core@"13.x - 21.x" from lucide-angular@1.0.0
npm warn   node_modules/lucide-angular

removed 1 package, and audited 416 packages in 2s

123 packages are looking for funding
  run `npm fund` for details

found 0 vulnerabilities
npm warn install-scripts 4 packages have install scripts not yet covered by allowScripts:
npm warn install-scripts   @parcel/watcher@2.6.0 (install: node-gyp rebuild)
npm warn install-scripts   esbuild@0.28.2 (postinstall: node install.js)
npm warn install-scripts   lmdb@3.5.9 (install: node-gyp rebuild)
npm warn install-scripts   msgpackr-extract@3.0.7 (install: node-gyp rebuild)
npm warn install-scripts
npm warn install-scripts Run `npm install-scripts ls` to review, or `npm install-scripts approve <pkg>` to allow.

added 1 package, and audited 417 packages in 2s

123 packages are looking for funding
  run `npm fund` for details

found 0 vulnerabilities
npm warn install-scripts 4 packages have install scripts not yet covered by allowScripts:
npm warn install-scripts   @parcel/watcher@2.6.0 (install: node-gyp rebuild)
npm warn install-scripts   esbuild@0.28.2 (postinstall: node install.js)
npm warn install-scripts   lmdb@3.5.9 (install: node-gyp rebuild)
npm warn install-scripts   msgpackr-extract@3.0.7 (install: node-gyp rebuild)
npm warn install-scripts
npm warn install-scripts Run `npm install-scripts ls` to review, or `npm install-scripts approve <pkg>` to allow.
fesm2022
LICENSE
package.json
README.md
types
```
### Phase 0: Format, Lint, Typecheck, Unit Tests, Production Build
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 107ms (unchanged)
src/app/app.css 17ms (unchanged)
src/app/app.html 34ms (unchanged)
src/app/app.routes.ts 7ms (unchanged)
src/app/app.spec.ts 12ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.models.ts 14ms (unchanged)
src/app/core/config/app-config.ts 17ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 24ms (unchanged)
src/app/core/http/api-error.interceptor.ts 9ms (unchanged)
src/app/core/http/api-error.models.ts 26ms
src/app/core/http/api-url.token.ts 5ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 9ms
src/app/core/http/correlation.interceptor.ts 8ms (unchanged)
src/app/features/home/home.page.ts 54ms
src/app/features/not-found/not-found.page.ts 7ms
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 4ms (unchanged)
src/main.ts 2ms
src/styles.css 32ms
e2e/smoke.spec.ts 9ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


Oops! Something went wrong! :(

ESLint: 10.15.0

Error: Cannot find module '@eslint/js'
Require stack:
- /var/My/java-project/frontend/eslint.config.js
    at Module._resolveFilename (node:internal/modules/cjs/loader:1564:15)
    at wrapResolveFilename (node:internal/modules/cjs/loader:1118:27)
    at defaultResolveImplForCJSLoading (node:internal/modules/cjs/loader:1142:10)
    at resolveForCJSWithHooks (node:internal/modules/cjs/loader:1169:12)
    at Module._load (node:internal/modules/cjs/loader:1341:5)
    at wrapModuleLoad (node:internal/modules/cjs/loader:261:19)
    at Module.require (node:internal/modules/cjs/loader:1674:12)
    at require (node:internal/modules/helpers:157:16)
    at Object.<anonymous> (/var/My/java-project/frontend/eslint.config.js:2:16)
    at Module._compile (node:internal/modules/cjs/loader:1929:14)
### Phase 0: Install @eslint/js & Run Quality Gates
```text

added 1 package, and audited 418 packages in 2s

124 packages are looking for funding
  run `npm fund` for details

found 0 vulnerabilities
npm warn install-scripts 4 packages have install scripts not yet covered by allowScripts:
npm warn install-scripts   @parcel/watcher@2.6.0 (install: node-gyp rebuild)
npm warn install-scripts   esbuild@0.28.2 (postinstall: node install.js)
npm warn install-scripts   lmdb@3.5.9 (install: node-gyp rebuild)
npm warn install-scripts   msgpackr-extract@3.0.7 (install: node-gyp rebuild)
npm warn install-scripts
npm warn install-scripts Run `npm install-scripts ls` to review, or `npm install-scripts approve <pkg>` to allow.

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation failed. [2.619 seconds] - 2026-11-27T15:06:31.260Z

✘ [ERROR] TS2724: '"./environment"' has no exported member named 'AppEnvironment'. Did you mean 'environment'? [plugin angular-compiler]

    /var/My/java-project/frontend/src/environments/environment.development.ts:1:14:
      1 │ import type { AppEnvironment } from './environment';
        ╵               ~~~~~~~~~~~~~~

  'environment' is declared here.

    /var/My/java-project/frontend/src/environments/environment.development.ts:3:13:
      3 │ export const environment: AppEnvironment = {
        ╵              ~~~~~~~~~~~


```
### Phase 0: Re-run Quality Gates (after fixing AppEnvironment fileReplacements)
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 71ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 28ms (unchanged)
src/app/app.routes.ts 13ms (unchanged)
src/app/app.spec.ts 24ms (unchanged)
src/app/app.ts 4ms (unchanged)
src/app/core/auth/auth.models.ts 18ms (unchanged)
src/app/core/config/app-config.ts 25ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 45ms (unchanged)
src/app/core/http/api-error.interceptor.ts 10ms (unchanged)
src/app/core/http/api-error.models.ts 40ms (unchanged)
src/app/core/http/api-url.token.ts 7ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 13ms (unchanged)
src/app/core/http/correlation.interceptor.ts 12ms (unchanged)
src/app/features/home/home.page.ts 83ms (unchanged)
src/app/features/not-found/not-found.page.ts 15ms (unchanged)
src/environments/environment.development.ts 4ms (unchanged)
src/environments/environment.model.ts 3ms (unchanged)
src/environments/environment.ts 4ms (unchanged)
src/index.html 7ms (unchanged)
src/main.ts 5ms (unchanged)
src/styles.css 42ms (unchanged)
e2e/smoke.spec.ts 14ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [2.217 seconds] - 2026-11-27T15:06:52.331Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 77ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 107ms
 ❯ |frontend| src/app/app.spec.ts (3 tests | 1 failed) 14681ms
   ❯ App (3)
     ✓ should create the app 43ms
     × should render the storefront home route and skip link 14566ms
     ✓ should render the 404 route for unknown paths 69ms

⎯⎯⎯⎯⎯⎯⎯ Failed Tests 1 ⎯⎯⎯⎯⎯⎯⎯

 FAIL  |frontend| src/app/app.spec.ts > App > should render the storefront home route and skip link
TestTimeoutError: Test timed out in 5000ms.
If this is a long-running test, pass a timeout value as the last argument or configure it globally with "testTimeout".
 ❯ src/app/app.spec.ts:19:3
     17|   });
     18|
     19|   it('should render the storefront home route and skip link', async ()…
       |   ^
     20|     const router = TestBed.inject(Router);
     21|     await router.navigateByUrl('/');

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[1/1]⎯


 Test Files  1 failed | 2 passed (3)
      Tests  1 failed | 7 passed (8)
   Start at  20:36:52
   Duration  16.48s (tests 77%, environment 14%, setup 7%, import 1%, transform 1%)

```
### Phase 0: Quality Gates + Production Build + Playwright E2E
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 84ms (unchanged)
src/app/app.css 13ms (unchanged)
src/app/app.html 32ms (unchanged)
src/app/app.routes.ts 8ms (unchanged)
src/app/app.spec.ts 15ms (unchanged)
src/app/app.ts 4ms (unchanged)
src/app/core/auth/auth.models.ts 11ms (unchanged)
src/app/core/config/app-config.ts 14ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 25ms (unchanged)
src/app/core/http/api-error.interceptor.ts 6ms (unchanged)
src/app/core/http/api-error.models.ts 35ms (unchanged)
src/app/core/http/api-url.token.ts 7ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 13ms (unchanged)
src/app/core/http/correlation.interceptor.ts 7ms (unchanged)
src/app/features/home/home.page.ts 54ms (unchanged)
src/app/features/not-found/not-found.page.ts 8ms (unchanged)
src/environments/environment.development.ts 4ms (unchanged)
src/environments/environment.model.ts 2ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 5ms (unchanged)
src/main.ts 3ms (unchanged)
src/styles.css 25ms (unchanged)
e2e/smoke.spec.ts 8ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [2.614 seconds] - 2026-11-27T15:07:38.198Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 34ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 52ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 140ms

 Test Files  3 passed (3)
      Tests  8 passed (8)
   Start at  20:37:38
   Duration  15.63s (import 78%, environment 13%, setup 6%, tests 1%, transform 1%)


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names          |  Raw size | Estimated transfer size
main-VD7L3DIM.js    | main           | 245.90 kB |                66.42 kB
styles-24RR7J4I.css | styles         |  12.14 kB |                 2.89 kB

                    | Initial total  | 258.04 kB |                69.31 kB

Lazy chunk files    | Names          |  Raw size | Estimated transfer size
chunk-DZGSDU_N.js   | -              |  23.16 kB |                 2.83 kB
chunk-CtaYK3hl.js   | home-page      |   2.84 kB |                 1.11 kB
chunk-B3qPznLV.js   | not-found-page |   1.43 kB |               696 bytes

Application bundle generation complete. [20.576 seconds] - 2026-11-27T15:08:15.445Z

Output location: /var/My/java-project/frontend/dist/frontend

```
### Phase 0: Playwright Smoke + Axe A11y Check
```text

> frontend@0.0.0 e2e
> playwright test


Running 2 tests using 2 workers

  ✘  1 [chromium] › e2e/smoke.spec.ts:5:3 › Phase 0 Foundation Smoke › renders home shell with no console errors and passes axe accessibility scan (6ms)
  ✘  2 [chromium] › e2e/smoke.spec.ts:26:3 › Phase 0 Foundation Smoke › renders branded 404 page on unknown routes (3ms)


  1) [chromium] › e2e/smoke.spec.ts:5:3 › Phase 0 Foundation Smoke › renders home shell with no console errors and passes axe accessibility scan 

    Error: browserType.launch: Executable doesn't exist at /home/kaushik-samanta/.cache/ms-playwright/chromium_headless_shell-1255/chrome-headless-shell-linux64/chrome-headless-shell
    ╔════════════════════════════════════════════════════════════╗
    ║ Looks like Playwright was just installed or updated.       ║
    ║ Please run the following command to download new browsers: ║
    ║                                                            ║
    ║     npx playwright install                                 ║
    ║                                                            ║
    ║ <3 Playwright Team                                         ║
    ╚════════════════════════════════════════════════════════════╝

    Error Context: test-results/smoke-Phase-0-Foundation-S-0aeba-sses-axe-accessibility-scan-chromium/error-context.md

  2) [chromium] › e2e/smoke.spec.ts:26:3 › Phase 0 Foundation Smoke › renders branded 404 page on unknown routes 

    Error: browserType.launch: Executable doesn't exist at /home/kaushik-samanta/.cache/ms-playwright/chromium_headless_shell-1255/chrome-headless-shell-linux64/chrome-headless-shell
    ╔════════════════════════════════════════════════════════════╗
    ║ Looks like Playwright was just installed or updated.       ║
    ║ Please run the following command to download new browsers: ║
    ║                                                            ║
    ║     npx playwright install                                 ║
    ║                                                            ║
    ║ <3 Playwright Team                                         ║
    ╚════════════════════════════════════════════════════════════╝

    Error Context: test-results/smoke-Phase-0-Foundation-S-6a3a9--404-page-on-unknown-routes-chromium/error-context.md

  2 failed
    [chromium] › e2e/smoke.spec.ts:5:3 › Phase 0 Foundation Smoke › renders home shell with no console errors and passes axe accessibility scan 
    [chromium] › e2e/smoke.spec.ts:26:3 › Phase 0 Foundation Smoke › renders branded 404 page on unknown routes 

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m
```
### Phase 0: Install Playwright Chromium & Run E2E
```text
Downloading Chrome for Testing 159.0.8154.6 (playwright chromium v1255)[2m from https://cdn.playwright.dev/builds/cft/159.0.8154.6/linux64/chrome-linux64.zip[22m
|                                                                                |   0% of 199.3 MiB
|■■■■■■■■                                                                        |  10% of 199.3 MiB
|■■■■■■■■■■■■■■■■                                                                |  20% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■                                                        |  30% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                                |  40% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                        |  50% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                |  60% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                        |  70% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                |  80% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■        |  90% of 199.3 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■| 100% of 199.3 MiB
Chrome for Testing 159.0.8154.6 (playwright chromium v1255) downloaded to /home/kaushik-samanta/.cache/ms-playwright/chromium-1255
Downloading FFmpeg (playwright ffmpeg v1013)[2m from https://cdn.playwright.dev/dbazure/download/playwright/builds/ffmpeg/1013/ffmpeg-linux.zip[22m
|                                                                                |   0% of 2.2 MiB
|■■■■■■■■                                                                        |  10% of 2.2 MiB
|■■■■■■■■■■■■■■■■                                                                |  20% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■                                                        |  30% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                                |  40% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                        |  50% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                |  60% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                        |  70% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                |  80% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■        |  90% of 2.2 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■| 100% of 2.2 MiB
FFmpeg (playwright ffmpeg v1013) downloaded to /home/kaushik-samanta/.cache/ms-playwright/ffmpeg-1013
Downloading Chrome Headless Shell 159.0.8154.6 (playwright chromium-headless-shell v1255)[2m from https://cdn.playwright.dev/builds/cft/159.0.8154.6/linux64/chrome-headless-shell-linux64.zip[22m
|                                                                                |   0% of 125.7 MiB
|■■■■■■■■                                                                        |  10% of 125.7 MiB
|■■■■■■■■■■■■■■■■                                                                |  20% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■                                                        |  30% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                                |  40% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                        |  50% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                                |  60% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                        |  70% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■                |  80% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■        |  90% of 125.7 MiB
|■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■■| 100% of 125.7 MiB
Chrome Headless Shell 159.0.8154.6 (playwright chromium-headless-shell v1255) downloaded to /home/kaushik-samanta/.cache/ms-playwright/chromium_headless_shell-1255

> frontend@0.0.0 e2e
> playwright test


Running 2 tests using 2 workers

  ✓  2 [chromium] › e2e/smoke.spec.ts:26:3 › Phase 0 Foundation Smoke › renders branded 404 page on unknown routes (20.4s)
  ✓  1 [chromium] › e2e/smoke.spec.ts:5:3 › Phase 0 Foundation Smoke › renders home shell with no console errors and passes axe accessibility scan (21.4s)

  2 passed (26.3s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m
```
?? AGENTS2.md
?? answers.md
?? frontend/
### Phase 1: Format, Lint, Typecheck, Unit Tests, Build, and Playwright E2E
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 72ms (unchanged)
src/app/app.css 13ms (unchanged)
src/app/app.html 27ms (unchanged)
src/app/app.routes.ts 16ms (unchanged)
src/app/app.spec.ts 15ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.models.ts 7ms (unchanged)
src/app/core/config/app-config.ts 11ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 15ms (unchanged)
src/app/core/http/api-error.interceptor.ts 5ms (unchanged)
src/app/core/http/api-error.models.ts 19ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 5ms (unchanged)
src/app/core/http/correlation.interceptor.ts 6ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 12ms
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 34ms (unchanged)
src/app/features/home/home.page.ts 15ms (unchanged)
src/app/features/not-found/not-found.page.ts 6ms
src/app/features/seller/dashboard/seller-dashboard.page.ts 5ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 10ms
src/app/layouts/buyer-layout/buyer-layout.component.ts 11ms
src/app/layouts/public-layout/public-layout.component.spec.ts 5ms
src/app/layouts/public-layout/public-layout.component.ts 31ms
src/app/layouts/seller-layout/seller-layout.component.ts 16ms
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 9ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 5ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 5ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 7ms
src/app/shared/ui/button/button.component.ts 12ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 14ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 12ms
src/app/shared/ui/dialog/confirm-dialog.service.ts 4ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 8ms
src/app/shared/ui/error-state/error-state.component.ts 15ms
src/app/shared/ui/form-field/form-field.component.ts 10ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 15ms
src/app/shared/ui/pagination/pagination.component.spec.ts 5ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 33ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 12ms
src/app/shared/ui/toast/toast-container.component.ts 14ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 8ms (unchanged)
src/environments/environment.development.ts 2ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 24ms (unchanged)
e2e/smoke.spec.ts 9ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation failed. [3.198 seconds] - 2026-11-27T15:14:38.869Z

✘ [ERROR] Could not resolve "../../shared/ui/page-header/page-header.component"

    src/app/features/buyer/dashboard/buyer-dashboard.page.ts:2:36:
      2 │ ...mponent } from '../../shared/ui/page-header/page-header.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../shared/ui/empty-state/empty-state.component"

    src/app/features/buyer/dashboard/buyer-dashboard.page.ts:3:36:
      3 │ ...mponent } from '../../shared/ui/empty-state/empty-state.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../shared/ui/page-header/page-header.component"

    src/app/features/seller/dashboard/seller-dashboard.page.ts:2:36:
      2 │ ...mponent } from '../../shared/ui/page-header/page-header.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../shared/ui/empty-state/empty-state.component"

    src/app/features/seller/dashboard/seller-dashboard.page.ts:3:36:
      3 │ ...mponent } from '../../shared/ui/empty-state/empty-state.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../shared/ui/page-header/page-header.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:2:36:
      2 │ ...mponent } from '../../shared/ui/page-header/page-header.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../shared/ui/empty-state/empty-state.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:3:36:
      3 │ ...mponent } from '../../shared/ui/empty-state/empty-state.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:7:12:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵             ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:7:12:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵             ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:7:33:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵                                  ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/buyer/dashboard/buyer-dashboard.page.ts:7:33:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵                                  ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../shared/ui/page-header/page-header.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:2:36:
      2 │ ...mponent } from '../../shared/ui/page-header/page-header.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../shared/ui/empty-state/empty-state.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:3:36:
      3 │ ...mponent } from '../../shared/ui/empty-state/empty-state.component';
        ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:7:12:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵             ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:7:12:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵             ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:7:33:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵                                  ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/seller/dashboard/seller-dashboard.page.ts:7:33:
      7 │   imports: [PageHeaderComponent, EmptyStateComponent],
        ╵                                  ~~~~~~~~~~~~~~~~~~~


```
### Phase 1: Re-run All Quality Gates & Playwright E2E
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 73ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 29ms (unchanged)
src/app/app.routes.ts 18ms (unchanged)
src/app/app.spec.ts 18ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.models.ts 7ms (unchanged)
src/app/core/config/app-config.ts 10ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 15ms (unchanged)
src/app/core/http/api-error.interceptor.ts 5ms (unchanged)
src/app/core/http/api-error.models.ts 19ms (unchanged)
src/app/core/http/api-url.token.ts 4ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 6ms (unchanged)
src/app/core/http/correlation.interceptor.ts 5ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 11ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 32ms (unchanged)
src/app/features/home/home.page.ts 16ms (unchanged)
src/app/features/not-found/not-found.page.ts 6ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 5ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 9ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 9ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 6ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 31ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 17ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 10ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 5ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 7ms (unchanged)
src/app/shared/ui/button/button.component.ts 13ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 14ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 6ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 4ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 7ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 14ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 10ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 16ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 5ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 18ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 11ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 13ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 4ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 7ms (unchanged)
src/environments/environment.development.ts 2ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 4ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 26ms (unchanged)
e2e/smoke.spec.ts 12ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [2.863 seconds] - 2026-11-27T15:14:57.585Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 88ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 30ms
 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 71ms
 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 75ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 84ms
 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 88ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 149ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 324ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 103ms
 ❯ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests | 2 failed) 5332ms
   ❯ ConfirmDialogService (2)
     × opens an accessible alertdialog and resolves true on confirm 312ms
     × resolves false on cancel 5017ms

⎯⎯⎯⎯⎯⎯⎯ Failed Tests 2 ⎯⎯⎯⎯⎯⎯⎯

 FAIL  |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts > ConfirmDialogService > opens an accessible alertdialog and resolves true on confirm
AssertionError: expected '' to contain 'Archive Product'

- Expected
+ Received

- Archive Product

 ❯ src/app/shared/ui/dialog/confirm-dialog.service.spec.ts:33:35
     31|     const dialogEl = containerEl.querySelector('[role="alertdialog"]');
     32|     expect(dialogEl).toBeTruthy();
     33|     expect(dialogEl?.textContent).toContain('Archive Product');
       |                                   ^
     34|
     35|     const buttons = Array.from(

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[1/2]⎯

 FAIL  |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts > ConfirmDialogService > resolves false on cancel
TestTimeoutError: Test timed out in 5000ms.
If this is a long-running test, pass a timeout value as the last argument or configure it globally with "testTimeout".
 ❯ src/app/shared/ui/dialog/confirm-dialog.service.spec.ts:45:3
     43|   });
     44|
     45|   it('resolves false on cancel', async () => {
       |   ^
     46|     const resultPromise = firstValueFrom(
     47|       service.confirm({

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[2/2]⎯


 Test Files  1 failed | 9 passed (10)
      Tests  2 failed | 18 passed (20)
   Start at  20:44:57
   Duration  27.27s (import 76%, environment 12%, setup 6%, tests 6%, transform 1%)

```
### Phase 1: Final Verification (Format, Lint, Typecheck, Unit Tests, Build, Playwright E2E)
```text

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 73ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 28ms (unchanged)
src/app/app.routes.ts 18ms (unchanged)
src/app/app.spec.ts 16ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.models.ts 8ms (unchanged)
src/app/core/config/app-config.ts 10ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 16ms (unchanged)
src/app/core/http/api-error.interceptor.ts 5ms (unchanged)
src/app/core/http/api-error.models.ts 22ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 6ms (unchanged)
src/app/core/http/correlation.interceptor.ts 6ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 18ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 36ms (unchanged)
src/app/features/home/home.page.ts 16ms (unchanged)
src/app/features/not-found/not-found.page.ts 9ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 8ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 10ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 9ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 6ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 32ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 16ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 9ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 5ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 8ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 6ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 14ms (unchanged)
src/app/shared/ui/button/button.component.ts 16ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 20ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 9ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 4ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 14ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 19ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 15ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 20ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 6ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 15ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 11ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 14ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 7ms (unchanged)
src/environments/environment.development.ts 2ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 1ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 24ms (unchanged)
e2e/smoke.spec.ts 10ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [2.804 seconds] - 2026-11-27T15:15:53.307Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 55ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 57ms
 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 114ms
 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 113ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 98ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 105ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 87ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 238ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 110ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 175ms

 Test Files  10 passed (10)
      Tests  20 passed (20)
   Start at  20:45:53
   Duration  24.68s (import 78%, environment 12%, setup 7%, tests 1%, transform 1%)


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names                 |  Raw size | Estimated transfer size
main-JCTG4X4V.js    | main                  | 334.99 kB |                77.14 kB
styles-Y5JLVAET.css | styles                |  22.49 kB |                 4.56 kB

                    | Initial total         | 357.48 kB |                81.69 kB

Lazy chunk files    | Names                 |  Raw size | Estimated transfer size
chunk-CTS71vVN.js   | home-page             |   4.94 kB |                 1.79 kB
chunk-qoNV05yC.js   | -                     |   3.22 kB |                 1.19 kB
chunk-B-3P2aUH.js   | access-denied-page    |   1.37 kB |               680 bytes
chunk-D2dtIsZC.js   | not-found-page        |   1.35 kB |               664 bytes
chunk-BR54Z7VM.js   | buyer-dashboard-page  | 864 bytes |               864 bytes
chunk-BTWPtqG8.js   | seller-dashboard-page | 818 bytes |               818 bytes

Application bundle generation complete. [6.065 seconds] - 2026-11-27T15:16:25.105Z

Output location: /var/My/java-project/frontend/dist/frontend


> frontend@0.0.0 e2e
> playwright test


Running 6 tests using 6 workers

  ✓  2 [chromium] › e2e/smoke.spec.ts:13:5 › Phase 1 Layouts & Accessibility › renders /access-denied cleanly on desktop without console errors or axe violations (5.8s)
  ✓  6 [chromium] › e2e/smoke.spec.ts:58:3 › Phase 1 Layouts & Accessibility › renders branded 404 page on unknown routes (6.3s)
  ✓  4 [chromium] › e2e/smoke.spec.ts:41:3 › Phase 1 Layouts & Accessibility › mobile navigation collapses cleanly with zero horizontal overflow (6.5s)
  ✓  1 [chromium] › e2e/smoke.spec.ts:13:5 › Phase 1 Layouts & Accessibility › renders /seller cleanly on desktop without console errors or axe violations (7.1s)
  ✓  3 [chromium] › e2e/smoke.spec.ts:13:5 › Phase 1 Layouts & Accessibility › renders /account cleanly on desktop without console errors or axe violations (7.2s)
  ✓  5 [chromium] › e2e/smoke.spec.ts:13:5 › Phase 1 Layouts & Accessibility › renders / cleanly on desktop without console errors or axe violations (7.5s)

  6 passed (14.1s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m
```
?? AGENTS2.md
?? answers.md
?? frontend/

=== Phase 2-8 Quality Gates (format, lint, typecheck, production build) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 73ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 34ms (unchanged)
src/app/app.routes.ts 27ms (unchanged)
src/app/app.spec.ts 28ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.guard.ts 5ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 17ms
src/app/core/auth/auth.interceptor.ts 20ms
src/app/core/auth/auth.models.ts 8ms (unchanged)
src/app/core/auth/auth.service.spec.ts 15ms
src/app/core/auth/auth.service.ts 20ms
src/app/core/auth/role.guard.ts 3ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 17ms (unchanged)
src/app/core/http/api-error.interceptor.ts 4ms (unchanged)
src/app/core/http/api-error.models.ts 16ms (unchanged)
src/app/core/http/api-url.token.ts 6ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 8ms (unchanged)
src/app/core/http/correlation.interceptor.ts 5ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 12ms (unchanged)
src/app/features/auth/auth.routes.ts 3ms (unchanged)
src/app/features/auth/login/login.page.ts 68ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 33ms
src/app/features/auth/register/register.page.ts 44ms
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 43ms
src/app/features/cart/cart.models.ts 3ms (unchanged)
src/app/features/cart/cart.page.ts 97ms
src/app/features/cart/data-access/cart.service.spec.ts 7ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 27ms
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 3ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 34ms
src/app/features/catalog/data-access/catalog.api.spec.ts 12ms
src/app/features/catalog/data-access/catalog.api.ts 27ms
src/app/features/catalog/product-detail/product-detail.page.ts 74ms
src/app/features/catalog/product-list/product-list.page.ts 74ms
src/app/features/checkout/checkout.models.ts 2ms (unchanged)
src/app/features/checkout/checkout.page.ts 68ms
src/app/features/checkout/data-access/checkout.api.spec.ts 7ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 9ms (unchanged)
src/app/features/home/home.page.ts 35ms
src/app/features/not-found/not-found.page.ts 6ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 24ms
src/app/features/orders/data-access/order-tracking-stream.service.ts 49ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 8ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 117ms
src/app/features/orders/order-list/order-list.page.ts 69ms
src/app/features/orders/orders.models.ts 4ms (unchanged)
src/app/features/orders/orders.routes.ts 4ms
src/app/features/seller/dashboard/seller-dashboard.page.ts 47ms
src/app/features/seller/data-access/seller.api.ts 12ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 24ms
src/app/features/seller/image-upload/s3-image-uploader.component.ts 83ms
src/app/features/seller/orders/seller-orders.page.ts 37ms
src/app/features/seller/product-editor/seller-product-editor.page.ts 112ms
src/app/features/seller/product-editor/unsaved-changes.guard.ts 9ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 97ms
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 5ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 16ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 33ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 5ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 32ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 16ms (unchanged)
src/app/shared/models/page.model.ts 4ms (unchanged)
src/app/shared/models/status-maps.ts 30ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 7ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 11ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 5ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 10ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 6ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 9ms (unchanged)
src/app/shared/ui/button/button.component.ts 21ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 17ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 15ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 8ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 16ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 24ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 24ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 44ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 23ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 35ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 30ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 29ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 7ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 17ms (unchanged)
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.model.ts 2ms (unchanged)
src/environments/environment.ts 3ms (unchanged)
src/index.html 5ms (unchanged)
src/main.ts 3ms (unchanged)
src/styles.css 25ms (unchanged)
e2e/buyer-journey.spec.ts 31ms
e2e/seller-journey.spec.ts 13ms
e2e/smoke.spec.ts 16ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Application bundle generation failed. [6.630 seconds] - 2026-11-27T15:32:19.115Z

✘ [ERROR] Could not resolve "../../../core/config/app-config"

    src/app/features/cart/cart.page.ts:4:56:
      4 │ ...G, resolveProductImageUrl } from '../../../core/config/app-config';
        ╵                                     ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../core/http/api-error.models"

    src/app/features/cart/cart.page.ts:5:34:
      5 │ ...t { ApiErrorException } from '../../../core/http/api-error.models';
        ╵                                 ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/pipes/currency-format.pipe"

    src/app/features/cart/cart.page.ts:6:35:
      6 │ ...encyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
        ╵                          ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/button/button.component"

    src/app/features/cart/cart.page.ts:7:35:
      7 │ ...uttonComponent } from '../../../shared/ui/button/button.component';
        ╵                          ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/dialog/confirm-dialog.service"

    src/app/features/cart/cart.page.ts:8:37:
      8 │ ...gService } from '../../../shared/ui/dialog/confirm-dialog.service';
        ╵                    ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/empty-state/empty-state.component"

    src/app/features/cart/cart.page.ts:9:36:
      9 │ ...nent } from '../../../shared/ui/empty-state/empty-state.component';
        ╵                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/error-state/error-state.component"

    src/app/features/cart/cart.page.ts:10:36:
      10 │ ...ent } from '../../../shared/ui/error-state/error-state.component';
         ╵               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/page-header/page-header.component"

    src/app/features/cart/cart.page.ts:11:36:
      11 │ ...ent } from '../../../shared/ui/page-header/page-header.component';
         ╵               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/skeleton/skeleton.component"

    src/app/features/cart/cart.page.ts:12:34:
      12 │ ...Component } from '../../../shared/ui/skeleton/skeleton.component';
         ╵                     ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../../../shared/ui/toast/toast.service"

    src/app/features/cart/cart.page.ts:13:29:
      13 │ ...rt { ToastService } from '../../../shared/ui/toast/toast.service';
         ╵                             ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] Could not resolve "../data-access/cart.service"

    src/app/features/cart/cart.page.ts:15:28:
      15 │ import { CartService } from '../data-access/cart.service';
         ╵                             ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../catalog/catalog.models' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.models.ts:1:27:
      1 │ import { ProductDto } from '../../catalog/catalog.models';
        ╵                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2345: Argument of type 'ApiError | { status: number; error: string; message: string; }' is not assignable to parameter of type 'ApiError | null'.
  Object literal may only specify known properties, and 'error' does not exist in type 'ApiError'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/orders/order-list/order-list.page.ts:214:16:
      214 │                 error: 'Load Error',
          ╵                 ~~~~~


✘ [ERROR] TS2345: Argument of type 'ApiError | { status: number; error: string; message: string; }' is not assignable to parameter of type 'ApiError | null'.
  Object literal may only specify known properties, and 'error' does not exist in type 'ApiError'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/orders/order-detail/order-detail.page.ts:366:16:
      366 │                 error: 'Load Error',
          ╵                 ~~~~~


✘ [ERROR] TS2345: Argument of type 'ApiError | { status: number; error: string; message: string; }' is not assignable to parameter of type 'ApiError | null'.
  Object literal may only specify known properties, and 'error' does not exist in type 'ApiError'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/products/seller-products.page.ts:287:16:
      287 │                 error: 'Load Error',
          ╵                 ~~~~~


✘ [ERROR] TS2339: Property 'productImageBaseUrl' does not exist on type 'PlatformConfig'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/products/seller-products.page.ts:339:56:
      339 │ ...esolveProductImageUrl(firstKey, this.config.productImageBaseUrl);
          ╵                                                ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2339: Property 'productImageBaseUrl' does not exist on type 'PlatformConfig'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/image-upload/s3-image-uploader.component.ts:315:51:
      315 │ ...urn resolveProductImageUrl(key, this.config.productImageBaseUrl);
          ╵                                                ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2345: Argument of type 'ApiError | { status: number; error: string; message: string; }' is not assignable to parameter of type 'ApiError | null'.
  Object literal may only specify known properties, and 'error' does not exist in type 'ApiError'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/product-editor/seller-product-editor.page.ts:563:12:
      563 │             error: 'Load Error',
          ╵             ~~~~~


✘ [ERROR] TS2345: Argument of type 'ApiError | { status: number; error: string; message: string; }' is not assignable to parameter of type 'ApiError | null'.
  Object literal may only specify known properties, and 'error' does not exist in type 'ApiError'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/seller/orders/seller-orders.page.ts:191:16:
      191 │                 error: 'Load Error',
          ╵                 ~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../core/config/app-config' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:10:56:
      10 │ ..., resolveProductImageUrl } from '../../../core/config/app-config';
         ╵                                    ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../core/http/api-error.models' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:11:34:
      11 │ ... { ApiErrorException } from '../../../core/http/api-error.models';
         ╵                                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/pipes/currency-format.pipe' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:12:35:
      12 │ ...ncyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
         ╵                         ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/button/button.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:13:35:
      13 │ ...ttonComponent } from '../../../shared/ui/button/button.component';
         ╵                         ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/dialog/confirm-dialog.service' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:14:37:
      14 │ ...Service } from '../../../shared/ui/dialog/confirm-dialog.service';
         ╵                   ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/empty-state/empty-state.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:15:36:
      15 │ ...ent } from '../../../shared/ui/empty-state/empty-state.component';
         ╵               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/error-state/error-state.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:16:36:
      16 │ ...ent } from '../../../shared/ui/error-state/error-state.component';
         ╵               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/page-header/page-header.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:17:36:
      17 │ ...ent } from '../../../shared/ui/page-header/page-header.component';
         ╵               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/skeleton/skeleton.component' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:18:34:
      18 │ ...Component } from '../../../shared/ui/skeleton/skeleton.component';
         ╵                     ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../../../shared/ui/toast/toast.service' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:19:29:
      19 │ ...rt { ToastService } from '../../../shared/ui/toast/toast.service';
         ╵                             ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../cart.models' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:20:33:
      20 │ import { HydratedCartItem } from '../cart.models';
         ╵                                  ~~~~~~~~~~~~~~~~


✘ [ERROR] TS2307: Cannot find module '../data-access/cart.service' or its corresponding type declarations. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:21:28:
      21 │ import { CartService } from '../data-access/cart.service';
         ╵                             ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:208:4:
      208 │     this.cartService.hydratedItems().some((i) => i.unavailableRea...
          ╵     ~~~~~~~~~~~~~~~~


✘ [ERROR] TS7006: Parameter 'i' implicitly has an 'any' type. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:208:43:
      208 │ ...tService.hydratedItems().some((i) => i.unavailableReason !== n...
          ╵                                   ^


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:216:4:
      216 │     this.cartService.loadCart().subscribe({
          ╵     ~~~~~~~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:223:45:
      223 │ ...y ? resolveProductImageUrl(key, this.config.imageBaseUrl) : null;
          ╵                                    ~~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:230:4:
      230 │     this.cartService.updateQuantity(item.productId, nextQty).subs...
          ╵     ~~~~~~~~~~~~~~~~


✘ [ERROR] TS18046: 'err' is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:232:55:
      232 │ ...nstanceof ApiErrorException ? err.apiError.message : 'Update f...
          ╵                                  ~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:233:8:
      233 │         this.toast.error('Could not update quantity', msg);
          ╵         ~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:239:4:
      239 │     this.cartService.removeItem(productId).subscribe({
          ╵     ~~~~~~~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:240:18:
      240 │       next: () => this.toast.info('Removed', 'Item removed from c...
          ╵                   ~~~~~~~~~~


✘ [ERROR] TS18046: 'err' is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:242:55:
      242 │ ...nstanceof ApiErrorException ? err.apiError.message : 'Remove f...
          ╵                                  ~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:243:8:
      243 │         this.toast.error('Could not remove item', msg);
          ╵         ~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:249:4:
      249 │     this.confirmDialog
          ╵     ~~~~~~~~~~~~~~~~~~


✘ [ERROR] TS7006: Parameter 'confirmed' implicitly has an 'any' type. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:256:18:
      256 │       .subscribe((confirmed) => {
          ╵                   ~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:260:8:
      260 │         this.cartService.clearCart().subscribe({
          ╵         ~~~~~~~~~~~~~~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:261:22:
      261 │           next: () => this.toast.info('Cart cleared'),
          ╵                       ~~~~~~~~~~


✘ [ERROR] TS18046: 'err' is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:264:49:
      264 │ ...nstanceof ApiErrorException ? err.apiError.message : 'Unable t...
          ╵                                  ~~~


✘ [ERROR] TS2571: Object is of type 'unknown'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:265:12:
      265 │             this.toast.error('Clear cart failed', msg);
          ╵             ~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:32:4:
      32 │     PageHeaderComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:32:4:
      32 │     PageHeaderComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:33:4:
      33 │     AppButtonComponent,
         ╵     ~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:33:4:
      33 │     AppButtonComponent,
         ╵     ~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:34:4:
      34 │     SkeletonComponent,
         ╵     ~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:34:4:
      34 │     SkeletonComponent,
         ╵     ~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:35:4:
      35 │     EmptyStateComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:35:4:
      35 │     EmptyStateComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:36:4:
      36 │     ErrorStateComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:36:4:
      36 │     ErrorStateComponent,
         ╵     ~~~~~~~~~~~~~~~~~~~


✘ [ERROR] NG1010: 'imports' must be an array of components, directives, pipes, or NgModules.
  Value could not be determined statically. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:37:4:
      37 │     CurrencyFormatPipe,
         ╵     ~~~~~~~~~~~~~~~~~~

  Unknown reference.

    /var/My/java-project/frontend/src/app/features/cart/cart.page.ts:37:4:
      37 │     CurrencyFormatPipe,
         ╵     ~~~~~~~~~~~~~~~~~~



=== Phase 2-8 Verification Gates (After Fixes) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 81ms (unchanged)
src/app/app.css 12ms (unchanged)
src/app/app.html 30ms (unchanged)
src/app/app.routes.ts 32ms (unchanged)
src/app/app.spec.ts 23ms (unchanged)
src/app/app.ts 4ms (unchanged)
src/app/core/auth/auth.guard.ts 5ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 11ms (unchanged)
src/app/core/auth/auth.interceptor.ts 20ms (unchanged)
src/app/core/auth/auth.models.ts 9ms (unchanged)
src/app/core/auth/auth.service.spec.ts 16ms (unchanged)
src/app/core/auth/auth.service.ts 24ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 7ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 18ms (unchanged)
src/app/core/http/api-error.interceptor.ts 3ms (unchanged)
src/app/core/http/api-error.models.ts 12ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 10ms (unchanged)
src/app/core/http/correlation.interceptor.ts 7ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 17ms (unchanged)
src/app/features/auth/auth.routes.ts 4ms (unchanged)
src/app/features/auth/login/login.page.ts 65ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 32ms (unchanged)
src/app/features/auth/register/register.page.ts 38ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 37ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 55ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 7ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 22ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 3ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 23ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 6ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 8ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 63ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 42ms (unchanged)
src/app/features/checkout/checkout.models.ts 2ms (unchanged)
src/app/features/checkout/checkout.page.ts 49ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 6ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 4ms (unchanged)
src/app/features/home/home.page.ts 29ms (unchanged)
src/app/features/not-found/not-found.page.ts 5ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 10ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 18ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 4ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 51ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 41ms (unchanged)
src/app/features/orders/orders.models.ts 2ms (unchanged)
src/app/features/orders/orders.routes.ts 2ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 22ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 9ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 10ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 49ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 31ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 60ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 3ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 52ms (unchanged)
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 3ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 6ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 10ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 5ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 35ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 19ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 8ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 5ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 3ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 7ms (unchanged)
src/app/shared/ui/button/button.component.ts 9ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 11ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 5ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 5ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 8ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 8ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 11ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 4ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 13ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 11ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 13ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 7ms (unchanged)
src/environments/environment.development.ts 2ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 1ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 26ms (unchanged)
e2e/buyer-journey.spec.ts 22ms (unchanged)
e2e/seller-journey.spec.ts 16ms (unchanged)
e2e/smoke.spec.ts 13ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names                      |  Raw size | Estimated transfer size
main-X7SQDVKQ.js    | main                       | 468.43 kB |                89.42 kB
styles-YVWDP5LY.css | styles                     |  33.20 kB |                 5.84 kB

                    | Initial total              | 501.63 kB |                95.26 kB

Lazy chunk files    | Names                      |  Raw size | Estimated transfer size
chunk-B9v_i2Ag.js   | -                          |  62.25 kB |                15.60 kB
chunk-CCWeE0vn.js   | -                          |  51.30 kB |                10.86 kB
chunk-BxgpGjuh.js   | seller-product-editor-page |  24.05 kB |                 6.73 kB
chunk-Bih_DGpv.js   | order-detail-page          |  13.39 kB |                 4.50 kB
chunk-BWRsLvkf.js   | product-list-page          |  10.64 kB |                 3.45 kB
chunk-K1yCf0NY.js   | seller-products-page       |  10.61 kB |                 3.68 kB
chunk-57HocecI.js   | product-detail-page        |   9.79 kB |                 3.35 kB
chunk-DD_v3MNj.js   | cart-page                  |   8.62 kB |                 2.80 kB
chunk-ngVXttJr.js   | checkout-page              |   8.26 kB |                 3.06 kB
chunk-CeW1YLEc.js   | home-page                  |   7.80 kB |                 2.65 kB
chunk-C9u1lhkx.js   | register-page              |   7.65 kB |                 2.57 kB
chunk-BoFAsYDt.js   | seller-orders-page         |   7.04 kB |                 2.52 kB
chunk-sBDfTvnV.js   | order-list-page            |   6.79 kB |                 2.55 kB
chunk-Dy-7nM-l.js   | oauth-callback-page        |   6.14 kB |                 2.27 kB
chunk-DKeN-mnv.js   | seller-dashboard-page      |   5.55 kB |                 1.99 kB
...and 19 more lazy chunks files. Use "--verbose" to show all the files.

Application bundle generation complete. [7.084 seconds] - 2026-11-27T15:33:34.610Z

▲ [WARNING] bundle initial exceeded maximum budget. Budget 500.00 kB was not met by 1.63 kB with a total of 501.63 kB.


Output location: /var/My/java-project/frontend/dist/frontend

--- git status ---
?? AGENTS2.md
?? answers.md
?? frontend/

=== Phase 2-8 Final Quality Gates (Lazy Layouts) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 71ms (unchanged)
src/app/app.css 13ms (unchanged)
src/app/app.html 38ms (unchanged)
src/app/app.routes.ts 33ms (unchanged)
src/app/app.spec.ts 23ms (unchanged)
src/app/app.ts 4ms (unchanged)
src/app/core/auth/auth.guard.ts 5ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 16ms (unchanged)
src/app/core/auth/auth.interceptor.ts 21ms (unchanged)
src/app/core/auth/auth.models.ts 6ms (unchanged)
src/app/core/auth/auth.service.spec.ts 14ms (unchanged)
src/app/core/auth/auth.service.ts 20ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 9ms (unchanged)
src/app/core/http/api-error.interceptor.ts 3ms (unchanged)
src/app/core/http/api-error.models.ts 14ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 6ms (unchanged)
src/app/core/http/correlation.interceptor.ts 8ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 14ms (unchanged)
src/app/features/auth/auth.routes.ts 3ms (unchanged)
src/app/features/auth/login/login.page.ts 69ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 31ms (unchanged)
src/app/features/auth/register/register.page.ts 45ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 38ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 54ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 7ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 22ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 2ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 22ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 7ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 8ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 59ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 42ms (unchanged)
src/app/features/checkout/checkout.models.ts 2ms (unchanged)
src/app/features/checkout/checkout.page.ts 46ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 5ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 4ms (unchanged)
src/app/features/home/home.page.ts 30ms (unchanged)
src/app/features/not-found/not-found.page.ts 4ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 9ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 18ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 4ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 56ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 49ms (unchanged)
src/app/features/orders/orders.models.ts 4ms (unchanged)
src/app/features/orders/orders.routes.ts 3ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 27ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 9ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 15ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 74ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 36ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 85ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 4ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 72ms (unchanged)
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 6ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 9ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 16ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 4ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 37ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 19ms (unchanged)
src/app/shared/models/page.model.ts 4ms (unchanged)
src/app/shared/models/status-maps.ts 11ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 5ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 6ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 7ms (unchanged)
src/app/shared/ui/button/button.component.ts 13ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 16ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 6ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 6ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 8ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 8ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 10ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 4ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 12ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 12ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 17ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 4ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 13ms (unchanged)
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.model.ts 2ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 4ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 37ms (unchanged)
e2e/buyer-journey.spec.ts 26ms (unchanged)
e2e/seller-journey.spec.ts 44ms (unchanged)
e2e/smoke.spec.ts 33ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names                      |  Raw size | Estimated transfer size
main-Y4AURY5R.js    | main                       | 457.81 kB |                88.25 kB
styles-YVWDP5LY.css | styles                     |  33.20 kB |                 5.84 kB

                    | Initial total              | 491.01 kB |                94.09 kB

Lazy chunk files    | Names                      |  Raw size | Estimated transfer size
chunk-Z-oWlQac.js   | -                          |  62.24 kB |                15.58 kB
chunk-42TKJnGw.js   | -                          |  51.30 kB |                10.86 kB
chunk-DFh7klOb.js   | seller-product-editor-page |  24.07 kB |                 6.75 kB
chunk-DS5RTQPN.js   | order-detail-page          |  13.41 kB |                 4.48 kB
chunk-t-gDVSgm.js   | product-list-page          |  10.64 kB |                 3.46 kB
chunk-BwEwQMRA.js   | seller-products-page       |  10.62 kB |                 3.69 kB
chunk-DgmXm7HG.js   | product-detail-page        |   9.79 kB |                 3.35 kB
chunk-U1pK9cmN.js   | cart-page                  |   8.62 kB |                 2.80 kB
chunk-CHCoEEd0.js   | checkout-page              |   8.26 kB |                 3.07 kB
chunk-BhDFMP3n.js   | home-page                  |   7.81 kB |                 2.65 kB
chunk-BDx99V8a.js   | register-page              |   7.66 kB |                 2.56 kB
chunk-ByChtwQ1.js   | seller-orders-page         |   7.04 kB |                 2.54 kB
chunk-kT39eSWP.js   | order-list-page            |   6.80 kB |                 2.57 kB
chunk-DF-ho-i6.js   | oauth-callback-page        |   6.15 kB |                 2.28 kB
chunk-qvfxBHjZ.js   | seller-dashboard-page      |   5.57 kB |                 1.99 kB
...and 23 more lazy chunks files. Use "--verbose" to show all the files.

Application bundle generation complete. [7.030 seconds] - 2026-11-27T15:34:13.149Z

Output location: /var/My/java-project/frontend/dist/frontend

--- git status ---
?? AGENTS2.md
?? answers.md
?? frontend/

=== Live Backend Health Check ===
HTTP/1.1 404 
Content-Type: application/json
Transfer-Encoding: chunked
Date: Fri, 27 Nov 2026 15:38:01 GMT

{"timestamp":"2026-11-27T15:38:01.816Z","status":404,"error":"Not Found","path":"/actuator/health"}
HTTP/1.1 200 
date: Fri, 27 Nov 2026 15:38:02 GMT
Content-Type: application/json
Transfer-Encoding: chunked

[{"id":"7715faed-c5b3-4b5d-b658-64ce51d1b055","name":"Electronics","slug":"electronics","description":"Smart devices and electronics","createdAt":"2026-11-26T14:09:24.482926Z"},{"id":"0e0e91b6-4df6-44a8-b75f-80ee7585a46e","name":"Electronics_1795779634","slug":"electronics_1795779634","description":"Smart devices and electronics","createdAt":"2026-11-27T11:40:34.575757Z"}]
LISTEN 0      4096         0.0.0.0:6379       0.0.0.0:*    users:(("rootlesskit",pid=3275,fd=20))    
LISTEN 0      100          0.0.0.0:8082       0.0.0.0:*    users:(("java",pid=313626,fd=171))        
LISTEN 0      4096         0.0.0.0:8083       0.0.0.0:*    users:(("rootlesskit",pid=3275,fd=16))    
LISTEN 0      100          0.0.0.0:8080       0.0.0.0:*    users:(("java",pid=310242,fd=78))         
LISTEN 0      100          0.0.0.0:8081       0.0.0.0:*    users:(("java",pid=311090,fd=141))        
LISTEN 0      100          0.0.0.0:8086       0.0.0.0:*    users:(("java",pid=311672,fd=116))        
LISTEN 0      100          0.0.0.0:8087       0.0.0.0:*    users:(("java",pid=313046,fd=116))        
LISTEN 0      100          0.0.0.0:8084       0.0.0.0:*    users:(("java",pid=310560,fd=88))         
LISTEN 0      100          0.0.0.0:8085       0.0.0.0:*    users:(("java",pid=312925,fd=116))        
LISTEN 0      100          0.0.0.0:8088       0.0.0.0:*    users:(("java",pid=312323,fd=116))        
LISTEN 0      4096         0.0.0.0:4566       0.0.0.0:*    users:(("floci-2.5.0-run",pid=5814,fd=51))
LISTEN 0      4096         0.0.0.0:5432       0.0.0.0:*    users:(("rootlesskit",pid=3275,fd=22))    
LISTEN 0      4096            [::]:6379          [::]:*    users:(("rootlesskit",pid=3275,fd=21))    
LISTEN 0      4096            [::]:8083          [::]:*    users:(("rootlesskit",pid=3275,fd=17))    
LISTEN 0      4096            [::]:5432          [::]:*    users:(("rootlesskit",pid=3275,fd=23))    

=== Phase 8 Vitest Unit & Integration Tests ===

> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation failed. [4.841 seconds] - 2026-11-27T15:38:15.260Z

✘ [ERROR] TS2353: Object literal may only specify known properties, and 'authProvider' does not exist in type 'UserResponse'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/core/auth/auth.service.spec.ts:19:4:
      19 │     authProvider: 'LOCAL',
         ╵     ~~~~~~~~~~~~

  The expected type comes from property 'user' which is declared here on type 'AuthResponse'

    /var/My/java-project/frontend/src/app/core/auth/auth.models.ts:16:2:
      16 │   user: UserResponse;
         ╵   ~~~~


✘ [ERROR] TS2339: Property 'getInventory' does not exist on type 'CatalogApi'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/catalog/data-access/catalog.api.spec.ts:41:8:
      41 │     api.getInventory('prod-1').subscribe((inv) => (result = inv));
         ╵         ~~~~~~~~~~~~


✘ [ERROR] TS7006: Parameter 'inv' implicitly has an 'any' type. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/catalog/data-access/catalog.api.spec.ts:41:42:
      41 │     api.getInventory('prod-1').subscribe((inv) => (result = inv));
         ╵                                           ~~~


✘ [ERROR] TS2339: Property 'getInventory' does not exist on type 'CatalogApi'. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/catalog/data-access/catalog.api.spec.ts:61:8:
      61 │     api.getInventory('prod-1').subscribe((inv) => (result = inv));
         ╵         ~~~~~~~~~~~~


✘ [ERROR] TS7006: Parameter 'inv' implicitly has an 'any' type. [plugin angular-compiler]

    /var/My/java-project/frontend/src/app/features/catalog/data-access/catalog.api.spec.ts:61:42:
      61 │     api.getInventory('prod-1').subscribe((inv) => (result = inv));
         ╵                                           ~~~



=== Phase 8 Vitest Unit & Integration Tests (Run) ===

> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [4.692 seconds] - 2026-11-27T15:39:08.120Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 98ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 73ms
 ✓ |frontend| src/app/features/checkout/data-access/checkout.api.spec.ts (1 test) 9ms
 ✓ |frontend| src/app/features/orders/data-access/order-tracking-stream.service.spec.ts (1 test) 98ms
 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 96ms
 ❯ |frontend| src/app/features/cart/data-access/cart.service.spec.ts (1 test | 1 failed) 65ms
   ❯ CartService (1)
     × adds items, hydrates product metadata, and calculates itemCount + estimatedSubtotal 61ms
 ✓ |frontend| src/app/core/auth/auth.service.spec.ts (4 tests) 138ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 50ms
 ✓ |frontend| src/app/features/catalog/data-access/catalog.api.spec.ts (2 tests) 46ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 11ms
 ❯ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests | 2 failed) 11ms
   ❯ correlationInterceptor (2)
     × adds X-Correlation-Id header to platform API requests 8ms
     × does not add X-Correlation-Id header to external pre-signed S3 URLs 2ms
 ✓ |frontend| src/app/core/auth/auth.interceptor.spec.ts (2 tests) 96ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 266ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 235ms
 ✓ |frontend| src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts (2 tests) 204ms
 ❯ |frontend| src/app/app.spec.ts (3 tests | 1 failed) 395ms
   ❯ App (3)
     ✓ should create the app 53ms
     × should render the storefront home route and skip link 85ms
     ✓ should redirect unauthenticated buyer/seller routes to login and enforce roles 254ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 69ms

⎯⎯⎯⎯⎯⎯⎯ Failed Tests 4 ⎯⎯⎯⎯⎯⎯⎯

 FAIL  |frontend| src/app/app.spec.ts > App > should render the storefront home route and skip link
AssertionError: the given combination of arguments (undefined and string) is invalid for this assertion. You can use an array, a map, an object, a set, a string, or a weakset instead of a string
 ❯ src/app/app.spec.ts:64:55
     62|       'Skip to main content',
     63|     );
     64|     expect(compiled.querySelector('h1')?.textContent).toContain('Aurel…
       |                                                       ^
     65|   });
     66|

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[1/5]⎯

 FAIL  |frontend| src/app/core/http/correlation.interceptor.spec.ts > correlationInterceptor > adds X-Correlation-Id header to platform API requests
 FAIL  |frontend| src/app/core/http/correlation.interceptor.spec.ts > correlationInterceptor > does not add X-Correlation-Id header to external pre-signed S3 URLs
Error: Cannot configure the test module when the test module has already been instantiated. Make sure you are not using `inject` before `TestBed.configureTestingModule`.
 ❯ TestBedImpl.assertNotInstantiated ../k8-fastbuild-ST-fdfa778d11ba/bin/packages/core/testing/src/test_bed.ts:839:13
 ❯ TestBedImpl.configureTestingModule ../k8-fastbuild-ST-fdfa778d11ba/bin/packages/core/testing/src/test_bed.ts:596:10
 ❯ TestBedImpl.configureTestingModule ../k8-fastbuild-ST-fdfa778d11ba/bin/packages/core/testing/src/test_bed.ts:343:33
 ❯ src/app/core/http/correlation.interceptor.spec.ts:11:13
      9|
     10|   beforeEach(() => {
     11|     TestBed.configureTestingModule({
       |             ^
     12|       providers: [
     13|         provideHttpClient(withInterceptors([correlationInterceptor])),

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[2/5]⎯

 FAIL  |frontend| src/app/core/http/correlation.interceptor.spec.ts > correlationInterceptor > adds X-Correlation-Id header to platform API requests
 FAIL  |frontend| src/app/core/http/correlation.interceptor.spec.ts > correlationInterceptor > does not add X-Correlation-Id header to external pre-signed S3 URLs
TypeError: Cannot read properties of undefined (reading 'verify')
 ❯ src/app/core/http/correlation.interceptor.spec.ts:22:14
     20|
     21|   afterEach(() => {
     22|     httpMock.verify();
       |              ^
     23|   });
     24|

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[3/5]⎯

 FAIL  |frontend| src/app/features/cart/data-access/cart.service.spec.ts > CartService > adds items, hydrates product metadata, and calculates itemCount + estimatedSubtotal
AssertionError: expected +0 to be 1 // Object.is equality

- Expected
+ Received

- 1
+ 0

 ❯ src/app/features/cart/data-access/cart.service.spec.ts:73:27
     71|     });
     72|
     73|     expect(hydratedCount).toBe(1);
       |                           ^
     74|     expect(cartService.itemCount()).toBe(2);
     75|     expect(cartService.estimatedSubtotal()).toBe(300);

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[4/5]⎯

 FAIL  |frontend| src/app/features/cart/data-access/cart.service.spec.ts > CartService > adds items, hydrates product metadata, and calculates itemCount + estimatedSubtotal
Error: Expected no open requests, found 1: GET /api/inventory/prod-1
 ❯ HttpClientTestingBackend.verify ../k8-fastbuild-ST-fdfa778d11ba/bin/packages/common/http/testing/src/backend.ts:147:13
 ❯ src/app/features/cart/data-access/cart.service.spec.ts:39:14
     37|
     38|   afterEach(() => {
     39|     httpMock.verify();
       |              ^
     40|   });
     41|

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[5/5]⎯


 Test Files  3 failed | 14 passed (17)
      Tests  4 failed | 29 passed (33)
   Start at  21:09:08
   Duration  27.29s (import 77%, environment 16%, setup 4%, transform 1%, tests 1%)


=== Phase 8 Vitest Unit & Integration Tests (Retry) ===

> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [5.320 seconds] - 2026-11-27T15:40:16.438Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 134ms
 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 58ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 59ms
 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 107ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 45ms
 ✓ |frontend| src/app/features/cart/data-access/cart.service.spec.ts (1 test) 68ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 9ms
 ✓ |frontend| src/app/features/orders/data-access/order-tracking-stream.service.spec.ts (1 test) 90ms
 ✓ |frontend| src/app/features/checkout/data-access/checkout.api.spec.ts (1 test) 14ms
 ✓ |frontend| src/app/core/auth/auth.service.spec.ts (4 tests) 136ms
 ✓ |frontend| src/app/features/catalog/data-access/catalog.api.spec.ts (2 tests) 33ms
 ✓ |frontend| src/app/core/auth/auth.interceptor.spec.ts (2 tests) 107ms
 ✓ |frontend| src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts (2 tests) 127ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 137ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 369ms
   ✓ ConfirmDialogService (2)
     ✓ opens an accessible alertdialog and resolves true on confirm 322ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 139ms
 ❯ |frontend| src/app/app.spec.ts (3 tests | 1 failed) 625ms
   ❯ App (3)
     ✓ should create the app 53ms
     × should render the storefront home route and skip link 117ms
     ✓ should redirect unauthenticated buyer/seller routes to login and enforce roles 452ms

⎯⎯⎯⎯⎯⎯⎯ Failed Tests 1 ⎯⎯⎯⎯⎯⎯⎯

 FAIL  |frontend| src/app/app.spec.ts > App > should render the storefront home route and skip link
AssertionError: the given combination of arguments (undefined and string) is invalid for this assertion. You can use an array, a map, an object, a set, a string, or a weakset instead of a string
 ❯ src/app/app.spec.ts:67:55
     65|       'Skip to main content',
     66|     );
     67|     expect(compiled.querySelector('h1')?.textContent).toContain('Aurel…
       |                                                       ^
     68|   });
     69|

⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯⎯[1/1]⎯


 Test Files  1 failed | 16 passed (17)
      Tests  1 failed | 32 passed (33)
   Start at  21:10:16
   Duration  28.01s (import 77%, environment 16%, setup 5%, tests 1%, transform 1%)


=== Phase 8 Vitest Unit & Integration Tests (All Fixed) ===

> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [5.369 seconds] - 2026-11-27T15:41:16.377Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 73ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 51ms
 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 102ms
 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 21ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 37ms
 ✓ |frontend| src/app/features/checkout/data-access/checkout.api.spec.ts (1 test) 21ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 6ms
 ✓ |frontend| src/app/features/orders/data-access/order-tracking-stream.service.spec.ts (1 test) 60ms
 ✓ |frontend| src/app/core/auth/auth.service.spec.ts (4 tests) 153ms
 ✓ |frontend| src/app/core/auth/auth.interceptor.spec.ts (2 tests) 85ms
 ✓ |frontend| src/app/features/catalog/data-access/catalog.api.spec.ts (2 tests) 40ms
 ✓ |frontend| src/app/features/cart/data-access/cart.service.spec.ts (1 test) 78ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 180ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 706ms
   ✓ App (3)
     ✓ should redirect unauthenticated buyer/seller routes to login and enforce roles 376ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 184ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 70ms
 ✓ |frontend| src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts (2 tests) 103ms

 Test Files  17 passed (17)
      Tests  33 passed (33)
   Start at  21:11:16
   Duration  27.09s (import 78%, environment 16%, setup 4%, tests 1%, transform 1%)


=== Phase 8 Playwright Mocked + Live Full-Stack E2E Tests ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 82ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 41ms (unchanged)
src/app/app.routes.ts 45ms (unchanged)
src/app/app.spec.ts 30ms (unchanged)
src/app/app.ts 7ms (unchanged)
src/app/core/auth/auth.guard.ts 10ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 16ms (unchanged)
src/app/core/auth/auth.interceptor.ts 21ms (unchanged)
src/app/core/auth/auth.models.ts 6ms (unchanged)
src/app/core/auth/auth.service.spec.ts 13ms (unchanged)
src/app/core/auth/auth.service.ts 30ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 10ms (unchanged)
src/app/core/http/api-error.interceptor.ts 7ms (unchanged)
src/app/core/http/api-error.models.ts 14ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 5ms (unchanged)
src/app/core/http/correlation.interceptor.ts 9ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 14ms (unchanged)
src/app/features/auth/auth.routes.ts 4ms (unchanged)
src/app/features/auth/login/login.page.ts 71ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 30ms (unchanged)
src/app/features/auth/register/register.page.ts 67ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 39ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 52ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 7ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 23ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 2ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 22ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 12ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 13ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 91ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 56ms (unchanged)
src/app/features/checkout/checkout.models.ts 3ms (unchanged)
src/app/features/checkout/checkout.page.ts 81ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 6ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 5ms (unchanged)
src/app/features/home/home.page.ts 37ms (unchanged)
src/app/features/not-found/not-found.page.ts 4ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 11ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 22ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 5ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 78ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 32ms (unchanged)
src/app/features/orders/orders.models.ts 2ms (unchanged)
src/app/features/orders/orders.routes.ts 2ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 22ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 8ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 10ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 43ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 31ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 56ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 4ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 50ms (unchanged)
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 3ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 6ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 10ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 3ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 30ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 20ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 8ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 3ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 6ms (unchanged)
src/app/shared/ui/button/button.component.ts 10ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 11ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 5ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 5ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 9ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 9ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 25ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 10ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 15ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 12ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 12ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 8ms (unchanged)
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.model.ts 2ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 25ms (unchanged)
e2e/buyer-journey.spec.ts 24ms (unchanged)
e2e/live-backend.spec.ts 21ms
e2e/seller-journey.spec.ts 12ms (unchanged)
e2e/smoke.spec.ts 9ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 e2e
> playwright test


Running 11 tests using 6 workers

  -   1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services
  ✘   2 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations (23.4s)
  ✘   3 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations (23.4s)
  ✘   6 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations (23.7s)
  ✘   5 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations (23.9s)
  ✘   7 [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates (27.5s)
  ✓  10 [chromium] › e2e/smoke.spec.ts:96:3 › Storefront Public Routes, Guards & Accessibility › mobile navigation collapses cleanly and navigates to catalogue (4.2s)
  ✓  11 [chromium] › e2e/smoke.spec.ts:113:3 › Storefront Public Routes, Guards & Accessibility › renders branded 404 page on unknown routes (4.4s)
  ✓   8 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /access-denied cleanly without console errors or axe violations (5.4s)
  ✘   4 [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders (30.1s)
  ✓   9 [chromium] › e2e/smoke.spec.ts:88:3 › Storefront Public Routes, Guards & Accessibility › redirects unauthenticated /account and /seller visitors to /login (6.8s)


  1) [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates 

    Error: expect(page).toHaveURL(expected) failed

    Expected pattern: /\/account$/
    Received string:  "http://127.0.0.1:4200/products"
    Timeout: 5000ms

    Call log:
      - Expect "toHaveURL" with timeout 5000ms
        2 × locator resolved to <html lang="en">…</html>
          - unexpected value "http://127.0.0.1:4200/login"
        12 × locator resolved to <html lang="en">…</html>
           - unexpected value "http://127.0.0.1:4200/products"


      241 |     await page.getByRole('button', { name: /Sign in/i }).click();
      242 |
    > 243 |     await expect(page).toHaveURL(/\/account$/);
          |                        ^
      244 |
      245 |     await page.goto(`/products/${SAMPLE_PRODUCT.id}`);
      246 |     await expect(page.getByText('15 in stock')).toBeVisible();
        at /var/My/java-project/frontend/e2e/buyer-journey.spec.ts:243:24

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/buyer-journey-Buyer-End-to-1cdeb-d-tracks-SSE-status-updates-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/buyer-journey-Buyer-End-to-1cdeb-d-tracks-SSE-status-updates-chromium/error-context.md

  2) [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders 

    Test timeout of 30000ms exceeded.

    Error: locator.selectOption: Test timeout of 30000ms exceeded.
    Call log:
      - waiting for getByLabel(/Category/i)


      162 |
      163 |     await page.goto('/seller/products/new');
    > 164 |     await page.getByLabel(/Category/i).selectOption('cat-desk');
          |                                        ^
      165 |     await page.getByLabel(/Product Name/i).fill('Aluminum Laptop Riser');
      166 |     await page.getByLabel(/Description/i).fill('Anodized ergonomic riser');
      167 |     await page.getByLabel(/Unit Price/i).fill('79.50');
        at /var/My/java-project/frontend/e2e/seller-journey.spec.ts:164:40

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/seller-journey-Seller-End--62561-y-to-S3-and-inspects-orders-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/seller-journey-Seller-End--62561-y-to-S3-and-inspects-orders-chromium/error-context.md

  3) [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations 

    Error: expect(received).toEqual(expected) // deep equality

    - Expected  -  1
    + Received  + 58

    - Array []
    + Array [
    +   Object {
    +     "description": "Ensure the contrast between foreground and background colors meets WCAG 2 AA minimum contrast ratio thresholds",
    +     "help": "Elements must meet minimum color contrast ratio thresholds",
    +     "helpUrl": "https://dequeuniversity.com/rules/axe/4.14/color-contrast?application=playwright",
    +     "id": "color-contrast",
    +     "impact": "serious",
    +     "nodes": Array [
    +       Object {
    +         "all": Array [],
    +         "any": Array [
    +           Object {
    +             "data": Object {
    +               "bgColor": "#f1f5f9",
    +               "contrastRatio": 4.34,
    +               "expectedContrastRatio": "4.5:1",
    +               "fgColor": "#64748b",
    +               "fontSize": "9.0pt (12px)",
    +               "fontWeight": "normal",
    +               "messageKey": null,
    +             },
    +             "id": "color-contrast",
    +             "impact": "serious",
    +             "message": "Element has insufficient color contrast of 4.34 (foreground color: #64748b, background color: #f1f5f9, font size: 9.0pt (12px), font weight: normal). Expected contrast ratio of 4.5:1",
    +             "relatedNodes": Array [
    +               Object {
    +                 "html": "<a class=\"relative block aspect-4/3 overflow-hidden bg-surface-subtle\" href=\"/products/prod-1\">",
    +                 "target": Array [
    +                   ".relative",
    +                 ],
    +               },
    +             ],
    +           },
    +         ],
    +         "failureSummary": "Fix any of the following:
    +   Element has insufficient color contrast of 4.34 (foreground color: #64748b, background color: #f1f5f9, font size: 9.0pt (12px), font weight: normal). Expected contrast ratio of 4.5:1",
    +         "html": "<span class=\"text-xs\">No image preview</span>",
    +         "impact": "serious",
    +         "none": Array [],
    +         "target": Array [
    +           ".text-ink-subtle > span",
    +         ],
    +       },
    +     ],
    +     "tags": Array [
    +       "cat.color",
    +       "wcag2aa",
    +       "wcag143",
    +       "TTv5",
    +       "TT13.c",
    +       "EN-301-549",
    +       "EN-9.1.4.3",
    +       "ACT",
    +       "RGAAv4",
    +       "RGAA-3.2.1",
    +     ],
    +   },
    + ]

      81 |         .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      82 |         .analyze();
    > 83 |       expect(axeResults.violations).toEqual([]);
         |                                     ^
      84 |       expect(consoleErrors).toEqual([]);
      85 |     });
      86 |   }
        at /var/My/java-project/frontend/e2e/smoke.spec.ts:83:37

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/smoke-Storefront-Public-Ro-42fa9-le-errors-or-axe-violations-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/smoke-Storefront-Public-Ro-42fa9-le-errors-or-axe-violations-chromium/error-context.md

  4) [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations 

    Error: expect(received).toEqual(expected) // deep equality

    - Expected  -  1
    + Received  + 58

    - Array []
    + Array [
    +   Object {
    +     "description": "Ensure the contrast between foreground and background colors meets WCAG 2 AA minimum contrast ratio thresholds",
    +     "help": "Elements must meet minimum color contrast ratio thresholds",
    +     "helpUrl": "https://dequeuniversity.com/rules/axe/4.14/color-contrast?application=playwright",
    +     "id": "color-contrast",
    +     "impact": "serious",
    +     "nodes": Array [
    +       Object {
    +         "all": Array [],
    +         "any": Array [
    +           Object {
    +             "data": Object {
    +               "bgColor": "#f1f5f9",
    +               "contrastRatio": 4.34,
    +               "expectedContrastRatio": "4.5:1",
    +               "fgColor": "#64748b",
    +               "fontSize": "9.0pt (12px)",
    +               "fontWeight": "normal",
    +               "messageKey": null,
    +             },
    +             "id": "color-contrast",
    +             "impact": "serious",
    +             "message": "Element has insufficient color contrast of 4.34 (foreground color: #64748b, background color: #f1f5f9, font size: 9.0pt (12px), font weight: normal). Expected contrast ratio of 4.5:1",
    +             "relatedNodes": Array [
    +               Object {
    +                 "html": "<a class=\"relative block aspect-4/3 overflow-hidden bg-surface-subtle\" href=\"/products/prod-1\">",
    +                 "target": Array [
    +                   ".aspect-4\\/3",
    +                 ],
    +               },
    +             ],
    +           },
    +         ],
    +         "failureSummary": "Fix any of the following:
    +   Element has insufficient color contrast of 4.34 (foreground color: #64748b, background color: #f1f5f9, font size: 9.0pt (12px), font weight: normal). Expected contrast ratio of 4.5:1",
    +         "html": "<span class=\"text-xs\">No image preview</span>",
    +         "impact": "serious",
    +         "none": Array [],
    +         "target": Array [
    +           ".h-full.text-ink-subtle.gap-2 > span",
    +         ],
    +       },
    +     ],
    +     "tags": Array [
    +       "cat.color",
    +       "wcag2aa",
    +       "wcag143",
    +       "TTv5",
    +       "TT13.c",
    +       "EN-301-549",
    +       "EN-9.1.4.3",
    +       "ACT",
    +       "RGAAv4",
    +       "RGAA-3.2.1",
    +     ],
    +   },
    + ]

      81 |         .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      82 |         .analyze();
    > 83 |       expect(axeResults.violations).toEqual([]);
         |                                     ^
      84 |       expect(consoleErrors).toEqual([]);
      85 |     });
      86 |   }
        at /var/My/java-project/frontend/e2e/smoke.spec.ts:83:37

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/smoke-Storefront-Public-Ro-9623b-le-errors-or-axe-violations-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/smoke-Storefront-Public-Ro-9623b-le-errors-or-axe-violations-chromium/error-context.md

  5) [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations 

    Error: expect(received).toEqual(expected) // deep equality

    - Expected  -  1
    + Received  + 60

    - Array []
    + Array [
    +   Object {
    +     "description": "Ensure touch targets have sufficient size and space",
    +     "help": "All touch targets must be 24px large, or leave sufficient space",
    +     "helpUrl": "https://dequeuniversity.com/rules/axe/4.14/target-size?application=playwright",
    +     "id": "target-size",
    +     "impact": "serious",
    +     "nodes": Array [
    +       Object {
    +         "all": Array [],
    +         "any": Array [
    +           Object {
    +             "data": Object {
    +               "height": 38,
    +               "minSize": 24,
    +               "width": 16,
    +             },
    +             "id": "target-size",
    +             "impact": "serious",
    +             "message": "Target has insufficient size (16px by 38px, should be at least 24px by 24px)",
    +             "relatedNodes": Array [],
    +           },
    +           Object {
    +             "data": Object {
    +               "closestOffset": 16,
    +               "minOffset": 24,
    +             },
    +             "id": "target-offset",
    +             "impact": "serious",
    +             "message": "Target has insufficient space to its closest neighbors. Safe clickable space has a diameter of 16px instead of at least 24px.",
    +             "relatedNodes": Array [
    +               Object {
    +                 "html": "<input id=\"login-password\" formcontrolname=\"password\" autocomplete=\"current-password\" placeholder=\"Enter your password\" class=\"w-full rounded-lg bo...\" type=\"password\">",
    +                 "target": Array [
    +                   "#login-password",
    +                 ],
    +               },
    +             ],
    +           },
    +         ],
    +         "failureSummary": "Fix any of the following:
    +   Target has insufficient size (16px by 38px, should be at least 24px by 24px)
    +   Target has insufficient space to its closest neighbors. Safe clickable space has a diameter of 16px instead of at least 24px.",
    +         "html": "<button type=\"button\" class=\"absolute inset-y-0 right-2.5 flex items-center text-ink-subtle hover:text-ink\" aria-label=\"Show password\">",
    +         "impact": "serious",
    +         "none": Array [],
    +         "target": Array [
    +           ".absolute",
    +         ],
    +       },
    +     ],
    +     "tags": Array [
    +       "cat.sensory-and-visual-cues",
    +       "wcag22aa",
    +       "wcag258",
    +       "EN-301-549v4",
    +       "EN-9.2.5.8",
    +     ],
    +   },
    + ]

      81 |         .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      82 |         .analyze();
    > 83 |       expect(axeResults.violations).toEqual([]);
         |                                     ^
      84 |       expect(consoleErrors).toEqual([]);
      85 |     });
      86 |   }
        at /var/My/java-project/frontend/e2e/smoke.spec.ts:83:37

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/smoke-Storefront-Public-Ro-cbb44-le-errors-or-axe-violations-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/smoke-Storefront-Public-Ro-cbb44-le-errors-or-axe-violations-chromium/error-context.md

  6) [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations 

    Error: expect(received).toEqual(expected) // deep equality

    - Expected  -  1
    + Received  + 60

    - Array []
    + Array [
    +   Object {
    +     "description": "Ensure touch targets have sufficient size and space",
    +     "help": "All touch targets must be 24px large, or leave sufficient space",
    +     "helpUrl": "https://dequeuniversity.com/rules/axe/4.14/target-size?application=playwright",
    +     "id": "target-size",
    +     "impact": "serious",
    +     "nodes": Array [
    +       Object {
    +         "all": Array [],
    +         "any": Array [
    +           Object {
    +             "data": Object {
    +               "height": 38,
    +               "minSize": 24,
    +               "width": 16,
    +             },
    +             "id": "target-size",
    +             "impact": "serious",
    +             "message": "Target has insufficient size (16px by 38px, should be at least 24px by 24px)",
    +             "relatedNodes": Array [],
    +           },
    +           Object {
    +             "data": Object {
    +               "closestOffset": 16,
    +               "minOffset": 24,
    +             },
    +             "id": "target-offset",
    +             "impact": "serious",
    +             "message": "Target has insufficient space to its closest neighbors. Safe clickable space has a diameter of 16px instead of at least 24px.",
    +             "relatedNodes": Array [
    +               Object {
    +                 "html": "<input id=\"reg-password\" formcontrolname=\"password\" autocomplete=\"new-password\" placeholder=\"At least 8 character...\" class=\"w-full rounded-lg bo...\" type=\"password\">",
    +                 "target": Array [
    +                   "#reg-password",
    +                 ],
    +               },
    +             ],
    +           },
    +         ],
    +         "failureSummary": "Fix any of the following:
    +   Target has insufficient size (16px by 38px, should be at least 24px by 24px)
    +   Target has insufficient space to its closest neighbors. Safe clickable space has a diameter of 16px instead of at least 24px.",
    +         "html": "<button type=\"button\" class=\"absolute inset-y-0 right-2.5 flex items-center text-ink-subtle hover:text-ink\" aria-label=\"Show password\">",
    +         "impact": "serious",
    +         "none": Array [],
    +         "target": Array [
    +           ".absolute",
    +         ],
    +       },
    +     ],
    +     "tags": Array [
    +       "cat.sensory-and-visual-cues",
    +       "wcag22aa",
    +       "wcag258",
    +       "EN-301-549v4",
    +       "EN-9.2.5.8",
    +     ],
    +   },
    + ]

      81 |         .withTags(['wcag2a', 'wcag2aa', 'wcag22aa'])
      82 |         .analyze();
    > 83 |       expect(axeResults.violations).toEqual([]);
         |                                     ^
      84 |       expect(consoleErrors).toEqual([]);
      85 |     });
      86 |   }
        at /var/My/java-project/frontend/e2e/smoke.spec.ts:83:37

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/smoke-Storefront-Public-Ro-10802-le-errors-or-axe-violations-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/smoke-Storefront-Public-Ro-10802-le-errors-or-axe-violations-chromium/error-context.md

  6 failed
    [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates 
    [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders 
    [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations 
    [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations 
    [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations 
    [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations 
  1 skipped
  4 passed (40.1s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

=== Phase 8 Playwright Mocked + Live Full-Stack E2E Tests (Retry) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 81ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 28ms (unchanged)
src/app/app.routes.ts 34ms (unchanged)
src/app/app.spec.ts 20ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.guard.ts 9ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 18ms (unchanged)
src/app/core/auth/auth.interceptor.ts 20ms (unchanged)
src/app/core/auth/auth.models.ts 6ms (unchanged)
src/app/core/auth/auth.service.spec.ts 15ms (unchanged)
src/app/core/auth/auth.service.ts 21ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 10ms (unchanged)
src/app/core/http/api-error.interceptor.ts 4ms (unchanged)
src/app/core/http/api-error.models.ts 15ms (unchanged)
src/app/core/http/api-url.token.ts 4ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 7ms (unchanged)
src/app/core/http/correlation.interceptor.ts 7ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 13ms (unchanged)
src/app/features/auth/auth.routes.ts 3ms (unchanged)
src/app/features/auth/login/login.page.ts 66ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 30ms (unchanged)
src/app/features/auth/register/register.page.ts 39ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 34ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 54ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 7ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 26ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 3ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 25ms
src/app/features/catalog/data-access/catalog.api.spec.ts 10ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 16ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 87ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 45ms (unchanged)
src/app/features/checkout/checkout.models.ts 2ms (unchanged)
src/app/features/checkout/checkout.page.ts 48ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 5ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 3ms (unchanged)
src/app/features/home/home.page.ts 28ms (unchanged)
src/app/features/not-found/not-found.page.ts 4ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 10ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 19ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 4ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 55ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 33ms (unchanged)
src/app/features/orders/orders.models.ts 2ms (unchanged)
src/app/features/orders/orders.routes.ts 2ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 23ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 9ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 10ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 45ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 32ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 59ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 4ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 42ms (unchanged)
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 6ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 7ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 10ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 4ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 31ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 32ms (unchanged)
src/app/shared/models/page.model.ts 3ms (unchanged)
src/app/shared/models/status-maps.ts 16ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 3ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 3ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 5ms (unchanged)
src/app/shared/ui/button/button.component.ts 14ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 12ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 9ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 6ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 14ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 14ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 16ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 6ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 15ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 14ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 15ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 6ms (unchanged)
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 1ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 25ms (unchanged)
e2e/buyer-journey.spec.ts 17ms (unchanged)
e2e/live-backend.spec.ts 17ms
e2e/seller-journey.spec.ts 16ms
e2e/smoke.spec.ts 11ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 e2e
> playwright test


Running 11 tests using 6 workers

  -   1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services
  ✓   6 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations (7.1s)
  ✓   2 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations (7.4s)
  ✓   7 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations (7.4s)
  ✓   5 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations (7.6s)
  ✓   4 [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders (8.4s)
  ✓   8 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /access-denied cleanly without console errors or axe violations (5.1s)
  ✓  10 [chromium] › e2e/smoke.spec.ts:96:3 › Storefront Public Routes, Guards & Accessibility › mobile navigation collapses cleanly and navigates to catalogue (5.1s)
  ✓  11 [chromium] › e2e/smoke.spec.ts:113:3 › Storefront Public Routes, Guards & Accessibility › renders branded 404 page on unknown routes (5.2s)
  ✓   9 [chromium] › e2e/smoke.spec.ts:88:3 › Storefront Public Routes, Guards & Accessibility › redirects unauthenticated /account and /seller visitors to /login (6.6s)
  ✓   3 [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates (14.4s)

  1 skipped
  10 passed (23.0s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

> frontend@0.0.0 e2e:live
> LIVE_E2E=1 playwright test e2e/live-backend.spec.ts


Running 1 test using 1 worker

  ✘  1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services (2.0m)


  1) [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

    Test timeout of 120000ms exceeded.

    Error: locator.fill: Test timeout of 120000ms exceeded.
    Call log:
      - waiting for getByLabel(/^Password/i)


      23 |     await page.getByLabel(/Full name/i).fill(`Seller ${runId}`);
      24 |     await page.getByLabel(/Username/i).fill(sellerUsername);
    > 25 |     await page.getByLabel(/^Password/i).fill(password);
         |                                         ^
      26 |     await page.getByRole('button', { name: /Create account/i }).click();
      27 |
      28 |     await expect(page).toHaveURL(/\/seller$/, { timeout: 15_000 });
        at /var/My/java-project/frontend/e2e/live-backend.spec.ts:25:41

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/error-context.md

  1 failed
    [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

=== Live Full-Stack E2E (Real Backend at :8080) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 77ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 30ms (unchanged)
src/app/app.routes.ts 34ms (unchanged)
src/app/app.spec.ts 20ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.guard.ts 5ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 11ms (unchanged)
src/app/core/auth/auth.interceptor.ts 24ms (unchanged)
src/app/core/auth/auth.models.ts 8ms (unchanged)
src/app/core/auth/auth.service.spec.ts 14ms (unchanged)
src/app/core/auth/auth.service.ts 24ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 12ms (unchanged)
src/app/core/http/api-error.interceptor.ts 4ms (unchanged)
src/app/core/http/api-error.models.ts 14ms (unchanged)
src/app/core/http/api-url.token.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 5ms (unchanged)
src/app/core/http/correlation.interceptor.ts 6ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 13ms (unchanged)
src/app/features/auth/auth.routes.ts 3ms (unchanged)
src/app/features/auth/login/login.page.ts 67ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 31ms (unchanged)
src/app/features/auth/register/register.page.ts 38ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 34ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 53ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 8ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 22ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 3ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 22ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 7ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 9ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 60ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 44ms (unchanged)
src/app/features/checkout/checkout.models.ts 2ms (unchanged)
src/app/features/checkout/checkout.page.ts 48ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 5ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 3ms (unchanged)
src/app/features/home/home.page.ts 28ms (unchanged)
src/app/features/not-found/not-found.page.ts 6ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 10ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 21ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 4ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 51ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 51ms (unchanged)
src/app/features/orders/orders.models.ts 4ms (unchanged)
src/app/features/orders/orders.routes.ts 3ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 29ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 8ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 10ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 43ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 31ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 58ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 3ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 41ms (unchanged)
src/app/features/seller/seller.models.ts 3ms (unchanged)
src/app/features/seller/seller.routes.ts 3ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 6ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 10ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 3ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 30ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 16ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 8ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 4ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 4ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 3ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 4ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 3ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 6ms (unchanged)
src/app/shared/ui/button/button.component.ts 10ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 13ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 11ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 6ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 8ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 7ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 11ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 4ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 12ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 9ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 11ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 4ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 7ms (unchanged)
src/environments/environment.development.ts 3ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 2ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 26ms (unchanged)
e2e/buyer-journey.spec.ts 24ms (unchanged)
e2e/live-backend.spec.ts 22ms (unchanged)
e2e/seller-journey.spec.ts 13ms (unchanged)
e2e/smoke.spec.ts 9ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 e2e:live
> LIVE_E2E=1 playwright test e2e/live-backend.spec.ts


Running 1 test using 1 worker

  ✘  1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services (2.0m)


  1) [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

    Test timeout of 120000ms exceeded.

    Error: locator.fill: Test timeout of 120000ms exceeded.
    Call log:
      - waiting for getByLabel(/Stock Adjustment Quantity/i)


      66 |
      67 |     // 3. Initialize Inventory Stock in inventory-service
    > 68 |     await page.getByLabel(/Stock Adjustment Quantity/i).fill('20');
         |                                                         ^
      69 |     await page.getByRole('button', { name: /Update Stock/i }).click();
      70 |     await expect(page.getByText(/Inventory updated/i)).toBeVisible({ timeout: 10_000 });
      71 |
        at /var/My/java-project/frontend/e2e/live-backend.spec.ts:68:57

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/error-context.md

  1 failed
    [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

=== Live Full-Stack E2E (Real Backend at :8080, After Inventory Fallback Fix) ===

> frontend@0.0.0 e2e:live
> LIVE_E2E=1 playwright test e2e/live-backend.spec.ts


Running 1 test using 1 worker

  ✘  1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services (11.6s)


  1) [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

    Error: expect(received).toBe(expected) // Object.is equality

    Expected: 200
    Received: 500

      85 |     await page.getByRole('button', { name: /Upload to S3/i }).click();
      86 |     const uploadUrlRes = await uploadUrlPromise;
    > 87 |     expect(uploadUrlRes.status()).toBe(200);
         |                                   ^
      88 |     const uploadPayload = (await uploadUrlRes.json()) as { uploadUrl: string; s3Key: string };
      89 |     expect(uploadPayload.uploadUrl).toContain('http');
      90 |     expect(uploadPayload.s3Key).toContain(productId);
        at /var/My/java-project/frontend/e2e/live-backend.spec.ts:87:35

    attachment #1: screenshot (image/png) ──────────────────────────────────────────────────────────
    test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/test-failed-1.png
    ────────────────────────────────────────────────────────────────────────────────────────────────

    Error Context: test-results/live-backend-Live-Full-Sta-cd0b7-ow-against-running-services-chromium/error-context.md

  1 failed
    [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services 

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

=== Live Full-Stack E2E (Real Backend at :8080, Full Flow) ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 72ms (unchanged)
src/app/app.css 11ms (unchanged)
src/app/app.html 27ms (unchanged)
src/app/app.routes.ts 40ms (unchanged)
src/app/app.spec.ts 30ms (unchanged)
src/app/app.ts 3ms (unchanged)
src/app/core/auth/auth.guard.ts 5ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 14ms (unchanged)
src/app/core/auth/auth.interceptor.ts 18ms (unchanged)
src/app/core/auth/auth.models.ts 6ms (unchanged)
src/app/core/auth/auth.service.spec.ts 26ms (unchanged)
src/app/core/auth/auth.service.ts 26ms (unchanged)
src/app/core/auth/role.guard.ts 4ms (unchanged)
src/app/core/config/app-config.ts 6ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 18ms (unchanged)
src/app/core/http/api-error.interceptor.ts 5ms (unchanged)
src/app/core/http/api-error.models.ts 29ms (unchanged)
src/app/core/http/api-url.token.ts 7ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 11ms (unchanged)
src/app/core/http/correlation.interceptor.ts 13ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 22ms (unchanged)
src/app/features/auth/auth.routes.ts 5ms (unchanged)
src/app/features/auth/login/login.page.ts 86ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 31ms (unchanged)
src/app/features/auth/register/register.page.ts 41ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 37ms (unchanged)
src/app/features/cart/cart.models.ts 2ms (unchanged)
src/app/features/cart/cart.page.ts 52ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 8ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 21ms (unchanged)
src/app/features/catalog/catalog.models.ts 3ms (unchanged)
src/app/features/catalog/catalog.routes.ts 2ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 21ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 7ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 8ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 59ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 44ms (unchanged)
src/app/features/checkout/checkout.models.ts 3ms (unchanged)
src/app/features/checkout/checkout.page.ts 45ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 4ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 3ms (unchanged)
src/app/features/home/home.page.ts 29ms (unchanged)
src/app/features/not-found/not-found.page.ts 6ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 10ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 21ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 4ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 57ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 59ms (unchanged)
src/app/features/orders/orders.models.ts 6ms (unchanged)
src/app/features/orders/orders.routes.ts 5ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 53ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 24ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 30ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 110ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 66ms (unchanged)
src/app/features/seller/product-editor/seller-product-editor.page.ts 121ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 6ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 89ms (unchanged)
src/app/features/seller/seller.models.ts 6ms (unchanged)
src/app/features/seller/seller.routes.ts 7ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 13ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 26ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 8ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 68ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 32ms (unchanged)
src/app/shared/models/page.model.ts 5ms (unchanged)
src/app/shared/models/status-maps.ts 17ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 7ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 8ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 6ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 7ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 6ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 10ms (unchanged)
src/app/shared/ui/button/button.component.ts 19ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 21ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 11ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 6ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 9ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 11ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 9ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 13ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 5ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 14ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 11ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 10ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 3ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 7ms (unchanged)
src/environments/environment.development.ts 2ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 1ms (unchanged)
src/index.html 3ms (unchanged)
src/main.ts 2ms (unchanged)
src/styles.css 26ms (unchanged)
e2e/buyer-journey.spec.ts 25ms (unchanged)
e2e/live-backend.spec.ts 26ms (unchanged)
e2e/seller-journey.spec.ts 29ms (unchanged)
e2e/smoke.spec.ts 15ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 e2e:live
> LIVE_E2E=1 playwright test e2e/live-backend.spec.ts


Running 1 test using 1 worker

  ✓  1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services (26.8s)

  1 passed (34.9s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

=== Final Complete Verification Suite (Post Last Edit) ===

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names                      |  Raw size | Estimated transfer size
main-ONUGGITS.js    | main                       | 458.31 kB |                88.35 kB
styles-5ZCPGIBM.css | styles                     |  33.20 kB |                 5.84 kB

                    | Initial total              | 491.51 kB |                94.19 kB

Lazy chunk files    | Names                      |  Raw size | Estimated transfer size
chunk-CffQ6yyV.js   | -                          |  62.24 kB |                15.60 kB
chunk-BaK3thOS.js   | -                          |  51.30 kB |                10.86 kB
chunk-BndqxfgB.js   | seller-product-editor-page |  24.07 kB |                 6.74 kB
chunk-XjFgCUA-.js   | order-detail-page          |  13.40 kB |                 4.47 kB
chunk-TnEn7pRR.js   | product-list-page          |  10.64 kB |                 3.47 kB
chunk-Cajh27y9.js   | seller-products-page       |  10.62 kB |                 3.69 kB
chunk-uBvxTZRD.js   | product-detail-page        |   9.79 kB |                 3.35 kB
chunk-CvXVTwp-.js   | cart-page                  |   8.62 kB |                 2.81 kB
chunk-vevMY7lq.js   | checkout-page              |   8.26 kB |                 3.07 kB
chunk-CqK39wY0.js   | home-page                  |   7.81 kB |                 2.66 kB
chunk-AquDuhlv.js   | register-page              |   7.71 kB |                 2.59 kB
chunk-iRg0HjtV.js   | seller-orders-page         |   7.04 kB |                 2.53 kB
chunk-Cl6hw4Ld.js   | order-list-page            |   6.80 kB |                 2.55 kB
chunk-vH9-L84s.js   | oauth-callback-page        |   6.15 kB |                 2.27 kB
chunk-08EB_gZy.js   | seller-dashboard-page      |   5.55 kB |                 1.99 kB
...and 22 more lazy chunks files. Use "--verbose" to show all the files.

Application bundle generation complete. [7.663 seconds] - 2026-11-27T15:52:33.108Z

Output location: /var/My/java-project/frontend/dist/frontend


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [4.704 seconds] - 2026-11-27T15:52:39.151Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/core/auth/auth.interceptor.spec.ts (2 tests) 93ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 44ms
 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 121ms
 ✓ |frontend| src/app/features/catalog/data-access/catalog.api.spec.ts (2 tests) 43ms
 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 112ms
 ✓ |frontend| src/app/features/checkout/data-access/checkout.api.spec.ts (1 test) 12ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 29ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 19ms
 ✓ |frontend| src/app/features/orders/data-access/order-tracking-stream.service.spec.ts (1 test) 105ms
 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 36ms
 ✓ |frontend| src/app/core/auth/auth.service.spec.ts (4 tests) 209ms
 ✓ |frontend| src/app/features/cart/data-access/cart.service.spec.ts (1 test) 101ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 687ms
   ✓ App (3)
     ✓ should redirect unauthenticated buyer/seller routes to login and enforce roles 417ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 235ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 166ms
 ✓ |frontend| src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts (2 tests) 221ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 68ms

 Test Files  17 passed (17)
      Tests  33 passed (33)
   Start at  21:22:39
   Duration  28.23s (import 76%, environment 16%, setup 5%, tests 2%, transform 1%)


> frontend@0.0.0 e2e
> playwright test


Running 11 tests using 6 workers

  -   1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services
  ✓   4 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations (6.9s)
  ✓   5 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations (7.2s)
  ✓   3 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations (7.4s)
  ✓   7 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations (7.7s)
  ✓   6 [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders (8.3s)
  ✓   8 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /access-denied cleanly without console errors or axe violations (4.9s)
  ✓  10 [chromium] › e2e/smoke.spec.ts:96:3 › Storefront Public Routes, Guards & Accessibility › mobile navigation collapses cleanly and navigates to catalogue (4.9s)
  ✓  11 [chromium] › e2e/smoke.spec.ts:113:3 › Storefront Public Routes, Guards & Accessibility › renders branded 404 page on unknown routes (4.6s)
  ✓   9 [chromium] › e2e/smoke.spec.ts:88:3 › Storefront Public Routes, Guards & Accessibility › redirects unauthenticated /account and /seller visitors to /login (5.9s)
  ✓   2 [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates (14.5s)

  1 skipped
  10 passed (21.8s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

> frontend@0.0.0 e2e:live
> LIVE_E2E=1 playwright test e2e/live-backend.spec.ts


Running 1 test using 1 worker

  ✓  1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services (24.7s)

  1 passed (31.6s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m
--- git status ---
?? AGENTS2.md
?? answers.md
?? frontend/

=== Create / Verify Demo Buyer and Seller Accounts ===
Register SELLER (seller_demo): HTTP 201
Login verify SELLER (seller_demo): HTTP 200
{"accessToken":"<redacted>","refreshToken":"<redacted>","expiresInMs":900000,"user":{"id":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","username":"seller_demo","name":"Demo Seller","email":"seller.demo@example.com","userType":"SELLER"},"tokenType":"Bearer"}
Register BUYER (buyer_demo): HTTP 201
Login verify BUYER (buyer_demo): HTTP 200
{"accessToken":"<redacted>","refreshToken":"<redacted>","expiresInMs":900000,"user":{"id":"b116672b-3f45-4e85-9c6b-5b19abf41090","username":"buyer_demo","name":"Demo Buyer","email":"buyer.demo@example.com","userType":"BUYER"},"tokenType":"Bearer"}

=== Diagnose product-service S3 + Floci (localhost:4566) ===
kaushik+    5699  0.2  0.5 38952644 193056 ?     Ssl  10:08   0:03 /var/My/floci/target/floci-2.5.0-runner
kaushik+  101622  5.6  0.9 13477652 323988 ?     Sl   10:28   0:13 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=40985 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=product-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/product-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-redis/4.2.0/spring-boot-starter-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-redis/4.2.0/spring-boot-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/io/lettuce/lettuce-core/7.8.0.RELEASE/lettuce-core-7.8.0.RELEASE.jar:/home/kaushik-samanta/.m2/repository/redis/clients/authentication/redis-authx-core/0.1.1-beta2/redis-authx-core-0.1.1-beta2.jar:/home/kaushik-samanta/.m2/repository/io/projectreactor/reactor-core/3.9.0/reactor-core-3.9.0.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-resolver-dns/4.2.20.Final/netty-resolver-dns-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-dns/4.2.20.Final/netty-codec-dns-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-redis/4.2.0/spring-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-keyvalue/4.2.0/spring-data-keyvalue-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-oxm/7.1.0/spring-oxm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-netty/4.2.0/spring-boot-netty-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-cache/4.2.0/spring-boot-starter-cache-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-cache/4.2.0/spring-boot-cache-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context-support/7.1.0/spring-context-support-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/s3/2.30.30/s3-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-xml-protocol/2.30.30/aws-xml-protocol-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-query-protocol/2.30.30/aws-query-protocol-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/protocol-core/2.30.30/protocol-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/arns/2.30.30/arns-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/profiles/2.30.30/profiles-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/crt-core/2.30.30/crt-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth/2.30.30/http-auth-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/identity-spi/2.30.30/identity-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-spi/2.30.30/http-auth-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/reactivestreams/reactive-streams/1.0.4/reactive-streams-1.0.4.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-aws/2.30.30/http-auth-aws-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/checksums/2.30.30/checksums-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/checksums-spi/2.30.30/checksums-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/retries-spi/2.30.30/retries-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/sdk-core/2.30.30/sdk-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/retries/2.30.30/retries-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/auth/2.30.30/auth-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-aws-eventstream/2.30.30/http-auth-aws-eventstream-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/eventstream/eventstream/1.0.1/eventstream-1.0.1.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-client-spi/2.30.30/http-client-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/regions/2.30.30/regions-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/annotations/2.30.30/annotations-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/utils/2.30.30/utils-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-core/2.30.30/aws-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/metrics-spi/2.30.30/metrics-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/json-utils/2.30.30/json-utils-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/third-party-jackson-core/2.30.30/third-party-jackson-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/endpoints-spi/2.30.30/endpoints-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/apache-client/2.30.30/apache-client-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/apache/httpcomponents/httpclient/4.5.13/httpclient-4.5.13.jar:/home/kaushik-samanta/.m2/repository/org/apache/httpcomponents/httpcore/4.4.16/httpcore-4.4.16.jar:/home/kaushik-samanta/.m2/repository/commons-codec/commons-codec/1.22.1/commons-codec-1.22.1.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/netty-nio-client/2.30.30/netty-nio-client-2.30.30.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-http/4.2.20.Final/netty-codec-http-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-base/4.2.20.Final/netty-codec-base-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-compression/4.2.20.Final/netty-codec-compression-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-http2/4.2.20.Final/netty-codec-http2-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec/4.2.20.Final/netty-codec-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-protobuf/4.2.20.Final/netty-codec-protobuf-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-marshalling/4.2.20.Final/netty-codec-marshalling-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport/4.2.20.Final/netty-transport-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-common/4.2.20.Final/netty-common-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-buffer/4.2.20.Final/netty-buffer-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-handler/4.2.20.Final/netty-handler-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport-native-unix-common/4.2.20.Final/netty-transport-native-unix-common-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport-classes-epoll/4.2.20.Final/netty-transport-classes-epoll-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-resolver/4.2.20.Final/netty-resolver-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.product.ProductServiceApplication
--- Check product-service direct upload-url response ---
HTTP/1.1 500 
Content-Type: application/json
Transfer-Encoding: chunked
Date: Sat, 28 Nov 2026 05:02:53 GMT
Connection: close

{"timestamp":"2026-11-28T05:02:53.910Z","status":500,"error":"Internal Server Error","path":"/api/seller/products/00000000-0000-0000-0000-000000000001/images/upload-url"}
--- Check floci endpoint at localhost:4566 ---
HTTP/1.1 200 OK
content-length: 469
Content-Type: application/xml
Date: Sat, 28 Nov 2026 05:02:53 GMT
x-amz-id-2: dc13eebc-6735-42ac-9fd1-49382560b83f
x-amz-request-id: dc13eebc-6735-42ac-9fd1-49382560b83f
x-amzn-RequestId: dc13eebc-6735-42ac-9fd1-49382560b83f

<?xml version="1.0" encoding="UTF-8"?><ListAllMyBucketsResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Owner><ID>f7b11509f4d675c3c44f0dd37ca830bb02e8cfa58f04c46283c4bfcbdce1ff45</ID><DisplayName>floci</DisplayName></Owner><Buckets><Bucket><Name>ecommerce-dev-product-images</Name><CreationDate>2026-11-28T04:51:00Z</CreationDate></Bucket><Bucket><Name>my-bucket</Name><CreationDate>2026-11-26T13:51:24Z</CreationDate></Bucket></Buckets></ListAllMyBucketsResult>
=== Deep S3 + Floci Upload Flow Diagnostic ===
(no AWS_ env vars set on product-service PID 101622)
--- Log in as seller_demo ---
Got token length: 435
Using category: 7715faed-c5b3-4b5d-b658-64ce51d1b055
Created diag product: d747f957-17c1-4d20-b9b2-d1d4384c1f57
--- 1. Request pre-signed upload-url ---
HTTP/1.1 500 
date: Sat, 28 Nov 2026 05:03:16 GMT
Content-Type: application/json
Transfer-Encoding: chunked
Connection: close

{"timestamp":"2026-11-28T05:03:16.623Z","status":500,"error":"Internal Server Error","path":"/api/seller/products/d747f957-17c1-4d20-b9b2-d1d4384c1f57/images/upload-url"}

=== Check AWS profile files & Floci bucket/CORS behavior ===
total 12
drwxrwxr-x  3 kaushik-samanta kaushik-samanta   50 Nov 24 15:42 .
drwxr-x--- 47 kaushik-samanta kaushik-samanta 4096 Nov 28 10:31 ..
drwxrwxr-x  3 kaushik-samanta kaushik-samanta   19 Nov 15 11:41 cli
-rw-------  1 kaushik-samanta kaushik-samanta  362 Nov 24 16:02 config
-rw-------  1 kaushik-samanta kaushik-samanta  388 Nov 24 16:02 credentials
HTTP/1.1 403 Forbidden
content-length: 130
Content-Type: application/xml
Date: Sat, 28 Nov 2026 05:03:28 GMT
x-amz-id-2: d3f47c87-51b0-4e18-a2f6-bb3d509b81da
x-amz-request-id: d3f47c87-51b0-4e18-a2f6-bb3d509b81da
x-amzn-RequestId: d3f47c87-51b0-4e18-a2f6-bb3d509b81da

<?xml version="1.0" encoding="UTF-8"?><Error><Code>CORSResponse</Code><Message>This CORS request is not allowed.</Message></Error>
HTTP/1.1 403 Forbidden
content-length: 219
Content-Type: application/xml
Date: Sat, 28 Nov 2026 05:03:28 GMT
x-amz-id-2: a68976de-cfa8-4e15-8661-e556ccb13419
x-amz-request-id: a68976de-cfa8-4e15-8661-e556ccb13419
x-amzn-RequestId: a68976de-cfa8-4e15-8661-e556ccb13419

<?xml version="1.0" encoding="UTF-8"?><Error><Code>AccessDenied</Code><Message>Access Denied</Message><Resource>/ecommerce-dev-product-images</Resource><RequestId>8208bcf3-f048-4332-98b0-f9ed0f83bedd</RequestId></Error>
=== Check AWS profile names & Floci bucket CORS ===
/home/kaushik-samanta/.aws/config:1:[profile acct1]
/home/kaushik-samanta/.aws/config:4:[profile acct2]
/home/kaushik-samanta/.aws/config:7:[profile acct3]
/home/kaushik-samanta/.aws/config:10:[profile acct1-s3]
/home/kaushik-samanta/.aws/config:13:[profile test]
/home/kaushik-samanta/.aws/credentials:1:[acct1]
/home/kaushik-samanta/.aws/credentials:4:[acct2]
/home/kaushik-samanta/.aws/credentials:7:[acct3]
/home/kaushik-samanta/.aws/credentials:10:[acct1-s3]
/home/kaushik-samanta/.aws/credentials:13:[test]

aws: [ERROR]: An error occurred (NoSuchCORSConfiguration) when calling the GetBucketCors operation: The CORS configuration does not exist
{
    "Buckets": [
        {
            "Name": "ecommerce-dev-product-images",
            "CreationDate": "2026-11-28T04:51:00+00:00"
        },
        {
            "Name": "my-bucket",
            "CreationDate": "2026-11-26T13:51:24+00:00"
        }
    ],
    "Owner": {
        "DisplayName": "floci",
        "ID": "f7b11509f4d675c3c44f0dd37ca830bb02e8cfa58f04c46283c4bfcbdce1ff45"
    },
    "Prefix": null
}

=== Configure and verify Floci CORS on ecommerce-dev-product-images ===
--- Verify OPTIONS preflight for Origin: http://localhost:4200 ---
HTTP/1.1 200 OK
Access-Control-Allow-Credentials: true
Access-Control-Allow-Headers: *
Access-Control-Allow-Methods: GET, PUT, POST, HEAD
Access-Control-Allow-Origin: http://localhost:4200
Access-Control-Expose-Headers: ETag
Access-Control-Max-Age: 3600
Date: Sat, 28 Nov 2026 05:04:02 GMT
x-amz-id-2: 22751ddf-5ab8-4420-94e3-e9e09039ea99
x-amz-request-id: 22751ddf-5ab8-4420-94e3-e9e09039ea99
x-amzn-RequestId: 22751ddf-5ab8-4420-94e3-e9e09039ea99
content-length: 0


=== Verify product-service after application.yml bucket update ===
[INFO] Scanning for projects...
[INFO] Loaded 24665 auto-discovered prefixes for remote repository central (prefixes-central.txt)
[INFO] 
[INFO] -------------------< com.ecommerce:product-service >--------------------
[INFO] Building product-service 0.0.1-SNAPSHOT
[INFO]   from pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] Loaded 64 auto-discovered prefixes for remote repository apache.snapshots (prefixes-apache.snapshots.txt)
[INFO] Loaded 24665 auto-discovered prefixes for remote repository maven-central (prefixes-maven-central.txt)
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to flyway-community-db-support (https://maven.pkg.github.com/flyway/flyway-community-db-support): HTTP Status: 401
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to MavenFeed (https://red-gate.pkgs.visualstudio.com/MavenFeed/_packaging/MavenFeed/maven/v1/): HTTP Status: 401
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ product-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ product-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ product-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/product-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ product-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ product-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.product.config.S3ConfigTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.086 s -- in com.ecommerce.product.config.S3ConfigTest
[INFO] Running com.ecommerce.product.service.ProductServiceTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.999 s -- in com.ecommerce.product.service.ProductServiceTest
[INFO] Running com.ecommerce.product.service.S3ImageServiceTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.399 s -- in com.ecommerce.product.service.S3ImageServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  16.858 s
[INFO] Finished at: 2026-11-28T10:36:53+05:30
[INFO] ------------------------------------------------------------------------

=== Reproduce GET /api/seller/orders 500 ===
Direct gateway /api/seller/orders response:
HTTP/1.1 500 
date: Sat, 28 Nov 2026 10:17:21 GMT
Content-Type: application/json
Transfer-Encoding: chunked
Connection: close

{"timestamp":"2026-11-28T10:17:21.426Z","status":500,"error":"Internal Server Error","path":"/api/seller/orders"}
Direct order-service :8085 /api/seller/orders response:
HTTP/1.1 500 
Content-Type: application/json
Transfer-Encoding: chunked
Date: Sat, 28 Nov 2026 10:17:21 GMT
Connection: close

{"timestamp":"2026-11-28T10:17:21.445Z","status":500,"error":"Internal Server Error","path":"/api/seller/orders"}
Count rows in seller_fulfillments if docker/psql accessible:
HTTP/1.1 200 
Content-Type: application/json
Transfer-Encoding: chunked
Date: Sat, 28 Nov 2026 10:17:21 GMT

[]
=== Verify order-service SellerFulfillmentResponse DTO Fix ===
[INFO] Scanning for projects...
[INFO] Loaded 24665 auto-discovered prefixes for remote repository central (prefixes-central.txt)
[INFO] 
[INFO] --------------------< com.ecommerce:order-service >---------------------
[INFO] Building order-service 0.0.1-SNAPSHOT
[INFO]   from pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] Loaded 64 auto-discovered prefixes for remote repository apache.snapshots (prefixes-apache.snapshots.txt)
[INFO] Loaded 24665 auto-discovered prefixes for remote repository maven-central (prefixes-maven-central.txt)
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to flyway-community-db-support (https://maven.pkg.github.com/flyway/flyway-community-db-support): HTTP Status: 401
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to MavenFeed (https://red-gate.pkgs.visualstudio.com/MavenFeed/_packaging/MavenFeed/maven/v1/): HTTP Status: 401
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ order-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ order-service ---
[INFO] Recompiling the module because of changed source code.
[INFO] Compiling 27 source files with javac [debug parameters release 25] to target/classes
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ order-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/order-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ order-service ---
[INFO] Recompiling the module because of changed dependency.
[INFO] Compiling 3 source files with javac [debug parameters release 25] to target/test-classes
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ order-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.order.service.OrderSagaOrchestratorTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
15:48:53.968 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentFailed for order: 987d11fa-15e1-4bb7-a64d-932978154738, reason: Card declined
15:48:54.051 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryRejected for order: f25958cd-50d7-4362-9752-d0ecec1ed288, reason: Insufficient stock
15:48:54.061 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryReserved for order: 1b7676da-423a-4600-a71f-1a55e2358dd5
15:48:54.077 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentCompleted for order: be974526-bb43-4ed5-8233-ac565c34d583, amount: 150.00
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.964 s -- in com.ecommerce.order.service.OrderSagaOrchestratorTest
[INFO] Running com.ecommerce.order.service.OrderServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.128 s -- in com.ecommerce.order.service.OrderServiceTest
[INFO] Running com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.033 s -- in com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 8, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  6.699 s
[INFO] Finished at: 2026-11-28T15:48:54+05:30
[INFO] ------------------------------------------------------------------------

=== Answers.md Section Index (3723 lines) ===
1154:=== Phase 2-8 Quality Gates (format, lint, typecheck, production build) ===
1703:=== Phase 2-8 Verification Gates (After Fixes) ===
1860:=== Phase 2-8 Final Quality Gates (Lazy Layouts) ===
2014:=== Live Backend Health Check ===
2043:=== Phase 8 Vitest Unit & Integration Tests ===
2094:=== Phase 8 Vitest Unit & Integration Tests (Run) ===
2215:=== Phase 8 Vitest Unit & Integration Tests (Retry) ===
2272:=== Phase 8 Vitest Unit & Integration Tests (All Fixed) ===
2310:=== Phase 8 Playwright Mocked + Live Full-Stack E2E Tests ===
2848:=== Phase 8 Playwright Mocked + Live Full-Stack E2E Tests (Retry) ===
3032:=== Live Full-Stack E2E (Real Backend at :8080) ===
3182:=== Live Full-Stack E2E (Real Backend at :8080, After Inventory Fallback Fix) ===
3223:=== Live Full-Stack E2E (Real Backend at :8080, Full Flow) ===
3347:=== Final Complete Verification Suite (Post Last Edit) ===
3478:=== Create / Verify Demo Buyer and Seller Accounts ===
3486:=== Diagnose product-service S3 + Floci (localhost:4566) ===
3507:=== Deep S3 + Floci Upload Flow Diagnostic ===
3522:=== Check AWS profile files & Floci bucket/CORS behavior ===
3547:=== Check AWS profile names & Floci bucket CORS ===
3578:=== Configure and verify Floci CORS on ecommerce-dev-product-images ===
3594:=== Verify product-service after application.yml bucket update ===
3644:=== Reproduce GET /api/seller/orders 500 ===
3668:=== Verify order-service SellerFulfillmentResponse DTO Fix ===
3724:=== Answers.md Section Index (3723 lines) ===

---

### Summary Log (2026-11-28)

1. **Dummy Demo Credentials Created & Verified (`identity-service` via `:8080`)**:
   - Seller: username `seller_demo`, password `Password123!`, userType `SELLER`, ID `f2bd350f-7b8c-4896-b8a3-cee10d6331ad`
   - Buyer: username `buyer_demo`, password `Password123!`, userType `BUYER`, ID `b116672b-3f45-4e85-9c6b-5b19abf41090`
2. **Floci S3 Upload Investigation & Fixes**:
   - Configured bucket CORS on Floci (`http://localhost:4566/ecommerce-dev-product-images`) allowing `GET`, `PUT`, `POST`, `HEAD` from `http://localhost:4200` and `http://127.0.0.1:4200`; verified `OPTIONS` preflight returns `HTTP 200 OK`.
   - Updated `product-service/src/main/resources/application.yml` lines 39–40 default bucket to `ecommerce-dev-product-images` (`mvn -pl product-service test`: 7 passed, 0 failed).
   - Did not commit `AWS_ACCESS_KEY_ID=test` / `AWS_SECRET_ACCESS_KEY=test` in `application.yml` per `AGENTS.md` §2 Rule 5 & §7 (`S3Config` uses `DefaultCredentialsProvider`, which ignores YAML keys; credentials belong in `~/.aws/credentials` or STS Run Configuration environment variables).
3. **Database & Redis Connection Reference**:
   - PostgreSQL (`localhost:5432`, user `postgres` / password `postgres` via `SPRING_DATASOURCE_*`): `identity_db`, `product_db`, `order_db`, `inventory_db`, `payment_db`, `notification_db`; CDC role `cdc_user` / `cdc_password` on `ecommerce`.
   - Redis (`localhost:6379`, no password by default): `cart-service` and `product-service` cache.
4. **Fix for `GET /api/seller/orders` HTTP `500` (`order-service`)**:
   - Root cause: `SellerFulfillmentController` returned raw `SellerFulfillmentEntity` objects with `FetchType.LAZY` associations under `spring.jpa.open-in-view: false`.
   - Added `SellerFulfillmentResponse.java`, added `@EntityGraph` in `SellerFulfillmentRepository.java`, updated `SellerFulfillmentController.java` with `@Transactional(readOnly = true)` DTO mapping, and added `SellerFulfillmentControllerTest.java` (`mvn -pl order-service test`: 8 passed, 0 failed).
   - Pending runtime step: restart `order-service` (and `product-service` with AWS credentials) in Eclipse STS.

=== Diagnose Order PENDING State & CDC / Debezium Pipeline ===
--- buyer_demo GET /api/orders ---
[{"id":"c1440a05-7a7c-49ec-bc4e-39130f82027f","buyerId":"b116672b-3f45-4e85-9c6b-5b19abf41090","totalAmount":8.00,"status":"PENDING","idempotencyKey":"599900d1-17e4-4369-9133-3ed8e8a43046","items":[{"id":"153f0228-8275-4f02-88b9-565ae8b28642","productId":"2434b3bb-101e-452e-9121-aa68011f4931","sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","productName":"roti","unitPrice":4.00,"quantity":2}],"fulfillments":[{"id":"91debd1e-89f9-49ea-81b9-04a078fd63ea","sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","status":"PENDING"}],"createdAt":"2026-11-28T08:21:42.867986Z"},{"id":"3084e624-0d68-4cc1-a69e-28891b3fca32","buyerId":"b116672b-3f45-4e85-9c6b-5b19abf41090","totalAmount":449.97,"status":"PENDING","idempotencyKey":"7c49811b-b9fe-4d07-9d05-9b334b81e082","items":[{"id":"e108a817-acf4-4853-ac9a-48d39667b238","productId":"e30b68f5-7ae4-4b49-ab3a-f8b20e65c7ee","sellerId":"94715daf-7161-4e4c-bcbd-b1733ef56a0c","productName":"Live Keyboard 1795794698992","unitPrice":149.99,"quantity":3}],"fulfillments":[{"id":"b9a1a9ce-a46c-4861-8f11-d22dd57a72e7","sellerId":"94715daf-7161-4e4c-bcbd-b1733ef56a0c","status":"PENDING"}],"createdAt":"2026-11-27T15:59:53.618073Z"}]
--- GET /api/orders/c1440a05-7a7c-49ec-bc4e-39130f82027f/tracking ---
{"orderId":"c1440a05-7a7c-49ec-bc4e-39130f82027f","currentStatus":"PENDING","timeline":[{"fromStatus":null,"toStatus":"PENDING","reason":"Order created by checkout request","timestamp":"2026-11-28T08:21:42.896267Z"}]}
--- Debezium Kafka Connect (:8083/connectors) ---
HTTP/1.1 200 OK
Date: Sat, 28 Nov 2026 10:27:59 GMT
Content-Type: application/json
Content-Length: 216
Server: Jetty(9.4.53.v20231009)

{"order-outbox-connector":{"status":{"name":"order-outbox-connector","connector":{"state":"RUNNING","worker_id":"172.18.0.5:8083"},"tasks":[{"id":0,"state":"RUNNING","worker_id":"172.18.0.5:8083"}],"type":"source"}}}
--- Docker containers ---
NAMES                     STATUS                 PORTS
ecommerce-kafka-ui        Up 6 hours             0.0.0.0:8090->8080/tcp, [::]:8090->8080/tcp
ecommerce-kafka-connect   Up 6 hours (healthy)   8778/tcp, 0.0.0.0:8083->8083/tcp, [::]:8083->8083/tcp, 9092/tcp
ecommerce-postgres        Up 6 hours (healthy)   0.0.0.0:5432->5432/tcp, [::]:5432->5432/tcp
ecommerce-redis           Up 6 hours (healthy)   0.0.0.0:6379->6379/tcp, [::]:6379->6379/tcp
ecommerce-kafka           Up 6 hours (healthy)   9092/tcp, 0.0.0.0:9094->9094/tcp, [::]:9094->9094/tcp
--- Debezium config files ---
total 8
drwxr-xr-x 2 kaushik-samanta kaushik-samanta   71 Nov 26 17:14 .
drwxr-xr-x 4 kaushik-samanta kaushik-samanta  121 Nov 26 17:15 ..
-rw-r--r-- 1 kaushik-samanta kaushik-samanta 1121 Nov 26 17:57 order-outbox-connector.json
-rwxr-xr-x 1 kaushik-samanta kaushik-samanta  732 Nov 26 17:14 register-connectors.sh

=== Trace Order Saga Topics, Outbox Rows & Consumers ===
{"connector.class":"io.debezium.connector.postgresql.PostgresConnector","publication.autocreate.mode":"disabled","database.user":"cdc_user","database.dbname":"ecommerce","transforms.outbox.type":"io.debezium.transforms.outbox.EventRouter","slot.name":"order_outbox_slot","tasks.max":"1","transforms.outbox.table.fields.additional.placement":"type:header:eventType","publication.name":"dbz_publication","transforms":"outbox","database.server.name":"ecommerce_pg","plugin.name":"pgoutput","database.port":"5432","tombstones.on.delete":"false","topic.prefix":"order_service","database.hostname":"postgres","transforms.outbox.route.topic.replacement":"commerce.outbox.${routedByValue}","database.password":"cdc_password","value.converter.schemas.enable":"false","name":"order-outbox-connector","table.include.list":"public.outbox_events","value.converter":"org.apache.kafka.connect.json.JsonConverter","key.converter":"org.apache.kafka.connect.storage.StringConverter"}
--- Kafka topics ---
__consumer_offsets
commerce.outbox.inventory
commerce.outbox.order
commerce.outbox.order.DLT
commerce.outbox.payment
commerce.payment.requests
my_connect_configs
my_connect_offsets
my_connect_statuses
--- Postgres outbox counts & order/inventory/payment rows ---
                  id                  | aggregatetype |             aggregateid              |     type     |          created_at           
--------------------------------------+---------------+--------------------------------------+--------------+-------------------------------
 d16045c8-85c4-4e46-a154-53c5e8606635 | order         | c1440a05-7a7c-49ec-bc4e-39130f82027f | OrderCreated | 2026-11-28 08:21:42.900629+00
 3dceadc8-ebc2-4de9-bc8d-39391e8e78fd | order         | 3084e624-0d68-4cc1-a69e-28891b3fca32 | OrderCreated | 2026-11-27 15:59:53.633665+00
 a6d3d095-08e3-450d-a24d-7fcd38ef303f | order         | 40e3c578-6bf0-4b9c-9871-ca9fbf68e6bc | OrderCreated | 2026-11-27 15:54:02.097763+00
 fdad9768-5afd-4a6b-82e5-2009827c9e66 | order         | e3dd6834-4064-407a-a83d-c5c65d2ce3ee | OrderCreated | 2026-11-27 15:52:05.123973+00
 26ad401f-2005-45c8-9a24-ed422e0a8d05 | order         | 1c88eacb-54fb-45eb-a142-060b3ea29fe3 | OrderCreated | 2026-11-27 11:40:35.961133+00
(5 rows)

                  id                  |         current_state         |          updated_at           
--------------------------------------+-------------------------------+-------------------------------
 65b6d697-1d61-4cb2-b89e-609148f26647 | PENDING_INVENTORY_RESERVATION | 2026-11-28 08:21:42.893593+00
 d7d344de-a404-468b-a699-706fe2e41cee | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:59:53.628164+00
 edbec131-d4de-4082-8f5f-8e3bfa99498b | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:54:02.091497+00
 31a59c62-6e2a-4cb7-b2a2-7fabbdb541eb | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:52:05.073636+00
 4efb32cb-6348-4ea3-b863-5e74d91d79b0 | PENDING_INVENTORY_RESERVATION | 2026-11-27 11:40:35.945073+00
(5 rows)

 id | aggregatetype | aggregateid | type | created_at 
----+---------------+-------------+------+------------
(0 rows)

 id | aggregatetype | aggregateid | type | created_at 
----+---------------+-------------+------+------------
(0 rows)

     slot_name     | active | database  
-------------------+--------+-----------
 order_outbox_slot | t      | ecommerce
(1 row)


=== Check Payment & Inventory Saga Listeners ===
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/config/KafkaConsumerConfig.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/consumer/PaymentRequestedEventListener.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/PaymentAttemptEntity.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/PaymentRefundEntity.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/PaymentStatus.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/PaymentWebhookEntity.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/ProcessedEventEntity.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/PaymentServiceApplication.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/provider/PaymentGatewayProvider.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/provider/SandboxPaymentGatewayProvider.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/repository/OutboxEventRepository.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/repository/PaymentAttemptRepository.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/repository/PaymentRefundRepository.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/repository/PaymentWebhookRepository.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/repository/ProcessedEventRepository.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/security/WebhookSignatureVerifier.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/service/PaymentServiceImpl.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/service/PaymentService.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/web/dto/PaymentRequest.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/web/dto/PaymentResponse.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/web/dto/RefundRequest.java
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/web/PaymentController.java
/var/My/java-project/payment-service/src/test/java/com/ecommerce/payment/security/WebhookSignatureVerifierTest.java
/var/My/java-project/payment-service/src/test/java/com/ecommerce/payment/service/PaymentServiceTest.java
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/consumer/OrderCreatedEventListener.java:38:    @KafkaListener(topics = "${KAFKA_ORDER_TOPIC:commerce.outbox.order}", groupId = "inventory-service-group")
/var/My/java-project/notification-service/src/main/java/com/ecommerce/notification/consumer/OrderNotificationEventListener.java:40:            "${KAFKA_ORDER_TOPIC:commerce.outbox.order}",
/var/My/java-project/notification-service/src/main/java/com/ecommerce/notification/consumer/OrderNotificationEventListener.java:41:            "${KAFKA_PAYMENT_TOPIC:commerce.outbox.payment}"
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/consumer/OrderSagaEventListener.java:29:            "${KAFKA_INVENTORY_TOPIC:commerce.outbox.inventory}",
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/consumer/OrderSagaEventListener.java:30:            "${KAFKA_PAYMENT_TOPIC:commerce.outbox.payment}"
/var/My/java-project/infra/docker/debezium/order-outbox-connector.json:22:    "transforms.outbox.route.topic.replacement": "commerce.outbox.${routedByValue}",
/var/My/java-project/infra/docker/smoke-test-cdc.sh:83:# 6. Consume from Kafka topic 'commerce.outbox.order'
/var/My/java-project/infra/docker/smoke-test-cdc.sh:84:echo "==> Step 6: Verifying event arrived in Kafka topic 'commerce.outbox.order'..."
/var/My/java-project/infra/docker/smoke-test-cdc.sh:87:  --topic commerce.outbox.order \
/var/My/java-project/infra/docker/smoke-test-cdc.sh:137:  --topic commerce.outbox.order \

=== Check Publications & Outbox Permissions in Service DBs ===
--- order_db publications ---
 pubname 
---------
(0 rows)

--- inventory_db publications ---
 pubname 
---------
(0 rows)

--- payment_db publications ---
 pubname 
---------
(0 rows)

--- payment_attempts table ---
 id | order_id | status | amount | created_at 
----+----------+--------+--------+------------
(0 rows)

--- inventory_reservations table ---
 id | order_id | status | created_at 
----+----------+--------+------------
(0 rows)


### Summary Log: Why Orders Stay `PENDING` & How Fulfillment Works

- **Verified DB & Kafka state**: `buyer_demo` order `c1440a05-7a7c-49ec-bc4e-39130f82027f` (`PENDING`) has an `OrderCreated` row in `order_db.outbox_events` and Saga state `PENDING_INVENTORY_RESERVATION`, while `inventory_db.inventory_reservations` and `payment_db.payment_attempts` both have `0` rows.
- **Root causes keeping orders in `PENDING`**:
  1. `infra/docker/debezium/order-outbox-connector.json` connects to `database.dbname = "ecommerce"`, whereas `order-service`, `inventory-service`, and `payment-service` write to `order_db`, `inventory_db`, and `payment_db` (all 3 have 0 rows in `pg_publication` and no registered Debezium connectors on `:8083`).
  2. Debezium `EventRouter` routes to `commerce.outbox.${routedByValue}` (using `aggregatetype`), whereas `InventoryServiceImpl`, `OrderSagaOrchestrator`, and `PaymentServiceImpl` write `aggregatetype = "Order"` while consumers listen on `commerce.outbox.inventory`, `commerce.payment.requests`, and `commerce.outbox.payment`.
- **How seller fulfillment currently works**:
  - Checkout submits the order asynchronously (`POST /api/orders`), and the Saga calls `payment-service` after `InventoryReserved`.
  - Even once `onPaymentCompleted` confirms `OrderEntity` (`CONFIRMED`), `SellerFulfillmentController` currently only has `GET /api/seller/orders` and `GET /api/seller/fulfillments/{fulfillmentId}` — no seller endpoint exists yet to advance fulfillment status (`PENDING` → `PROCESSING` → `SHIPPED` → `DELIVERED`).

=== Inspect Flyway migrations and Event contracts ===
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/DomainEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/FulfillmentAcceptedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/FulfillmentShippedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/InventoryRejectedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/InventoryReleasedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/InventoryReleaseRequestedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/InventoryReservedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/OrderCancelledEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/OrderConfirmedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/OrderCreatedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/PaymentCompletedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/PaymentFailedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/PaymentRequestedEvent.java
/var/My/java-project/common-events/src/main/java/com/ecommerce/events/ProductCreatedEvent.java
/var/My/java-project/inventory-service/src/main/resources/application.yml
/var/My/java-project/inventory-service/src/main/resources/db/migration/V1__create_inventory_schema.sql
/var/My/java-project/notification-service/src/main/resources/application.yml
/var/My/java-project/notification-service/src/main/resources/db/migration/V1__create_notification_schema.sql
/var/My/java-project/order-service/src/main/resources/application.yml
/var/My/java-project/order-service/src/main/resources/db/migration/V1__create_order_schema.sql
/var/My/java-project/payment-service/src/main/resources/application.yml
/var/My/java-project/payment-service/src/main/resources/db/migration/V1__create_payment_schema.sql

=== Check InventoryReleaseRequested listener & Outbox tests ===
/var/My/java-project/inventory-service/src/main/resources/db/migration/V1__create_inventory_schema.sql:37:    aggregatetype VARCHAR(255) NOT NULL,
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/domain/OutboxEventEntity.java:16:    @Column(name = "aggregatetype", nullable = false)
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/domain/OutboxEventEntity.java:17:    private String aggregateType;
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/domain/OutboxEventEntity.java:35:    public OutboxEventEntity(UUID id, String aggregateType, String aggregateId, String type, String payload, Instant createdAt) {
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/domain/OutboxEventEntity.java:37:        this.aggregateType = aggregateType;
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/domain/OutboxEventEntity.java:49:        return aggregateType;
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/service/InventoryServiceImpl.java:5:import com.ecommerce.events.InventoryReleaseRequestedEvent;
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/service/InventoryServiceImpl.java:245:    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
/var/My/java-project/inventory-service/src/main/java/com/ecommerce/inventory/service/InventoryServiceImpl.java:250:                    aggregateType,
/var/My/java-project/order-service/src/main/resources/db/migration/V1__create_order_schema.sql:78:    aggregatetype   VARCHAR(255) NOT NULL,
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:17:    private String aggregatetype;
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:35:    public OutboxEventEntity(UUID id, String aggregatetype, String aggregateid, String type, String payload) {
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:37:        this.aggregatetype = aggregatetype;
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:63:        return aggregatetype;
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:66:    public void setAggregatetype(String aggregatetype) {
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/domain/OutboxEventEntity.java:67:        this.aggregatetype = aggregatetype;
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/service/OrderSagaOrchestrator.java:175:     * Issue idempotent InventoryReleaseRequested event to free reserved stock.
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/service/OrderSagaOrchestrator.java:204:        InventoryReleaseRequestedEvent releaseRequest = new InventoryReleaseRequestedEvent(
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/service/OrderSagaOrchestrator.java:206:                "InventoryReleaseRequested",
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/service/OrderSagaOrchestrator.java:219:    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
/var/My/java-project/order-service/src/main/java/com/ecommerce/order/service/OrderSagaOrchestrator.java:224:                    aggregateType,
/var/My/java-project/order-service/src/test/java/com/ecommerce/order/service/OrderSagaOrchestratorTest.java:148:    @DisplayName("PaymentFailed should compensate: cancel order, update saga to COMPENSATING, and emit InventoryReleaseRequested")
/var/My/java-project/order-service/src/test/java/com/ecommerce/order/service/OrderSagaOrchestratorTest.java:172:        assertEquals("InventoryReleaseRequested", outboxCaptor.getValue().getType());
/var/My/java-project/payment-service/src/main/resources/db/migration/V1__create_payment_schema.sql:46:    aggregatetype VARCHAR(255) NOT NULL,
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java:16:    @Column(name = "aggregatetype", nullable = false)
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java:17:    private String aggregateType;
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java:35:    public OutboxEventEntity(UUID id, String aggregateType, String aggregateId, String type, String payload, Instant createdAt) {
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java:37:        this.aggregateType = aggregateType;
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/domain/OutboxEventEntity.java:49:        return aggregateType;
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/service/PaymentServiceImpl.java:304:    private void saveOutbox(DomainEvent event, String aggregateId, String aggregateType) {
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/service/PaymentServiceImpl.java:309:                    aggregateType,
/var/My/java-project/payment-service/src/main/java/com/ecommerce/payment/consumer/PaymentRequestedEventListener.java:36:    @KafkaListener(topics = "${KAFKA_PAYMENT_REQUEST_TOPIC:commerce.payment.requests}", groupId = "payment-service-group")

=== Inspect Actual Debezium EventRouter Message Format in Kafka ===
id:6ee31910-9976-4767-acd6-9fd7ccbce5a5,eventType:OrderCreated	21560351-b3d3-4934-8e51-920ee6c99d36	"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
id:c4bada73-bd70-4a26-aa1f-f7fbbbb87c06,eventType:OrderCreated	5ba52d22-c548-48ce-8d54-f24c51761502	"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
Processed a total of 2 messages

=== Initialize Service DB CDC Publications & Register 3 Debezium Connectors ===
You are now connected to database "order_db" as user "postgres".
NOTICE:  relation "outbox_events" already exists, skipping
CREATE TABLE
ALTER TABLE
GRANT
GRANT
GRANT
ALTER DEFAULT PRIVILEGES
DO
You are now connected to database "inventory_db" as user "postgres".
NOTICE:  relation "outbox_events" already exists, skipping
CREATE TABLE
ALTER TABLE
GRANT
GRANT
GRANT
ALTER DEFAULT PRIVILEGES
DO
You are now connected to database "payment_db" as user "postgres".
NOTICE:  relation "outbox_events" already exists, skipping
CREATE TABLE
ALTER TABLE
GRANT
GRANT
GRANT
ALTER DEFAULT PRIVILEGES
DO
--- Replace old order-outbox-connector (was on ecommerce DB) ---
HTTP/1.1 204 No Content
Date: Sat, 28 Nov 2026 10:32:56 GMT
Server: Jetty(9.4.53.v20231009)

 pg_drop_replication_slot 
--------------------------
 
(1 row)

Checking Kafka Connect availability at http://localhost:8083...
Registering / updating order-outbox-connector...
HTTP/1.1 201 Created
Date: Sat, 28 Nov 2026 10:32:58 GMT
Location: http://localhost:8083/connectors/order-outbox-connector
Content-Type: application/json
Content-Length: 1093
Server: Jetty(9.4.53.v20231009)

{"name":"order-outbox-connector","config":{"connector.class":"io.debezium.connector.postgresql.PostgresConnector","tasks.max":"1","plugin.name":"pgoutput","database.hostname":"postgres","database.port":"5432","database.user":"cdc_user","database.password":"cdc_password","database.dbname":"order_db","database.server.name":"ecommerce_order_pg","topic.prefix":"order_service","table.include.list":"public.outbox_events","slot.name":"order_outbox_slot","publication.name":"dbz_publication","publication.autocreate.mode":"disabled","tombstones.on.delete":"false","transforms":"outbox","transforms.outbox.type":"io.debezium.transforms.outbox.EventRouter","transforms.outbox.table.fields.additional.placement":"type:header:eventType","transforms.outbox.table.expand.json.payload":"true","transforms.outbox.route.topic.replacement":"commerce.outbox.${routedByValue}","key.converter":"org.apache.kafka.connect.storage.StringConverter","value.converter":"org.apache.kafka.connect.json.JsonConverter","value.converter.schemas.enable":"false","name":"order-outbox-connector"},"tasks":[],"type":"source"}
Registering / updating inventory-outbox-connector...
HTTP/1.1 201 Created
Date: Sat, 28 Nov 2026 10:32:58 GMT
Location: http://localhost:8083/connectors/inventory-outbox-connector
Content-Type: application/json
Content-Length: 1117
Server: Jetty(9.4.53.v20231009)

{"name":"inventory-outbox-connector","config":{"connector.class":"io.debezium.connector.postgresql.PostgresConnector","tasks.max":"1","plugin.name":"pgoutput","database.hostname":"postgres","database.port":"5432","database.user":"cdc_user","database.password":"cdc_password","database.dbname":"inventory_db","database.server.name":"ecommerce_inventory_pg","topic.prefix":"inventory_service","table.include.list":"public.outbox_events","slot.name":"inventory_outbox_slot","publication.name":"dbz_publication","publication.autocreate.mode":"disabled","tombstones.on.delete":"false","transforms":"outbox","transforms.outbox.type":"io.debezium.transforms.outbox.EventRouter","transforms.outbox.table.fields.additional.placement":"type:header:eventType","transforms.outbox.table.expand.json.payload":"true","transforms.outbox.route.topic.replacement":"commerce.outbox.${routedByValue}","key.converter":"org.apache.kafka.connect.storage.StringConverter","value.converter":"org.apache.kafka.connect.json.JsonConverter","value.converter.schemas.enable":"false","name":"inventory-outbox-connector"},"tasks":[],"type":"source"}
Registering / updating payment-outbox-connector...
HTTP/1.1 201 Created
Date: Sat, 28 Nov 2026 10:32:58 GMT
Location: http://localhost:8083/connectors/payment-outbox-connector
Content-Type: application/json
Content-Length: 1105
Server: Jetty(9.4.53.v20231009)

{"name":"payment-outbox-connector","config":{"connector.class":"io.debezium.connector.postgresql.PostgresConnector","tasks.max":"1","plugin.name":"pgoutput","database.hostname":"postgres","database.port":"5432","database.user":"cdc_user","database.password":"cdc_password","database.dbname":"payment_db","database.server.name":"ecommerce_payment_pg","topic.prefix":"payment_service","table.include.list":"public.outbox_events","slot.name":"payment_outbox_slot","publication.name":"dbz_publication","publication.autocreate.mode":"disabled","tombstones.on.delete":"false","transforms":"outbox","transforms.outbox.type":"io.debezium.transforms.outbox.EventRouter","transforms.outbox.table.fields.additional.placement":"type:header:eventType","transforms.outbox.table.expand.json.payload":"true","transforms.outbox.route.topic.replacement":"commerce.outbox.${routedByValue}","key.converter":"org.apache.kafka.connect.storage.StringConverter","value.converter":"org.apache.kafka.connect.json.JsonConverter","value.converter.schemas.enable":"false","name":"payment-outbox-connector"},"tasks":[],"type":"source"}
Verifying connector statuses...
{
  "name": "order-outbox-connector",
  "connector": {
    "state": "RUNNING",
    "worker_id": "172.18.0.5:8083"
  },
  "tasks": [
    {
      "id": 0,
      "state": "RUNNING",
      "worker_id": "172.18.0.5:8083"
    }
  ],
  "type": "source"
}
{
  "name": "inventory-outbox-connector",
  "connector": {
    "state": "RUNNING",
    "worker_id": "172.18.0.5:8083"
  },
  "tasks": [
    {
      "id": 0,
      "state": "RUNNING",
      "worker_id": "172.18.0.5:8083"
    }
  ],
  "type": "source"
}
{
  "name": "payment-outbox-connector",
  "connector": {
    "state": "RUNNING",
    "worker_id": "172.18.0.5:8083"
  },
  "tasks": [
    {
      "id": 0,
      "state": "RUNNING",
      "worker_id": "172.18.0.5:8083"
    }
  ],
  "type": "source"
}
--- Active replication slots ---
       slot_name       | active |   database   
-----------------------+--------+--------------
 order_outbox_slot     | t      | order_db
 inventory_outbox_slot | t      | inventory_db
 payment_outbox_slot   | t      | payment_db
(3 rows)


=== Compile & Test Backend Saga + Fulfillment Services ===
[INFO] Scanning for projects...
[INFO] Loaded 24665 auto-discovered prefixes for remote repository central (prefixes-central.txt)
[INFO] ------------------------------------------------------------------------
[INFO] Reactor Build Order:
[INFO] 
[INFO] common-events                                                      [jar]
[INFO] order-service                                                      [jar]
[INFO] inventory-service                                                  [jar]
[INFO] payment-service                                                    [jar]
[INFO] notification-service                                               [jar]
[INFO] 
[INFO] --------------------< com.ecommerce:common-events >---------------------
[INFO] Building common-events 0.0.1-SNAPSHOT                              [1/5]
[INFO]   from pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] Loaded 64 auto-discovered prefixes for remote repository apache.snapshots (prefixes-apache.snapshots.txt)
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ common-events ---
[INFO] skip non existing resourceDirectory /var/My/java-project/common-events/src/main/resources
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ common-events ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ common-events ---
[INFO] skip non existing resourceDirectory /var/My/java-project/common-events/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ common-events ---
[INFO] No sources to compile
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ common-events ---
[INFO] 
[INFO] --------------------< com.ecommerce:order-service >---------------------
[INFO] Building order-service 0.0.1-SNAPSHOT                              [2/5]
[INFO]   from /var/My/java-project/order-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] Loaded 24665 auto-discovered prefixes for remote repository maven-central (prefixes-maven-central.txt)
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to flyway-community-db-support (https://maven.pkg.github.com/flyway/flyway-community-db-support): HTTP Status: 401
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to MavenFeed (https://red-gate.pkgs.visualstudio.com/MavenFeed/_packaging/MavenFeed/maven/v1/): HTTP Status: 401
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ order-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ order-service ---
[INFO] Recompiling the module because of changed source code.
[INFO] Compiling 29 source files with javac [debug parameters release 25] to target/classes
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ order-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/order-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ order-service ---
[INFO] Recompiling the module because of changed dependency.
[INFO] Compiling 3 source files with javac [debug parameters release 25] to target/test-classes
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ order-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.order.service.OrderSagaOrchestratorTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:05:21.632 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentFailed for order: a8e39732-46ad-4a4a-a10f-21d3cd7fbd9d, reason: Card declined
16:05:21.696 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryRejected for order: 10687874-6186-461a-96f3-f446b7770c1e, reason: Insufficient stock
16:05:21.707 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryReserved for order: 5db723f4-1a6b-49a9-8c8f-edd546887236
16:05:21.725 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentCompleted for order: 83643a4f-8799-4c9e-b85a-73b3c03c8a80, amount: 150.00
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.981 s -- in com.ecommerce.order.service.OrderSagaOrchestratorTest
[INFO] Running com.ecommerce.order.service.OrderServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.119 s -- in com.ecommerce.order.service.OrderServiceTest
[INFO] Running com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.050 s -- in com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] ------------------< com.ecommerce:inventory-service >-------------------
[INFO] Building inventory-service 0.0.1-SNAPSHOT                          [3/5]
[INFO]   from /var/My/java-project/inventory-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ inventory-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ inventory-service ---
[INFO] Recompiling the module because of changed source code.
[INFO] Compiling 21 source files with javac [debug parameters release 25] to target/classes
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ inventory-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/inventory-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ inventory-service ---
[INFO] Recompiling the module because of changed dependency.
[INFO] Compiling 3 source files with javac [debug parameters release 25] to target/test-classes
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ inventory-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.inventory.consumer.OrderCreatedEventListenerTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:05:24.392 [main] INFO com.ecommerce.inventory.consumer.OrderCreatedEventListener -- Event 469d1e53-8f7a-4902-b1e5-d5fd3bb15de3 has already been processed by OrderCreatedReservationHandler, skipping (idempotent)
16:05:24.448 [main] INFO com.ecommerce.inventory.consumer.OrderCreatedEventListener -- Processing OrderCreatedEvent for orderId: f2863e3b-1ce7-4589-ad61-7ad006016d46, items count: 1
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.182 s -- in com.ecommerce.inventory.consumer.OrderCreatedEventListenerTest
[INFO] Running com.ecommerce.inventory.service.InventoryLockingComparisonTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.083 s -- in com.ecommerce.inventory.service.InventoryLockingComparisonTest
[INFO] Running com.ecommerce.inventory.service.InventoryServiceTest
16:05:24.698 [main] INFO com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory successfully reserved for order 85005db9-d87b-44a2-bfe5-89651163464e, reservation a82844ea-6d6b-44ee-95df-fc1dcd3faf0c
16:05:24.708 [main] INFO com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory released for order fa5e39be-039f-459e-84a3-df1713518f69, reason: Order Cancelled
16:05:24.721 [main] WARN com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory reservation failed for order 3f263789-e546-40af-a306-461cf3a45320: products [00000000-0000-0000-0000-000000000002] unavailable
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.176 s -- in com.ecommerce.inventory.service.InventoryServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] -------------------< com.ecommerce:payment-service >--------------------
[INFO] Building payment-service 0.0.1-SNAPSHOT                            [4/5]
[INFO]   from /var/My/java-project/payment-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ payment-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ payment-service ---
[INFO] Recompiling the module because of changed source code.
[INFO] Compiling 23 source files with javac [debug parameters release 25] to target/classes
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ payment-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/payment-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ payment-service ---
[INFO] Recompiling the module because of changed dependency.
[INFO] Compiling 2 source files with javac [debug parameters release 25] to target/test-classes
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ payment-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.payment.security.WebhookSignatureVerifierTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.091 s -- in com.ecommerce.payment.security.WebhookSignatureVerifierTest
[INFO] Running com.ecommerce.payment.service.PaymentServiceTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:05:26.630 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt with idempotency key order-00f7dc57-c3ea-4bfe-8cea-a959e6db2646 already exists, returning existing result
16:05:26.670 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt be30ed9a-dee1-4c84-9850-a183de82bcf0 succeeded for order 850fede3-deda-42b2-a802-e4d9d89d27c5
16:05:26.675 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Webhook event evt_dedup_123 already received and processed (idempotent)
16:05:26.686 [main] WARN com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt 022cc166-eacd-46e2-9531-02e87346e5b2 resulted in UNKNOWN state for order fa6c128f-7022-4120-9315-2281c0010f55. Awaiting reconciliation/webhook.
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.911 s -- in com.ecommerce.payment.service.PaymentServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] -----------------< com.ecommerce:notification-service >-----------------
[INFO] Building notification-service 0.0.1-SNAPSHOT                       [5/5]
[INFO]   from /var/My/java-project/notification-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ notification-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ notification-service ---
[INFO] Recompiling the module because of changed source code.
[INFO] Compiling 17 source files with javac [debug parameters release 25] to target/classes
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ notification-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/notification-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ notification-service ---
[INFO] Recompiling the module because of changed dependency.
[INFO] Compiling 2 source files with javac [debug parameters release 25] to target/test-classes
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ notification-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.notification.consumer.OrderNotificationEventListenerTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:05:28.415 [main] INFO com.ecommerce.notification.consumer.OrderNotificationEventListener -- Event 668c5841-cfd5-4f58-adb8-50a6ec485e21 already processed by notification listener, skipping (idempotent)
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.990 s -- in com.ecommerce.notification.consumer.OrderNotificationEventListenerTest
[INFO] Running com.ecommerce.notification.service.NotificationServiceTest
16:05:28.514 [main] ERROR com.ecommerce.notification.service.NotificationServiceImpl -- Failed to deliver notification 8d63985b-ce16-45cb-99fb-c059b8ba5bb2 to buyer@example.com: SMTP connection timeout
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.097 s -- in com.ecommerce.notification.service.NotificationServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] Reactor Summary for common-events 0.0.1-SNAPSHOT:
[INFO] 
[INFO] common-events ...................................... SUCCESS [  1.506 s]
[INFO] order-service ...................................... SUCCESS [  4.907 s]
[INFO] inventory-service .................................. SUCCESS [  2.811 s]
[INFO] payment-service .................................... SUCCESS [  1.963 s]
[INFO] notification-service ............................... SUCCESS [  1.833 s]
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  13.368 s
[INFO] Finished at: 2026-11-28T16:05:28+05:30
[INFO] ------------------------------------------------------------------------

=== Frontend Verification After Seller Fulfillment UI Update ===

> frontend@0.0.0 format
> prettier --write "src/**/*.{ts,html,css}" "e2e/**/*.ts"

src/app/app.config.ts 61ms (unchanged)
src/app/app.css 15ms (unchanged)
src/app/app.html 24ms (unchanged)
src/app/app.routes.ts 20ms (unchanged)
src/app/app.spec.ts 11ms (unchanged)
src/app/app.ts 2ms (unchanged)
src/app/core/auth/auth.guard.ts 3ms (unchanged)
src/app/core/auth/auth.interceptor.spec.ts 9ms (unchanged)
src/app/core/auth/auth.interceptor.ts 12ms (unchanged)
src/app/core/auth/auth.models.ts 3ms (unchanged)
src/app/core/auth/auth.service.spec.ts 11ms (unchanged)
src/app/core/auth/auth.service.ts 12ms (unchanged)
src/app/core/auth/role.guard.ts 3ms (unchanged)
src/app/core/config/app-config.ts 3ms (unchanged)
src/app/core/http/api-error.interceptor.spec.ts 5ms (unchanged)
src/app/core/http/api-error.interceptor.ts 4ms (unchanged)
src/app/core/http/api-error.models.ts 10ms (unchanged)
src/app/core/http/api-url.token.ts 2ms (unchanged)
src/app/core/http/correlation.interceptor.spec.ts 3ms (unchanged)
src/app/core/http/correlation.interceptor.ts 3ms (unchanged)
src/app/features/access-denied/access-denied.page.ts 7ms (unchanged)
src/app/features/auth/auth.routes.ts 2ms (unchanged)
src/app/features/auth/login/login.page.ts 50ms (unchanged)
src/app/features/auth/oauth-callback/oauth-callback.page.ts 17ms (unchanged)
src/app/features/auth/register/register.page.ts 21ms (unchanged)
src/app/features/buyer/dashboard/buyer-dashboard.page.ts 22ms (unchanged)
src/app/features/cart/cart.models.ts 1ms (unchanged)
src/app/features/cart/cart.page.ts 32ms (unchanged)
src/app/features/cart/data-access/cart.service.spec.ts 4ms (unchanged)
src/app/features/cart/data-access/cart.service.ts 13ms (unchanged)
src/app/features/catalog/catalog.models.ts 2ms (unchanged)
src/app/features/catalog/catalog.routes.ts 1ms (unchanged)
src/app/features/catalog/components/product-card.component.ts 13ms (unchanged)
src/app/features/catalog/data-access/catalog.api.spec.ts 4ms (unchanged)
src/app/features/catalog/data-access/catalog.api.ts 5ms (unchanged)
src/app/features/catalog/product-detail/product-detail.page.ts 38ms (unchanged)
src/app/features/catalog/product-list/product-list.page.ts 25ms (unchanged)
src/app/features/checkout/checkout.models.ts 1ms (unchanged)
src/app/features/checkout/checkout.page.ts 30ms (unchanged)
src/app/features/checkout/data-access/checkout.api.spec.ts 3ms (unchanged)
src/app/features/checkout/data-access/checkout.api.ts 2ms (unchanged)
src/app/features/home/home.page.ts 19ms (unchanged)
src/app/features/not-found/not-found.page.ts 2ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.spec.ts 16ms (unchanged)
src/app/features/orders/data-access/order-tracking-stream.service.ts 24ms (unchanged)
src/app/features/orders/data-access/orders.api.ts 3ms (unchanged)
src/app/features/orders/order-detail/order-detail.page.ts 44ms (unchanged)
src/app/features/orders/order-list/order-list.page.ts 20ms (unchanged)
src/app/features/orders/orders.models.ts 1ms (unchanged)
src/app/features/orders/orders.routes.ts 1ms (unchanged)
src/app/features/seller/dashboard/seller-dashboard.page.ts 13ms (unchanged)
src/app/features/seller/data-access/seller.api.ts 6ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts 5ms (unchanged)
src/app/features/seller/image-upload/s3-image-uploader.component.ts 26ms (unchanged)
src/app/features/seller/orders/seller-orders.page.ts 29ms
src/app/features/seller/product-editor/seller-product-editor.page.ts 34ms (unchanged)
src/app/features/seller/product-editor/unsaved-changes.guard.ts 2ms (unchanged)
src/app/features/seller/products/seller-products.page.ts 32ms (unchanged)
src/app/features/seller/seller.models.ts 2ms (unchanged)
src/app/features/seller/seller.routes.ts 2ms (unchanged)
src/app/layouts/auth-layout/auth-layout.component.ts 3ms (unchanged)
src/app/layouts/buyer-layout/buyer-layout.component.ts 6ms (unchanged)
src/app/layouts/public-layout/public-layout.component.spec.ts 2ms (unchanged)
src/app/layouts/public-layout/public-layout.component.ts 17ms (unchanged)
src/app/layouts/seller-layout/seller-layout.component.ts 12ms (unchanged)
src/app/shared/models/page.model.ts 2ms (unchanged)
src/app/shared/models/status-maps.ts 5ms (unchanged)
src/app/shared/pipes/currency-format.pipe.spec.ts 2ms (unchanged)
src/app/shared/pipes/currency-format.pipe.ts 2ms (unchanged)
src/app/shared/pipes/date-format.pipe.spec.ts 2ms (unchanged)
src/app/shared/pipes/date-format.pipe.ts 2ms (unchanged)
src/app/shared/ui/badge/status-badge.component.spec.ts 2ms (unchanged)
src/app/shared/ui/badge/status-badge.component.ts 4ms (unchanged)
src/app/shared/ui/button/button.component.ts 5ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.component.ts 8ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.spec.ts 3ms (unchanged)
src/app/shared/ui/dialog/confirm-dialog.service.ts 3ms (unchanged)
src/app/shared/ui/empty-state/empty-state.component.ts 3ms (unchanged)
src/app/shared/ui/error-state/error-state.component.ts 5ms (unchanged)
src/app/shared/ui/form-field/form-field.component.ts 5ms (unchanged)
src/app/shared/ui/page-header/page-header.component.ts 7ms (unchanged)
src/app/shared/ui/pagination/pagination.component.spec.ts 3ms (unchanged)
src/app/shared/ui/pagination/pagination.component.ts 7ms (unchanged)
src/app/shared/ui/skeleton/skeleton.component.ts 7ms (unchanged)
src/app/shared/ui/toast/toast-container.component.ts 8ms (unchanged)
src/app/shared/ui/toast/toast.service.spec.ts 2ms (unchanged)
src/app/shared/ui/toast/toast.service.ts 4ms (unchanged)
src/environments/environment.development.ts 1ms (unchanged)
src/environments/environment.model.ts 1ms (unchanged)
src/environments/environment.ts 1ms (unchanged)
src/index.html 2ms (unchanged)
src/main.ts 1ms (unchanged)
src/styles.css 16ms (unchanged)
e2e/buyer-journey.spec.ts 14ms (unchanged)
e2e/live-backend.spec.ts 13ms (unchanged)
e2e/seller-journey.spec.ts 10ms (unchanged)
e2e/smoke.spec.ts 6ms (unchanged)

> frontend@0.0.0 format:check
> prettier --check "src/**/*.{ts,html,css}" "e2e/**/*.ts"

Checking formatting...
All matched files use Prettier code style!

> frontend@0.0.0 lint
> eslint .


> frontend@0.0.0 typecheck
> tsc --noEmit


> frontend@0.0.0 build
> ng build

❯ Building...
✔ Building...
Initial chunk files | Names                      |  Raw size | Estimated transfer size
main-XUZASA3A.js    | main                       | 458.33 kB |                88.26 kB
styles-5ZCPGIBM.css | styles                     |  33.20 kB |                 5.84 kB

                    | Initial total              | 491.53 kB |                94.10 kB

Lazy chunk files    | Names                      |  Raw size | Estimated transfer size
chunk-DTiNYphP.js   | -                          |  62.25 kB |                15.61 kB
chunk-BfIZxIdb.js   | -                          |  51.30 kB |                10.85 kB
chunk-nhUntzyd.js   | seller-product-editor-page |  24.07 kB |                 6.73 kB
chunk-CnWvfmIj.js   | order-detail-page          |  13.41 kB |                 4.47 kB
chunk-Dsjj0eus.js   | seller-orders-page         |  11.57 kB |                 3.63 kB
chunk-B2OFcMZP.js   | product-list-page          |  10.64 kB |                 3.46 kB
chunk-Cuc9XYIU.js   | seller-products-page       |  10.62 kB |                 3.69 kB
chunk-DnbaGZaH.js   | product-detail-page        |   9.79 kB |                 3.35 kB
chunk-CmrChNFi.js   | cart-page                  |   8.62 kB |                 2.80 kB
chunk-BJQOmK38.js   | checkout-page              |   8.26 kB |                 3.05 kB
chunk-BCycsvh9.js   | home-page                  |   7.80 kB |                 2.65 kB
chunk-CyJwbGwu.js   | register-page              |   7.71 kB |                 2.59 kB
chunk-HgocyS-L.js   | order-list-page            |   6.80 kB |                 2.57 kB
chunk-Ck2khhVR.js   | oauth-callback-page        |   6.15 kB |                 2.27 kB
chunk-BUYEQ4ai.js   | seller-dashboard-page      |   5.55 kB |                 1.99 kB
...and 22 more lazy chunks files. Use "--verbose" to show all the files.

Application bundle generation complete. [4.939 seconds] - 2026-11-28T10:36:10.580Z

Output location: /var/My/java-project/frontend/dist/frontend


> frontend@0.0.0 test
> ng test --watch=false

❯ Building...
✔ Building...
Application bundle generation complete. [2.567 seconds] - 2026-11-28T10:36:13.684Z


 RUN  v5.1.2 /var/My/java-project/frontend

 ✓ |frontend| src/app/shared/pipes/date-format.pipe.spec.ts (2 tests) 67ms
 ✓ |frontend| src/app/core/http/api-error.interceptor.spec.ts (3 tests) 36ms
 ✓ |frontend| src/app/shared/ui/badge/status-badge.component.spec.ts (2 tests) 104ms
 ✓ |frontend| src/app/features/orders/data-access/order-tracking-stream.service.spec.ts (1 test) 88ms
 ✓ |frontend| src/app/features/cart/data-access/cart.service.spec.ts (1 test) 83ms
 ✓ |frontend| src/app/core/http/correlation.interceptor.spec.ts (2 tests) 38ms
 ✓ |frontend| src/app/shared/pipes/currency-format.pipe.spec.ts (2 tests) 34ms
 ✓ |frontend| src/app/core/auth/auth.interceptor.spec.ts (2 tests) 68ms
 ✓ |frontend| src/app/shared/ui/toast/toast.service.spec.ts (1 test) 19ms
 ✓ |frontend| src/app/core/auth/auth.service.spec.ts (4 tests) 163ms
 ✓ |frontend| src/app/features/catalog/data-access/catalog.api.spec.ts (2 tests) 43ms
 ✓ |frontend| src/app/features/checkout/data-access/checkout.api.spec.ts (1 test) 21ms
 ✓ |frontend| src/app/layouts/public-layout/public-layout.component.spec.ts (1 test) 186ms
 ✓ |frontend| src/app/shared/ui/dialog/confirm-dialog.service.spec.ts (2 tests) 177ms
 ✓ |frontend| src/app/shared/ui/pagination/pagination.component.spec.ts (2 tests) 61ms
 ✓ |frontend| src/app/app.spec.ts (3 tests) 445ms
 ✓ |frontend| src/app/features/seller/image-upload/s3-image-uploader.component.spec.ts (2 tests) 74ms

 Test Files  17 passed (17)
      Tests  33 passed (33)
   Start at  16:06:13
   Duration  23.71s (import 79%, environment 13%, setup 5%, tests 1%, transform 1%)


> frontend@0.0.0 e2e
> playwright test


Running 11 tests using 6 workers

  -   1 [chromium] › e2e/live-backend.spec.ts:8:3 › Live Full-Stack E2E (Real Backend at :8080, Skipping Google OAuth) › executes full Seller -> Storefront -> Buyer -> Order Saga flow against running services
  ✓   5 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /login cleanly without console errors or axe violations (5.9s)
  ✓   3 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /products cleanly without console errors or axe violations (6.1s)
  ✓   7 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders / cleanly without console errors or axe violations (6.1s)
  ✓   6 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /register cleanly without console errors or axe violations (6.1s)
  ✓  11 [chromium] › e2e/smoke.spec.ts:113:3 › Storefront Public Routes, Guards & Accessibility › renders branded 404 page on unknown routes (3.2s)
  ✓   8 [chromium] › e2e/smoke.spec.ts:60:5 › Storefront Public Routes, Guards & Accessibility › renders /access-denied cleanly without console errors or axe violations (3.9s)
  ✓  10 [chromium] › e2e/smoke.spec.ts:96:3 › Storefront Public Routes, Guards & Accessibility › mobile navigation collapses cleanly and navigates to catalogue (4.3s)
  ✓   9 [chromium] › e2e/smoke.spec.ts:88:3 › Storefront Public Routes, Guards & Accessibility › redirects unauthenticated /account and /seller visitors to /login (4.7s)
  ✓   2 [chromium] › e2e/seller-journey.spec.ts:16:3 › Seller End-to-End Product, S3 Upload & Fulfillment Flow › signs in as seller, creates product, adjusts stock, uploads directly to S3, and inspects orders (11.0s)
  ✓   4 [chromium] › e2e/buyer-journey.spec.ts:29:3 › Buyer End-to-End Checkout & Live SSE Tracking › signs in as buyer, adds product to cart, checks out, and tracks SSE status updates (11.7s)

  1 skipped
  10 passed (13.0s)

To open last HTML report run:
[36m[39m
[36m  npx playwright show-report[39m
[36m[39m

### Summary Log: End-to-End CDC Order Saga + Seller Fulfillment Implementation

1. **PostgreSQL & Debezium CDC Pipeline Fixed**:
   - Added [03-init-service-cdc.sql](file:///var/My/java-project/infra/docker/postgres/init/03-init-service-cdc.sql) initializing `outbox_events` (`REPLICA IDENTITY FULL`), `cdc_user` grants, and `dbz_publication` on `order_db`, `inventory_db`, and `payment_db` (applied directly to running `ecommerce-postgres`).
   - Fixed [order-outbox-connector.json](file:///var/My/java-project/infra/docker/debezium/order-outbox-connector.json) (`database.dbname: "order_db"`, `transforms.outbox.table.expand.json.payload: "true"`), added [inventory-outbox-connector.json](file:///var/My/java-project/infra/docker/debezium/inventory-outbox-connector.json) and [payment-outbox-connector.json](file:///var/My/java-project/infra/docker/debezium/payment-outbox-connector.json), updated [register-connectors.sh](file:///var/My/java-project/infra/docker/debezium/register-connectors.sh), and verified all 3 Debezium connectors + replication slots are `RUNNING` / active.

2. **Backend Outbox Routing, Listeners & Seller Fulfillment Flow Fixed**:
   - `inventory-service`: updated `InventoryServiceImpl` outbox `aggregateType` to `"inventory"` (`commerce.outbox.inventory`); updated `OrderCreatedEventListener` to unwrap JSON string payloads if present, handle `OrderCreated` + `InventoryReleaseRequested`, and skip unrelated `order` topic messages safely.
   - `payment-service`: updated `PaymentServiceImpl` outbox `aggregateType` to `"payment"` (`commerce.outbox.payment`); updated `PaymentRequestedEventListener` to listen on both `commerce.payment.requests` and `commerce.outbox.payment-request` with JSON string unwrapping.
   - `notification-service`: updated `OrderNotificationEventListener` to unwrap JSON string payloads safely.
   - `order-service`: updated `OrderService` to persist `FulfillmentItemEntity` rows; updated `OrderSagaOrchestrator` to emit `PaymentRequested` (`payment-request`), `OrderConfirmed`/`InventoryReleaseRequested` (`order`), and emit live SSE updates (`OrderTrackingStreamService`); added `SellerFulfillmentService`, `ShipFulfillmentRequest`, `SellerFulfillmentController` (`POST /api/seller/fulfillments/{id}/accept`, `/ship`, `/deliver` enforcing `CONFIRMED`+ order status and seller ownership), and tests in `SellerFulfillmentControllerTest`.

3. **Frontend Seller Fulfillment Controls**:
   - Updated `seller.models.ts`, `seller.api.ts`, `seller-orders.page.ts` (Accept Fulfillment -> Carrier/Tracking Ship -> Mark Delivered buttons), and `e2e/seller-journey.spec.ts`.

4. **Verification Results (Logged Above)**:
   - Backend (`mvn -pl common-events,order-service,inventory-service,payment-service,notification-service test`): `order-service` 10 passed, `inventory-service` 9 passed, `payment-service` 7 passed, `notification-service` 4 passed (0 failures).
   - Frontend: `format:check`, `lint`, `typecheck`, `ng build`, `npm test` (17 files / 33 tests passed), `npm run e2e` (10 passed, 1 skipped [`live-backend.spec.ts`]).
   - Runtime note: restart `order-service`, `inventory-service`, `payment-service`, and `notification-service` in STS so running JVMs load the recompiled classes.

=== Diagnose Seller Orders Pending State (16:15) ===
 768770 Sat Nov 28 13:47:04 2026 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=44059 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=product-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/product-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-redis/4.2.0/spring-boot-starter-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-redis/4.2.0/spring-boot-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/io/lettuce/lettuce-core/7.8.0.RELEASE/lettuce-core-7.8.0.RELEASE.jar:/home/kaushik-samanta/.m2/repository/redis/clients/authentication/redis-authx-core/0.1.1-beta2/redis-authx-core-0.1.1-beta2.jar:/home/kaushik-samanta/.m2/repository/io/projectreactor/reactor-core/3.9.0/reactor-core-3.9.0.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-resolver-dns/4.2.20.Final/netty-resolver-dns-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-dns/4.2.20.Final/netty-codec-dns-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-redis/4.2.0/spring-data-redis-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-keyvalue/4.2.0/spring-data-keyvalue-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-oxm/7.1.0/spring-oxm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-netty/4.2.0/spring-boot-netty-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-cache/4.2.0/spring-boot-starter-cache-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-cache/4.2.0/spring-boot-cache-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context-support/7.1.0/spring-context-support-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/s3/2.30.30/s3-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-xml-protocol/2.30.30/aws-xml-protocol-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-query-protocol/2.30.30/aws-query-protocol-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/protocol-core/2.30.30/protocol-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/arns/2.30.30/arns-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/profiles/2.30.30/profiles-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/crt-core/2.30.30/crt-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth/2.30.30/http-auth-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/identity-spi/2.30.30/identity-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-spi/2.30.30/http-auth-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/reactivestreams/reactive-streams/1.0.4/reactive-streams-1.0.4.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-aws/2.30.30/http-auth-aws-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/checksums/2.30.30/checksums-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/checksums-spi/2.30.30/checksums-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/retries-spi/2.30.30/retries-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/sdk-core/2.30.30/sdk-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/retries/2.30.30/retries-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/auth/2.30.30/auth-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-auth-aws-eventstream/2.30.30/http-auth-aws-eventstream-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/eventstream/eventstream/1.0.1/eventstream-1.0.1.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/http-client-spi/2.30.30/http-client-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/regions/2.30.30/regions-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/annotations/2.30.30/annotations-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/utils/2.30.30/utils-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/aws-core/2.30.30/aws-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/metrics-spi/2.30.30/metrics-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/json-utils/2.30.30/json-utils-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/third-party-jackson-core/2.30.30/third-party-jackson-core-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/endpoints-spi/2.30.30/endpoints-spi-2.30.30.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/apache-client/2.30.30/apache-client-2.30.30.jar:/home/kaushik-samanta/.m2/repository/org/apache/httpcomponents/httpclient/4.5.13/httpclient-4.5.13.jar:/home/kaushik-samanta/.m2/repository/org/apache/httpcomponents/httpcore/4.4.16/httpcore-4.4.16.jar:/home/kaushik-samanta/.m2/repository/commons-codec/commons-codec/1.22.1/commons-codec-1.22.1.jar:/home/kaushik-samanta/.m2/repository/software/amazon/awssdk/netty-nio-client/2.30.30/netty-nio-client-2.30.30.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-http/4.2.20.Final/netty-codec-http-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-base/4.2.20.Final/netty-codec-base-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-compression/4.2.20.Final/netty-codec-compression-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-http2/4.2.20.Final/netty-codec-http2-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec/4.2.20.Final/netty-codec-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-protobuf/4.2.20.Final/netty-codec-protobuf-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-codec-marshalling/4.2.20.Final/netty-codec-marshalling-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport/4.2.20.Final/netty-transport-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-common/4.2.20.Final/netty-common-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-buffer/4.2.20.Final/netty-buffer-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-handler/4.2.20.Final/netty-handler-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport-native-unix-common/4.2.20.Final/netty-transport-native-unix-common-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-transport-classes-epoll/4.2.20.Final/netty-transport-classes-epoll-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/io/netty/netty-resolver/4.2.20.Final/netty-resolver-4.2.20.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.product.ProductServiceApplication
 970388 Sat Nov 28 16:07:50 2026 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=38511 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=notification-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/notification-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-kafka/4.2.0/spring-boot-starter-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-kafka/4.2.0/spring-boot-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/kafka/spring-kafka/4.2.0/spring-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/kafka/kafka-clients/4.4.0/kafka-clients-4.4.0.jar:/home/kaushik-samanta/.m2/repository/com/github/luben/zstd-jni/1.5.7-17/zstd-jni-1.5.7-17.jar:/home/kaushik-samanta/.m2/repository/at/yawk/lz4/lz4-java/1.11.2/lz4-java-1.11.2.jar:/home/kaushik-samanta/.m2/repository/org/xerial/snappy/snappy-java/1.1.10.7/snappy-java-1.1.10.7.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.notification.NotificationServiceApplication
 971428 Sat Nov 28 16:08:03 2026 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=37063 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=payment-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/payment-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-kafka/4.2.0/spring-boot-starter-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-kafka/4.2.0/spring-boot-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/kafka/spring-kafka/4.2.0/spring-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/kafka/kafka-clients/4.4.0/kafka-clients-4.4.0.jar:/home/kaushik-samanta/.m2/repository/com/github/luben/zstd-jni/1.5.7-17/zstd-jni-1.5.7-17.jar:/home/kaushik-samanta/.m2/repository/at/yawk/lz4/lz4-java/1.11.2/lz4-java-1.11.2.jar:/home/kaushik-samanta/.m2/repository/org/xerial/snappy/snappy-java/1.1.10.7/snappy-java-1.1.10.7.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.payment.PaymentServiceApplication
 972531 Sat Nov 28 16:08:16 2026 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=39745 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=order-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/order-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-kafka/4.2.0/spring-boot-starter-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-kafka/4.2.0/spring-boot-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/kafka/spring-kafka/4.2.0/spring-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/kafka/kafka-clients/4.4.0/kafka-clients-4.4.0.jar:/home/kaushik-samanta/.m2/repository/com/github/luben/zstd-jni/1.5.7-17/zstd-jni-1.5.7-17.jar:/home/kaushik-samanta/.m2/repository/at/yawk/lz4/lz4-java/1.11.2/lz4-java-1.11.2.jar:/home/kaushik-samanta/.m2/repository/org/xerial/snappy/snappy-java/1.1.10.7/snappy-java-1.1.10.7.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.order.OrderServiceApplication
 972994 Sat Nov 28 16:08:17 2026 /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=42583 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=inventory-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath /var/My/java-project/inventory-service/target/classes:/var/My/java-project/common-events/target/classes:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar:/home/kaushik-samanta/.m2/repository/tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-web/4.2.0/spring-boot-starter-web-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jackson/4.2.0/spring-boot-starter-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jackson/4.2.0/spring-boot-jackson-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat/4.2.0/spring-boot-starter-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-tomcat-runtime/4.2.0/spring-boot-starter-tomcat-runtime-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-web-server/4.2.0/spring-boot-web-server-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-core/11.0.27/tomcat-embed-core-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-websocket/11.0.27/tomcat-embed-websocket-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-tomcat/4.2.0/spring-boot-tomcat-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-http-converter/4.2.0/spring-boot-http-converter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-web/7.1.0/spring-web-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-beans/7.1.0/spring-beans-7.1.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-observation/1.18.0/micrometer-observation-1.18.0.jar:/home/kaushik-samanta/.m2/repository/io/micrometer/micrometer-commons/1.18.0/micrometer-commons-1.18.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-webmvc/4.2.0/spring-boot-webmvc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-servlet/4.2.0/spring-boot-servlet-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-webmvc/7.1.0/spring-webmvc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aop/7.1.0/spring-aop-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-expression/7.1.0/spring-expression-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-data-jpa/4.2.0/spring-boot-starter-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter/4.2.0/spring-boot-starter-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-logging/4.2.0/spring-boot-starter-logging-4.2.0.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-classic/1.6.6/logback-classic-1.6.6.jar:/home/kaushik-samanta/.m2/repository/ch/qos/logback/logback-core/1.6.6/logback-core-1.6.6.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-to-slf4j/2.26.1/log4j-to-slf4j-2.26.1.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/jul-to-slf4j/2.0.20/jul-to-slf4j-2.0.20.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-autoconfigure/4.2.0/spring-boot-autoconfigure-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/annotation/jakarta.annotation-api/3.0.0/jakarta.annotation-api-3.0.0.jar:/home/kaushik-samanta/.m2/repository/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-jdbc/4.2.0/spring-boot-starter-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-jpa/4.2.0/spring-boot-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-data-commons/4.2.0/spring-boot-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-persistence/4.2.0/spring-boot-persistence-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-commons/4.2.0/spring-data-commons-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-hibernate/4.2.0/spring-boot-hibernate-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jpa/4.2.0/spring-boot-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/jakarta/persistence/jakarta.persistence-api/3.2.0/jakarta.persistence-api-3.2.0.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/orm/hibernate-core/7.4.15.Final/hibernate-core-7.4.15.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/transaction/jakarta.transaction-api/2.0.1/jakarta.transaction-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/models/hibernate-models/1.1.2/hibernate-models-1.1.2.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-runtime/4.0.9/jaxb-runtime-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/jaxb-core/4.0.9/jaxb-core-4.0.9.jar:/home/kaushik-samanta/.m2/repository/org/eclipse/angus/angus-activation/2.0.3/angus-activation-2.0.3.jar:/home/kaushik-samanta/.m2/repository/org/glassfish/jaxb/txw2/4.0.9/txw2-4.0.9.jar:/home/kaushik-samanta/.m2/repository/com/sun/istack/istack-commons-runtime/4.1.2/istack-commons-runtime-4.1.2.jar:/home/kaushik-samanta/.m2/repository/jakarta/inject/jakarta.inject-api/2.0.1/jakarta.inject-api-2.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-orm/7.1.0/spring-orm-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/data/spring-data-jpa/4.2.0/spring-data-jpa-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-tx/7.1.0/spring-tx-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/antlr/antlr4-runtime/4.13.2/antlr4-runtime-4.13.2.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-aspects/7.1.0/spring-aspects-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/aspectj/aspectjweaver/1.9.27/aspectjweaver-1.9.27.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-jdbc/4.2.0/spring-boot-jdbc-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-sql/4.2.0/spring-boot-sql-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-transaction/4.2.0/spring-boot-transaction-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-jdbc/7.1.0/spring-jdbc-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-validation/4.2.0/spring-boot-starter-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-validation/4.2.0/spring-boot-validation-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/tomcat/embed/tomcat-embed-el/11.0.27/tomcat-embed-el-11.0.27.jar:/home/kaushik-samanta/.m2/repository/org/hibernate/validator/hibernate-validator/9.1.6.Final/hibernate-validator-9.1.6.Final.jar:/home/kaushik-samanta/.m2/repository/jakarta/validation/jakarta.validation-api/3.1.1/jakarta.validation-api-3.1.1.jar:/home/kaushik-samanta/.m2/repository/org/jboss/logging/jboss-logging/3.6.3.Final/jboss-logging-3.6.3.Final.jar:/home/kaushik-samanta/.m2/repository/com/fasterxml/classmate/1.8.0/classmate-1.8.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-kafka/4.2.0/spring-boot-starter-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-kafka/4.2.0/spring-boot-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/kafka/spring-kafka/4.2.0/spring-kafka-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-messaging/7.1.0/spring-messaging-7.1.0.jar:/home/kaushik-samanta/.m2/repository/org/apache/kafka/kafka-clients/4.4.0/kafka-clients-4.4.0.jar:/home/kaushik-samanta/.m2/repository/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar:/home/kaushik-samanta/.m2/repository/org/checkerframework/checker-qual/3.55.1/checker-qual-3.55.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-starter-flyway/4.2.0/spring-boot-starter-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/springframework/boot/spring-boot-flyway/4.2.0/spring-boot-flyway-4.2.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-database-postgresql/12.11.0/flyway-database-postgresql-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/flywaydb/flyway-core/12.11.0/flyway-core-12.11.0.jar:/home/kaushik-samanta/.m2/repository/org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar:/home/kaushik-samanta/.m2/repository/jakarta/xml/bind/jakarta.xml.bind-api/4.0.5/jakarta.xml.bind-api-4.0.5.jar:/home/kaushik-samanta/.m2/repository/jakarta/activation/jakarta.activation-api/2.1.4/jakarta.activation-api-2.1.4.jar:/home/kaushik-samanta/.m2/repository/net/bytebuddy/byte-buddy/1.18.17/byte-buddy-1.18.17.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-core/7.1.0/spring-core-7.1.0.jar:/home/kaushik-samanta/.m2/repository/commons-logging/commons-logging/1.4.0/commons-logging-1.4.0.jar:/home/kaushik-samanta/.m2/repository/org/jspecify/jspecify/1.0.1/jspecify-1.0.1.jar:/home/kaushik-samanta/.m2/repository/org/springframework/spring-context/7.1.0/spring-context-7.1.0.jar:/home/kaushik-samanta/.m2/repository/com/github/luben/zstd-jni/1.5.7-17/zstd-jni-1.5.7-17.jar:/home/kaushik-samanta/.m2/repository/at/yawk/lz4/lz4-java/1.11.2/lz4-java-1.11.2.jar:/home/kaushik-samanta/.m2/repository/org/xerial/snappy/snappy-java/1.1.10.7/snappy-java-1.1.10.7.jar:/home/kaushik-samanta/.m2/repository/org/apache/logging/log4j/log4j-api/2.26.1/log4j-api-2.26.1.jar -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.inventory.InventoryServiceApplication
--- seller_demo GET /api/seller/orders ---
HTTP/1.1 200 
date: Sat, 28 Nov 2026 10:45:55 GMT
Content-Type: application/json
Transfer-Encoding: chunked

[{"id":"03e285fb-80ed-49f1-8882-ee274796a43e","sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","status":"PENDING","createdAt":"2026-11-28T10:40:41.093631Z","updatedAt":"2026-11-28T10:40:41.093631Z","order":{"id":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","status":"PENDING"},"items":[{"id":"63281c07-7f12-4f1d-94b9-1457d71b9738","quantity":1,"orderItem":{"id":"09d12927-1ff5-4198-8e14-750fb8596c66","productId":"d747f957-17c1-4d20-b9b2-d1d4384c1f57","productName":"S3 Diag Product","unitPrice":10.00,"quantity":1}}]},{"id":"91debd1e-89f9-49ea-81b9-04a078fd63ea","sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","status":"PENDING","createdAt":"2026-11-28T08:21:42.890539Z","updatedAt":"2026-11-28T08:21:42.890540Z","order":{"id":"c1440a05-7a7c-49ec-bc4e-39130f82027f","status":"PENDING"},"items":[]}]
--- Latest orders & sagas in order_db ---
                  id                  | status  |          created_at           |          updated_at           
--------------------------------------+---------+-------------------------------+-------------------------------
 aaaf43f9-39a6-4176-857e-76ec14d3d3ef | PENDING | 2026-11-28 10:40:41.071862+00 | 2026-11-28 10:40:41.11153+00
 c1440a05-7a7c-49ec-bc4e-39130f82027f | PENDING | 2026-11-28 08:21:42.867986+00 | 2026-11-28 08:21:42.90556+00
 3084e624-0d68-4cc1-a69e-28891b3fca32 | PENDING | 2026-11-27 15:59:53.618073+00 | 2026-11-27 15:59:53.636514+00
 40e3c578-6bf0-4b9c-9871-ca9fbf68e6bc | PENDING | 2026-11-27 15:54:02.080961+00 | 2026-11-27 15:54:02.100738+00
 e3dd6834-4064-407a-a83d-c5c65d2ce3ee | PENDING | 2026-11-27 15:52:04.980675+00 | 2026-11-27 15:52:05.143605+00
(5 rows)

               order_id               |         current_state         |          updated_at           
--------------------------------------+-------------------------------+-------------------------------
 aaaf43f9-39a6-4176-857e-76ec14d3d3ef | PENDING_INVENTORY_RESERVATION | 2026-11-28 10:40:41.097926+00
 c1440a05-7a7c-49ec-bc4e-39130f82027f | PENDING_INVENTORY_RESERVATION | 2026-11-28 08:21:42.893593+00
 3084e624-0d68-4cc1-a69e-28891b3fca32 | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:59:53.628164+00
 40e3c578-6bf0-4b9c-9871-ca9fbf68e6bc | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:54:02.091497+00
 e3dd6834-4064-407a-a83d-c5c65d2ce3ee | PENDING_INVENTORY_RESERVATION | 2026-11-27 15:52:05.073636+00
(5 rows)

--- Latest inventory reservations & payment attempts ---
 order_id | status | created_at 
----------+--------+------------
(0 rows)

 order_id | status | created_at 
----------+--------+------------
(0 rows)

--- Recent Kafka messages on commerce.outbox.order / inventory / payment-request / payment ---
Topic: commerce.outbox.order
"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
{"items":[{"quantity":1,"sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","productId":"d747f957-17c1-4d20-b9b2-d1d4384c1f57","unitPrice":10,"productName":"S3 Diag Product"}],"status":"PENDING","buyerId":"b116672b-3f45-4e85-9c6b-5b19abf41090","eventId":"2be21879-9389-43a9-b7d9-10ab18352fa8","orderId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","eventType":"OrderCreated","occurredAt":"2026-11-28T10:40:41.103796465Z","aggregateId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","totalAmount":10,"eventVersion":1,"aggregateType":"order","correlationId":"35f91bb5-7a26-4adc-949b-351e58b62a18"}
[2026-11-28 10:45:59,704] ERROR Error processing message, terminating consumer process:  (org.apache.kafka.tools.consumer.ConsoleConsumer)
org.apache.kafka.common.errors.TimeoutException
Processed a total of 3 messages
Topic: commerce.outbox.inventory
[2026-11-28 10:46:03,564] ERROR Error processing message, terminating consumer process:  (org.apache.kafka.tools.consumer.ConsoleConsumer)
org.apache.kafka.common.errors.TimeoutException
Processed a total of 0 messages
Topic: commerce.outbox.payment-request
[2026-11-28 10:46:07,461] ERROR Error processing message, terminating consumer process:  (org.apache.kafka.tools.consumer.ConsoleConsumer)
org.apache.kafka.common.errors.TimeoutException
Processed a total of 0 messages
Topic: commerce.outbox.payment
[2026-11-28 10:46:11,451] ERROR Error processing message, terminating consumer process:  (org.apache.kafka.tools.consumer.ConsoleConsumer)
org.apache.kafka.common.errors.TimeoutException
Processed a total of 0 messages

=== Check Service Start Times & Kafka Consumer Group Offsets ===
 970388 Sat Nov 28 16:07:50 2026 java            /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=38511 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=notification-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath <...> -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.notification.NotificationServiceApplication
 971428 Sat Nov 28 16:08:03 2026 java            /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=37063 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=payment-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath <...> -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.payment.PaymentServiceApplication
 972531 Sat Nov 28 16:08:16 2026 java            /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=39745 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=order-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath <...> -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.order.OrderServiceApplication
 972994 Sat Nov 28 16:08:17 2026 java            /home/kaushik-samanta/.local/share/sts-5.2.0.RELEASE/plugins/org.eclipse.justj.openjdk.hotspot.jre.full.linux.x86_64_25.0.3.v20260502-0818/jre/bin/java -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=42583 -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.ssl=false -Djava.rmi.server.hostname=localhost -Dspring.jmx.enabled=true -Dmanagement.endpoints.jmx.exposure.include=* -Dspring.application.admin.enabled=true -Djava.security.egd=file:/dev/./urandom -Dspring.output.ansi.enabled=always -XX:TieredStopAtLevel=1 -Dspring.boot.project.name=inventory-service -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -classpath <...> -XX:+ShowCodeDetailsInExceptionMessages com.ecommerce.inventory.InventoryServiceApplication
--- Kafka consumer groups ---
Group: inventory-service-group

GROUP                   TOPIC                 PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID                                                             HOST            CLIENT-ID
inventory-service-group commerce.outbox.order 0          3               3               0               consumer-inventory-service-group-1-b2211b8a-bd33-4fa5-910c-8c927f0d1902 /172.18.0.1     consumer-inventory-service-group-1Group: order-service-saga-group

GROUP                    TOPIC                     PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID                                                              HOST            CLIENT-ID
order-service-saga-group commerce.outbox.inventory 0          -               0               -               consumer-order-service-saga-group-1-ad61922e-3c96-45c7-b7da-679808e2819c /172.18.0.1     consumer-order-service-saga-group-1
order-service-saga-group commerce.outbox.payment   0          -               0               -               consumer-order-service-saga-group-1-ad61922e-3c96-45c7-b7da-679808e2819c /172.18.0.1     consumer-order-service-saga-group-1Group: payment-service-group

GROUP                 TOPIC                           PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID                                                           HOST            CLIENT-ID
payment-service-group commerce.outbox.payment-request 0          -               0               -               consumer-payment-service-group-1-e36748e6-abed-4c6a-aa42-cb542996595d /172.18.0.1     consumer-payment-service-group-1
payment-service-group commerce.payment.requests       0          -               0               -               consumer-payment-service-group-1-e36748e6-abed-4c6a-aa42-cb542996595d /172.18.0.1     consumer-payment-service-group-1Group: notification-service-group

GROUP                      TOPIC                   PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG             CONSUMER-ID                                                                HOST            CLIENT-ID
notification-service-group commerce.outbox.payment 0          -               0               -               consumer-notification-service-group-1-e7092786-d9e6-43c8-a928-bf74b5bb0fd0 /172.18.0.1     consumer-notification-service-group-1
notification-service-group commerce.outbox.order   0          3               3               0               consumer-notification-service-group-1-e7092786-d9e6-43c8-a928-bf74b5bb0fd0 /172.18.0.1     consumer-notification-service-group-1--- commerce.outbox.order.DLT messages ---
"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
{"items":[{"quantity":1,"sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","productId":"d747f957-17c1-4d20-b9b2-d1d4384c1f57","unitPrice":10,"productName":"S3 Diag Product"}],"status":"PENDING","buyerId":"b116672b-3f45-4e85-9c6b-5b19abf41090","eventId":"2be21879-9389-43a9-b7d9-10ab18352fa8","orderId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","eventType":"OrderCreated","occurredAt":"2026-11-28T10:40:41.103796465Z","aggregateId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","totalAmount":10,"eventVersion":1,"aggregateType":"order","correlationId":"35f91bb5-7a26-4adc-949b-351e58b62a18"}
Processed a total of 5 messages

=== Check inventory_db & Jackson compatibility ===
              product_id              | available_quantity | reserved_quantity 
--------------------------------------+--------------------+-------------------
 fbde7281-2c09-4e34-ab42-2852ff0aa3bd |                 50 |                 0
 6c3e1621-06b3-484c-9857-5decacb81726 |                 20 |                 0
 e30b68f5-7ae4-4b49-ab3a-f8b20e65c7ee |                 20 |                 0
 46cf2e9d-8c47-4378-b10e-0c6ca6e53d95 |                 20 |                 0
 b414b40a-697a-48cc-a7a9-827ab216c0af |                 10 |                 0
 2434b3bb-101e-452e-9121-aa68011f4931 |                 60 |                 0
 d747f957-17c1-4d20-b9b2-d1d4384c1f57 |                 20 |                 0
(7 rows)

 event_id | handler_name | processed_at 
----------+--------------+--------------
(0 rows)

ERROR:  column "event_type" does not exist
LINE 1: SELECT id, event_type, status, order_id, created_at FROM not...
                   ^

=== Read Exact Exception from commerce.outbox.order.DLT Headers ===
id:6ee31910-9976-4767-acd6-9fd7ccbce5a5,eventType:OrderCreated,kafka_dlt-exception-fqcn:org.springframework.kafka.listener.ListenerExecutionFailedException,kafka_dlt-exception-cause-fqcn:java.lang.IllegalStateException,kafka_dlt-exception-message:invokeHandler Failed; No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.,kafka_dlt-exception-stacktrace:org.springframework.kafka.listener.ListenerExecutionFailedException: invokeHandler Failed
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.decorateException(KafkaMessageListenerContainer.java:2996)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2903)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeOnMessage(KafkaMessageListenerContainer.java:2867)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeRecordListener(KafkaMessageListenerContainer.java:2779)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeWithRecords(KafkaMessageListenerContainer.java:2616)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeRecordListener(KafkaMessageListenerContainer.java:2505)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeListener(KafkaMessageListenerContainer.java:2151)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeIfHaveRecords(KafkaMessageListenerContainer.java:1527)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.pollAndInvoke(KafkaMessageListenerContainer.java:1465)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.run(KafkaMessageListenerContainer.java:1334)
	at java.base/java.util.concurrent.CompletableFuture$AsyncRun.run(CompletableFuture.java:1825)
	at java.base/java.lang.Thread.run(Thread.java:1474)
	Suppressed: org.springframework.kafka.listener.ListenerExecutionFailedException: Restored Stack Trace
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
		at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
Caused by: java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
	... 10 more
,kafka_dlt-original-topic:commerce.outbox.order,kafka_dlt-original-partition:    ,kafka_dlt-original-offset:        ,kafka_dlt-original-timestamp:  �ӡ�,kafka_dlt-original-timestamp-type:CreateTime,kafka_dlt-original-consumer-group:inventory-service-group	"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
id:6ee31910-9976-4767-acd6-9fd7ccbce5a5,eventType:OrderCreated,kafka_dlt-exception-fqcn:org.springframework.kafka.listener.ListenerExecutionFailedException,kafka_dlt-exception-cause-fqcn:java.lang.IllegalStateException,kafka_dlt-exception-message:invokeHandler Failed; No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.,kafka_dlt-exception-stacktrace:org.springframework.kafka.listener.ListenerExecutionFailedException: invokeHandler Failed
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.decorateException(KafkaMessageListenerContainer.java:2996)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2903)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeOnMessage(KafkaMessageListenerContainer.java:2867)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeRecordListener(KafkaMessageListenerContainer.java:2779)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeWithRecords(KafkaMessageListenerContainer.java:2616)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeRecordListener(KafkaMessageListenerContainer.java:2505)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeListener(KafkaMessageListenerContainer.java:2151)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeIfHaveRecords(KafkaMessageListenerContainer.java:1527)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.pollAndInvoke(KafkaMessageListenerContainer.java:1465)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.run(KafkaMessageListenerContainer.java:1334)
	at java.base/java.util.concurrent.CompletableFuture$AsyncRun.run(CompletableFuture.java:1825)
	at java.base/java.lang.Thread.run(Thread.java:1474)
	Suppressed: org.springframework.kafka.listener.ListenerExecutionFailedException: Restored Stack Trace
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
		at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
Caused by: java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
	... 10 more
,kafka_dlt-original-topic:commerce.outbox.order,kafka_dlt-original-partition:    ,kafka_dlt-original-offset:        ,kafka_dlt-original-timestamp:  �ӡ�,kafka_dlt-original-timestamp-type:CreateTime,kafka_dlt-original-consumer-group:notification-service-group	"{\"total\": 129.99, \"status\": \"PENDING\", \"buyerId\": \"00000000-0000-0000-0000-000000000001\", \"orderId\": \"21560351-b3d3-4934-8e51-920ee6c99d36\"}"
id:c4bada73-bd70-4a26-aa1f-f7fbbbb87c06,eventType:OrderCreated,kafka_dlt-exception-fqcn:org.springframework.kafka.listener.ListenerExecutionFailedException,kafka_dlt-exception-cause-fqcn:java.lang.IllegalStateException,kafka_dlt-exception-message:invokeHandler Failed; No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.,kafka_dlt-exception-stacktrace:org.springframework.kafka.listener.ListenerExecutionFailedException: invokeHandler Failed
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.decorateException(KafkaMessageListenerContainer.java:2996)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2903)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeOnMessage(KafkaMessageListenerContainer.java:2867)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeRecordListener(KafkaMessageListenerContainer.java:2779)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeWithRecords(KafkaMessageListenerContainer.java:2616)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeRecordListener(KafkaMessageListenerContainer.java:2505)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeListener(KafkaMessageListenerContainer.java:2151)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeIfHaveRecords(KafkaMessageListenerContainer.java:1527)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.pollAndInvoke(KafkaMessageListenerContainer.java:1465)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.run(KafkaMessageListenerContainer.java:1334)
	at java.base/java.util.concurrent.CompletableFuture$AsyncRun.run(CompletableFuture.java:1825)
	at java.base/java.lang.Thread.run(Thread.java:1474)
	Suppressed: org.springframework.kafka.listener.ListenerExecutionFailedException: Restored Stack Trace
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
		at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
Caused by: java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
	... 10 more
,kafka_dlt-original-topic:commerce.outbox.order,kafka_dlt-original-partition:    ,kafka_dlt-original-offset:       ,kafka_dlt-original-timestamp:  ��̉,kafka_dlt-original-timestamp-type:CreateTime,kafka_dlt-original-consumer-group:inventory-service-group	"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
id:c4bada73-bd70-4a26-aa1f-f7fbbbb87c06,eventType:OrderCreated,kafka_dlt-exception-fqcn:org.springframework.kafka.listener.ListenerExecutionFailedException,kafka_dlt-exception-cause-fqcn:java.lang.IllegalStateException,kafka_dlt-exception-message:invokeHandler Failed; No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.,kafka_dlt-exception-stacktrace:org.springframework.kafka.listener.ListenerExecutionFailedException: invokeHandler Failed
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.decorateException(KafkaMessageListenerContainer.java:2996)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2903)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeOnMessage(KafkaMessageListenerContainer.java:2867)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeRecordListener(KafkaMessageListenerContainer.java:2779)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeWithRecords(KafkaMessageListenerContainer.java:2616)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeRecordListener(KafkaMessageListenerContainer.java:2505)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeListener(KafkaMessageListenerContainer.java:2151)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeIfHaveRecords(KafkaMessageListenerContainer.java:1527)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.pollAndInvoke(KafkaMessageListenerContainer.java:1465)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.run(KafkaMessageListenerContainer.java:1334)
	at java.base/java.util.concurrent.CompletableFuture$AsyncRun.run(CompletableFuture.java:1825)
	at java.base/java.lang.Thread.run(Thread.java:1474)
	Suppressed: org.springframework.kafka.listener.ListenerExecutionFailedException: Restored Stack Trace
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
		at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
Caused by: java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:495)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:478)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:421)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:85)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:50)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:2889)
	... 10 more
,kafka_dlt-original-topic:commerce.outbox.order,kafka_dlt-original-partition:    ,kafka_dlt-original-offset:       ,kafka_dlt-original-timestamp:  ��̉,kafka_dlt-original-timestamp-type:CreateTime,kafka_dlt-original-consumer-group:notification-service-group	"{\"status\": \"PENDING\", \"orderId\": \"5ba52d22-c548-48ce-8d54-f24c51761502\"}"
id:2be21879-9389-43a9-b7d9-10ab18352fa8,eventType:OrderCreated,kafka_dlt-exception-fqcn:org.springframework.kafka.listener.ListenerExecutionFailedException,kafka_dlt-exception-cause-fqcn:java.lang.IllegalStateException,kafka_dlt-exception-message:invokeHandler Failed; No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.,kafka_dlt-exception-stacktrace:org.springframework.kafka.listener.ListenerExecutionFailedException: invokeHandler Failed
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.decorateException(KafkaMessageListenerContainer.java:3458)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:3329)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeOnMessage(KafkaMessageListenerContainer.java:3292)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeRecordListener(KafkaMessageListenerContainer.java:3202)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeWithRecords(KafkaMessageListenerContainer.java:3014)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeRecordListener(KafkaMessageListenerContainer.java:2900)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeListener(KafkaMessageListenerContainer.java:2475)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.invokeIfHaveRecords(KafkaMessageListenerContainer.java:1691)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.pollAndInvoke(KafkaMessageListenerContainer.java:1593)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.run(KafkaMessageListenerContainer.java:1447)
	at java.base/java.util.concurrent.CompletableFuture$AsyncRun.run(CompletableFuture.java:1825)
	at java.base/java.lang.VirtualThread.run(VirtualThread.java:460)
	Suppressed: org.springframework.kafka.listener.ListenerExecutionFailedException: Restored Stack Trace
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:546)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:523)
		at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:452)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:80)
		at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:40)
		at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:3316)
Caused by: java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.checkAckArg(MessagingMessageListenerAdapter.java:546)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invokeHandler(MessagingMessageListenerAdapter.java:523)
	at org.springframework.kafka.listener.adapter.MessagingMessageListenerAdapter.invoke(MessagingMessageListenerAdapter.java:452)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:80)
	at org.springframework.kafka.listener.adapter.RecordMessagingMessageListenerAdapter.onMessage(RecordMessagingMessageListenerAdapter.java:40)
	at org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer.doInvokeOnMessage(KafkaMessageListenerContainer.java:3316)
	... 10 more
,kafka_dlt-original-topic:commerce.outbox.order,kafka_dlt-original-partition:    ,kafka_dlt-original-offset:       ,kafka_dlt-original-timestamp:  �!�.,kafka_dlt-original-timestamp-type:CreateTime,kafka_dlt-original-consumer-group:inventory-service-group	{"items":[{"quantity":1,"sellerId":"f2bd350f-7b8c-4896-b8a3-cee10d6331ad","productId":"d747f957-17c1-4d20-b9b2-d1d4384c1f57","unitPrice":10,"productName":"S3 Diag Product"}],"status":"PENDING","buyerId":"b116672b-3f45-4e85-9c6b-5b19abf41090","eventId":"2be21879-9389-43a9-b7d9-10ab18352fa8","orderId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","eventType":"OrderCreated","occurredAt":"2026-11-28T10:40:41.103796465Z","aggregateId":"aaaf43f9-39a6-4176-857e-76ec14d3d3ef","totalAmount":10,"eventVersion":1,"aggregateType":"order","correlationId":"35f91bb5-7a26-4adc-949b-351e58b62a18"}
Processed a total of 5 messages

=== Rebuild & Test After ack-mode: MANUAL_IMMEDIATE Fix ===
[INFO] Scanning for projects...
[INFO] Loaded 24665 auto-discovered prefixes for remote repository central (prefixes-central.txt)
[INFO] ------------------------------------------------------------------------
[INFO] Reactor Build Order:
[INFO] 
[INFO] order-service                                                      [jar]
[INFO] inventory-service                                                  [jar]
[INFO] payment-service                                                    [jar]
[INFO] notification-service                                               [jar]
[INFO] 
[INFO] --------------------< com.ecommerce:order-service >---------------------
[INFO] Building order-service 0.0.1-SNAPSHOT                              [1/4]
[INFO]   from pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] Loaded 64 auto-discovered prefixes for remote repository apache.snapshots (prefixes-apache.snapshots.txt)
[INFO] Loaded 24665 auto-discovered prefixes for remote repository maven-central (prefixes-maven-central.txt)
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to flyway-community-db-support (https://maven.pkg.github.com/flyway/flyway-community-db-support): HTTP Status: 401
[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to MavenFeed (https://red-gate.pkgs.visualstudio.com/MavenFeed/_packaging/MavenFeed/maven/v1/): HTTP Status: 401
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ order-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ order-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ order-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/order-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ order-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ order-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.order.service.OrderSagaOrchestratorTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:17:40.051 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentFailed for order: 83bdbd64-fea5-4b4d-9b0c-8b1cb0ff6238, reason: Card declined
16:17:40.141 [main] WARN com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryRejected for order: 31c4829d-6d49-4ca8-875c-f7d24eec49c8, reason: Insufficient stock
16:17:40.147 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing InventoryReserved for order: 62612af2-f80b-4bf1-9190-c9f76b7ff556
16:17:40.157 [main] INFO com.ecommerce.order.service.OrderSagaOrchestrator -- Saga: processing PaymentCompleted for order: 1a5d067a-a556-4960-90ec-e4bf66f8d05e, amount: 150.00
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.986 s -- in com.ecommerce.order.service.OrderSagaOrchestratorTest
[INFO] Running com.ecommerce.order.service.OrderServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.106 s -- in com.ecommerce.order.service.OrderServiceTest
[INFO] Running com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.054 s -- in com.ecommerce.order.web.SellerFulfillmentControllerTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] ------------------< com.ecommerce:inventory-service >-------------------
[INFO] Building inventory-service 0.0.1-SNAPSHOT                          [2/4]
[INFO]   from /var/My/java-project/inventory-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ inventory-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ inventory-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ inventory-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/inventory-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ inventory-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ inventory-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.inventory.consumer.OrderCreatedEventListenerTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:17:41.871 [main] INFO com.ecommerce.inventory.consumer.OrderCreatedEventListener -- Event 30fb9d5b-579f-463d-bd79-5a90b5af4302 has already been processed by OrderCreatedReservationHandler, skipping (idempotent)
16:17:41.924 [main] INFO com.ecommerce.inventory.consumer.OrderCreatedEventListener -- Processing OrderCreatedEvent for orderId: 101573c8-212c-4e81-a1f3-b7149f487604, items count: 1
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.871 s -- in com.ecommerce.inventory.consumer.OrderCreatedEventListenerTest
[INFO] Running com.ecommerce.inventory.service.InventoryLockingComparisonTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.088 s -- in com.ecommerce.inventory.service.InventoryLockingComparisonTest
[INFO] Running com.ecommerce.inventory.service.InventoryServiceTest
16:17:42.131 [main] INFO com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory successfully reserved for order fa3d3862-17ca-4f11-abf2-a2c0ee1eb11d, reservation c33a5d1a-691f-4ad6-8c54-24240f49b486
16:17:42.141 [main] INFO com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory released for order c4ef910c-3f4c-4379-ba43-d7af6fb5b6ca, reason: Order Cancelled
16:17:42.147 [main] WARN com.ecommerce.inventory.service.InventoryServiceImpl -- Inventory reservation failed for order ff54c46c-3e5c-4e2d-966e-c2db41e7d6ba: products [00000000-0000-0000-0000-000000000002] unavailable
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.123 s -- in com.ecommerce.inventory.service.InventoryServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 9, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] -------------------< com.ecommerce:payment-service >--------------------
[INFO] Building payment-service 0.0.1-SNAPSHOT                            [3/4]
[INFO]   from /var/My/java-project/payment-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ payment-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ payment-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ payment-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/payment-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ payment-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ payment-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.payment.security.WebhookSignatureVerifierTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.104 s -- in com.ecommerce.payment.security.WebhookSignatureVerifierTest
[INFO] Running com.ecommerce.payment.service.PaymentServiceTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:17:43.736 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt with idempotency key order-cef7bf8a-3cd8-48b6-a2ee-affaa9a83b3b already exists, returning existing result
16:17:43.782 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt 520e122c-ea32-4cea-9bea-160b46fa56e0 succeeded for order 99ff7da0-566e-41f9-95b0-8b2e31857aef
16:17:43.789 [main] INFO com.ecommerce.payment.service.PaymentServiceImpl -- Webhook event evt_dedup_123 already received and processed (idempotent)
16:17:43.803 [main] WARN com.ecommerce.payment.service.PaymentServiceImpl -- Payment attempt f3431a9d-c155-4598-b534-bedd145cabcb resulted in UNKNOWN state for order 462f9ddb-090b-4c29-bdc7-7f11fdda8eca. Awaiting reconciliation/webhook.
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.983 s -- in com.ecommerce.payment.service.PaymentServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] 
[INFO] -----------------< com.ecommerce:notification-service >-----------------
[INFO] Building notification-service 0.0.1-SNAPSHOT                       [4/4]
[INFO]   from /var/My/java-project/notification-service/pom.xml
[INFO] --------------------------------[ jar ]---------------------------------
[INFO] 
[INFO] --- resources:3.5.0:resources (default-resources) @ notification-service ---
[INFO] Copying 2 resources from src/main/resources to target/classes
[INFO] 
[INFO] --- compiler:3.13.0:compile (default-compile) @ notification-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- resources:3.5.0:testResources (default-testResources) @ notification-service ---
[INFO] skip non existing resourceDirectory /var/My/java-project/notification-service/src/test/resources
[INFO] 
[INFO] --- compiler:3.13.0:testCompile (default-testCompile) @ notification-service ---
[INFO] Nothing to compile - all classes are up to date.
[INFO] 
[INFO] --- surefire:3.5.2:test (default-test) @ notification-service ---
[INFO] Using auto detected provider org.apache.maven.surefire.junitplatform.JUnitPlatformProvider
[INFO] 
[INFO] -------------------------------------------------------
[INFO]  T E S T S
[INFO] -------------------------------------------------------
[INFO] Running com.ecommerce.notification.consumer.OrderNotificationEventListenerTest
OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes because bootstrap classpath has been appended
16:17:45.494 [main] INFO com.ecommerce.notification.consumer.OrderNotificationEventListener -- Event 4a8f6dc9-11b0-4881-a295-1e8cddc0080e already processed by notification listener, skipping (idempotent)
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 1.008 s -- in com.ecommerce.notification.consumer.OrderNotificationEventListenerTest
[INFO] Running com.ecommerce.notification.service.NotificationServiceTest
16:17:45.593 [main] ERROR com.ecommerce.notification.service.NotificationServiceImpl -- Failed to deliver notification b1bab968-4f09-47a2-bca0-af21b6796739 to buyer@example.com: SMTP connection timeout
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.094 s -- in com.ecommerce.notification.service.NotificationServiceTest
[INFO] 
[INFO] Results:
[INFO] 
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] ------------------------------------------------------------------------
[INFO] Reactor Summary for order-service 0.0.1-SNAPSHOT:
[INFO] 
[INFO] order-service ...................................... SUCCESS [  4.731 s]
[INFO] inventory-service .................................. SUCCESS [  1.806 s]
[INFO] payment-service .................................... SUCCESS [  1.674 s]
[INFO] notification-service ............................... SUCCESS [  1.780 s]
[INFO] ------------------------------------------------------------------------
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  10.341 s
[INFO] Finished at: 2026-11-28T16:17:45+05:30
[INFO] ------------------------------------------------------------------------

### Summary Log: Kafka Listener ack-mode Fix

- Root cause found in commerce.outbox.order.DLT headers:
  - Order aaaf43f9-39a6-4176-857e-76ec14d3d3ef reached commerce.outbox.order via Debezium CDC at 10:40:41Z, but inventory-service-group routed it to .DLT with:
    java.lang.IllegalStateException: No Acknowledgment available as an argument, the listener container must have a MANUAL AckMode to populate the Acknowledgment.
  - order-service, inventory-service, payment-service, and notification-service all configured spring.kafka.listener.ack-mode: RECORD while their @KafkaListener handlers take Acknowledgment ack.
- Fix applied:
  - Changed spring.kafka.listener.ack-mode from RECORD to MANUAL_IMMEDIATE across order-service, inventory-service, payment-service, and notification-service application.yml files.
  - Re-ran mvn -pl order-service,inventory-service,payment-service,notification-service test (order-service: 10, inventory-service: 9, payment-service: 7, notification-service: 4; 0 failures).
- Next step: Restart order-service, inventory-service, payment-service, and notification-service in Eclipse STS so they pick up ack-mode: MANUAL_IMMEDIATE, then place a new order as buyer_demo.

=== Clear All Service Databases & Redis for Clean Start ===
--- Truncating data tables in identity_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in product_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in order_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in inventory_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in payment_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in notification_db (preserving schema, Flyway history & CDC publications) ---
DO
--- Truncating data tables in ecommerce (preserving schema, Flyway history & CDC publications) ---
DO
--- Flushing Redis (carts & product cache) ---
OK
--- Verification: Row counts across all databases ---
 users | refresh_tokens 
-------+----------------
     0 |              0
(1 row)

 categories | products | product_images 
------------+----------+----------------
          0 |        0 |              0
(1 row)

 orders | fulfillments | outbox_events 
--------+--------------+---------------
      0 |            0 |             0
(1 row)

 inventory | reservations | outbox_events | processed 
-----------+--------------+---------------+-----------
         0 |            0 |             0 |         0
(1 row)

 payments | outbox_events | processed 
----------+---------------+-----------
        0 |             0 |         0
(1 row)

 notifications | processed 
---------------+-----------
             0 |         0
(1 row)

       slot_name       | active |   database   
-----------------------+--------+--------------
 order_outbox_slot     | t      | order_db
 inventory_outbox_slot | t      | inventory_db
 payment_outbox_slot   | t      | payment_db
(3 rows)


### Summary Log: Clean Database & Redis Reset

- Truncated all data tables (`TRUNCATE TABLE ... RESTART IDENTITY CASCADE`, preserving schemas, `flyway_schema_history`, publications, and active Debezium replication slots) across:
  - `identity_db` (`users=0`, `refresh_tokens=0`)
  - `product_db` (`categories=0`, `products=0`, `product_images=0`)
  - `order_db` (`orders=0`, `seller_fulfillments=0`, `outbox_events=0`)
  - `inventory_db` (`inventory=0`, `inventory_reservations=0`, `outbox_events=0`, `processed_events=0`)
  - `payment_db` (`payment_attempts=0`, `outbox_events=0`, `processed_events=0`)
  - `notification_db` (`notifications=0`, `processed_events=0`)
  - `ecommerce` (`outbox_events=0`)
- Flushed Redis (`redis-cli FLUSHALL` -> `OK`) to clear stale carts and product cache entries.
- Verified all 3 Debezium replication slots (`order_outbox_slot`, `inventory_outbox_slot`, `payment_outbox_slot`) remain active (`t`).
Summary logged to answers.md
