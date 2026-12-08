import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, Observable, throwError } from 'rxjs';

/** A failure the UI can show. The message is always written for people, never a stack trace. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

/** Thin typed wrapper around HttpClient. Every path is relative, so the same origin serves the API. */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  get<T>(path: string): Observable<T> {
    return this.http
      .get<T>(`/api/v1${path}`)
      .pipe(catchError((e) => throwError(() => toApiError(e))));
  }

  post<T>(path: string, body?: unknown): Observable<T> {
    return this.http
      .post<T>(`/api/v1${path}`, body ?? {})
      .pipe(catchError((e) => throwError(() => toApiError(e))));
  }

  put<T>(path: string, body: unknown): Observable<T> {
    return this.http
      .put<T>(`/api/v1${path}`, body)
      .pipe(catchError((e) => throwError(() => toApiError(e))));
  }

  delete(path: string): Observable<void> {
    return this.http
      .delete<void>(`/api/v1${path}`)
      .pipe(catchError((e) => throwError(() => toApiError(e))));
  }
}

export function toApiError(e: unknown): ApiError {
  if (e instanceof HttpErrorResponse) {
    const body = e.error as { message?: unknown } | null;
    const message =
      body && typeof body.message === 'string' && body.message.length > 0
        ? body.message
        : fallbackMessage(e.status);
    return new ApiError(e.status, message);
  }
  return new ApiError(0, 'The server could not be reached. Check your connection and try again.');
}

function fallbackMessage(status: number): string {
  if (status === 0) {
    return 'The server could not be reached. Check your connection and try again.';
  }
  if (status === 404) {
    return 'That item does not exist, or it was deleted.';
  }
  if (status === 429) {
    return 'Too many requests. Wait a minute and try again.';
  }
  if (status >= 500) {
    return 'Something went wrong on the server. Try again in a moment.';
  }
  return 'The request was not accepted.';
}
