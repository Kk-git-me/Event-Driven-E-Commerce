import { TestBed } from '@angular/core/testing';
import { CurrencyFormatPipe } from './currency-format.pipe';

describe('CurrencyFormatPipe', () => {
  let pipe: CurrencyFormatPipe;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [CurrencyFormatPipe] });
    pipe = TestBed.inject(CurrencyFormatPipe);
  });

  it('formats numeric and string monetary values cleanly', () => {
    expect(pipe.transform(199.99)).toBe('$199.99');
    expect(pipe.transform('25.5')).toBe('$25.50');
  });

  it('returns em dash for null, undefined, empty, or invalid inputs', () => {
    expect(pipe.transform(null)).toBe('—');
    expect(pipe.transform(undefined)).toBe('—');
    expect(pipe.transform('')).toBe('—');
    expect(pipe.transform('not-a-number')).toBe('—');
  });
});
