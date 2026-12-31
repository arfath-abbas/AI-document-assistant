import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { API_BASE_URL, apiBaseUrlInterceptor, isApiUrl } from './api-base-url';

describe('apiBaseUrlInterceptor', () => {
  function setup(base?: string) {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([apiBaseUrlInterceptor])),
        provideHttpClientTesting(),
        ...(base === undefined ? [] : [{ provide: API_BASE_URL, useValue: base }]),
      ],
    });
    return { http: TestBed.inject(HttpClient), backend: TestBed.inject(HttpTestingController) };
  }

  it('leaves addresses alone when the API is on the same address', () => {
    const { http, backend } = setup();
    http.get('/api/documents').subscribe();
    backend.expectOne('/api/documents').flush([]);
    backend.verify();
  });

  it('sends only /api calls to the API address', () => {
    const { http, backend } = setup('https://api.example.com');
    http.get('/api/documents?x=1').subscribe();
    http.get('/app-config.json').subscribe();
    http.post('/api/questions/stream', {}).subscribe();

    backend.expectOne('https://api.example.com/api/documents?x=1').flush([]);
    backend.expectOne('/app-config.json').flush({});
    backend.expectOne('https://api.example.com/api/questions/stream').flush('');
    backend.verify();
  });

  it('recognises calls to the API wherever it is', () => {
    expect(isApiUrl('/api/usage', '')).toBe(true);
    expect(isApiUrl('https://api.example.com/api/usage', 'https://api.example.com')).toBe(true);
    expect(isApiUrl('https://other.example.com/api/usage', 'https://api.example.com')).toBe(false);
    expect(isApiUrl('/app-config.json', '')).toBe(false);
  });
});
