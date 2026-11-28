import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { AuthService } from '../../../core/auth/auth.service';
import { correlationInterceptor } from '../../../core/http/correlation.interceptor';
import { S3ImageUploaderComponent } from './s3-image-uploader.component';

describe('S3ImageUploaderComponent', () => {
  let httpMock: HttpTestingController;
  let authService: AuthService;

  beforeEach(async () => {
    if (typeof globalThis.URL.createObjectURL !== 'function') {
      globalThis.URL.createObjectURL = vi.fn(() => 'blob:mock-preview');
    } else {
      vi.spyOn(globalThis.URL, 'createObjectURL').mockReturnValue('blob:mock-preview');
    }
    if (typeof globalThis.URL.revokeObjectURL !== 'function') {
      globalThis.URL.revokeObjectURL = vi.fn();
    } else {
      vi.spyOn(globalThis.URL, 'revokeObjectURL').mockImplementation(() => undefined);
    }

    await TestBed.configureTestingModule({
      imports: [S3ImageUploaderComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([correlationInterceptor, authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);

    authService.login({ username: 'seller1', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'seller-jwt',
      refreshToken: 'seller-ref',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'seller-1',
        name: 'Seller',
        username: 'seller1',
        email: null,
        userType: 'SELLER',
      },
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    httpMock.verify();
  });

  it('rejects unsupported file types before requesting a pre-signed URL', () => {
    const fixture = TestBed.createComponent(S3ImageUploaderComponent);
    fixture.componentRef.setInput('productId', 'prod-1');
    fixture.detectChanges();

    const gif = new File(['gifbytes'], 'bad.gif', { type: 'image/gif' });
    const input = fixture.nativeElement.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [gif], configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Unsupported format');
    httpMock.expectNone('/api/seller/products/prod-1/images/upload-url');
  });

  it('executes 3-step pre-signed upload without sending Authorization header to S3', () => {
    const fixture = TestBed.createComponent(S3ImageUploaderComponent);
    fixture.componentRef.setInput('productId', 'prod-1');
    const emitted: string[] = [];
    fixture.componentInstance.uploadedKey.subscribe((key) => emitted.push(key));
    fixture.detectChanges();

    const png = new File(['png-content'], 'keyboard.png', { type: 'image/png' });
    const input = fixture.nativeElement.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [png], configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    const uploadBtn = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
    ).find((b) => b.textContent?.includes('Upload to S3')) as HTMLButtonElement;
    uploadBtn.click();

    const urlReq = httpMock.expectOne('/api/seller/products/prod-1/images/upload-url');
    expect(urlReq.request.headers.get('Authorization')).toBe('Bearer seller-jwt');
    urlReq.flush({
      uploadUrl:
        'https://ecommerce-local.s3.us-east-1.amazonaws.com/products/prod-1/img.png?X-Amz-Signature=abc',
      s3Key: 'products/prod-1/img.png',
      expiresInSeconds: 900,
    });

    const s3Req = httpMock.expectOne(
      'https://ecommerce-local.s3.us-east-1.amazonaws.com/products/prod-1/img.png?X-Amz-Signature=abc',
    );
    expect(s3Req.request.method).toBe('PUT');
    expect(s3Req.request.headers.get('Content-Type')).toBe('image/png');
    expect(s3Req.request.headers.has('Authorization')).toBe(false);
    expect(s3Req.request.headers.has('X-Correlation-Id')).toBe(false);
    s3Req.flush(null);

    const confirmReq = httpMock.expectOne('/api/seller/products/prod-1/images/confirm');
    expect(confirmReq.request.body).toEqual({ s3Key: 'products/prod-1/img.png' });
    confirmReq.flush(null, { status: 201, statusText: 'Created' });

    expect(emitted).toEqual(['products/prod-1/img.png']);
  });
});
