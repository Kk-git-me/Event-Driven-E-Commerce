import { TestBed } from '@angular/core/testing';
import { ToastService } from './toast.service';

describe('ToastService', () => {
  let service: ToastService;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    service = TestBed.inject(ToastService);
  });

  it('adds and dismisses toasts', () => {
    const id = service.success('Saved', 'Product updated.');
    expect(service.toasts().length).toBe(1);
    expect(service.toasts()[0].tone).toBe('success');

    service.dismiss(id);
    expect(service.toasts().length).toBe(0);
  });
});
