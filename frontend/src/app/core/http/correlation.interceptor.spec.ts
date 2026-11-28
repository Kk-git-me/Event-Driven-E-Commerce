import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CORRELATION_HEADER, correlationInterceptor } from './correlation.interceptor';

describe('correlationInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([correlationInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('adds X-Correlation-Id header to platform API requests', () => {
    http.get('/api/products').subscribe();

    const req = httpMock.expectOne('/api/products');
    const correlationId = req.request.headers.get(CORRELATION_HEADER);
    expect(correlationId).toBeTruthy();
    expect(correlationId?.length).toBeGreaterThan(8);
    req.flush([]);
  });

  it('does not add X-Correlation-Id header to external pre-signed S3 URLs', () => {
    const s3Url =
      'https://bucket.s3.us-east-1.amazonaws.com/products/1/image.jpg?X-Amz-Signature=abc';
    http.put(s3Url, 'bytes').subscribe();

    const req = httpMock.expectOne(s3Url);
    expect(req.request.headers.has(CORRELATION_HEADER)).toBe(false);
    req.flush(null);
  });
});
