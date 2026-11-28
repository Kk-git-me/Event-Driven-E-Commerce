import { TestBed } from '@angular/core/testing';
import { DateFormatPipe } from './date-format.pipe';

describe('DateFormatPipe', () => {
  let pipe: DateFormatPipe;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [DateFormatPipe] });
    pipe = TestBed.inject(DateFormatPipe);
  });

  it('formats ISO date strings cleanly', () => {
    const formatted = pipe.transform('2026-11-27T12:00:00Z', 'dateOnly', 'en-US');
    expect(formatted).toContain('2026');
  });

  it('returns em dash for empty or invalid dates', () => {
    expect(pipe.transform(null)).toBe('—');
    expect(pipe.transform('invalid-date')).toBe('—');
  });
});
